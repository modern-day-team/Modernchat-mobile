package com.modernchat.mobile.adapter

import com.tencent.kuikly.core.render.android.adapter.IKRThreadAdapter
import java.util.concurrent.Executors

class KRThreadAdapter : IKRThreadAdapter {

    override fun executeOnSubThread(task: () -> Unit) {
        execOnSubThread(task)
    }

    /**
     * Compose 场景下布局嵌套较深时容易出现栈溢出，可返回 8MB；这里先用系统默认。
     */
    override fun stackSize(): Long = 0
}

private val subThreadPoolExecutor by lazy {
    Executors.newFixedThreadPool(2)
}

fun execOnSubThread(task: () -> Unit) {
    subThreadPoolExecutor.execute(task)
}