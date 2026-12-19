package com.modernchat.h5

import com.tencent.kuikly.core.render.web.ktx.SizeI
import com.tencent.kuikly.core.render.web.processor.KuiklyProcessor
import kotlinx.browser.document
import kotlinx.browser.window

external fun decodeURIComponent(encoded: String): String

private fun parseQuery(href: String): Map<String, String> {
    val query = href.substringAfter('?', "")
    if (query.isEmpty()) return emptyMap()
    val out = linkedMapOf<String, String>()
    for (part in query.split('&')) {
        if (part.isEmpty()) continue
        val idx = part.indexOf('=')
        if (idx < 0) {
            out[decodeURIComponent(part)] = ""
        } else {
            out[decodeURIComponent(part.substring(0, idx))] = decodeURIComponent(part.substring(idx + 1))
        }
    }
    return out
}

fun main() {
    console.log("ModernChat H5 starting")
    // 浏览器窗口缩放时自动转发 rootViewSizeDidChanged，让共享页面响应式重排
    KuiklyProcessor.autoUpdateRootViewSizeOnResize = true

    val urlParams = parseQuery(window.location.href)
    val pageName = urlParams["page_name"]?.ifBlank { null } ?: "router"
    val width = window.innerWidth
    val height = window.innerHeight
    val params = mutableMapOf<String, Any>()
    urlParams.forEach { (k, v) -> params[k] = v }
    params["is_H5"] = "1"
    val paramMap = mapOf(
        "statusBarHeight" to 0f,
        "activityWidth" to width,
        "activityHeight" to height,
        "param" to params,
    )

    val delegator = KuiklyWebRenderViewDelegator()
    delegator.init("root", pageName, paramMap, SizeI(width, height))
    delegator.resume()

    document.addEventListener("visibilitychange", {
        val hidden = document.asDynamic().hidden as Boolean
        if (hidden) delegator.pause() else delegator.resume()
    })
}
