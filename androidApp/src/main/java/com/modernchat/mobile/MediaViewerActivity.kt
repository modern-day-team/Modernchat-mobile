package com.modernchat.mobile

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.modernchat.mobile.config.AppConfig
import okhttp3.OkHttpClient
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * 原生媒体查看器：全屏查看图片（双指缩放/拖动/双击放大）或播放视频（ExoPlayer 边下边播）。
 * 附件需要登录态，图片与视频请求均带 Bearer。
 */
class MediaViewerActivity : AppCompatActivity() {

    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private lateinit var root: FrameLayout
    private lateinit var progress: ProgressBar
    private lateinit var hint: TextView

    private var player: ExoPlayer? = null
    private lateinit var bufferingHud: TextView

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

        bufferingHud = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0x88000000.toInt())
                cornerRadius = dp(12).toFloat()
            }
            visibility = View.GONE
        }
        root.addView(
            bufferingHud,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            ).apply { topMargin = dp(32); leftMargin = dp(14) },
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
        val httpFactory = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(
                mapOf("Authorization" to "Bearer ${authToken()}").filterValues { it != "Bearer " },
            )
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        val exo = ExoPlayer.Builder(this).build()
        player = exo
        exo.setMediaSource(
            DefaultMediaSourceFactory(httpFactory).createMediaSource(MediaItem.fromUri(url)),
        )
        val playerView = PlayerView(this).apply {
            player = exo
            useController = true
            controllerAutoShow = true
            controllerShowTimeoutMs = 4000
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
            setKeepScreenOn(true)
        }
        root.addView(
            playerView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER,
            ),
        )
        progress.visibility = View.GONE

        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        bufferingHud.visibility = View.VISIBLE
                        bufferingHud.text = "缓冲中 ${exo.bufferedPercentage}%"
                    }
                    Player.STATE_READY -> {
                        bufferingHud.visibility = View.GONE
                        hint.visibility = View.GONE
                    }
                    Player.STATE_ENDED -> bufferingHud.visibility = View.GONE
                    else -> Unit
                }
            }

            override fun onEvents(p: Player, events: Player.Events) {
                if (p.playbackState == Player.STATE_BUFFERING) {
                    bufferingHud.text = "缓冲中 ${p.bufferedPercentage}%"
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                bufferingHud.visibility = View.GONE
                showError("视频播放失败：${error.errorCodeName}")
            }
        })
        exo.prepare()
        exo.playWhenReady = true
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        player?.release()
        player = null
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
