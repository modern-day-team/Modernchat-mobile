package com.modernchat.mobile

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.MediaPlayer
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.modernchat.mobile.config.AppConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * 原生媒体查看器：全屏查看图片（双指缩放/拖动/双击放大）或播放视频（原生 VideoView + 控制条）。
 * 附件需要登录态，图片与视频均带 Bearer 拉取，视频先缓存到本地再播放。
 */
class MediaViewerActivity : AppCompatActivity() {

    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private lateinit var root: FrameLayout
    private lateinit var progress: ProgressBar
    private lateinit var hint: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(root)

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleLarge).apply {
            indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        }
        root.addView(
            progress,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )

        hint = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(
            hint,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )

        val close = TextView(this).apply {
            text = "关闭"
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0x99000000.toInt())
                cornerRadius = dp(16).toFloat()
            }
            setOnClickListener { finish() }
        }
        root.addView(
            close,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END,
            ).apply { topMargin = dp(28); rightMargin = dp(14) },
        )

        root.setOnApplyWindowInsetsListener { _, insets ->
            WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
            insets
        }

        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val kind = intent.getStringExtra(EXTRA_KIND).orEmpty()
        if (url.isEmpty()) {
            showError("媒体地址为空")
            return
        }
        if (kind == "video") playVideo(fullUrl(url)) else showImage(fullUrl(url))
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    // ---- 图片 ----

    private fun showImage(url: String) {
        Thread {
            val bitmap = runCatching { fetchBitmap(url) }.getOrNull()
            runOnUiThread {
                progress.visibility = View.GONE
                if (bitmap == null) {
                    showError("图片加载失败")
                    return@runOnUiThread
                }
                val view = ZoomImageView(this).apply {
                    setImageBitmap(bitmap)
                    onSingleTap = { finish() }
                }
                root.addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
        }.start()
    }

    private fun fetchBitmap(url: String): Bitmap? {
        val request = Request.Builder().url(url).apply {
            authToken().takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") }
        }.build()
        okHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val bytes = response.body?.bytes() ?: return null
            // 按屏幕尺寸采样，避免大图 OOM
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val maxW = resources.displayMetrics.widthPixels
            val maxH = resources.displayMetrics.heightPixels
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxW || bounds.outHeight / (sample * 2) >= maxH) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }
    }

    // ---- 视频 ----

    private fun playVideo(url: String) {
        Thread {
            val file = runCatching { downloadVideo(url) }.getOrNull()
            runOnUiThread {
                progress.visibility = View.GONE
                if (file == null) {
                    showError("视频加载失败")
                    return@runOnUiThread
                }
                val video = VideoView(this)
                root.addView(
                    video,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        Gravity.CENTER,
                    ),
                )
                val controller = MediaController(this)
                video.setMediaController(controller)
                controller.setAnchorView(video)
                video.setVideoPath(file.absolutePath)
                video.setOnPreparedListener { mp: MediaPlayer ->
                    mp.isLooping = false
                    video.start()
                }
                video.setOnErrorListener { _, _, _ ->
                    showError("视频无法播放")
                    true
                }
                video.requestFocus()
            }
        }.start()
    }

    private fun downloadVideo(url: String): File? {
        val dir = File(cacheDir, "media").apply { mkdirs() }
        val target = File(dir, "viewer_${url.hashCode()}.mp4")
        if (target.exists() && target.length() > 0) return target
        val request = Request.Builder().url(url).apply {
            authToken().takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") }
        }.build()
        okHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            val tmp = File(dir, "viewer_${url.hashCode()}.tmp")
            tmp.outputStream().use { out -> body.byteStream().copyTo(out) }
            if (tmp.length() <= 0) return null
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            return target
        }
    }

    // ---- 工具 ----

    private fun showError(message: String) {
        progress.visibility = View.GONE
        hint.text = message
        hint.visibility = View.VISIBLE
    }

    private fun fullUrl(url: String): String =
        if (url.startsWith("/uploads")) "${baseUrl()}$url" else url

    private fun authToken(): String =
        getSharedPreferences("modernchat", Context.MODE_PRIVATE)
            .getString(AppConfig.PREF_TOKEN, "").orEmpty()

    private fun baseUrl(): String =
        getSharedPreferences("modernchat", Context.MODE_PRIVATE)
            .getString(AppConfig.PREF_BASE_URL, "").orEmpty()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_KIND = "kind"

        fun start(context: Context, url: String, kind: String) {
            context.startActivity(
                Intent(context, MediaViewerActivity::class.java)
                    .putExtra(EXTRA_URL, url)
                    .putExtra(EXTRA_KIND, kind)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

/**
 * 支持双指缩放、拖动、双击放大的图片控件。
 */
private class ZoomImageView(context: Context) : AppCompatImageView(context) {

    var onSingleTap: () -> Unit = {}

    private val matrix = Matrix()
    private var scale = 1f
    private var lastX = 0f
    private var lastY = 0f
    private var lastFocusX = 0f
    private var lastFocusY = 0f

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            lastFocusX = detector.focusX
            lastFocusY = detector.focusY
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val next = (scale * detector.scaleFactor).coerceIn(1f, 5f)
            val factor = next / scale
            matrix.postScale(factor, factor, detector.focusX, detector.focusY)
            matrix.postTranslate(detector.focusX - lastFocusX, detector.focusY - lastFocusY)
            lastFocusX = detector.focusX
            lastFocusY = detector.focusY
            scale = next
            imageMatrix = matrix
            return true
        }
    })

    private val tapDetector = android.view.GestureDetector(context, object : android.view.GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (scale <= 1.05f) onSingleTap()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (scale > 1.05f) {
                resetZoom()
            } else {
                val factor = 2.5f
                matrix.postScale(factor, factor, e.x, e.y)
                scale = factor
                imageMatrix = matrix
            }
            return true
        }
    })

    private var fitted = false

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!fitted && w > 0 && h > 0) {
            fitCenter()
            fitted = true
        }
    }

    /** 初始按屏幕等比缩放并居中 */
    private fun fitCenter() {
        val d = drawable ?: return
        val bw = d.intrinsicWidth.toFloat().takeIf { it > 0 } ?: return
        val bh = d.intrinsicHeight.toFloat().takeIf { it > 0 } ?: return
        val factor = min(width / bw, height / bh)
        matrix.reset()
        matrix.setScale(factor, factor)
        matrix.postTranslate((width - bw * factor) / 2f, (height - bh * factor) / 2f)
        scale = 1f
        imageMatrix = matrix
    }

    init {
        scaleType = ScaleType.MATRIX
        setOnTouchListener { _, event ->
            tapDetector.onTouchEvent(event)
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.x
                    lastY = event.y
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!scaleDetector.isInProgress && scale > 1f) {
                        val dx = event.x - lastX
                        val dy = event.y - lastY
                        matrix.postTranslate(dx, dy)
                        imageMatrix = matrix
                    }
                    lastX = event.x
                    lastY = event.y
                }
            }
            true
        }
    }

    private fun resetZoom() {
        fitCenter()
    }
}
