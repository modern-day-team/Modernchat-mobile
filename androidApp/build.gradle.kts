plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "com.modernchat.mobile"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.modernchat.mobile"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    kotlinOptions {
        jvmTarget = "1.8"
    }

    lint {
        // AGP 7.4.2 的旧版 UAST 无法解析 Kotlin 2.x 源码，会对 Manifest 里的类误报；
        // 代码检查交给 IDE / 独立 lint 任务。
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation(project(":shared"))

    implementation("androidx.core:core-ktx:1.9.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.material:material:1.8.0")

    // Kuikly 的图片加载能力由宿主实现，这里用 Glide
    implementation("com.github.bumptech.glide:glide:4.12.0")
    // 附件 /uploads 需要带 Bearer 加载（Glide 无法注入请求头，用 OkHttp 直连）
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // 视频流式播放（边下边播 + 播放进度）
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
}