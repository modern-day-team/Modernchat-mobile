package com.modernchat.mobile.platform

import com.tencent.kuikly.core.module.Module
import com.tencent.kuikly.core.nvi.serialization.json.JSONObject

/**
 * 文件选择模块（宿主端 FilePickerModule 注册在 KuiklyRenderActivity / h5App）。
 * 选择 + 上传在宿主侧完成，这里拿到存储 URL、文件名与大小。
 */
class FilePickerModule : Module() {

    override fun moduleName(): String = MODULE_NAME

    /** 打开文件选择器；url 为 null 表示取消或失败 */
    fun pickFile(callback: (String?, String, Long) -> Unit) {
        syncToNativeMethod("pickFile", JSONObject()) { result ->
            val url = result?.optString("url", "")?.ifEmpty { null }
            val name = result?.optString("name", "") ?: ""
            val size = result?.optLong("size", 0) ?: 0
            callback(url, name, size)
        }
    }

    companion object {
        const val MODULE_NAME = "FilePickerModule"
    }
}
