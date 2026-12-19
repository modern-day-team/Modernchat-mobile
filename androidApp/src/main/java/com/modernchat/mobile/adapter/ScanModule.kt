package com.modernchat.mobile.adapter

import android.app.Activity
import android.content.Intent
import com.modernchat.mobile.ScanActivity
import com.tencent.kuikly.core.render.android.export.KuiklyRenderBaseModule
import org.json.JSONObject

/**
 * 相机扫码原生桥：启动 ScanActivity（CameraX + MLKit 条码识别），
 * 识别成功后把二维码原始文本回传给 Kuikly 侧（QrLoginPage 再解析票据/链接）。
 */
class ScanModule : KuiklyRenderBaseModule() {

    override fun call(method: String, params: String?, callback: ((Any?) -> Unit)?): Any? {
        if (method == "scanQr") {
            val act = activity
            if (act == null) {
                callback?.invoke(JSONObject().put("error", "no activity"))
                return null
            }
            pendingCallback = callback
            act.startActivityForResult(Intent(act, ScanActivity::class.java), REQUEST_CODE)
        }
        return null
    }

    companion object {
        const val REQUEST_CODE = 0x4D44

        @Volatile
        private var pendingCallback: ((Any?) -> Unit)? = null

        /** Activity 的 onActivityResult 转发到这里 */
        fun handleResult(resultCode: Int, data: Intent?) {
            val callback = pendingCallback
            pendingCallback = null
            if (callback == null) return
            val text = data?.getStringExtra(ScanActivity.EXTRA_RESULT).orEmpty()
            if (resultCode != Activity.RESULT_OK || text.isBlank()) {
                callback.invoke(JSONObject().put("error", "cancelled"))
            } else {
                callback.invoke(JSONObject().put("text", text))
            }
        }
    }
}
