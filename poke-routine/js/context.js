// context.js — 모듈 간 상태 공유 (순환 import 방지)
let _state = null;
const _listeners = new Set();

export function setState(s) { _state = s; }
export function getState() { return _state; }
export function onRefresh(fn) { _listeners.add(fn); return () => _listeners.delete(fn); }
export function refresh(opts) { _listeners.forEach((fn) => { try { fn(opts || {}); } catch (e) { console.error(e); } }); }
