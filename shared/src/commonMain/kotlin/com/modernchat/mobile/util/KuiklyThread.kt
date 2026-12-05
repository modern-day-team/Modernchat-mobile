package com.modernchat.mobile.util

import com.tencent.kuikly.core.pager.Pager
import com.tencent.kuikly.core.timer.setTimeout

/**
 * 把回调切回 Kuikly 业务线程。
 *
 * 背景：Kuikly JVM 渲染层要求所有 Kuikly API 都在非主线程调用
 * （KuiklyRenderJvmContextHandler.callNative 里有 assert(!isMainThread())），
 * 网络回调跑在 Dispatchers.Default 上，用 setTimeout 回到 Kuikly 的调度队列再改状态/跳页。
 */
fun Pager.runOnKuikly(block: () -> Unit) {
    if (isWillDestroy()) return
    setTimeout(pagerId, 0) { block() }
}