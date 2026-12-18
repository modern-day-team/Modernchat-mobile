package com.modernchat.mobile.platform

import com.tencent.kuikly.core.module.Module
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject

/**
 * 系统消息通知模块（Android 走 NotificationManager，H5 走浏览器 Notification）。
 * 应用内通知条已由页面自己展示，这里作为后台/系统级补充提醒。
 */
class NotificationModule : Module() {

    override fun moduleName(): String = MODULE_NAME

    fun notify(title: String, body: String) {
        syncToNativeMethod(
            "notify",
            JSONObject().apply {
                put("title", title)
                put("body", body)
            },
        ) { }
    }

    companion object {
        const val MODULE_NAME = "NotificationModule"
    }
}
