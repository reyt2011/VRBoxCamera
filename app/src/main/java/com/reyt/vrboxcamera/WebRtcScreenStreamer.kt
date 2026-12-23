package com.reyt.vrboxcamera

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.net.Uri
import org.json.JSONObject
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.MediaStream
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/** Sends the app display to one browser viewer using WebRTC. */
class WebRtcScreenStreamer(
    private val context: Context,
    private val projectionData: Intent,
    private val serverBaseUrl: String,
    private val roomCode: String,
    private val onStatus: (String) -> Unit,
    private val onConnected: () -> Unit,
    private val onError: (String) -> Unit
) {
    private val eglBase = EglBase.create()
    private val http = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build()
    private var socket: WebSocket? = null
    private var factory: PeerConnectionFactory? = null
    private var peer: PeerConnection? = null
    private var capturer: ScreenCapturerAndroid? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    @Volatile private var closed = false
    @Volatile private var connectedReported = false
    @Volatile private var remoteDescriptionReady = false
    private val pendingRemoteCandidates = java.util.concurrent.CopyOnWriteArrayList<org.webrtc.IceCandidate>()

    fun start() {
        try {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions()
            )
            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
                .createPeerConnectionFactory()

            videoSource = factory!!.createVideoSource(false)
            textureHelper = SurfaceTextureHelper.create("VRBoxScreenCapture", eglBase.eglBaseContext)
            capturer = ScreenCapturerAndroid(projectionData, object : MediaProjection.Callback() {
                override fun onStop() {
                    if (!closed) onError("Android остановил захват экрана")
                    close()
                }
            })
            capturer!!.initialize(textureHelper, context, videoSource!!.capturerObserver)
            // Preserve the phone's actual landscape aspect ratio instead of squeezing it into 16:9.
            val metrics = context.resources.displayMetrics
            val screenWidth = maxOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(2)
            val screenHeight = minOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(2)
            val scale = minOf(1f, 1280f / screenWidth.toFloat())
            val captureWidth = ((screenWidth * scale).toInt() / 2) * 2
            val captureHeight = ((screenHeight * scale).toInt() / 2) * 2
            capturer!!.startCapture(captureWidth.coerceAtLeast(2), captureHeight.coerceAtLeast(2), 20)
            videoTrack = factory!!.createVideoTrack("vrbox-screen", videoSource)

            val iceServers = listOf(
                PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
            )
            val config = PeerConnection.RTCConfiguration(iceServers).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            }
            peer = factory!!.createPeerConnection(config, object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                    when (state) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> {
                            if (!connectedReported) {
                                connectedReported = true
                                onConnected()
                            }
                        }
                        PeerConnection.IceConnectionState.FAILED -> onError("WebRTC не смог соединиться. Возможно, сети блокируют прямое соединение.")
                        PeerConnection.IceConnectionState.DISCONNECTED -> onStatus("Соединение временно потеряно…")
                        else -> {}
                    }
                }
                override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
                override fun onIceCandidate(candidate: org.webrtc.IceCandidate?) {
                    if (candidate == null) return
                    send(JSONObject().apply {
                        put("type", "candidate")
                        put("candidate", JSONObject().apply {
                            put("sdpMid", candidate.sdpMid)
                            put("sdpMLineIndex", candidate.sdpMLineIndex)
                            put("candidate", candidate.sdp)
                        })
                    })
                }
                override fun onIceCandidatesRemoved(candidates: Array<out org.webrtc.IceCandidate>?) {}
                override fun onAddStream(stream: MediaStream?) {}
                override fun onRemoveStream(stream: MediaStream?) {}
                override fun onDataChannel(channel: org.webrtc.DataChannel?) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {}
            }) ?: throw IllegalStateException("Не удалось создать WebRTC peer")
            peer!!.addTrack(videoTrack, listOf("vrbox-screen-stream"))

            val uri = Uri.parse(serverBaseUrl.trim().trimEnd('/'))
            val scheme = if (uri.scheme.equals("https", true)) "wss" else "ws"
            val host = uri.host ?: throw IllegalArgumentException("Неверный адрес сервера")
            val port = if (uri.port > 0) ":" + uri.port else ""
            val wsUrl = scheme + "://" + host + port + "/signal"
            onStatus("Подключаемся к серверу ПК…")
            socket = http.newWebSocket(
                Request.Builder().url(wsUrl).build(),
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        send(JSONObject().apply {
                            put("type", "join")
                            put("role", "publisher")
                            put("room", roomCode)
                        })
                        onStatus("Ждём подключение браузера на ПК…")
                    }
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        try { handleSignal(JSONObject(text)) }
                        catch (e: Exception) { onError("Ошибка сигнала: " + (e.localizedMessage ?: "ошибка")) }
                    }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        if (!closed) onError("Сервер недоступен: " + (t.localizedMessage ?: "проверь адрес"))
                    }
                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        if (!closed) onStatus("Сервер отключён")
                    }
                }
            )
        } catch (e: Exception) {
            onError("Не удалось запустить трансляцию: " + (e.localizedMessage ?: e.javaClass.simpleName))
            close()
        }
    }

    private fun handleSignal(message: JSONObject) {
        when (message.optString("type")) {
            "joined" -> onStatus("Комната создана • код " + roomCode)
            "ready" -> onStatus("Браузер найден • устанавливаем видео…")
            "error" -> onError(message.optString("message", "Ошибка сервера"))
            "offer" -> {
                val sdp = message.optString("sdp")
                val connection = peer ?: return
                connection.setRemoteDescription(object : SdpObserver {
                    override fun onSetSuccess() {
                        remoteDescriptionReady = true
                        pendingRemoteCandidates.forEach { connection.addIceCandidate(it) }
                        pendingRemoteCandidates.clear()
                        connection.createAnswer(object : SdpObserver {
                            override fun onCreateSuccess(answer: SessionDescription?) {
                                if (answer == null) return
                                connection.setLocalDescription(object : SdpObserver {
                                    override fun onSetSuccess() {
                                        send(JSONObject().apply {
                                            put("type", "answer")
                                            put("sdp", answer.description)
                                        })
                                    }
                                    override fun onSetFailure(error: String?) { onError("Не удалось применить ответ: " + error) }
                                    override fun onCreateSuccess(description: SessionDescription?) {}
                                    override fun onCreateFailure(error: String?) {}
                                }, answer)
                            }
                            override fun onSetSuccess() {}
                            override fun onCreateFailure(error: String?) { onError("Не удалось создать ответ: " + error) }
                            override fun onSetFailure(error: String?) {}
                        }, MediaConstraints())
                    }
                    override fun onSetFailure(error: String?) { onError("Не удалось принять запрос браузера: " + error) }
                    override fun onCreateSuccess(description: SessionDescription?) {}
                    override fun onCreateFailure(error: String?) {}
                }, SessionDescription(SessionDescription.Type.OFFER, sdp))
            }
            "candidate" -> {
                val c = message.optJSONObject("candidate") ?: return
                try {
                    val candidate = org.webrtc.IceCandidate(
                        c.optString("sdpMid"), c.optInt("sdpMLineIndex"), c.optString("candidate")
                    )
                    if (remoteDescriptionReady) peer?.addIceCandidate(candidate) else pendingRemoteCandidates.add(candidate)
                } catch (_: Exception) {}
            }
            "peer-left" -> onStatus("Браузер отключился")
        }
    }

    private fun send(message: JSONObject) { socket?.send(message.toString()) }

    fun close() {
        if (closed) return
        closed = true
        try { send(JSONObject().put("type", "bye")) } catch (_: Exception) {}
        try { socket?.close(1000, "stream stopped") } catch (_: Exception) {}
        try { capturer?.stopCapture() } catch (_: Exception) {}
        try { capturer?.dispose() } catch (_: Exception) {}
        try { peer?.close() } catch (_: Exception) {}
        try { peer?.dispose() } catch (_: Exception) {}
        try { videoTrack?.dispose() } catch (_: Exception) {}
        try { videoSource?.dispose() } catch (_: Exception) {}
        try { textureHelper?.dispose() } catch (_: Exception) {}
        try { factory?.dispose() } catch (_: Exception) {}
        try { eglBase.release() } catch (_: Exception) {}
        try { http.dispatcher.executorService.shutdown() } catch (_: Exception) {}
    }
}
