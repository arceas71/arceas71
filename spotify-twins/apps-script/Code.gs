/**
 * Audio Twin Finder backend: Google Apps Script + a Google Sheet. Setup: ../README.md
 *
 * What it does
 *  - Each person posts ONE private entry: what their Audio Twin card says about the twin
 *    (country, city, age, star sign, the gift song) and the same facts about themselves.
 *  - Spotify's twins are NOT always mutual, so an entry matches another when EITHER person's twin card
 *    describes the other one (country, then city, age, star sign, gift song). Both ways is a bonus.
 *  - Nothing is ever listed publicly. A person only sees "possible twins" with a list of
 *    which clues matched, never the other person's raw details.
 *  - A contact handle is revealed only when BOTH people confirm each other.
 *
 * Security model
 *  - Anyone can call this URL, so every input is validated and nothing is trusted.
 *  - The browser keeps a random secret. Only its SHA-256 is stored, and it is never returned.
 *  - Writes are rate limited, the sheet is size capped, entries expire after TTL_DAYS.
 *  - Kill switch: run pauseSignups() from the editor. Hide a row by typing x in column D.
 */

var SHEET_NAME = 'twins';
var COLS = 8;                  // owner, pid, ts, hidden, contact, data, confirmed, dismissed
var MAX_ROWS = 3000;           // hard cap on stored entries
var MAX_SONGS = 5;
var TTL_DAYS = 45;             // entries older than this are ignored (and purged by purgeExpired)
var OWNER_COOLDOWN_S = 5;      // min seconds between saves from one secret
var GLOBAL_SAVES_PER_MIN = 20; // all users together
var ACTIONS_PER_WINDOW = 40;   // confirm + dismiss per secret per 6 hours
var MAX_CANDS = 20;
var MAX_LIST = 60;             // pids remembered per entry in confirmed / dismissed
var MAX_BODY = 4000;
var COUNTRIES = ('AD AE AF AG AI AL AM AO AR AS AT AU AW AX AZ BA BB BD BE BF BG BH BI BJ BL BM BN BO BQ BR BS BT BW BY BZ ' +
  'CA CC CD CF CG CH CI CK CL CM CN CO CR CU CV CW CX CY CZ DE DJ DK DM DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR ' +
  'GA GB GD GE GF GG GH GI GL GM GN GP GQ GR GT GU GW GY HK HN HR HT HU ID IE IL IM IN IO IQ IR IS IT JE JM JO JP ' +
  'KE KG KH KI KM KN KP KR KW KY KZ LA LB LC LI LK LR LS LT LU LV LY MA MC MD ME MF MG MH MK ML MM MN MO MP MQ MR MS ' +
  'MT MU MV MW MX MY MZ NA NC NE NF NG NI NL NO NP NR NU NZ OM PA PE PF PG PH PK PL PM PN PR PS PT PW PY QA RE RO RS ' +
  'RU RW SA SB SC SD SE SG SH SI SJ SK SL SM SN SO SR SS ST SV SX SY SZ TC TD TG TH TJ TK TL TM TN TO TR TT TV TW TZ ' +
  'UA UG US UY UZ VA VC VE VG VI VN VU WF WS XK YE YT ZA ZM ZW').split(' ');
var SIGNS = 'aries taurus gemini cancer leo virgo libra scorpio sagittarius capricorn aquarius pisces'.split(' ');

// Control, zero-width and bidi characters and angle brackets are removed from all text.
// (Numeric ranges on purpose: invisible characters are easy to mangle in source code.)
var BAD_RANGES = [[0, 31], [60, 60], [62, 62], [127, 159], [0x200b, 0x200f], [0x2028, 0x202e], [0x2060, 0x206f], [0xfeff, 0xfeff]];
var BAD_TEXT = /:\/\/|www\.|\.com|[\\\/]/i;

/* ---------- entry points ---------- */

function doGet() {
  return out({ ok: true, app: 'audio-twin-finder', v: 3 });
}

function doPost(e) {
  try {
    var raw = e && e.postData && e.postData.contents;
    if (typeof raw !== 'string' || raw.length > MAX_BODY) throw fail('bad', 'Bad request.');
    var req;
    try { req = JSON.parse(raw); } catch (x) { throw fail('bad', 'Bad request.'); }
    if (!req || typeof req !== 'object' || Array.isArray(req)) throw fail('bad', 'Bad request.');
    if (req.a === 'save') return out(save(req));
    if (req.a === 'status') return out(status(req));
    if (req.a === 'confirm') return out(act(req, 'confirm'));
    if (req.a === 'dismiss') return out(act(req, 'dismiss'));
    if (req.a === 'del') return out(del(req));
    if (req.a === 'stats') return out(stats());
    if (req.a === 'ping') return out({ ok: true, v: 3 });
    throw fail('bad', 'Bad request.');
  } catch (err) {
    if (err && err.twin) return out({ ok: false, e: err.code, m: err.msg });
    console.error(err && err.stack || err);
    return out({ ok: false, e: 'internal', m: 'Something went wrong. Please try again.' });
  }
}

function out(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(ContentService.MimeType.JSON);
}

function fail(code, msg) {
  return { twin: true, code: code, msg: msg };
}

/* ---------- validation ---------- */

function stripBad(str) {
  var res = '';
  for (var i = 0; i < str.length; i++) {
    var c = str.charCodeAt(i);
    var bad = false;
    for (var j = 0; j < BAD_RANGES.length; j++) if (c >= BAD_RANGES[j][0] && c <= BAD_RANGES[j][1]) { bad = true; break; }
    if (!bad) res += str.charAt(i);
  }
  return res;
}

function cleanText(v) {
  return stripBad(String(v)).replace(/\s+/g, ' ').trim();
}

function parseCountry(v) {
  if (typeof v !== 'string' || COUNTRIES.indexOf(v) === -1) throw fail('bad', 'Pick a country from the list.');
  return v;
}

function parseCity(v) {
  if (typeof v !== 'string') throw fail('bad', 'Add a city on both sides.');
  var s = cleanText(v);
  var len = Array.from(s).length;
  if (len < 2 || len > 40 || BAD_TEXT.test(s) || s.indexOf('@') !== -1) throw fail('bad', 'Check the city names (2 to 40 characters, no links).');
  return s;
}

function parseContact(v) {
  if (typeof v !== 'string') throw fail('bad', 'Add a contact handle.');
  var s = cleanText(v).replace(/^[=+\-\s]+/, '');
  var len = Array.from(s).length;
  if (len < 3 || len > 40) throw fail('bad', 'Your contact should be 3 to 40 characters.');
  if (BAD_TEXT.test(s)) throw fail('bad', 'No links in the contact, just a handle like @name.');
  return s;
}

function parseKey(k) {
  if (typeof k !== 'string' || !/^[a-f0-9]{32}$/.test(k)) throw fail('bad', 'Bad song.');
  return k;
}

function parsePid(v) {
  if (typeof v !== 'string' || !/^[a-f0-9]{12}$/.test(v)) throw fail('bad', 'Bad request.');
  return v;
}

function parseSide(o) {
  if (!o || typeof o !== 'object') throw fail('bad', 'Fill in both sides.');
  var age = 0;
  if (o.age !== undefined && o.age !== null && o.age !== '') {
    age = Number(o.age);
    if (!isFinite(age) || age !== Math.floor(age) || age < 18 || age > 99) throw fail('bad', 'Ages must be between 18 and 99.');
  }
  var sign = '';
  if (o.sign) {
    sign = String(o.sign).toLowerCase();
    if (SIGNS.indexOf(sign) === -1) throw fail('bad', 'Pick a star sign from the list.');
  }
  return { c: parseCountry(o.c), city: parseCity(o.city), age: age, sign: sign };
}

function parseEntry(e) {
  if (!e || typeof e !== 'object') throw fail('bad', 'Bad request.');
  if (e.adult !== true) throw fail('adult', 'Audio Twin is for people 18 and over.');
  var my = parseSide(e.my);
  var tw = parseSide(e.tw);
  if (my.c === tw.c) throw fail('bad', 'Your twin is always in another country.');
  var g = '';
  if (e.g !== undefined && e.g !== null && e.g !== '') g = parseKey(e.g);
  var t = [];
  if (e.t !== undefined && e.t !== null) {
    if (!Array.isArray(e.t) || e.t.length > MAX_SONGS) throw fail('bad', 'Add up to ' + MAX_SONGS + ' top songs.');
    e.t.forEach(function (k) { k = parseKey(k); if (t.indexOf(k) === -1) t.push(k); });
  }
  return { data: { my: my, tw: tw, g: g, t: t }, contact: parseContact(e.contact) };
}

function sha256hex(str) {
  var bytes = Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, str, Utilities.Charset.UTF_8);
  var hex = '';
  for (var i = 0; i < bytes.length; i++) {
    var b = bytes[i] < 0 ? bytes[i] + 256 : bytes[i];   // Apps Script returns signed bytes
    hex += (b < 16 ? '0' : '') + b.toString(16);
  }
  return hex;
}

function parseOwner(secret) {
  if (typeof secret !== 'string' || !/^[A-Za-z0-9_-]{43}$/.test(secret)) throw fail('bad', 'Bad request.');
  var h = sha256hex(secret);
  return { full: 'o' + h, short: h.slice(0, 32), pid: sha256hex('pid:' + h).slice(0, 12) };
}

/* ---------- cities: a forgiving comparison (Bengaluru = Bangalore, Osaka-shi = Osaka) ---------- */

var CITY_NOISE = { city: 1, shi: 1, ku: 1, district: 1, municipality: 1, metropolitan: 1, prefecture: 1, province: 1 };
var CITY_ALIAS = {
  bengaluru: 'bangalore', bangaluru: 'bangalore', bombay: 'mumbai', madras: 'chennai', calcutta: 'kolkata', newdelhi: 'delhi',
  gurgaon: 'gurugram', poona: 'pune', trivandrum: 'thiruvananthapuram', cochin: 'kochi', baroda: 'vadodara', banaras: 'varanasi',
  benares: 'varanasi', saigon: 'hochiminh', peking: 'beijing', canton: 'guangzhou', rangoon: 'yangon', constantinople: 'istanbul',
  munchen: 'munich', koln: 'cologne', wien: 'vienna', roma: 'rome', milano: 'milan', firenze: 'florence', napoli: 'naples',
  torino: 'turin', venezia: 'venice', praha: 'prague', warszawa: 'warsaw', lisboa: 'lisbon', moskva: 'moscow', kiev: 'kyiv',
  nyc: 'newyork', la: 'losangeles', sf: 'sanfrancisco', dc: 'washington', washingtondc: 'washington', kl: 'kualalumpur',
  cdmx: 'mexico', ciudaddemexico: 'mexico', stpetersburg: 'saintpetersburg', sanktpeterburg: 'saintpetersburg'
};

function normCity(s) {
  var x = String(s).toLowerCase();
  try { x = x.normalize('NFD'); } catch (e) { /* old runtime: keep as is */ }
  var plain = '';
  for (var i = 0; i < x.length; i++) {
    var c = x.charCodeAt(i);
    if (c >= 0x300 && c <= 0x36f) continue;   // combining accents
    plain += x.charAt(i);
  }
  var words = plain.split(/[^a-z0-9]+/).filter(function (w) { return w && !CITY_NOISE[w]; });
  var key = words.join('');
  if (!key) key = String(s).toLowerCase().replace(/\s+/g, '');   // non-Latin names are compared as typed
  return CITY_ALIAS.hasOwnProperty(key) ? CITY_ALIAS[key] : key;
}

function lev(a, b) {
  if (a === b) return 0;
  if (!a.length) return b.length;
  if (!b.length) return a.length;
  var prev = [], cur = [], i, j;
  for (j = 0; j <= b.length; j++) prev[j] = j;
  for (i = 1; i <= a.length; i++) {
    cur[0] = i;
    for (j = 1; j <= b.length; j++) {
      cur[j] = Math.min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (a.charAt(i - 1) === b.charAt(j - 1) ? 0 : 1));
    }
    var t = prev; prev = cur; cur = t;
  }
  return prev[b.length];
}

function cityClose(x, y) {
  if (!x || !y) return false;
  if (x === y) return true;
  var m = Math.max(x.length, y.length);
  var d = lev(x, y);
  return (m >= 5 && d <= 1) || (m >= 9 && d <= 2);
}

/* ---------- sheet helpers ---------- */

function setup() {
  ensureSheet();
  console.log('Ready. Now deploy as a web app (see README).');
}

function ensureSheet() {
  var ss = SpreadsheetApp.getActiveSpreadsheet();
  var sh = ss.getSheetByName(SHEET_NAME);
  if (!sh) {
    sh = ss.insertSheet(SHEET_NAME);
    sh.getRange('A:H').setNumberFormat('@');   // plain text: nothing is ever read as a formula or a number
    sh.getRange(1, 1, 1, COLS).setValues([['owner (hash)', 'pid', 'ts', 'hidden (type x to hide)', 'contact', 'data', 'confirmed', 'dismissed']]);
    sh.setFrozenRows(1);
  }
  return sh;
}

function ownerInfo(sh) {
  var last = sh.getLastRow();
  var info = { last: last, owners: [], blanks: [], used: 0 };
  if (last < 2) return info;
  var col = sh.getRange(2, 1, last - 1, 1).getValues();
  for (var i = 0; i < col.length; i++) {
    var v = String(col[i][0]);
    info.owners.push(v);
    if (v === '') info.blanks.push(i + 2); else info.used++;
  }
  return info;
}

function rowOf(info, ownerFull) {
  var i = info.owners.indexOf(ownerFull);
  return i === -1 ? 0 : i + 2;
}

function splitList(v) {
  var s = String(v || '');
  return s ? s.split(',') : [];
}

function readTable(sh) {
  var last = sh.getLastRow();
  var table = [];
  if (last < 2) return table;
  var cutoff = Date.now() - TTL_DAYS * 86400000;
  var rows = sh.getRange(2, 1, last - 1, COLS).getValues();
  for (var i = 0; i < rows.length; i++) {
    var r = rows[i];
    if (String(r[0]) === '' || String(r[3]) !== '') continue;   // blank or hidden
    var ts = Number(r[2]);
    if (!(ts > cutoff)) continue;                                 // expired
    var d;
    try { d = JSON.parse(String(r[5])); } catch (x) { continue; }
    if (!d || !d.my || !d.tw) continue;
    if (!Array.isArray(d.t)) d.t = [];
    if (typeof d.g !== 'string') d.g = '';
    d.my.n = normCity(d.my.city);
    d.tw.n = normCity(d.tw.city);
    table.push({ row: i + 2, owner: String(r[0]), pid: String(r[1]), ts: ts, contact: String(r[4]), d: d, conf: splitList(r[6]), dis: splitList(r[7]) });
  }
  return table;
}

function findByOwner(table, ownerFull) {
  for (var i = 0; i < table.length; i++) if (table[i].owner === ownerFull) return table[i];
  return null;
}

/* ---------- matching ---------- */

// Spotify says an Audio Twin is picked for each listener on their own and "may not be mutual": my twin can be you
// while your twin is somebody else. So two entries can fit each other in two separate ways, and either one is enough:
//   side 'a': a's twin card describes b (a's twin country is b's own country, then city, age, sign, gift song fit b)
//   side 'b': b's twin card describes a
// Both fitting is a bonus (a true two-way pair). A side that does not fit adds no clues and no crosses.
var KIND = { city: 'city', age: 'age', agec: 'age', sign: 'sign', gift: 'gift' };

function kindsOf(why) {
  var kinds = {};
  why.forEach(function (w) { kinds[KIND[w.split('_')[0]]] = 1; });
  return kinds;
}

function finding(x, y, side) {
  if (x.tw.c !== y.my.c) return null;
  var why = [], bad = [], pts = 0, hard = 0;
  if (cityClose(x.tw.n, y.my.n)) { why.push('city_' + side); pts += 3; } else bad.push('city_' + side);   // the card shows the NEAREST city, so a miss is soft
  if (x.tw.age && y.my.age) {
    var d = Math.abs(x.tw.age - y.my.age);
    if (d === 0) { why.push('age_' + side); pts += 2; }
    else if (d === 1) { why.push('agec_' + side); pts += 1; }   // a birthday in between can put two cards one year apart
    else { bad.push('age_' + side); hard++; }
  }
  if (x.tw.sign && y.my.sign) {
    if (x.tw.sign === y.my.sign) { why.push('sign_' + side); pts += 1; } else { bad.push('sign_' + side); hard++; }
  }
  if (x.g && y.t.indexOf(x.g) !== -1) { why.push('gift_' + side); pts += 3; }
  var kinds = kindsOf(why);
  var n = Object.keys(kinds).length;
  if (!(kinds.city || kinds.gift || (kinds.age && kinds.sign))) return null;   // a city or a song, or at least age and star sign together
  if (hard > 1 || (hard === 1 && n < 2)) return null;                          // age and sign both wrong, or one wrong with nothing else to go on
  return { why: why, bad: bad, pts: pts };
}

function compare(a, b) {
  var p = finding(a, b, 'a'), q = finding(b, a, 'b');
  if (!p && !q) return null;
  var why = (p ? p.why : []).concat(q ? q.why : []);
  var bad = (p ? p.bad : []).concat(q ? q.bad : []);
  var kinds = kindsOf(why), n = Object.keys(kinds).length;
  var solid = !!(kinds.city || kinds.gift);   // age and sign alone never rise above "possible"
  var tier = !solid ? 'possible' : (n >= 3 && !bad.length ? 'strong' : (n >= 2 && bad.length <= 1 ? 'good' : 'possible'));
  return { pts: (p ? p.pts : 0) + (q ? q.pts : 0), why: why, bad: bad, tier: tier };
}

function candidatesFor(me, table) {
  var list = [];
  table.forEach(function (b) {
    if (b.pid === me.pid || me.dis.indexOf(b.pid) !== -1 || b.dis.indexOf(me.pid) !== -1) return;
    var c = compare(me.d, b.d);
    if (!c) return;
    var sent = me.conf.indexOf(b.pid) !== -1;
    var incoming = b.conf.indexOf(me.pid) !== -1;
    var cand = { pid: b.pid, tier: c.tier, why: c.why, bad: c.bad, pts: c.pts, state: sent && incoming ? 'mutual' : (sent ? 'sent' : (incoming ? 'incoming' : 'new')) };
    if (cand.state === 'mutual') cand.contact = b.contact;
    list.push(cand);
  });
  var rank = { mutual: 0, incoming: 1, sent: 2, 'new': 3 };
  list.sort(function (x, y) { return rank[x.state] - rank[y.state] || y.pts - x.pts; });
  return list;
}

function publicCand(c) {
  var o = { pid: c.pid, tier: c.tier, why: c.why, bad: c.bad, state: c.state };
  if (c.contact) o.contact = c.contact;
  return o;
}

/* ---------- limits, locks, versions ---------- */

function isPaused() {
  return PropertiesService.getScriptProperties().getProperty('PAUSED') === '1';
}

function getVersion() {
  return PropertiesService.getScriptProperties().getProperty('VER') || '0';
}

function bumpVersion() {
  var p = PropertiesService.getScriptProperties();
  p.setProperty('VER', String((Number(p.getProperty('VER')) || 0) + 1));
}

function takeLock() {
  var lock = LockService.getScriptLock();
  try { lock.waitLock(8000); } catch (x) { throw fail('busy', 'Busy right now. Please try again in a moment.'); }
  return lock;
}

function saveLimit(owner) {
  var cache = CacheService.getScriptCache();
  if (cache.get('r:' + owner.short)) throw fail('limit', 'Slow down a little and try again in a few seconds.');
  var bucket = 'g:' + Math.floor(Date.now() / 60000);
  var n = Number(cache.get(bucket) || 0);
  if (n >= GLOBAL_SAVES_PER_MIN) throw fail('busy', 'Lots of people are joining right now. Try again in a minute.');
  cache.put(bucket, String(n + 1), 120);
  cache.put('r:' + owner.short, '1', OWNER_COOLDOWN_S);
}

function actionLimit(owner) {
  var cache = CacheService.getScriptCache();
  var key = 'a:' + owner.short + ':' + Math.floor(Date.now() / 21600000);
  var n = Number(cache.get(key) || 0);
  if (n >= ACTIONS_PER_WINDOW) throw fail('limit', 'That is enough for now. Please try again later.');
  cache.put(key, String(n + 1), 21600);
}

/* ---------- actions ---------- */

function save(req) {
  var owner = parseOwner(req.s);
  var entry = parseEntry(req.e);
  if (isPaused()) throw fail('paused', 'New entries are paused right now.');
  var lock = takeLock();
  try {
    saveLimit(owner);
    var sh = ensureSheet();
    var info = ownerInfo(sh);
    var row = rowOf(info, owner.full);
    var hidden = '', conf = '', dis = '';
    if (row) {
      var old = sh.getRange(row, 1, 1, COLS).getValues()[0];
      hidden = String(old[3]); conf = String(old[6]); dis = String(old[7]);   // editing never un-hides or forgets answers
    } else {
      if (info.used >= MAX_ROWS) throw fail('full', 'The finder is full right now. Please try again later.');
      row = info.blanks.length ? info.blanks[0] : info.last + 1;
    }
    sh.getRange(row, 1, 1, COLS).setValues([[owner.full, owner.pid, String(Date.now()), hidden, entry.contact, JSON.stringify(entry.data), conf, dis]]);
    bumpVersion();
  } finally {
    lock.releaseLock();
  }
  return { ok: true, pid: owner.pid };
}

function status(req) {
  var owner = parseOwner(req.s);
  var ver = getVersion();
  if (req.v !== undefined && String(req.v) === ver) return { ok: true, same: true, v: ver };   // nothing changed: cheap
  var sh = ensureSheet();
  if (!rowOf(ownerInfo(sh), owner.full)) return { ok: true, v: ver, me: null, cands: [], total: 0 };
  var table = readTable(sh);
  var me = findByOwner(table, owner.full);
  if (!me) return { ok: true, v: ver, me: null, cands: [], total: 0 };
  var cands = candidatesFor(me, table);
  // "now" lets the page count the days left from the server's clock, not from a phone that may be set wrong
  return { ok: true, v: ver, now: Date.now(), me: { pid: me.pid, ts: me.ts }, total: cands.length, cands: cands.slice(0, MAX_CANDS).map(publicCand) };
}

function act(req, kind) {
  var owner = parseOwner(req.s);
  var pid = parsePid(req.pid);
  var lock = takeLock();
  try {
    actionLimit(owner);
    var sh = ensureSheet();
    var table = readTable(sh);
    var me = findByOwner(table, owner.full);
    if (!me) throw fail('gone', 'Your entry is not active. Add it again first.');
    var cand = null;
    candidatesFor(me, table).forEach(function (c) { if (c.pid === pid) cand = c; });
    if (!cand) throw fail('gone', 'That match is no longer available.');
    var conf = me.conf.filter(function (p) { return p !== pid; });
    var dis = me.dis.filter(function (p) { return p !== pid; });
    if (kind === 'confirm') conf.push(pid); else dis.push(pid);
    sh.getRange(me.row, 7, 1, 2).setValues([[conf.slice(-MAX_LIST).join(','), dis.slice(-MAX_LIST).join(',')]]);
    bumpVersion();
    if (kind === 'dismiss') return { ok: true, state: 'dismissed' };
    var res = { ok: true, state: cand.state === 'incoming' || cand.state === 'mutual' ? 'mutual' : 'sent' };
    if (res.state === 'mutual') {
      table.forEach(function (b) { if (b.pid === pid) res.contact = b.contact; });
    }
    return res;
  } finally {
    lock.releaseLock();
  }
}

function del(req) {
  var owner = parseOwner(req.s);
  var lock = takeLock();
  var removed = 0;
  try {
    var sh = ensureSheet();
    var row = rowOf(ownerInfo(sh), owner.full);
    if (row) {
      sh.getRange(row, 1, 1, COLS).clearContent();
      removed = 1;
      bumpVersion();
    }
  } finally {
    lock.releaseLock();
  }
  return { ok: true, removed: removed };
}

function stats() {
  var cache = CacheService.getScriptCache();
  var hit = cache.get('stats');
  if (hit) return { ok: true, n: Number(hit) };
  var n = readTable(ensureSheet()).length;
  cache.put('stats', String(n), 300);
  return { ok: true, n: n };
}

/* ---------- owner tools: run these from the editor (the play button) ---------- */

function pauseSignups() { PropertiesService.getScriptProperties().setProperty('PAUSED', '1'); }
function resumeSignups() { PropertiesService.getScriptProperties().deleteProperty('PAUSED'); }

// Optional: add a daily time-driven trigger for this (Triggers > Add trigger).
function purgeExpired() {
  var lock = takeLock();
  try {
    var sh = ensureSheet();
    var last = sh.getLastRow();
    if (last < 2) return;
    var cutoff = Date.now() - TTL_DAYS * 86400000;
    var ts = sh.getRange(2, 3, last - 1, 1).getValues();
    for (var i = 0; i < ts.length; i++) {
      if (String(ts[i][0]) !== '' && Number(ts[i][0]) < cutoff) sh.getRange(i + 2, 1, 1, COLS).clearContent();
    }
    bumpVersion();
  } finally {
    lock.releaseLock();
  }
}
