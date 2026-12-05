package com.modernchat.mobile.platform

/** 当前毫秒时间戳 */
expect fun nowMillis(): Long

/** 生成客户端消息 id（≤36 字符，服务端按 (convId, clientMsgId) 幂等） */
expect fun newClientMsgId(): String

/** 把 ISO8601（UTC，可能带小数秒）转成本地时区的展示文案 */
expect fun formatTimestamp(iso: String?): String