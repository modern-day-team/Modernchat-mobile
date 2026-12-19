package com.modernchat.mobile.adapter

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.modernchat.mobile.config.AppConfig
import com.tencent.kuikly.core.render.android.export.KuiklyRenderBaseModule
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 文件选择原生桥：选择任意文件 → 上传 /api/upload?kind=file → 回调 {url, name, size}。
 * shared 端通过 Module.syncToNativeMethod("pickFile") 调用，注册在 KuiklyRenderActivity。
 */
class FilePickerModule : KuiklyRenderBaseModule() {

    override fun call(method: String, params: String?, callback: ((Any?) -> Unit)?): Any? {
        if (method == "pickFile") openPicker(callback)
        return null
    }

    private fun openPicker(callback: ((Any?) -> Unit)?) {
        val act = activity
        if (act == null) {
            callback?.invoke(JSONObject().put("error", "no activity"))
            return
        }
        pendingCallback = callback
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        act.startActivityForResult(Intent.createChooser(intent, "选择文件"), REQUEST_CODE)
    }

    companion object {
        const val REQUEST_CODE = 0x4D44
        private var pendingCallback: ((Any?) -> Unit)? = null

        /** Activity 的 onActivityResult 转发到这里 */
        fun handleResult(context: Context, resultCode: Int, data: Intent?) {
            val callback = pendingCallback
            pendingCallback = null
            val uri = data?.data
            if (callback == null) return
            if (resultCode != Activity.RESULT_OK || uri == null) {
                callback.invoke(JSONObject().put("error", "cancelled"))
                return
            }
            Thread {
                val result = runCatching { upload(context, uri) }
                    .onFailure { println("MCFILE: upload exception ${it.message}") }
                    .getOrNull()
                callback.invoke(
                    if (result != null) result
                    else JSONObject().put("error", "upload failed"),
                )
            }.start()
        }

        private fun upload(context: Context, uri: Uri): JSONObject? {
            val prefs = context.getSharedPreferences("modernchat", Context.MODE_PRIVATE)
            val token = prefs.getString(AppConfig.PREF_TOKEN, "").orEmpty()
            val baseUrl = prefs.getString(AppConfig.PREF_BASE_URL, "").orEmpty()
            if (token.isEmpty() || baseUrl.isEmpty()) return null

            val name = queryDisplayName(context, uri)
            val size = querySize(context, uri)
            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"

            val client = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .build()
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file", name, raw.toRequestBody(mime.toMediaType()))
                .build()
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/upload?kind=file")
                .header("Authorization", "Bearer $token")
                .post(body)
                .build()
            return client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val text = response.body?.string() ?: return null
                val url = runCatching { JSONObject(text).optString("url") }.getOrNull()?.ifEmpty { null } ?: return null
                JSONObject().put("url", url).put("name", name).put("size", if (size > 0) size else raw.size.toLong())
            }
        }

        private fun queryDisplayName(context: Context, uri: Uri): String {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val value = cursor.getString(idx)
                            if (!value.isNullOrBlank()) return value
                        }
                    }
                }
            }
            return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "file"
        }

        private fun querySize(context: Context, uri: Uri): Long {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (idx >= 0 && !cursor.isNull(idx)) return cursor.getLong(idx)
                    }
                }
            }
            return 0L
        }
    }
}
