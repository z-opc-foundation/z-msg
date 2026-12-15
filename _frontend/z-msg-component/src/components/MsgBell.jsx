// 站内信红点铃铛（2026-12-15）：宿主主壳顶栏的「站内信触达」入口。
//
// ⚠ 可用性自判（宿主接入口径，CEO 2026-12-15 定）：本组件**不假设宿主一定开着 z-msg**——
//   z-team 独立部署形态没有 z-msg-web，/api/msg/inbox/** 全部 404；
//   z-opc 聚合 JVM 里才有完整能力（含 z-msg-ws 实时推送）。
//   探测失败的宿主上本组件渲染 null，不报错、不弹提示、不产生轮询噪音。
//
// 数据面双通道：
//   - 兜底：轮询 GET /api/msg/inbox/unread-count（服务端身份解析，不带 userId）。
//   - 实时：GET /api/msg/inbox/ws-token 换一次性短时票 → WS /api/msg/ws?token=<票>
//     （协议见 z-msg 仓 _doc/001_arch/04-protocol.md）。连接建立时服务端**自动订阅**
//     user:<自己>，红点帧（kind=inbox）无需客户端先 subscribe。
//   一张票只换一条连接（1.2.0 起按 nonce 记账），所以每次重连都必须重新换票，
//   绝不缓存 token 复用。
import {useEffect, useRef, useState} from 'react'
import {Badge, Tooltip} from 'antd'
import {BellOutlined} from '@ant-design/icons'
import {useNavigate} from 'react-router-dom'
import {request} from '@yuku123/z-frontend-common'

/** 收件箱页路径（z-team SystemShell / z-opc 主壳都是这个前缀）。 */
export const INBOX_PATH = '/msg/inbox'

/** 未读数探针与轮询端点。 */
export const UNREAD_URL = '/msg/inbox/unread-count'

/** ws 票签发端点。 */
export const WS_TOKEN_URL = '/msg/inbox/ws-token'

/** ws 端点路径（与 z-msg-ws 的 WsProperties.path 缺省一致）。 */
export const WS_PATH = '/api/msg/ws'

/**
 * 归一化未读数。Result 信封由共享 axios 层拆掉后应直接是数字；
// 老版本 z-msg 没有该端点时拿到的可能是 404 文本/undefined ⇒ 一律折算成 0，
 * 但「0」与「探测失败」是两回事（后者触发 off），由调用方区分。
 */
export function pickUnread(data) {
    if (typeof data === 'number' && Number.isFinite(data)) return Math.max(0, data)
    if (data && typeof data === 'object') {
        const value = data.count ?? data.unread ?? data.unreadCount
        if (typeof value === 'number' && Number.isFinite(value)) return Math.max(0, value)
    }
    return 0
}

/** http(s) → ws(s)，其余原样。测试钉 https 升级，避免生产页面上明文 ws。 */
export function buildWsUrl(origin, token, wsPath = WS_PATH) {
    const base = String(origin || '').replace(/^http/i, 'ws')
    return `${base}${wsPath}?token=${encodeURIComponent(token)}`
}

/**
 * 心跳间隔：协议要求明显小于服务端 idle-timeout。取它的一半、夹在 2s—30s；
 * limits 缺席（1.2.0 服务端或该项配 0=不限）落回 20s——与 z-msg-example 的参考实现同一口径。
 */
export function nextHeartbeatMs(limits) {
    const idle = limits && typeof limits.idleTimeoutSeconds === 'number' && limits.idleTimeoutSeconds > 0
        ? limits.idleTimeoutSeconds
        : null
    if (idle == null) return 20_000
    return Math.min(30_000, Math.max(2_000, (idle * 1000) / 2))
}

/** 重连退避：5s 起步指数增长，封顶 60s。 */
export function nextRetryMs(attempt) {
    return Math.min(60_000, 5_000 * Math.pow(2, Math.max(0, attempt)))
}

/**
 * 站内信铃铛。
 *
 * @param {object} props
 * @param {string} [props.inboxPath] 点击落点，缺省 /msg/inbox
 * @param {number} [props.pollMs] 轮询间隔毫秒，缺省 60s（ws 只负责即时性，轮询负责最终一致）
 */
export default function MsgBell({inboxPath = INBOX_PATH, pollMs = 60_000}) {
    const navigate = useNavigate()
    /** 'probing' → 'off'（宿主没有 z-msg）| 'live'（端点在，可显示） */
    const [state, setState] = useState('probing')
    const [unread, setUnread] = useState(0)
    /** ws 是否已连上（只影响 tooltip 文案；没连上也照常显示轮询兜底的数字） */
    const [connected, setConnected] = useState(false)
    /**
     * 两个 effect 各持一份代际号：轮询 effect 与 ws effect 的生命周期互相独立，
     * 共用一个 ref 会让后启动的 ws effect 把轮询的所有回调判成"已废弃"（实测会让轮询全哑）。
     */
    const probeGenRef = useRef(0)
    const wsGenRef = useRef(0)

    useEffect(() => {
        const generation = ++probeGenRef.current
        let pollTimer = null
        let disposed = false

        const fetchUnread = async () => {
            try {
                const data = await request.get(UNREAD_URL)
                if (disposed || generation !== probeGenRef.current) return 'off'
                setUnread(pickUnread(data))
                return 'live'
            } catch (error) {
                if (disposed || generation !== probeGenRef.current) return 'off'
                const status = error && (error.response?.status ?? error.status)
                // 404 = 宿主没开 z-msg（或老版本）⇒ 本组件在的这个宿主永远不会有 ⇒ off
                if (status === 404) return 'off'
                // 401/网络抖动等按瞬态处理：保持现状，下一轮轮询再试
                return null
            }
        }

        ;(async () => {
            const first = await fetchUnread()
            if (disposed || generation !== probeGenRef.current) return
            if (first === 'off') {
                setState('off')
                return
            }
            if (first === 'live') setState('live')
            pollTimer = setInterval(async () => {
                await fetchUnread()
            }, pollMs)
        })()

        return () => {
            disposed = true
            if (pollTimer) clearInterval(pollTimer)
        }
    }, [pollMs])

    // ws 实时通道：只在 'live' 且尚未连上时尝试；失败退回轮询（红点最多慢一个 pollMs）。
    useEffect(() => {
        if (state !== 'live') return undefined
        const generation = ++wsGenRef.current
        let socket = null
        let heartbeat = null
        let reconnectTimer = null
        let disposed = false
        let attempt = 0

        const clearHeartbeat = () => {
            if (heartbeat) {
                clearInterval(heartbeat)
                heartbeat = null
            }
        }

        const connect = async () => {
            if (disposed || generation !== wsGenRef.current) return
            let token = null
            try {
                const data = await request.get(WS_TOKEN_URL)
                token = data && typeof data === 'object' ? data.token : null
            } catch {
                // 宿主没带 z-msg-ws（404）或未配 ticket-secret（503）⇒ 没有实时通道，纯轮询
                setConnected(false)
                return
            }
            if (disposed || generation !== wsGenRef.current) return
            if (!token) {
                setConnected(false)
                return
            }
            try {
                socket = new WebSocket(buildWsUrl(window.location.origin, token))
            } catch {
                setConnected(false)
                return
            }
            socket.onopen = () => {
                if (disposed) return
                setConnected(true)
                attempt = 0
            }
            socket.onmessage = (event) => {
                if (disposed) return
                let frame = null
                try {
                    frame = JSON.parse(event.data)
                } catch {
                    return
                }
                if (!frame || typeof frame !== 'object') return
                if (frame.op === 'ready') {
                    const sendPing = () => {
                        try {
                            socket.send(JSON.stringify({op: 'ping', clientMsgId: `hb-${Date.now()}`}))
                        } catch {
                            /* 连接正在关闭时 send 会抛，下一轮 onclose 收尾 */
                        }
                    }
                    // ready 即刻报活一次，再进周期心跳（服务端不用等第一个间隔才知道客户端活着）
                    sendPing()
                    heartbeat = setInterval(sendPing, nextHeartbeatMs(frame.limits))
                    return
                }
                // 红点帧：服务端 payload 是 JSON 字符串，但要的只是 kind 标记，外层就有
                if (frame.op === 'message' && frame.kind === 'inbox') {
                    // 增量 +1，下一轮轮询会用权威数字校平
                    setUnread((value) => value + 1)
                }
            }
            socket.onclose = () => {
                if (disposed || generation !== wsGenRef.current) return
                clearHeartbeat()
                setConnected(false)
                // 一张票只能开一条连接 ⇒ 重连必须重新换票
                attempt += 1
                reconnectTimer = setTimeout(connect, nextRetryMs(attempt))
            }
            socket.onerror = () => {
                /* close 一定会跟上来，收尾逻辑都在 onclose */
            }
        }

        connect()

        return () => {
            disposed = true
            clearHeartbeat()
            if (reconnectTimer) clearTimeout(reconnectTimer)
            if (socket) {
                // 摘掉回调再关，避免 onclose 触发一轮已废弃的重连
                socket.onopen = null
                socket.onmessage = null
                socket.onclose = null
                socket.onerror = null
                try {
                    socket.close()
                } catch {
                    /* ignore */
                }
            }
        }
    }, [state])

    if (state !== 'live') return null

    return (
        <Tooltip title={connected ? '站内信（实时已连接）' : '站内信'}>
            <button
                type="button"
                aria-label="站内信"
                onClick={() => navigate(inboxPath)}
                style={{
                    border: 'none',
                    background: 'transparent',
                    cursor: 'pointer',
                    padding: '4px 6px',
                    fontSize: 16,
                    lineHeight: 1,
                    display: 'inline-flex',
                    alignItems: 'center',
                }}
            >
                <Badge count={unread} size="small" overflowCount={99}>
                    <BellOutlined/>
                </Badge>
            </button>
        </Tooltip>
    )
}
