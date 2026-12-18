package com.modernchat.mobile.platform

/** 当前毫秒时间戳 */
expect fun nowMillis(): Long

/** 生成客户端消息 id（≤36 字符，服务端按 (convId, clientMsgId) 幂等） */
expect fun newClientMsgId(): String

/** 把 ISO8601（UTC，可能带小数秒）转成本地时区的展示文案 */
expect fun formatTimestamp(iso: String?): String

/** 当前平台默认的服务器地址（Android 模拟器 10.0.2.2，H5 本机 127.0.0.1） */
expect fun defaultBaseUrl(): String

/** 当前平台是否提供相机扫码（Android 有原生扫码页，H5 暂无） */
expect fun cameraScanSupported(): Boolean