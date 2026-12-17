package com.modernchat.mobile.platform

import com.tencent.kuikly.core.module.Module
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject

/**
 * 媒体模块（宿主端 MediaModule 注册在 KuiklyRenderActivity）。
 * 语音录制/播放、视频与文件打开均由原生侧完成（附件下载带 Bearer）。
 */
class MediaModule : Module() {

    override fun moduleName(): String = MODULE_NAME

    /** 开始录音；回调 true 表示已开始（权限被拒绝时为 false） */
    fun startAudioRecord(callback: (Boolean) -> Unit) {
        syncToNativeMethod("startAudioRecord", JSONObject()) { result ->
            callback(result?.optBoolean("ok", false) == true)
        }
    }

    /** 停止录音并上传；回调 (url, durationMs)，url 为 null 表示失败 */
    fun stopAudioRecord(callback: (String?, Long) -> Unit) {
        syncToNativeMethod("stopAudioRecord", JSONObject()) { result ->
            val url = result?.optString("url", "")?.ifEmpty { null }
            callback(url, result?.optLong("durationMs", 0) ?: 0)
        }
    }

    fun playAudio(url: String) {
        syncToNativeMethod("playAudio", JSONObject().apply { put("url", url) }) { }
    }

    /** 应用内全屏查看：kind = image / video（原生查看器，图片可缩放，视频原生播放） */
    fun openViewer(url: String, kind: String) {
        syncToNativeMethod(
            "openViewer",
            JSONObject().apply {
                put("url", url)
                put("kind", kind)
            },
        ) { }
    }

    /** kind: video / file / image */
    fun openMedia(url: String, kind: String) {
        syncToNativeMethod(
            "openMedia",
            JSONObject().apply {
                put("url", url)
                put("kind", kind)
            },
        ) { }
    }

    companion object {
        const val MODULE_NAME = "MediaModule"
    }
}
