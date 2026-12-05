package com.modernchat.mobile.adapter

import android.content.Context
import android.graphics.drawable.Drawable
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.tencent.kuikly.core.render.android.KuiklyRenderViewContext
import com.tencent.kuikly.core.render.android.adapter.HRImageLoadOption
import com.tencent.kuikly.core.render.android.adapter.IKRImageAdapter

/**
 * Kuikly 图片加载适配器，宿主用 Glide 实现。
 */
class KRImageAdapter(private val context: Context) : IKRImageAdapter {

    override fun fetchDrawable(
        imageLoadOption: HRImageLoadOption,
        callback: (drawable: Drawable?) -> Unit,
    ) {
        val src = when {
            imageLoadOption.isAssets() -> {
                val path = imageLoadOption.src.substring(HRImageLoadOption.SCHEME_ASSETS.length)
                "file:///android_asset/$path"
            }
            else -> imageLoadOption.src
        }
        if (src.isEmpty()) {
            callback.invoke(null)
            return
        }

        val request = Glide.with(context.applicationContext).asDrawable().load(src)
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

    override fun getDrawableWidth(
        kuiklyRenderViewContext: KuiklyRenderViewContext,
        drawable: Drawable,
    ): Float = drawable.intrinsicWidth.toFloat()

    override fun getDrawableHeight(
        kuiklyRenderViewContext: KuiklyRenderViewContext,
        drawable: Drawable,
    ): Float = drawable.intrinsicHeight.toFloat()
}