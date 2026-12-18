package com.modernchat.mobile.adapter

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.modernchat.mobile.KuiklyRenderActivity
import com.modernchat.mobile.R
import com.tencent.kuikly.core.render.android.export.KuiklyRenderBaseModule
import org.json.JSONObject

/**
 * 消息通知原生桥：发系统通知（Android 8+ 通知渠道，Android 13+ 需运行时通知权限）。
 * shared 端通过 NotificationModule.syncToNativeMethod("notify") 调用。
 */
class NotificationModule : KuiklyRenderBaseModule() {

    override fun call(method: String, params: String?, callback: ((Any?) -> Unit)?): Any? {
        if (method == "notify") {
            val args = runCatching { JSONObject(params ?: "{}") }.getOrDefault(JSONObject())
            postNotification(args.optString("title", "ModernChat"), args.optString("body", ""))
            callback?.invoke(JSONObject().put("ok", true))
        }
        return null
    }

    private fun postNotification(title: String, body: String) {
        val ctx = activity?.applicationContext ?: return
        val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ensureChannel(ctx)
        }
        runCatching {
            val intent = Intent(ctx, KuiklyRenderActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                ctx,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title.ifBlank { "ModernChat" })
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(pending)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        }.onFailure { println("MCNOTIFY: post failed ${it.message}") }
    }

    companion object {
        const val CHANNEL_ID = "modernchat_messages"
        private const val REQUEST_CODE = 0x4D46

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "消息通知",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "新消息到达提醒"
            }
            manager.createNotificationChannel(channel)
        }
    }
}
