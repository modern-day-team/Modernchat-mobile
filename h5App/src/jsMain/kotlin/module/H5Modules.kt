package com.modernchat.h5.module

import com.tencent.kuikly.core.render.web.export.KuiklyRenderBaseModule
import com.tencent.kuikly.core.render.web.ktx.KuiklyRenderCallback
import com.tencent.kuikly.core.render.web.ktx.toJSONObjectSafely
import com.tencent.kuikly.core.render.web.nvi.serialization.json.JSONObject
import kotlinx.browser.document
import kotlinx.browser.window

private external fun encodeURIComponent(value: String): String

private fun localStorageGet(key: String, def: String = ""): String {
    return runCatching { window.localStorage.getItem(key) ?: def }.getOrDefault(def)
}

private fun absoluteUrl(url: String): String {
    if (url.startsWith("http")) return url
    val base = localStorageGet("mc_base_url", "http://127.0.0.1:8080").ifBlank { "http://127.0.0.1:8080" }
    return base.trimEnd('/') + (if (url.startsWith("/")) url else "/$url")
}

private fun uploadFile(kind: String, file: dynamic, name: String, size: Long, callback: KuiklyRenderCallback?) {
    val base = localStorageGet("mc_base_url", "http://127.0.0.1:8080").ifBlank { "http://127.0.0.1:8080" }
    val token = localStorageGet("mc_token")
    if (token.isBlank()) {
        callback?.invoke(mapOf("error" to "not logged in"))
        return
    }
    val form = js("new FormData()")
    form.append("file", file, name)
    val xhr = js("new XMLHttpRequest()")
    xhr.open("POST", "${base.trimEnd('/')}/api/upload?kind=$kind", true)
    xhr.setRequestHeader("Authorization", "Bearer $token")
    xhr.onreadystatechange = {
        if (xhr.readyState == 4) {
            if (xhr.status >= 200 && xhr.status < 300) {
                val text = xhr.responseText as? String ?: ""
                val url = runCatching { JSONObject(text).optString("url") }.getOrDefault("")
                if (url.isNotEmpty()) {
                    callback?.invoke(mapOf("url" to url, "name" to name, "size" to size))
                } else {
                    callback?.invoke(mapOf("error" to "upload failed"))
                }
            } else {
                callback?.invoke(mapOf("error" to "upload failed"))
            }
        }
        Unit
    }
    xhr.send(form)
}

private fun pickFile(accept: String, kind: String, callback: KuiklyRenderCallback?) {
    val dynamicInput = document.createElement("input").asDynamic()
    dynamicInput.type = "file"
    dynamicInput.accept = accept
    dynamicInput.onchange = {
        val files = dynamicInput.files
        val file = files?.item(0)
        if (file == null) {
            callback?.invoke(mapOf("error" to "cancelled"))
        } else {
            val name = (file.name as? String)?.ifBlank { "file" } ?: "file"
            val size = (file.size as? Number)?.toLong() ?: 0L
            uploadFile(kind, file, name, size, callback)
        }
        Unit
    }
    dynamicInput.click()
}

/** H5 相册选图：浏览器文件选择 → 上传 /api/upload?kind=image */
class ImagePickerModule : KuiklyRenderBaseModule() {
    override fun call(method: String, params: String?, callback: KuiklyRenderCallback?): Any? {
        if (method == "pickImage") {
            pickFile("image/*", "image", callback)
            return null
        }
        return super.call(method, params, callback)
    }

    companion object {
        const val MODULE_NAME = "ImagePickerModule"
    }
}

/** H5 文件选择：浏览器文件选择 → 上传 /api/upload?kind=file */
class FilePickerModule : KuiklyRenderBaseModule() {
    override fun call(method: String, params: String?, callback: KuiklyRenderCallback?): Any? {
        if (method == "pickFile") {
            pickFile("*/*", "file", callback)
            return null
        }
        return super.call(method, params, callback)
    }

    companion object {
        const val MODULE_NAME = "FilePickerModule"
    }
}

/** H5 路由：用同标签页导航模拟 openPage / closePage（桌面浏览器刷新后由 localStorage 恢复会话） */
class KRRouterModule : KuiklyRenderBaseModule() {
    override fun call(method: String, params: String?, callback: KuiklyRenderCallback?): Any? {
        return when (method) {
            "openPage" -> {
                openPage(params)
                null
            }
            "closePage" -> {
                closePage()
                null
            }
            else -> super.call(method, params, callback)
        }
    }

    private fun openPage(params: String?) {
        val json = params?.toJSONObjectSafely() ?: return
        val pageName = json.optString("pageName")
        if (pageName.isEmpty()) return
        val pageData: Map<String, Any> = json.optJSONObject("pageData")?.toMap() ?: emptyMap()
        val parts = mutableListOf("page_name=" + encodeURIComponent(pageName))
        pageData.forEach { (key, value) ->
            parts.add("$key=" + encodeURIComponent(value.toString()))
        }
        val base = window.location.href.substringBefore('?')
        val url = "$base?${parts.joinToString("&")}"
        if (pageName == "router") {
            window.location.replace(url)
        } else {
            window.location.href = url
        }
    }

    private fun closePage() {
        if (window.history.length > 1) {
            window.history.back()
        } else {
            val base = window.location.href.substringBefore('?')
            window.location.replace("$base?page_name=router")
        }
    }

    companion object {
        const val MODULE_NAME = "KRRouterModule"
    }
}

/** H5 浏览器通知：展示系统通知；未授权时触发一次权限请求 */
class NotificationModule : KuiklyRenderBaseModule() {
    override fun call(method: String, params: String?, callback: KuiklyRenderCallback?): Any? {
        if (method == "notify") {
            val args = params?.toJSONObjectSafely() ?: JSONObject()
            val title = args.optString("title").ifEmpty { "ModernChat" }
            val body = args.optString("body")
            showNotification(title, body)
            callback?.invoke(mapOf("ok" to true))
        }
        return null
    }

    private fun showNotification(title: String, body: String) {
        val notification = js("window.Notification")
        if (jsTypeOf(notification) == "undefined") return
        val permission = notification.permission as? String
        if (permission == "granted") {
            js("new window.Notification(title, { body: body })")
        } else if (permission == "default") {
            runCatching { notification.requestPermission() }
        }
    }

    companion object {
        const val MODULE_NAME = "NotificationModule"
    }
}

/** H5 媒体：语音录制降级为不支持；图片/视频/文件通过带 Bearer 的请求下载后打开 */
class MediaModule : KuiklyRenderBaseModule() {
    override fun call(method: String, params: String?, callback: KuiklyRenderCallback?): Any? {
        val args = params?.toJSONObjectSafely() ?: JSONObject()
        when (method) {
            "startAudioRecord" -> callback?.invoke(mapOf("ok" to false))
            "stopAudioRecord" -> callback?.invoke(mapOf("error" to "not supported"))
            "playAudio", "openViewer", "openMedia" -> openMedia(args.optString("url"), args.optString("kind"))
            "stopAudio" -> Unit
        }
        return null
    }

    private fun openMedia(url: String, kind: String) {
        if (url.isEmpty()) return
        val full = absoluteUrl(url)
        val token = localStorageGet("mc_token")
        if (token.isEmpty()) {
            window.open(full, "_blank")
            return
        }
        val xhr = js("new XMLHttpRequest()")
        xhr.open("GET", full, true)
        xhr.setRequestHeader("Authorization", "Bearer $token")
        xhr.responseType = "blob"
        xhr.onload = {
            if (xhr.status >= 200 && xhr.status < 300) {
                val blobUrl = js("URL.createObjectURL(xhr.response)")
                if (kind == "file") {
                    val anchor = js("document.createElement('a')")
                    anchor.href = blobUrl
                    anchor.download = url.substringBefore('?').substringAfterLast('/').ifEmpty { "file" }
                    document.body?.appendChild(anchor)
                    anchor.click()
                    document.body?.removeChild(anchor)
                } else {
                    js("window.open(blobUrl, '_blank')")
                }
            } else {
                window.open(full, "_blank")
            }
            Unit
        }
        xhr.send()
    }

    companion object {
        const val MODULE_NAME = "MediaModule"
    }
}
