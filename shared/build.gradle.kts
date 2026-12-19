import com.tencent.kuikly.gradle.config.KuiklyConfig

plugins {
    kotlin("multiplatform")
    id("com.android.library")
    id("com.google.devtools.ksp")
    id("com.tencent.kuikly-open.kuikly")
    kotlin("plugin.serialization")
}

val KEY_PAGE_NAME = "pageName"

kotlin {
    androidTarget {
        compilations.all {
            kotlinOptions {
                jvmTarget = "1.8"
            }
        }
    }

    js(IR) {
        browser {
            webpackTask {
                outputFileName = "modernchat.js"
            }
            commonWebpackConfig {
                output?.library = null
                devtool = "source-map"
            }
        }
        binaries.executable()
    }

    // iOS / macOS 目标需在 macOS 上补齐（见 README「后续扩展」），Windows 下不声明，避免 CocoaPods 配置失败

    sourceSets {
        val commonMain by getting {
            dependencies {
                api("com.tencent.kuikly-open:core:${Version.getKuiklyVersion()}")
                // @Page 等路由注解
                api("com.tencent.kuikly-open:core-annotations:${Version.getKuiklyVersion()}")

                // 网络与序列化
                implementation("io.ktor:ktor-client-core:${Version.KTOR_VERSION}")
                implementation("io.ktor:ktor-client-content-negotiation:${Version.KTOR_VERSION}")
                implementation("io.ktor:ktor-client-websockets:${Version.KTOR_VERSION}")
                implementation("io.ktor:ktor-serialization-kotlinx-json:${Version.KTOR_VERSION}")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
            }
        }
        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }
        val androidMain by getting {
            dependencies {
                api("com.tencent.kuikly-open:core-render-android:${Version.getKuiklyVersion()}")
                implementation("io.ktor:ktor-client-okhttp:${Version.KTOR_VERSION}")
            }
        }
        val jsMain by getting {
            dependencies {
                // H5 桌面端：Ktor WebSocket / HTTP 引擎
                implementation("io.ktor:ktor-client-js:${Version.KTOR_VERSION}")
            }
        }
    }
}

ksp {
    // 每个 target 编译时把页面列表参数传给 KSP，产物需与 @Page 注册保持一致
    arg(KEY_PAGE_NAME, (project.properties[KEY_PAGE_NAME] as? String) ?: "")
}

dependencies {
    compileOnly("com.tencent.kuikly-open:core-ksp:${Version.getKuiklyVersion()}") {
        add("kspAndroid", this)
        add("kspJs", this)
    }
}

android {
    namespace = "com.modernchat.mobile.shared"
    compileSdk = 34
    defaultConfig {
        minSdk = 24
        targetSdk = 34
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    sourceSets {
        named("main") {
            assets.srcDirs("src/commonMain/assets")
        }
    }
}

// Kuikly 插件配置：JS 产物名需与 KMP webpackTask 的 outputFileName 一致
configure<KuiklyConfig> {
    js {
        outputName("modernchat")
    }
}