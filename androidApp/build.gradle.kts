import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
}

// 发布签名：密钥与口令放在仓库外的 keystore.properties（已 gitignore），不入库
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}
val hasReleaseKey = keystorePropsFile.exists() && keystoreProps.getProperty("storeFile") != null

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

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            isShrinkResources = false
            // 有正式密钥用正式签名，否则退回 debug 签名（仅用于内部验证包）
            signingConfig = if (hasReleaseKey) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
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
    // 相机扫码（CameraX 预览/分析 + MLKit 二维码识别）；1.3.x 与 AGP 7.4.2 / compileSdk 34 兼容
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
}