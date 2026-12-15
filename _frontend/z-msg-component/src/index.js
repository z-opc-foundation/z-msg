export * from './services/api.js'

// OpsWorkbench/SystemShell /msg/* 挂载 App（§8.7 域目录清退）
export { default as MsgApp } from './pages/MsgApp.jsx'
// 站内信红点铃铛（2026-12-15）：主壳顶栏入口，可用性自判（宿主没开 z-msg 就渲染 null）
export { default as MsgBell, INBOX_PATH, UNREAD_URL, WS_TOKEN_URL, WS_PATH, pickUnread, buildWsUrl, nextHeartbeatMs, nextRetryMs } from './components/MsgBell.jsx'
// 组件文档页（lead 008 §7）：主壳按统一名字取，各仓一致
export { default as ComponentDocPage } from './pages/ComponentDoc.jsx'
