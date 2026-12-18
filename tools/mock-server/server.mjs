// ModernChat 移动端联调用的最小后端模拟器。
// 契约口径：docs/backend/API文档.md（REST 前缀 /api，WS /ws?token=，错误 {"error":"..."}）。
// 仅用于本地联调，不实现鉴权校验、限流、持久化。
// 已对齐：read-cursor 规范端点、好友接口、媒体上传（示例图）、实体字段（mentionUnread/muteAll/announcement 等）。

import http from 'node:http'
import fs from 'node:fs'
import pathModule from 'node:path'
import { fileURLToPath } from 'node:url'
import { WebSocketServer } from 'ws'

const __dirname = pathModule.dirname(fileURLToPath(import.meta.url))
const PORT = Number(process.env.PORT || 8080)
const TOKEN = 'mock-token'
const registeredUsers = new Set(['alice'])

const me = { id: 7, username: 'alice', nickname: '小明', avatarColor: '#0052D9', avatar: '', avatarThumb: '', role: 'user' }
const peerBob = { id: 8, username: 'bob', nickname: '小红', avatarColor: '#FF7A45', avatar: '', avatarThumb: '' }
const peerCarol = { id: 9, username: 'carol', nickname: '小刚', avatarColor: '#36B37E', avatar: '', avatarThumb: '' }
const peerDave = { id: 10, username: 'dave', nickname: '小蓝', avatarColor: '#7048E8', avatar: '', avatarThumb: '' }
const users = { 8: peerBob, 9: peerCarol, 10: peerDave }

// ---- 好友（文档 §4：friends/apply/handle/requests/search）----
let friendRequestSeq = 1
let friendRequests = [      // 待处理申请：小刚请求加我
  { id: 1, from: peerCarol, status: 0, createdAt: new Date().toISOString() },
]
let friends = [             // 已通过好友：小红
  { id: 8, friend: peerBob, status: 1, createdAt: new Date().toISOString() },
]

// 扫码登录会话（qr/start 生成，qr/confirm 确认）
const qrSessions = {}

/** 下一个会话 id（新建单聊 / 群聊用） */
function nextConvId() {
  return conversations.reduce((max, c) => Math.max(max, c.id), 0) + 1
}

// 收藏 / 拉黑 / 群管理新状态
const favorites = []       // { messageId, conversationId, convType, convName, senderId, senderNickname, msgType, content, createdAt }
const blocked = new Set()  // 被我拉黑的用户 id

let messageSeq = 1000
const conversations = [
  {
    id: 1, type: 1, name: null, avatar: '', peer: peerBob, ownerId: null, memberCount: 2,
    lastMessageId: 0, lastMessageAt: null, lastMessagePreview: '', lastMessageType: 'text',
    lastReadMessageId: 0, unreadCount: 0, pinned: false, muted: false, archived: false,
    muteAll: false, mentionUnread: false, announcement: '', announcementAt: null, announcementBy: null,
  },
  {
    id: 2, type: 2, name: 'ModernChat 项目组', avatar: '', peer: null, ownerId: 7, memberCount: 5,
    lastMessageId: 0, lastMessageAt: null, lastMessagePreview: '', lastMessageType: 'text',
    lastReadMessageId: 0, unreadCount: 0, pinned: false, muted: false, archived: false,
    muteAll: false, mentionUnread: false, announcement: '进度同步：本周五联调完成', announcementAt: new Date().toISOString(), announcementBy: 7,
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
  conv.lastMessagePreview = msg.msgType === 'image' ? msg.content : msg.content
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
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(text),
    'Access-Control-Allow-Origin': '*',
    'Access-Control-Allow-Headers': 'Authorization, Content-Type',
    'Access-Control-Allow-Methods': 'GET, POST, PUT, PATCH, DELETE, OPTIONS',
  })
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

/** 媒体上传：mock 不解析 multipart，只要带了 file 体就返回示例图 URL */
function readRawBody(req) {
  return new Promise((resolve) => {
    const chunks = []
    req.on('data', (c) => chunks.push(c))
    req.on('end', () => resolve(Buffer.concat(chunks)))
  })
}

function authed(req) {
  return (req.headers.authorization || '') === `Bearer ${TOKEN}`
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, `http://${req.headers.host}`)
  const path = url.pathname
  console.log(`[mock] ${req.method} ${path}${url.search} auth=${req.headers.authorization ? 'yes' : 'no'}`)

  // CORS 预检（H5 桌面端跨端口联调需要）
  if (req.method === 'OPTIONS') {
    res.writeHead(204, {
      'Access-Control-Allow-Origin': '*',
      'Access-Control-Allow-Headers': 'Authorization, Content-Type, X-Client-Platform, X-Client-Type, X-Client-Version',
      'Access-Control-Allow-Methods': 'GET, POST, PUT, PATCH, DELETE, OPTIONS',
    })
    return res.end()
  }

  // 示例图片（App 的 Glide 加载不带 Bearer，本地联调放行）
  if (path === '/uploads/mock/sample.png') {
    const png = fs.readFileSync(pathModule.join(__dirname, 'assets', 'sample.png'))
    res.writeHead(200, { 'Content-Type': 'image/png', 'Content-Length': png.length })
    return res.end(png)
  }

  if (path === '/api/version') {
    return sendJson(res, 200, { version: 'mock-0.2.0', commit: 'mock', buildTime: new Date().toISOString() })
  }

  if (path === '/api/site') {
    return sendJson(res, 200, {
      name: 'ModernChat',
      allowRegister: true,
      maintenanceMode: false,
      requireInviteCode: false,
      requireEmail: false,
      requireEmailVerify: false,
      maxMessageLength: 2000,
      recallMinutes: 2,
      maxImageMB: 8,
      maxFileMB: 20,
    })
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

  // 注册并自动登录（mock 单用户，注册后更新 me 的账号与昵称）
  if (path === '/api/auth/register' && req.method === 'POST') {
    const body = await readBody(req)
    const username = String(body.username || '').trim()
    const password = String(body.password || '')
    const nickname = String(body.nickname || '').trim() || username
    if (!username || !password) return sendJson(res, 400, { error: '账号和密码不能为空' })
    if (password.length < 6) return sendJson(res, 400, { error: '密码至少 6 位' })
    if (registeredUsers.has(username) && username !== 'alice') {
      return sendJson(res, 409, { error: '用户名已被注册' })
    }
    registeredUsers.add(username)
    me.username = username
    me.nickname = nickname
    return sendJson(res, 200, { token: TOKEN, user: { ...me } })
  }

  // ---- 扫码登录（免鉴权；手机端确认端联调用）----
  const qrMatch = path.match(/^\/api\/auth\/qr\/(start|status|confirm)$/)
  if (qrMatch && req.method === 'POST') {
    const body = await readBody(req)
    if (qrMatch[1] === 'start') {
      const token = `qr-${Date.now()}`
      qrSessions[token] = { status: 'pending', expiresAt: new Date(Date.now() + 5 * 60_000).toISOString() }
      return sendJson(res, 200, { token, expiresAt: qrSessions[token].expiresAt })
    }
    if (qrMatch[1] === 'status') {
      const session = qrSessions[body.token]
      if (!session) return sendJson(res, 200, { token: body.token, status: 'expired' })
      return sendJson(res, 200, { token: body.token, status: session.status, expiresAt: session.expiresAt })
    }
    if (!authed(req)) return sendJson(res, 401, { error: '未登录或登录已过期' })
    const session = qrSessions[body.token]
    if (!session) return sendJson(res, 400, { error: '二维码无效或已过期' })
    session.status = 'confirmed'
    return sendJson(res, 200, { ok: true })
  }

  if (path.startsWith('/api/') && !authed(req)) {
    return sendJson(res, 401, { error: '未登录或登录已过期' })
  }

  if (path === '/api/me' && req.method === 'GET') {
    return sendJson(res, 200, me)
  }

  // ---- 好友（文档 §4）----
  if (path === '/api/friends' && req.method === 'GET') {
    return sendJson(res, 200, friends)
  }

  if (path === '/api/friends/requests' && req.method === 'GET') {
    return sendJson(res, 200, friendRequests)
  }

  if (path === '/api/friends/apply' && req.method === 'POST') {
    const body = await readBody(req)
    const peer = Object.values(users).find((u) => u.username === body.toUsername)
    if (!peer) return sendJson(res, 404, { error: '用户不存在' })
    if (peer.username === me.username) return sendJson(res, 422, { error: '不能添加自己为好友' })
    if (friends.some((f) => f.friend.id === peer.id)) return sendJson(res, 409, { error: '对方已是好友或申请中' })
    friendRequests.push({ id: friendRequestSeq++, from: peer, status: 0, createdAt: new Date().toISOString() })
    return sendJson(res, 200, { ok: true })
  }

  if (path === '/api/friends/handle' && req.method === 'POST') {
    const body = await readBody(req)
    const idx = friendRequests.findIndex((r) => r.id === body.requestId)
    if (idx < 0) return sendJson(res, 404, { error: '申请不存在' })
    const req2 = friendRequests[idx]
    if (body.accept) {
      friends.push({ id: req2.from.id, friend: req2.from, status: 1, createdAt: new Date().toISOString() })
    }
    friendRequests.splice(idx, 1)
    return sendJson(res, 200, { ok: true })
  }

  if (path === '/api/users/search' && req.method === 'GET') {
    const kw = (url.searchParams.get('kw') || '').trim()
    if (!kw) return sendJson(res, 400, { error: '请输入关键词' })
    const hits = Object.values(users).filter((u) => u.username.includes(kw) || u.nickname.includes(kw))
    return sendJson(res, 200, hits.map(({ email, ...rest }) => rest))
  }

  // ---- 媒体上传（文档 §6）----
  if (path === '/api/upload' && req.method === 'POST') {
    const kind = url.searchParams.get('kind') || 'file'
    const raw = await readRawBody(req)
    if (raw.length === 0) return sendJson(res, 400, { error: '文件为空' })
    // mock：一律返回示例图地址
    return sendJson(res, 200, { kind, size: raw.length, url: '/uploads/mock/sample.png' })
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

  // 会话个人设置（文档 §5.1 PATCH prefs）
  const prefsMatch = path.match(/^\/api\/conversations\/(\d+)\/prefs$/)
  if (prefsMatch && req.method === 'PATCH') {
    const body = await readBody(req)
    const conv = conversations.find((c) => c.id === Number(prefsMatch[1]))
    if (conv) {
      if (typeof body.pinned === 'boolean') conv.pinned = body.pinned
      if (typeof body.muted === 'boolean') conv.muted = body.muted
      if (typeof body.archived === 'boolean') conv.archived = body.archived
    }
    return sendJson(res, 200, { ok: true, pinned: conv?.pinned, muted: conv?.muted, archived: conv?.archived })
  }

  // 删除会话（仅从自己列表移除）
  const delConvMatch = path.match(/^\/api\/conversations\/(\d+)$/)
  if (delConvMatch && req.method === 'DELETE') {
    const idx = conversations.findIndex((c) => c.id === Number(delConvMatch[1]))
    if (idx >= 0) conversations.splice(idx, 1)
    return sendJson(res, 200, { ok: true })
  }

  // 规范端点 PUT /read-cursor（文档 §5.1）
  const cursorMatch = path.match(/^\/api\/conversations\/(\d+)\/read-cursor$/)
  if (cursorMatch && req.method === 'PUT') {
    const convId = Number(cursorMatch[1])
    const body = await readBody(req)
    const conv = conversations.find((c) => c.id === convId)
    if (conv) {
      if (body.upToId > conv.lastReadMessageId) conv.lastReadMessageId = body.upToId
      conv.unreadCount = 0
      conv.mentionUnread = false
    }
    return sendJson(res, 200, { ok: true })
  }

  // 旧动作端点，保留兼容（文档：deprecated）
  const readMatch = path.match(/^\/api\/conversations\/(\d+)\/read$/)
  if (readMatch && req.method === 'POST') {
    const convId = Number(readMatch[1])
    const conv = conversations.find((c) => c.id === convId)
    if (conv) conv.unreadCount = 0
    return sendJson(res, 200, { ok: true })
  }

  // ---- 功能补全端点（群管理 / 收藏 / 拉黑 / 扫码 / 消息管理）----

  // 发起单聊（已有则复用）
  const singleMatch = path.match(/^\/api\/conversations\/single$/)
  if (singleMatch && req.method === 'POST') {
    const body = await readBody(req)
    const peer = Object.values(users).find((u) => u.id === body.toUserId)
    if (!peer) return sendJson(res, 404, { error: '用户不存在' })
    const existing = conversations.find((c) => c.type === 1 && ((c.peer && c.peer.id === peer.id)))
    if (existing) return sendJson(res, 200, existing)
    const conv = {
      id: nextConvId(), type: 1, name: null, avatar: '', peer, ownerId: null, memberCount: 2,
      lastMessageId: 0, lastMessageAt: null, lastMessagePreview: '', lastMessageType: 'text',
      lastReadMessageId: 0, unreadCount: 0, pinned: false, muted: false, archived: false,
      muteAll: false, mentionUnread: false, announcement: '', announcementAt: null, announcementBy: null,
    }
    conversations.push(conv)
    messages[conv.id] = []
    return sendJson(res, 200, conv)
  }

  // 创建群聊
  const groupMatch = path.match(/^\/api\/conversations\/group$/)
  if (groupMatch && req.method === 'POST') {
    const body = await readBody(req)
    if (!body.name || body.name.length > 30) return sendJson(res, 400, { error: '群名称不能超过 30 个字' })
    const conv = {
      id: nextConvId(), type: 2, name: body.name.trim(), avatar: '', peer: null, ownerId: me.id, memberCount: 1,
      lastMessageId: 0, lastMessageAt: null, lastMessagePreview: '', lastMessageType: 'text',
      lastReadMessageId: 0, unreadCount: 0, pinned: false, muted: false, archived: false,
      muteAll: false, mentionUnread: false, announcement: '', announcementAt: null, announcementBy: null,
    }
    conversations.push(conv)
    messages[conv.id] = []
    return sendJson(res, 200, conv)
  }

  // 群名模糊搜索
  if (path === '/api/conversations/search' && req.method === 'GET') {
    const kw = (url.searchParams.get('kw') || '').trim()
    if (!kw) return sendJson(res, 400, { error: '请输入关键词' })
    return sendJson(res, 200, conversations.filter((c) => c.type === 2 && c.name.includes(kw)))
  }

  // 改群名（PATCH /api/conversations/:id）
  const renameMatch = path.match(/^\/api\/conversations\/(\d+)$/)
  if (renameMatch && req.method === 'PATCH') {
    const body = await readBody(req)
    const conv = conversations.find((c) => c.id === Number(renameMatch[1]))
    if (!conv) return sendJson(res, 404, { error: '会话不存在' })
    if (body.name) conv.name = body.name.trim()
    return sendJson(res, 200, { ok: true })
  }

  // 全员禁言
  const muteAllMatch = path.match(/^\/api\/conversations\/(\d+)\/mute-all$/)
  if (muteAllMatch && (req.method === 'PUT' || req.method === 'POST')) {
    const body = await readBody(req)
    const conv = conversations.find((c) => c.id === Number(muteAllMatch[1]))
    if (conv) conv.muteAll = !!body.muted
    return sendJson(res, 200, { ok: true })
  }

  // 成员管理：禁言 / 角色（PATCH members/:userId）
  const memberPatchMatch = path.match(/^\/api\/conversations\/(\d+)\/members\/(\d+)$/)
  if (memberPatchMatch && req.method === 'PATCH') {
    return sendJson(res, 200, { ok: true })
  }

  // 转让群主
  const ownerMatch = path.match(/^\/api\/conversations\/(\d+)\/owner$/)
  if (ownerMatch && req.method === 'PUT') {
    return sendJson(res, 200, { ok: true })
  }

  // 踢人
  if (memberPatchMatch && req.method === 'DELETE') {
    return sendJson(res, 200, { ok: true })
  }

  // 邀请入群
  const inviteMatch = path.match(/^\/api\/conversations\/(\d+)\/members$/)
  if (inviteMatch && req.method === 'POST') {
    const body = await readBody(req)
    const conv = conversations.find((c) => c.id === Number(inviteMatch[1]))
    if (conv) conv.memberCount += (body.userIds || []).length
    return sendJson(res, 200, { ok: true, added: (body.userIds || []).length })
  }

  // 仅自己删除消息
  const delMsgMatch = path.match(/^\/api\/conversations\/(\d+)\/messages\/(\d+)$/)
  if (delMsgMatch && req.method === 'DELETE') {
    return sendJson(res, 200, { ok: true })
  }

  // 清空我的聊天记录
  const clearMatch = path.match(/^\/api\/conversations\/(\d+)\/messages$/)
  if (clearMatch && req.method === 'DELETE') {
    return sendJson(res, 200, { ok: true, clearedBeforeId: 0 })
  }

  // 群文件列表（空列表）
  const filesMatch = path.match(/^\/api\/conversations\/(\d+)\/files$/)
  if (filesMatch && req.method === 'GET') {
    return sendJson(res, 200, [])
  }

  // 收藏列表 / 收藏 / 取消收藏
  if (path === '/api/favorites' && req.method === 'GET') {
    const limit = Number(url.searchParams.get('limit') || 100)
    return sendJson(res, 200, favorites.slice(0, limit))
  }
  const favMatch = path.match(/^\/api\/messages\/(\d+)\/favorite$/)
  if (favMatch && (req.method === 'PUT' || req.method === 'DELETE')) {
    const idx = favorites.findIndex((f) => f.messageId === Number(favMatch[1]))
    if (req.method === 'PUT') {
      if (idx < 0) {
        const msg = (messages[1] || []).find((m) => m.id === Number(favMatch[1]))
        favorites.unshift({
          messageId: msg?.id || 0, conversationId: msg?.conversationId || 1, convType: 1,
          convName: '小明', senderId: msg?.senderId || me.id, senderNickname: msg?.senderId === me.id ? me.nickname : '小红',
          msgType: msg?.msgType || 'text', content: msg?.content || '', createdAt: new Date().toISOString(),
        })
      }
    } else if (idx >= 0) {
      favorites.splice(idx, 1)
    }
    return sendJson(res, 200, { ok: true })
  }

  // 举报消息
  const reportMatch = path.match(/^\/api\/messages\/(\d+)\/report$/)
  if (reportMatch && req.method === 'POST') {
    return sendJson(res, 200, { ok: true })
  }

  // 拉黑状态 / 拉黑 / 取消拉黑
  const blockMatch = path.match(/^\/api\/users\/(\d+)\/block$/)
  if (blockMatch) {
    const uid = Number(blockMatch[1])
    if (req.method === 'GET') return sendJson(res, 200, { blocked: blocked.has(uid) })
    if (req.method === 'POST') { blocked.add(uid); return sendJson(res, 200, { ok: true }) }
    if (req.method === 'DELETE') { blocked.delete(uid); return sendJson(res, 200, { ok: true }) }
  }

  // 删除好友
  const delFriendMatch = path.match(/^\/api\/friends\/(\d+)$/)
  if (delFriendMatch && req.method === 'DELETE') {
    const idx = friends.findIndex((f) => f.id === Number(delFriendMatch[1]))
    if (idx >= 0) friends.splice(idx, 1)
    return sendJson(res, 200, { ok: true })
  }

  // 退出其他设备
  if (path === '/api/me/logout-others' && req.method === 'POST') {
    return sendJson(res, 200, { ok: true })
  }

  // 邀请链接（免登录：放在 authed 之后也可，mock 不校验）
  const inviteLinkMatch = path.match(/^\/api\/invite\/([0-9a-f]+)$/)
  if (inviteLinkMatch && req.method === 'GET') {
    return sendJson(res, 200, { convId: 2, name: 'ModernChat 项目组', avatar: '', memberCount: 5 })
  }
  if (inviteLinkMatch && req.method === 'POST') {
    return sendJson(res, 200, { ok: true, convId: 2, alreadyMember: false })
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

  // 模拟好友上下线：连接时推送在线，断开后通知其余连接离线
  socket.send(JSON.stringify({ type: 'presence', userId: 8, online: true }))
  socket.on('close', () => {
    broadcast({ type: 'presence', userId: 8, online: false })
  })

  socket.on('message', (raw) => {
    let frame
    try { frame = JSON.parse(raw.toString()) } catch { return }

    if (frame.type === 'ping') {
      socket.send(JSON.stringify({ type: 'pong' }))
      return
    }

    if (frame.type === 'read') {
      const conv = conversations.find((c) => c.id === Number(frame.convId))
      if (conv) {
        conv.unreadCount = 0
        conv.mentionUnread = false
      }
      return
    }

    if (frame.type === 'chat') {
      const convId = Number(frame.convId)
      const msgType = frame.msgType || 'text'
      const base = {
        type: 'message',
        id: ++messageSeq,
        convId,
        from: { id: me.id, nickname: me.nickname },
        content: frame.content,
        msgType,
        clientMsgId: frame.clientMsgId || '',
        replyTo: null,
        createdAt: new Date().toISOString(),
      }
      const msg = {
        id: base.id, conversationId: convId, senderId: me.id,
        clientMsgId: base.clientMsgId, msgType, content: base.content,
        isRecalled: false, recalledAt: null, editedAt: null, replyToId: null, replyTo: null,
        mentions: [], forwarded: false, reactions: [], adminDeletedAt: null, createdAt: base.createdAt,
      }
      ;(messages[convId] ||= []).push(msg)
      refreshConversation(convId, msg)
      broadcast(base)

      // 模拟对方回一条，便于验证被动接收（图片消息不自动回，避免刷屏）
      if (msgType === 'text') {
        setTimeout(() => {
          const reply = {
            type: 'message',
            id: ++messageSeq,
            convId,
            from: { id: 8, nickname: peerBob.nickname },
            content: `收到：${frame.content}`,
            msgType: 'text',
            clientMsgId: `auto-${messageSeq}`,
            replyTo: null,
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
    }
  })
})

server.listen(PORT, '0.0.0.0', () => {
  console.log(`[mock] ModernChat mock server: http://127.0.0.1:${PORT}  (token=${TOKEN})`)
})
