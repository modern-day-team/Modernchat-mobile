plugins {
    // 统一各模块使用的插件版本
    id("com.android.application").version("7.4.2").apply(false)
    id("com.android.library").version("7.4.2").apply(false)
    kotlin("android").version("2.0.21").apply(false)
    kotlin("multiplatform").version("2.0.21").apply(false)
    kotlin("plugin.serialization").version("2.0.21").apply(false)
    id("com.google.devtools.ksp").version("2.0.21-1.0.28").apply(false)
}

buildscript {
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("https://mirrors.tencent.com/repository/maven-tencent/")
        }
    }
    dependencies {
        classpath(BuildPlugin.kuikly)
        // AGP 7.4.2 自带的 R8 无法解析 Kotlin 2.x metadata，dexing 阶段会崩溃，这里覆盖到新版本
        classpath("com.android.tools:r8:8.6.17")
    }
}

// H5/JS 构建使用本机 Node（系统中已安装），避免从 nodejs.org 下载
rootProject.plugins.withType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootPlugin> {
    rootProject.the<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootExtension>().download = false
}