package com.modernchat.mobile.platform

import com.tencent.kuikly.core.module.Module
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject

/**
 * 相机扫码模块（宿主端 Android ScanModule 注册在 KuiklyRenderActivity）。
 * 打开原生扫码页识别二维码，回调原始文本（二维码内容）；取消或失败回调 null。
 */
class ScanModule : Module() {

    override fun moduleName(): String = MODULE_NAME

    fun scanQr(callback: (String?) -> Unit) {
        syncToNativeMethod("scanQr", JSONObject()) { result ->
            val text = result?.optString("text", "")?.ifEmpty { null }
            callback(text)
        }
    }

    companion object {
        const val MODULE_NAME = "ScanModule"
    }
}
