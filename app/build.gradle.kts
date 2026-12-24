import java.net.URL

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.reyt.vrboxcamera"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.reyt.vrboxcamera"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    val camerax = "1.4.2"
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.10.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.camera:camera-video:$camerax")
    implementation("com.google.mediapipe:tasks-vision:0.10.14")

}

// Download the official gesture-recognizer model into app assets before compilation.
val gestureModel = layout.projectDirectory.file("src/main/assets/gesture_recognizer.task")
val downloadHandModel by tasks.registering {
    outputs.file(gestureModel)
    doLast {
        val target = gestureModel.asFile
        if (!target.exists()) {
            target.parentFile.mkdirs()
            val url = URL("https://storage.googleapis.com/mediapipe-models/gesture_recognizer/gesture_recognizer/float16/1/gesture_recognizer.task")
            url.openStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
        }
    }
}
tasks.named("preBuild").configure { dependsOn(downloadHandModel) }