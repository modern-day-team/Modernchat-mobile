package com.modernchat.mobile.adapter

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.modernchat.mobile.config.AppConfig
import com.tencent.kuikly.core.render.android.KuiklyRenderViewContext
import com.tencent.kuikly.core.render.android.adapter.HRImageLoadOption
import com.tencent.kuikly.core.render.android.adapter.IKRImageAdapter
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Kuikly 图片加载适配器。
 *
 * 两类来源分开处理：
 * - assets / file：走 Glide（无鉴权需求）；
 * - 网络图（http(s) 与本站 /uploads）：走 OkHttp 直连并带 Bearer token——
 *   真实后端 `/uploads` 要求登录（客户端接入指南 §6），Glide 的 URL 加载器无法注入请求头。
 */
class KRImageAdapter(private val context: Context) : IKRImageAdapter {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /**
     * 已鉴权网络图的解码位图缓存：列表滚动 / 同一图片多次渲染时命中，避免重复下载与解码。
     * key = url + "#" + inSampleSize（不同缩放档位分开缓存），按字节数计量，上限 1/8 可用内存。
     */
    private val bitmapCache = object : LruCache<String, android.graphics.Bitmap>(cacheSizeBytes()) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap): Int = value.byteCount
    }

    override fun fetchDrawable(
        imageLoadOption: HRImageLoadOption,
        callback: (drawable: Drawable?) -> Unit,
    ) {
        val src = imageLoadOption.src
        if (src.isEmpty()) {
            callback.invoke(null)
            return
        }

        // 本站附件 / 网络图：带 Bearer 直连（真实后端 /uploads 未登录返回 401）
        if (imageLoadOption.isWebUrl() || src.startsWith("/uploads")) {
            loadWithAuth(src, imageLoadOption, callback)
            return
        }

        val finalSrc = when {
            imageLoadOption.isAssets() -> {
                val path = src.substring(HRImageLoadOption.SCHEME_ASSETS.length)
                "file:///android_asset/$path"
            }
            else -> src
        }
        val request = Glide.with(context.applicationContext).asDrawable().load(finalSrc)
        if (imageLoadOption.needResize) {
            request.override(imageLoadOption.requestWidth, imageLoadOption.requestHeight)
        }
        request.into(object : CustomTarget<Drawable>() {
            override fun onLoadCleared(placeholder: Drawable?) {
                callback.invoke(null)
            }

            override fun onLoadFailed(errorDrawable: Drawable?) {
                callback.invoke(null)
            }

            override fun onResourceReady(resource: Drawable, transition: Transition<in Drawable>?) {
                callback.invoke(resource)
            }
        })
    }

    private fun loadWithAuth(
        src: String,
        imageLoadOption: HRImageLoadOption,
        callback: (Drawable?) -> Unit,
    ) {
        val url = if (src.startsWith("/uploads")) "${baseUrl()}$src" else src
        val token = authToken()
        Thread {
            try {
                val request = Request.Builder()
                    .url(url)
                    .apply { if (token.isNotBlank()) header("Authorization", "Bearer $token") }
                    .build()
                okHttp.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        post { callback.invoke(null) }
                        return@use
                    }
                    val bytes = response.body?.bytes()
                    if (bytes == null || bytes.isEmpty()) {
                        post { callback.invoke(null) }
                        return@use
                    }
                    val opts = BitmapFactory.Options()
                    var cacheKey = "$url#1"
                    if (imageLoadOption.needResize && imageLoadOption.requestWidth > 0) {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        var sample = 1
                        while (bounds.outWidth / (sample * 2) >= imageLoadOption.requestWidth) {
                            sample *= 2
                        }
                        opts.inSampleSize = sample
                        cacheKey = "$url#$sample"
                    }
                    val cached = bitmapCache.get(cacheKey)
                    if (cached != null) {
                        post { callback.invoke(BitmapDrawable(context.resources, cached)) }
                        return@use
                    }
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    if (bitmap != null) {
                        bitmapCache.put(cacheKey, bitmap)
                        val drawable = BitmapDrawable(context.resources, bitmap)
                        post { callback.invoke(drawable) }
                    } else {
                        post { callback.invoke(null) }
                    }
                }
            } catch (e: Exception) {
                post { callback.invoke(null) }
            }
        }.start()
    }

    private fun cacheSizeBytes(): Int {
        val max = Runtime.getRuntime().maxMemory()
        return (max / 8).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private fun post(block: () -> Unit) {
        mainHandler.post(block)
    }

    private fun authToken(): String =
        context.getSharedPreferences("modernchat", Context.MODE_PRIVATE)
            .getString(AppConfig.PREF_TOKEN, "").orEmpty()

    private fun baseUrl(): String =
        context.getSharedPreferences("modernchat", Context.MODE_PRIVATE)
            .getString(AppConfig.PREF_BASE_URL, "").orEmpty()

    override fun getDrawableWidth(
        kuiklyRenderViewContext: KuiklyRenderViewContext,
        drawable: Drawable,
    ): Float = drawable.intrinsicWidth.toFloat()

    override fun getDrawableHeight(
        kuiklyRenderViewContext: KuiklyRenderViewContext,
        drawable: Drawable,
    ): Float = drawable.intrinsicHeight.toFloat()
}
