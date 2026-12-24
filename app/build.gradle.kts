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

    // Download the official hand-landmarker model into app assets before compilation.
    val handModel = layout.projectDirectory.file("src/main/assets/hand_landmarker.task")
    val downloadHandModel by tasks.registering {
        outputs.file(handModel)
        doLast {
            val target = handModel.asFile
            if (!target.exists()) {
                target.parentFile.mkdirs()
                val url = java.net.URL("https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task")
                url.openStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
            }
        }
    }
    tasks.named("preBuild").configure { dependsOn(downloadHandModel) }
}
