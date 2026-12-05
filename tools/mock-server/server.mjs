// ModernChat 移动端联调用的最小后端模拟器。
// 契约口径：docs/backend/后端需求规格.md §3（REST 前缀 /api，WS /ws?token=，错误 {"error":"..."}）。
// 仅用于本地联调，不实现鉴权校验、限流、持久化。

import http from 'node:http'
import { WebSocketServer } from 'ws'

const PORT = Number(process.env.PORT || 8080)
const TOKEN = 'mock-token'

const me = { id: 7, username: 'alice', nickname: '小明', avatarColor: '#0052D9', avatar: '', avatarThumb: '', role: 'user' }
const peerBob = { id: 8, username: 'bob', nickname: '小红', avatarColor: '#FF7A45', avatar: '', avatarThumb: '' }
const peers = { 8: peerBob }

let messageSeq = 1000
const conversations = [
  {
    id: 1, type: 1, name: null, avatar: '', peer: peerBob, ownerId: null, memberCount: 2,
    lastMessageId: 0, lastMessageAt: null, lastMessagePreview: '', lastMessageType: 'text',
    lastReadMessageId: 0, unreadCount: 0, pinned: false, muted: false, archived: false,
  },
  {
    id: 2, type: 2, name: 'ModernChat 项目组', avatar: '', peer: null, ownerId: 7, memberCount: 5,
    lastMessageId: 0, lastMessageAt: null, lastMessagePreview: '', lastMessageType: 'text',
    lastReadMessageId: 0, unreadCount: 0, pinned: false, muted: false, archived: false,
  },
]

const messages = { 1: [], 2: [] }

function seed(convId, senderId, content, minutesAgo) {
  const id = ++messageSeq
  const msg = {
    id, conversationId: convId, senderId,
    clientMsgId: `seed-${id}`, msgType: 'text', content,
    isRecalled: false, recalledAt: null, editedAt: null,
    replyToId: null, replyTo: null, mentions: [], forwarded: false, reactions: [],
    adminDeletedAt: null,
    createdAt: new Date(Date.now() - minutesAgo * 60_000).toISOString(),
  }
  messages[convId].push(msg)
  return msg
}

seed(1, 8, '在吗？移动端进度怎么样', 30)
seed(1, 7, 'Kuikly 工程已经跑通了，正在接会话和消息', 25)
seed(1, 8, '👍 那我这边等你联调', 20)
seed(2, 8, '今天下午三点对一下接口', 120)
seed(2, 7, '收到', 110)

function refreshConversation(convId, msg) {
  const conv = conversations.find((c) => c.id === convId)
  if (!conv) return
  conv.lastMessageId = msg.id
  conv.lastMessageAt = msg.createdAt
  conv.lastMessagePreview = msg.content
  conv.lastMessageType = msg.msgType
  if (msg.senderId !== me.id) conv.unreadCount += 1
}

for (const conv of conversations) {
  const last = messages[conv.id][messages[conv.id].length - 1]
  if (last) refreshConversation(conv.id, last)
  const conv2 = conversations.find((c) => c.id === conv.id)
  if (conv2) conv2.unreadCount = 0
}

function sendJson(res, status, body) {
  const text = JSON.stringify(body)
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Content-Length': Buffer.byteLength(text) })
  res.end(text)
}

function readBody(req) {
  return new Promise((resolve) => {
    let raw = ''
    req.on('data', (chunk) => { raw += chunk })
    req.on('end', () => {
      try { resolve(raw ? JSON.parse(raw) : {}) } catch { resolve({}) }
    })
  })
}

function authed(req) {
  return (req.headers.authorization || '') === `Bearer ${TOKEN}`
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, `http://${req.headers.host}`)
  const path = url.pathname
  console.log(`[mock] ${req.method} ${path}${url.search} auth=${req.headers.authorization ? 'yes' : 'no'}`)

  if (path === '/api/version') {
    return sendJson(res, 200, { version: 'mock-0.1.0', commit: 'mock', buildTime: new Date().toISOString() })
  }

  if (path === '/api/auth/login' && req.method === 'POST') {
    const body = await readBody(req)
    if (!body.username || !body.password) {
      return sendJson(res, 400, { error: '账号或密码不能为空' })
    }
    if (body.password === 'wrong') {
      return sendJson(res, 401, { error: '用户名或密码错误' })
    }
    return sendJson(res, 200, { token: TOKEN, user: { ...me, nickname: body.username === 'alice' ? me.nickname : body.username } })
  }

  if (path.startsWith('/api/') && !authed(req)) {
    return sendJson(res, 401, { error: '未登录或登录已过期' })
  }

  if (path === '/api/me' && req.method === 'GET') {
    return sendJson(res, 200, me)
  }

  if (path === '/api/conversations' && req.method === 'GET') {
    return sendJson(res, 200, conversations)
  }

  const msgMatch = path.match(/^\/api\/conversations\/(\d+)\/messages$/)
  if (msgMatch && req.method === 'GET') {
    const convId = Number(msgMatch[1])
    const all = messages[convId] || []
    const limit = Math.min(Number(url.searchParams.get('limit') || 30), 50)
    const beforeId = Number(url.searchParams.get('beforeId') || 0)
    let page
    if (beforeId > 0) {
      const older = all.filter((m) => m.id < beforeId)
      page = older.slice(Math.max(older.length - limit, 0)).reverse()
      return sendJson(res, 200, { messages: page, hasMore: older.length > limit })
    }
    page = all.slice(Math.max(all.length - limit, 0)).reverse()
    return sendJson(res, 200, { messages: page, hasMore: all.length > limit })
  }

  const readMatch = path.match(/^\/api\/conversations\/(\d+)\/read$/)
  if (readMatch && req.method === 'POST') {
    const convId = Number(readMatch[1])
    const conv = conversations.find((c) => c.id === convId)
    if (conv) conv.unreadCount = 0
    return sendJson(res, 200, { ok: true })
  }

  return sendJson(res, 404, { error: '接口不存在' })
})

const wss = new WebSocketServer({ server, path: '/ws' })

function broadcast(payload) {
  const text = JSON.stringify(payload)
  for (const client of wss.clients) {
    if (client.readyState === 1) client.send(text)
  }
}

wss.on('connection', (socket, req) => {
  const url = new URL(req.url, 'http://localhost')
  if (url.searchParams.get('token') !== TOKEN) {
    socket.send(JSON.stringify({ type: 'error', reason: '鉴权失败' }))
    socket.close(1008, 'unauthorized')
    return
  }

  socket.on('message', (raw) => {
    let frame
    try { frame = JSON.parse(raw.toString()) } catch { return }

    if (frame.type === 'ping') {
      socket.send(JSON.stringify({ type: 'pong' }))
      return
    }

    if (frame.type === 'read') {
      const conv = conversations.find((c) => c.id === Number(frame.convId))
      if (conv) conv.unreadCount = 0
      return
    }

    if (frame.type === 'chat') {
      const convId = Number(frame.convId)
      const base = {
        type: 'message',
        id: ++messageSeq,
        convId,
        from: { id: me.id, nickname: me.nickname },
        content: frame.content,
        msgType: frame.msgType || 'text',
        clientMsgId: frame.clientMsgId || '',
        createdAt: new Date().toISOString(),
      }
      const msg = {
        id: base.id, conversationId: convId, senderId: me.id,
        clientMsgId: base.clientMsgId, msgType: base.msgType, content: base.content,
        isRecalled: false, recalledAt: null, editedAt: null, replyToId: null, replyTo: null,
        mentions: [], forwarded: false, reactions: [], adminDeletedAt: null, createdAt: base.createdAt,
      }
      ;(messages[convId] ||= []).push(msg)
      refreshConversation(convId, msg)
      broadcast(base)

      // 模拟对方回一条，便于验证被动接收
      setTimeout(() => {
        const reply = {
          type: 'message',
          id: ++messageSeq,
          convId,
          from: { id: 8, nickname: peerBob.nickname },
          content: `收到：${frame.content}`,
          msgType: 'text',
          clientMsgId: `auto-${messageSeq}`,
          createdAt: new Date().toISOString(),
        }
        const replyMsg = {
          id: reply.id, conversationId: convId, senderId: 8,
          clientMsgId: reply.clientMsgId, msgType: 'text', content: reply.content,
          isRecalled: false, recalledAt: null, editedAt: null, replyToId: null, replyTo: null,
          mentions: [], forwarded: false, reactions: [], adminDeletedAt: null, createdAt: reply.createdAt,
        }
        ;(messages[convId] ||= []).push(replyMsg)
        refreshConversation(convId, replyMsg)
        broadcast(reply)
      }, 800)
    }
  })
})

server.listen(PORT, '0.0.0.0', () => {
  console.log(`[mock] ModernChat mock server: http://127.0.0.1:${PORT}  (token=${TOKEN})`)
})