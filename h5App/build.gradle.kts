plugins {
    kotlin("multiplatform")
}

val webRenderVersion = Version.getKuiklyVersion()

kotlin {
    js(IR) {
        browser {
            webpackTask {
                outputFileName = "h5App.js"
            }
            commonWebpackConfig {
                output?.library = null
                devtool = "source-map"
            }
        }
        binaries.executable()
    }
    sourceSets {
        val jsMain by getting {
            dependencies {
                // Kuikly Web 渲染层（版本与 shared 中 Kuikly 保持一致）
                implementation("com.tencent.kuikly-open.core-render-web:base:$webRenderVersion")
                implementation("com.tencent.kuikly-open.core-render-web:h5:$webRenderVersion")
            }
        }
    }
}

/**
 * 组装可部署的 H5 静态站点到 h5App/dist：
 * - 先构建 shared 的 JS 业务包（:shared:packLocalJSBundleDebug）
 * - 再构建 h5App 宿主（jsBrowserDevelopmentWebpack）
 */
tasks.register<Copy>("buildH5Dist") {
    group = "modernchat"
    description = "Assemble desktop H5 dist (shared modernchat.js + h5App host + index.html)"
    dependsOn(":shared:packLocalJSBundleDebug", "jsBrowserDevelopmentWebpack")
    from(rootProject.file("shared/build/kotlin-webpack/js/developmentExecutable")) {
        include("modernchat.js", "modernchat.js.map")
    }
    from(layout.buildDirectory.dir("kotlin-webpack/js/developmentExecutable")) {
        include("h5App.js", "h5App.js.map")
    }
    from("src/jsMain/resources/index.html")
    into("dist")
}
