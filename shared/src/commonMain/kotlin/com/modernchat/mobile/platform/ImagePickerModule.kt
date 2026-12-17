package com.modernchat.mobile.platform

import com.tencent.kuikly.core.module.Module
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject

/**
 * 相册选图模块（宿主端 ImagePickerModule 注册在 KuiklyRenderActivity）。
 * 选图 + 压缩 + 上传在原生侧完成，这里只拿最终的存储 URL。
 */
class ImagePickerModule : Module() {

    override fun moduleName(): String = MODULE_NAME

    /** 打开相册；回调 null 表示取消或失败 */
    fun pickImage(callback: (String?) -> Unit) {
        syncToNativeMethod("pickImage", JSONObject()) { result ->
            val url = result?.optString("url", "") ?: ""
            callback(url.ifEmpty { null })
        }
    }

    companion object {
        const val MODULE_NAME = "ImagePickerModule"
    }
}
