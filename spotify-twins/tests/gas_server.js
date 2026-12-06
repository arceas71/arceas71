// Runs the REAL Code.gs inside a vm with faithful Apps Script mocks, served over HTTP.
// Control endpoints: /__reset /__clock?ms= /__prop?k=&v= /__dump /__lock?fail=1 /__calls
const fs = require('fs'), vm = require('vm'), http = require('http'), crypto = require('crypto');
const SRC = process.argv[2];
let code = fs.readFileSync(SRC, 'utf8');
if (process.env.MAX_ROWS) code = code.replace(/var MAX_ROWS = \d+;/, 'var MAX_ROWS = ' + Number(process.env.MAX_ROWS) + ';');   // test hook

let clock, tabs, cacheStore, props, lockFail, calls;
function reset() { clock = 1_800_000_000_000; tabs = {}; cacheStore = new Map(); props = {}; lockFail = false; calls = { sheetReads: 0, doPost: 0 }; }
reset();

function makeSheet() {
  const rows = [];                       // rows[i] = row i+1, array of strings
  const get = (r, c) => (rows[r - 1] && rows[r - 1][c - 1] !== undefined) ? rows[r - 1][c - 1] : '';
  const sheet = {
    _rows: rows,
    getRange(a, b, c, d) {
      if (typeof a === 'string') return { setNumberFormat() {} };
      const r0 = a, c0 = b, nr = c || 1, nc = d || 1;
      return {
        getValues() { calls.sheetReads++; return Array.from({ length: nr }, (_, i) => Array.from({ length: nc }, (_, j) => get(r0 + i, c0 + j))); },
        getValue() { return get(r0, c0); },
        setValues(v) { v.forEach((row, i) => { rows[r0 + i - 1] = rows[r0 + i - 1] || []; row.forEach((x, j) => { if (typeof x !== 'string') throw new Error('mock: non-string write ' + typeof x); rows[r0 + i - 1][c0 + j - 1] = x; }); }); },
        clearContent() { for (let i = 0; i < nr; i++) if (rows[r0 + i - 1]) for (let j = 0; j < nc; j++) rows[r0 + i - 1][c0 + j - 1] = ''; },
      };
    },
    getLastRow() { let n = rows.length; while (n > 0 && (!rows[n - 1] || rows[n - 1].every(x => x === ''))) n--; return n; },
    setFrozenRows() {},
  };
  return sheet;
}

const ctx = {
  console,
  Date: { now: () => clock },
  SpreadsheetApp: { getActiveSpreadsheet: () => ({
    getSheetByName: n => tabs[n] || null,
    insertSheet: n => (tabs[n] = makeSheet()),
  }) },
  ContentService: { MimeType: { JSON: 'json' }, createTextOutput: s => ({ s, setMimeType() { return this; } }) },
  LockService: { getScriptLock: () => ({ waitLock() { if (lockFail) throw new Error('lock timeout'); }, releaseLock() {} }) },
  PropertiesService: { getScriptProperties: () => ({
    getProperty: k => (k in props ? props[k] : null),
    setProperty: (k, v) => { props[k] = String(v); },
    deleteProperty: k => { delete props[k]; },
  }) },
  CacheService: { getScriptCache: () => {
    const live = k => { const e = cacheStore.get(k); if (!e) return null; if (e.exp <= clock) { cacheStore.delete(k); return null; } return e.v; };
    const put = (k, v, s) => { if (k.length > 250) throw new Error('key too long'); if (Buffer.byteLength(String(v)) > 100 * 1024) throw new Error('Argument too large: value'); cacheStore.set(k, { v: String(v), exp: clock + (s || 600) * 1000 }); };
    return {
      get: live, put,
      getAll: ks => { const o = {}; ks.forEach(k => { const v = live(k); if (v !== null) o[k] = v; }); return o; },
      putAll: (o, s) => Object.keys(o).forEach(k => put(k, o[k], s)),
      remove: k => cacheStore.delete(k),
      removeAll: ks => ks.forEach(k => cacheStore.delete(k)),
    };
  } },
  Utilities: {
    DigestAlgorithm: { SHA_256: 'sha256' }, Charset: { UTF_8: 'utf8' },
    computeDigest: (alg, s) => Array.from(crypto.createHash('sha256').update(String(s), 'utf8').digest(), b => (b > 127 ? b - 256 : b)),   // signed, like the real thing
  },
};
vm.createContext(ctx);
vm.runInContext(code, ctx, { filename: 'Code.gs' });

http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');
  const send = (obj, status = 200) => { res.writeHead(status, { 'content-type': 'application/json', 'access-control-allow-origin': '*' }); res.end(typeof obj === 'string' ? obj : JSON.stringify(obj)); };
  if (u.pathname === '/__reset') { reset(); return send({ ok: 1 }); }
  if (u.pathname === '/__clock') { if (u.searchParams.has('add')) clock += Number(u.searchParams.get('add')); if (u.searchParams.has('ms')) clock = Number(u.searchParams.get('ms')); return send({ clock }); }
  if (u.pathname === '/__prop') { props[u.searchParams.get('k')] = u.searchParams.get('v'); return send({ ok: 1 }); }
  if (u.pathname === '/__lock') { lockFail = u.searchParams.get('fail') === '1'; return send({ ok: 1 }); }
  if (u.pathname === '/__calls') return send(calls);
  if (u.pathname === '/__dump') return send(tabs.twins ? tabs.twins._rows : []);
  if (u.pathname === '/__hide') { const r = Number(u.searchParams.get('row')); tabs.twins._rows[r - 1][3] = 'x'; return send({ ok: 1 }); }
  if (req.method === 'GET') return send(ctx.doGet({}).s);
  let body = '';
  req.on('data', c => body += c);
  req.on('end', () => {
    calls.doPost++;
    const out = ctx.doPost({ postData: { contents: body, type: 'text/plain' } });
    send(out.s);
  });
}).listen(Number(process.argv[3] || 8799), () => console.log('gas mock ready'));
