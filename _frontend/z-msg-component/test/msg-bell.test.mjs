// MsgBell（站内信红点铃铛）的 mock-only 回归：可用性自判、ws 红点帧、心跳/退避纯函数。
// 复用本包 Vite 依赖做内存转译；不跑浏览器、不发真网络请求。
import test, {after} from 'node:test'
import assert from 'node:assert/strict'
import {fileURLToPath} from 'node:url'
import {createServer} from 'vite'

const root = fileURLToPath(new URL('../', import.meta.url))
const context = {current: null}
globalThis.__msgBellTests = context
after(() => { delete globalThis.__msgBellTests })

const bridge = 'const context = globalThis.__msgBellTests;'
const modules = {
    react: `${bridge}
        export const useState = (...args) => context.current.hooks.useState(...args);
        export const useRef = (...args) => context.current.hooks.useRef(...args);
        export const useEffect = (...args) => context.current.hooks.useEffect(...args);`,
    'react/jsx-runtime': `
        export const jsx = (type, props) => ({type, props});
        export const jsxs = jsx;
        export const Fragment = 'Fragment';`,
    'react/jsx-dev-runtime': `
        export const jsxDEV = (type, props) => ({type, props});
        export const jsx = (type, props) => ({type, props});
        export const jsxs = jsx;
        export const Fragment = 'Fragment';`,
    'react-router-dom': `${bridge}
        export const useNavigate = () => context.current.navigate;`,
    antd: `${bridge}
        const component = (name) => Object.assign(() => null, {displayName: name});
        export const Badge = component('Badge');
        export const Tooltip = component('Tooltip');`,
    '@ant-design/icons': `export const BellOutlined = 'BellOutlined';`,
    '@yuku123/z-frontend-common': `${bridge}
        export const request = {
            get: (...args) => context.current.get(...args),
        };`,
}

const server = await createServer({
    root,
    configFile: false,
    logLevel: 'silent',
    appType: 'custom',
    server: {middlewareMode: true, hmr: false, watch: null},
    optimizeDeps: {noDiscovery: true, include: []},
    ssr: {noExternal: true},
    esbuild: {jsx: 'automatic'},
    plugins: [{
        name: 'mock-bell-imports',
        enforce: 'pre',
        resolveId(id) { if (Object.hasOwn(modules, id)) return `\0mock:${id}` },
        load(id) { if (id.startsWith('\0mock:')) return modules[id.slice(6)] },
    }],
})

let bellModule
try {
    bellModule = await server.ssrLoadModule('/src/components/MsgBell.jsx')
} finally {
    await server.close()
}
const {pickUnread, buildWsUrl, nextHeartbeatMs, nextRetryMs, INBOX_PATH, WS_PATH} = bellModule
const MsgBell = bellModule.default

const flush = () => new Promise((resolve) => setImmediate(resolve))
// ⚠ 下面的 ws 测试会把 globalThis.setTimeout 整个换掉（用来手工驱动重连），
//   tick 必须绑住模块加载期的原版，否则 stub 一上，tick 自己先永远睡死。
const rawSetTimeout = setTimeout.bind(globalThis)
const tick = () => new Promise((resolve) => rawSetTimeout(resolve, 0))

function elements(value, result = []) {
    if (Array.isArray(value)) value.forEach((item) => elements(item, result))
    else if (value && typeof value === 'object' && value.type && value.props) {
        result.push(value)
        Object.values(value.props).forEach((item) => elements(item, result))
    }
    return result
}
const typeOf = (node) => node.type.displayName || node.type
const sameDeps = (a, b) => a && b && a.length === b.length && a.every((v, i) => Object.is(v, b[i]))

/** 最小 React 替身：state 槽位 + 依赖数组感知的 effect（deps 不变则跳过，与真实 React 一致）。 */
function mount(Component, {get} = {}) {
    const slots = []
    const effectSlots = []
    const cleanups = []
    let cursor = 0
    /** 每次 render 前重置 hook 游标（真实 React 语义：槽位按调用序复用，不跨 render 累加）。 */
    const render = () => { cursor = 0; return Component({}) }
    const state = {
        navigate: (to) => state.navigations.push(to),
        navigations: [],
        get: get || (async () => { throw Object.assign(new Error('nf'), {response: {status: 404}}) }),
        hooks: {
            useState(initial) {
                const slot = cursor++
                slots[slot] ??= {value: typeof initial === 'function' ? initial() : initial}
                return [slots[slot].value, (value) => {
                    slots[slot].value = typeof value === 'function' ? value(slots[slot].value) : value
                }]
            },
            useRef(initial) {
                const slot = cursor++
                slots[slot] ??= {current: initial}
                return slots[slot]
            },
            useEffect(effect, deps) {
                const slot = cursor++
                effectSlots[slot] ??= {deps: undefined}
                if (effectSlots[slot].deps !== undefined && sameDeps(deps, effectSlots[slot].deps)) return
                const cleanup = effect()
                effectSlots[slot].deps = deps
                if (typeof cleanup === 'function') cleanups.push(cleanup)
            },
        },
    }
    context.current = state
    const tree = render()
    return {state, cleanups, rerender: render}
}

// ─── 纯函数 ───

test('pickUnread：数字直收并夹负数，对象取 count/unread/unreadCount，垃圾折 0', () => {
    assert.equal(pickUnread(7), 7)
    assert.equal(pickUnread(-3), 0)
    assert.equal(pickUnread({count: 4}), 4)
    assert.equal(pickUnread({unread: 9}), 9)
    assert.equal(pickUnread({unreadCount: 'x'}), 0)
    assert.equal(pickUnread(null), 0)
    assert.equal(pickUnread('n/a'), 0)
})

test('buildWsUrl：http→ws、https→wss，token 走 encodeURIComponent', () => {
    assert.equal(buildWsUrl('http://h:8888', 'a|b'), 'ws://h:8888/api/msg/ws?token=a%7Cb')
    assert.equal(buildWsUrl('https://opc.example', 't t', '/api/msg/ws'), 'wss://opc.example/api/msg/ws?token=t%20t')
    assert.equal(WS_PATH, '/api/msg/ws')
    assert.equal(INBOX_PATH, '/msg/inbox')
})

test('nextHeartbeatMs：取 idle 一半夹 2s—30s，缺 limits/配 0 落回 20s', () => {
    assert.equal(nextHeartbeatMs(undefined), 20_000)
    assert.equal(nextHeartbeatMs({idleTimeoutSeconds: 0}), 20_000)
    assert.equal(nextHeartbeatMs({idleTimeoutSeconds: 120}), 30_000)
    assert.equal(nextHeartbeatMs({idleTimeoutSeconds: 10}), 5_000)
    assert.equal(nextHeartbeatMs({idleTimeoutSeconds: 4}), 2_000)
})

test('nextRetryMs：5s 起步指数退避封顶 60s', () => {
    assert.equal(nextRetryMs(0), 5_000)
    assert.equal(nextRetryMs(1), 10_000)
    assert.equal(nextRetryMs(8), 60_000)
})

// ─── 组件行为 ───

test('宿主没有 z-msg（404）⇒ 渲染 null，即「不可用就不走」', async () => {
    const mounted = mount(MsgBell, {get: async () => { throw Object.assign(new Error('nf'), {response: {status: 404}}) }})
    await flush()
    await tick()
    // 探测完成、state 落 off 后重渲染，仍是 null
    assert.equal(mounted.rerender(), null)
    for (const cleanup of mounted.cleanups) cleanup()
})

test('端点在 ⇒ 显示铃铛，未读数来自 unread-count；点击跳收件箱', async () => {
    const mounted = mount(MsgBell, {get: async (url) => {
        assert.equal(url, '/msg/inbox/unread-count')
        return 5
    }})
    await flush()
    await tick()
    const nodes = elements(mounted.rerender())
    const badge = nodes.find((node) => typeOf(node) === 'Badge')
    assert.ok(badge, '应有 Badge')
    assert.equal(badge.props.count, 5)
    const button = nodes.find((node) => typeOf(node) === 'button')
    button.props.onClick()
    assert.deepEqual(mounted.state.navigations, ['/msg/inbox'])
    for (const cleanup of mounted.cleanups) cleanup()
})

test('ws kind=inbox 帧未读 +1，kind=chat 不动；重连必须重新换票', async () => {
    const sockets = []
    class FakeWebSocket {
        constructor(url) {
            this.url = url
            sockets.push(this)
            this.sent = []
        }
        send(data) { this.sent.push(data) }
        close() { /* noop */ }
    }
    globalThis.WebSocket = FakeWebSocket
    globalThis.window = {location: {origin: 'http://h:8888'}}
    after(() => { delete globalThis.WebSocket; delete globalThis.window })

    // 打桩 setTimeout：不真等 5s，由测试手工驱动重连
    const realSetTimeout = globalThis.setTimeout
    const realClearTimeout = globalThis.clearTimeout
    const scheduled = []
    globalThis.setTimeout = (fn, delay) => { scheduled.push({fn, delay}); return scheduled.length }
    globalThis.clearTimeout = () => {}
    after(() => { globalThis.setTimeout = realSetTimeout; globalThis.clearTimeout = realClearTimeout })

    let tokenSeq = 0
    const mounted = mount(MsgBell, {get: async (url) => {
        if (url === '/msg/inbox/unread-count') return 2
        if (url === '/msg/inbox/ws-token') return {token: `t${++tokenSeq}`}
        throw new Error(`unexpected ${url}`)
    }})
    await flush()
    await tick()
    // state 落 live 后重渲染，ws effect 才会跑
    await flush()
    await tick()
    mounted.rerender()
    await flush()
    await tick()

    assert.equal(elements(mounted.rerender()).find((node) => typeOf(node) === 'Badge').props.count, 2)
    assert.equal(sockets.length, 1, '应建一条 ws 连接')
    assert.equal(sockets[0].url, 'ws://h:8888/api/msg/ws?token=t1')

    // ready → 心跳已挂；inbox 帧红点 +1；chat 帧不动
    sockets[0].onopen()
    sockets[0].onmessage({data: JSON.stringify({op: 'ready', ts: 1, payload: '{}', limits: {idleTimeoutSeconds: 120}})})
    sockets[0].onmessage({data: JSON.stringify({op: 'message', kind: 'inbox', topic: 'user:1', seq: 1, payload: '{}'})})
    sockets[0].onmessage({data: JSON.stringify({op: 'message', kind: 'chat', topic: 'room:1', seq: 2, payload: '{}'})})
    assert.equal(elements(mounted.rerender()).find((node) => typeOf(node) === 'Badge').props.count, 3)
    // 心跳帧带 op=ping
    assert.ok(sockets[0].sent.some((frame) => JSON.parse(frame).op === 'ping'))

    // 连接被服务端掐掉 ⇒ 重连前先换新票（一张票一条连接，不缓存复用）
    scheduled.length = 0
    sockets[0].onclose()
    assert.equal(scheduled.length, 1, 'onclose 应安排重连')
    assert.ok(scheduled[0].delay >= 5_000 && scheduled[0].delay <= 60_000)
    await scheduled[0].fn()
    await flush()
    await tick()
    assert.equal(tokenSeq, 2, '重连必须重新换票')
    assert.equal(sockets.length, 2, '重连应开出第二条连接')
    assert.equal(sockets[1].url, 'ws://h:8888/api/msg/ws?token=t2')

    for (const cleanup of mounted.cleanups) cleanup()
})
