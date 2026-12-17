package com.modernchat.mobile.adapter

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.modernchat.mobile.config.AppConfig
import com.tencent.kuikly.core.render.android.export.KuiklyRenderBaseModule
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/**
 * 相册选图原生桥：选图 → 压缩（最长边 1600）→ 上传 /api/upload → 回调 {url}。
 *
 * shared 端通过 Module.syncToNativeMethod("pickImage") 调用，
 * 注册在 KuiklyRenderActivity.registerExternalModule。
 */
class ImagePickerModule : KuiklyRenderBaseModule() {

    override fun call(method: String, params: String?, callback: ((Any?) -> Unit)?): Any? {
        if (method == "pickImage") {
            openPicker(callback)
        }
        return null
    }

    private fun openPicker(callback: ((Any?) -> Unit)?) {
        val act = activity
        if (activity == null) {
            callback?.invoke(JSONObject().put("error", "no activity"))
            return
        }
        pendingCallback = callback
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        act?.startActivityForResult(Intent.createChooser(intent, "选择图片"), REQUEST_CODE)
    }

    companion object {
        const val REQUEST_CODE = 0x4D43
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
            println("MCPICK: picked uri=$uri")
            Thread {
                val result = runCatching { upload(context, uri) }
                    .onFailure { println("MCPICK: upload exception ${it.message}") }
                    .getOrNull()
                callback.invoke(
                    if (result != null) JSONObject().put("url", result)
                    else JSONObject().put("error", "upload failed"),
                )
            }.start()
        }

        private fun upload(context: Context, uri: Uri): String? {
            val prefs = context.getSharedPreferences("modernchat", Context.MODE_PRIVATE)
            val token = prefs.getString(AppConfig.PREF_TOKEN, "").orEmpty()
            val baseUrl = prefs.getString(AppConfig.PREF_BASE_URL, "").orEmpty()
            if (token.isEmpty() || baseUrl.isEmpty()) return null

            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return null
            val maxEdge = 1600
            val scale = minOf(1f, maxEdge.toFloat() / maxOf(bitmap.width, bitmap.height))
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).toInt().coerceAtLeast(1),
                    (bitmap.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            } else {
                bitmap
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
            val jpeg = out.toByteArray()

            val client = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file", "image.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()))
                .build()
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/upload?kind=image")
                .header("Authorization", "Bearer $token")
                .post(body)
                .build()
            println("MCPICK: upload -> ${baseUrl.trimEnd('/')}/api/upload")
            client.newCall(request).execute().use { response ->
                println("MCPICK: resp ${response.code}")
                if (!response.isSuccessful) {
                    println("MCPICK: body ${response.body?.string()?.take(200)}")
                    return null
                }
                val text = response.body?.string() ?: return null
                return runCatching { JSONObject(text).optString("url") }.getOrNull()?.ifEmpty { null }
            }
        }
    }
}
