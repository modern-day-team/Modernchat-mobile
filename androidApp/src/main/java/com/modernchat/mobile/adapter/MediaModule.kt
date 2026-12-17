package com.modernchat.mobile.adapter

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.modernchat.mobile.config.AppConfig
import com.tencent.kuikly.core.render.android.export.KuiklyRenderBaseModule
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 媒体模块：语音录制/播放、视频/文件打开。
 * 附件 /uploads 需鉴权，所以播放/打开前先带 Bearer 下载到缓存目录。
 */
class MediaModule : KuiklyRenderBaseModule() {

    override fun call(method: String, params: String?, callback: ((Any?) -> Unit)?): Any? {
        val ctx = context ?: return null
        val args = runCatching { JSONObject(params ?: "{}") }.getOrDefault(JSONObject())
        when (method) {
            "startAudioRecord" -> startAudioRecord(ctx, callback)
            "stopAudioRecord" -> stopAudioRecord(ctx, callback)
            "playAudio" -> playAudio(ctx, args.optString("url"), callback)
            "stopAudio" -> stopAudio()
            "openMedia" -> openMedia(ctx, args.optString("url"), args.optString("kind"))
            "openViewer" -> com.modernchat.mobile.MediaViewerActivity.start(
                ctx,
                args.optString("url"),
                args.optString("kind"),
            )
        }
        return null
    }

    private fun startAudioRecord(ctx: Context, callback: ((Any?) -> Unit)?) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingPermissionCallback = callback
            pendingPermissionContext = ctx
            activity?.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO_PERMISSION)
            return
        }
        val started = startRecorderInternal(ctx)
        callback?.invoke(
            if (started) JSONObject().put("ok", true) else JSONObject().put("error", "record failed"),
        )
    }

    private fun stopAudioRecord(ctx: Context, callback: ((Any?) -> Unit)?) {
        val recorder = activeRecorder
        val file = activeRecordFile
        val duration = System.currentTimeMillis() - recordStartedAt
        activeRecorder = null
        activeRecordFile = null
        if (recorder == null || file == null) {
            callback?.invoke(JSONObject().put("error", "no recording"))
            return
        }
        runCatching { recorder.stop() }
        recorder.release()
        if (file.length() <= 0) {
            callback?.invoke(JSONObject().put("error", "empty recording"))
            return
        }
        Thread {
            val url = runCatching { upload(ctx, file, "audio", "audio/m4a") }
                .onFailure { println("MCMEDIA: upload audio exception ${it.message}") }
                .getOrNull()
            callback?.invoke(
                if (url != null) JSONObject().put("url", url).put("durationMs", duration)
                else JSONObject().put("error", "upload failed"),
            )
        }.start()
    }

    private fun playAudio(ctx: Context, url: String, callback: ((Any?) -> Unit)?) {
        if (url.isEmpty()) return
        stopAudio()
        Thread {
            val file = runCatching { download(ctx, url) }.getOrNull() ?: run {
                callback?.invoke(JSONObject().put("error", "download failed"))
                return@Thread
            }
            runCatching {
                val player = MediaPlayer()
                player.setDataSource(file.absolutePath)
                player.prepare()
                player.start()
                activePlayer = player
                player.setOnCompletionListener { stopAudio() }
                callback?.invoke(JSONObject().put("ok", true))
            }.onFailure {
                callback?.invoke(JSONObject().put("error", "play failed"))
            }
        }.start()
    }

    private fun stopAudio() {
        stopPlayerInternal()
    }

    private fun openMedia(ctx: Context, url: String, kind: String) {
        if (url.isEmpty()) return
        Thread {
            val file = runCatching { download(ctx, url) }.getOrNull() ?: return@Thread
            val mime = when (kind) {
                "video" -> "video/*"
                "image" -> "image/*"
                else -> "application/octet-stream"
            }
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { ctx.startActivity(intent) }
        }.start()
    }

    private fun upload(ctx: Context, file: File, kind: String, mime: String): String? {
        val prefs = ctx.getSharedPreferences("modernchat", Context.MODE_PRIVATE)
        val token = prefs.getString(AppConfig.PREF_TOKEN, "").orEmpty()
        val baseUrl = prefs.getString(AppConfig.PREF_BASE_URL, "").orEmpty()
        if (token.isEmpty() || baseUrl.isEmpty()) return null
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, file.readBytes().toRequestBody(mime.toMediaType()))
            .build()
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/upload?kind=$kind")
            .header("Authorization", "Bearer $token")
            .post(body)
            .build()
        http.newCall(request).execute().use { response ->
            println("MCMEDIA: upload $kind resp ${response.code}")
            if (!response.isSuccessful) return null
            val text = response.body?.string() ?: return null
            return runCatching { JSONObject(text).optString("url") }.getOrNull()?.ifEmpty { null }
        }
    }

    /** 下载附件（带 Bearer）到缓存，返回本地文件 */
    private fun download(ctx: Context, url: String): File? {
        val prefs = ctx.getSharedPreferences("modernchat", Context.MODE_PRIVATE)
        val token = prefs.getString(AppConfig.PREF_TOKEN, "").orEmpty()
        val baseUrl = prefs.getString(AppConfig.PREF_BASE_URL, "").orEmpty()
        val fullUrl = if (url.startsWith("http")) url else "${baseUrl.trimEnd('/')}$url"
        val name = fullUrl.substringAfterLast('/').substringBefore('?').ifEmpty { "media.bin" }
        val dir = File(ctx.cacheDir, "media").apply { mkdirs() }
        val target = File(dir, name)
        if (target.exists() && target.length() > 0) return target
        val request = Request.Builder()
            .url(fullUrl)
            .apply { if (token.isNotEmpty()) header("Authorization", "Bearer $token") }
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                println("MCMEDIA: download resp ${response.code} $fullUrl")
                return null
            }
            val bytes = response.body?.bytes() ?: return null
            target.writeBytes(bytes)
            return target
        }
    }

    companion object {
        const val REQUEST_AUDIO_PERMISSION = 0x4D44
        private var pendingPermissionCallback: ((Any?) -> Unit)? = null
        private var pendingPermissionContext: Context? = null
        private var activeRecorder: MediaRecorder? = null
        private var activeRecordFile: File? = null
        private var recordStartedAt = 0L
        private var activePlayer: MediaPlayer? = null
        private val http = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .build()

        /** Activity.onRequestPermissionsResult 转发：授予后直接开始录音 */
        fun onPermissionResult(granted: Boolean) {
            val callback = pendingPermissionCallback
            val ctx = pendingPermissionContext
            pendingPermissionCallback = null
            pendingPermissionContext = null
            if (!granted || ctx == null) {
                callback?.invoke(JSONObject().put("error", "permission denied"))
                return
            }
            val started = startRecorderInternal(ctx)
            callback?.invoke(
                if (started) JSONObject().put("ok", true) else JSONObject().put("error", "record failed"),
            )
        }

        /** 真正开始录音（权限校验后调用） */
        private fun startRecorderInternal(ctx: Context): Boolean {
            return runCatching {
                stopPlayerInternal()
                val dir = File(ctx.cacheDir, "record").apply { mkdirs() }
                val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
                val recorder = if (android.os.Build.VERSION.SDK_INT >= 31) {
                    MediaRecorder(ctx)
                } else {
                    @Suppress("DEPRECATION")
                    MediaRecorder()
                }
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioEncodingBitRate(64_000)
                recorder.setAudioSamplingRate(44_100)
                recorder.setOutputFile(file.absolutePath)
                recorder.prepare()
                recorder.start()
                activeRecorder = recorder
                activeRecordFile = file
                recordStartedAt = System.currentTimeMillis()
                true
            }.getOrDefault(false)
        }

        private fun stopPlayerInternal() {
            activePlayer?.let { runCatching { it.stop() }; runCatching { it.release() } }
            activePlayer = null
        }
    }
}
