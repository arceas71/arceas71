/* Audio Twin Finder: the only file that talks to the backend (a Google Apps Script web app).
   Requests are POSTed as text/plain so the browser sends no CORS preflight.
   Nothing the server returns is trusted: every response is rebuilt from validated fields. */
(function () {
  'use strict';
  const U = window.TWU;
  if (!U) return;

  const CFG = window.TWINS_CONFIG || {};
  const API_URL = String(CFG.API_URL || '');
  const API_OK = /^https:\/\/script\.google\.com\/(?:a\/macros\/[\w.-]+\/|macros\/)s\/[\w-]+\/exec$/.test(API_URL);
  const POLL_MS = Math.max(500, Number(CFG.POLL_MS) || 30000);   // quota friendly on purpose
  const POLL_MAX = Number(CFG.POLL_MAX) || 40;                   // about 20 minutes, then wait for a tap

  class AppError extends Error { constructor(code, msg) { super(msg); this.code = code; } }

  async function call(body) {
    if (!API_OK) throw new AppError('setup', 'Setup needed: add your Apps Script URL to config.js (see the README).');
    const ctl = new AbortController();
    const timer = setTimeout(() => ctl.abort(), 20000);
    let j;
    try {
      const res = await fetch(API_URL, {
        method: 'POST', body: JSON.stringify(body), headers: { 'Content-Type': 'text/plain;charset=utf-8' },
        credentials: 'omit', referrerPolicy: 'no-referrer', cache: 'no-store', signal: ctl.signal
      });
      j = await res.json();
    } catch (e) {
      throw new AppError('net', navigator.onLine === false ? "You're offline." : "Couldn't reach the server. Try again.");
    } finally { clearTimeout(timer); }
    if (!j || typeof j !== 'object') throw new AppError('net', 'The server sent something unexpected.');
    if (j.ok !== true) throw new AppError(typeof j.e === 'string' ? j.e.slice(0, 20) : 'server', typeof j.m === 'string' ? U.cleanText(j.m, 140) : 'Something went wrong.');
    return j;
  }

  /* ---------- response cleaning ---------- */
  const TIERS = ['strong', 'good', 'possible'];
  const STATES = ['new', 'sent', 'incoming', 'mutual'];
  const CODES = ['city_a', 'city_b', 'age_a', 'age_b', 'agec_a', 'agec_b', 'sign_a', 'sign_b', 'gift_a', 'gift_b'];
  const pickCodes = (a) => (Array.isArray(a) ? a.filter((x, i) => CODES.indexOf(x) >= 0 && a.indexOf(x) === i) : []);

  function cleanCand(c) {
    if (!c || typeof c !== 'object') return null;
    if (typeof c.pid !== 'string' || !/^[a-f0-9]{12}$/.test(c.pid)) return null;
    if (TIERS.indexOf(c.tier) < 0 || STATES.indexOf(c.state) < 0) return null;
    const o = { pid: c.pid, tier: c.tier, state: c.state, why: pickCodes(c.why), bad: pickCodes(c.bad), contact: '' };
    if (c.state === 'mutual') o.contact = cleanContactOut(c.contact);
    return o;
  }
  function cleanContactOut(v) {
    const s = U.cleanContact(v);
    return s && !U.contactProblem(s) ? s : '';
  }
  const version = (v) => (typeof v === 'string' || typeof v === 'number' ? String(v).slice(0, 12) : '');

  function parseStatus(j) {
    if (j.same === true) return { same: true, v: version(j.v) };
    const me = j.me && typeof j.me === 'object' && typeof j.me.pid === 'string' && /^[a-f0-9]{12}$/.test(j.me.pid)
      ? { pid: j.me.pid, ts: Number(j.me.ts) || 0 } : null;
    const cands = (Array.isArray(j.cands) ? j.cands : []).slice(0, 20).map(cleanCand).filter(Boolean);
    const total = Math.max(cands.length, Math.min(9999, Math.floor(Number(j.total) || 0)));
    const now = Number(j.now);
    return { same: false, v: version(j.v), now: isFinite(now) && now > 0 ? now : 0, me, cands, total };
  }

  window.TWAPI = {
    ok: API_OK, POLL_MS, POLL_MAX, AppError,
    save: async (secret, entry) => { await call({ a: 'save', s: secret, e: entry }); },
    status: async (secret, v) => parseStatus(await call(v ? { a: 'status', s: secret, v } : { a: 'status', s: secret })),
    act: async (kind, secret, pid) => {
      const j = await call({ a: kind === 'confirm' ? 'confirm' : 'dismiss', s: secret, pid });
      return { state: j.state === 'mutual' ? 'mutual' : (j.state === 'sent' ? 'sent' : 'dismissed'), contact: cleanContactOut(j.contact) };
    },
    del: async (secret) => { await call({ a: 'del', s: secret }); },
    stats: async () => {
      const j = await call({ a: 'stats' });
      const n = Math.floor(Number(j.n));
      return isFinite(n) && n >= 0 ? Math.min(n, 99999) : 0;
    }
  };
})();
