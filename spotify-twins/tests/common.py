"""Shared helpers for the browser tests: starts the Apps Script mock and a static server,
launches Chromium, and wires the page's network calls to the mocks."""
import json, os, re, subprocess, sys, time, unicodedata, urllib.parse, urllib.request, hashlib, secrets, base64, tempfile

HERE = os.path.dirname(os.path.abspath(__file__)) + '/'
SITE = os.path.abspath(HERE + '..')
GS = SITE + '/apps-script/Code.gs'
MOCK, WEB = 'http://localhost:8797', 'http://localhost:8801'
API = 'https://script.google.com/macros/s/TESTDEPLOY/exec'
OUT = os.environ.get('TWINS_OUT') or tempfile.mkdtemp(prefix='twins-shots-')
os.makedirs(OUT, exist_ok=True)

def cfg_js(poll_ms=600, poll_max=40):
    return "window.TWINS_CONFIG={API_URL:'%s',POLL_MS:%d,POLL_MAX:%d};" % (API, poll_ms, poll_max)

# ---------- song catalog (what the iTunes mock knows) ----------
CATALOG = [
    ('Blinding Lights', 'The Weeknd', 'US'), ('Blinding Lights (Radio Edit)', 'The Weeknd', 'US'),
    ('Starboy', 'The Weeknd', 'US'), ('Levitating', 'Dua Lipa', 'US'), ('Heat Waves', 'Glass Animals', 'US'),
    ('Espresso', 'Sabrina Carpenter', 'US'), ('Song Six', 'Some Artist', 'US'), ('Song Seven', 'Some Artist', 'US'),
    ('Kanave Kanave', 'Anirudh', 'IN'),
]

def norm(s):
    s = unicodedata.normalize('NFKD', s.lower())
    s = ''.join(c for c in s if not unicodedata.combining(c))
    s = re.sub(r'\(.*?\)|\[.*?\]', ' ', s)
    s = re.sub(r'\s-\s.*$', ' ', s)
    s = re.sub(r'\s(?:feat|ft)\.?\s.*$', ' ', s)
    return re.sub(r'[\W_]+', '', s)[:60]
def first_artist(a): return re.split(r',|&|\sx\s|\sfeat\.?\s|\sft\.?\s', a, flags=re.I)[0]
def song_key(title, artist):
    return hashlib.sha256((norm(title) + '|' + norm(first_artist(artist))).encode()).hexdigest()[:32]
KEY = {t: song_key(t, a) for t, a, _ in CATALOG}

# ---------- talking to the mock directly (seeding other people) ----------
def mock(path, body=None):
    req = urllib.request.Request(MOCK + path, data=body.encode() if body is not None else None,
                                 method='POST' if body is not None else 'GET', headers={'Content-Type': 'text/plain'})
    with urllib.request.urlopen(req) as r:
        return json.loads(r.read())
def api(body): return mock('/exec', json.dumps(body))
def new_secret(): return base64.urlsafe_b64encode(secrets.token_bytes(32)).decode().rstrip('=')
def tick(sec=6): mock('/__clock?add=%d' % (sec * 1000))
def side(c, city, age=None, sign=None):
    d = {'c': c, 'city': city}
    if age: d['age'] = age
    if sign: d['sign'] = sign
    return d
def seed(my, tw, contact, gift=None, tops=None):
    """Adds a person straight through the API. Returns (secret, pid)."""
    s = new_secret()
    e = {'adult': True, 'my': my, 'tw': tw, 'contact': contact}
    if gift: e['g'] = KEY[gift]
    if tops: e['t'] = [KEY[t] for t in tops]
    tick(6)
    r = api({'a': 'save', 's': s, 'e': e})
    assert r.get('ok'), r
    return s, r['pid']
def cands_of(secret): return api({'a': 'status', 's': secret}).get('cands', [])

# ---------- routes ----------
def jsonp(route, payload, status=200):
    """Answers like Apple's search: a script that calls ?callback=name(...). Without a callback it is plain JSON
    with no CORS header, which is how browsers see it from another website (so a plain fetch would be blocked)."""
    cb = re.search(r'callback=([\w$.]+)', route.request.url)
    body = json.dumps(payload)
    if cb: route.fulfill(status=status, content_type='text/javascript; charset=utf-8', body='%s(%s);' % (cb.group(1), body))
    else: route.fulfill(status=status, content_type='application/json', body=body)
def itunes(route):
    m = re.search(r'term=([^&]*)', route.request.url)
    term = urllib.parse.unquote(m.group(1)).lower()
    store = re.search(r'country=([A-Z]+)', route.request.url).group(1)
    res = [{'trackName': t, 'artistName': a, 'artworkUrl100': 'https://is1-ssl.mzstatic.com/image/thumb/x/100x100bb.jpg'}
           for t, a, s in CATALOG if s == store and (term in t.lower() or term in a.lower())]
    jsonp(route, {'resultCount': len(res), 'results': res})

def art(route):
    h = abs(hash(route.request.url)) % 360
    route.fulfill(status=200, content_type='image/svg+xml', body=(
        '<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1">'
        '<stop offset="0" stop-color="hsl(%d,35%%,38%%)"/><stop offset="1" stop-color="hsl(%d,40%%,18%%)"/></linearGradient></defs>'
        '<rect width="10" height="10" fill="url(#g)"/></svg>') % (h, (h + 60) % 360))

class Wire:
    """Forwards the page's Apps Script calls to the mock and remembers every request body."""
    def __init__(self): self.bodies, self.replies = [], []
    def __call__(self, route):
        body = route.request.post_data or ''
        try: self.bodies.append(json.loads(body))
        except Exception: self.bodies.append({'raw': body})
        reply = mock('/exec', body)
        self.replies.append(reply)
        route.fulfill(status=200, content_type='application/json', headers={'access-control-allow-origin': '*'}, body=json.dumps(reply))
    def of(self, action): return [b for b in self.bodies if isinstance(b, dict) and b.get('a') == action]

def wire_context(ctx, wire=None, cfg=None):
    ctx.route(WEB + '/config.js', lambda r: r.fulfill(status=200, content_type='text/javascript', body=cfg or cfg_js()))
    ctx.route(API, wire or Wire())
    ctx.route('https://itunes.apple.com/**', itunes)
    ctx.route('https://**.mzstatic.com/**', art)
    ctx.add_init_script("window.__csp=[];document.addEventListener('securitypolicyviolation',e=>window.__csp.push(e.violatedDirective+' '+e.blockedURI));")
    return ctx

# ---------- page helpers shared by the browser tests ----------
def pick(page, box, term, expect, idx=0):
    page.fill('#' + box, term)
    page.wait_for_function(
        "a => { const o = document.querySelector('#' + a[0] + '-list .opt .t'); return !!o && o.textContent.toLowerCase().includes(a[1].toLowerCase()); }",
        arg=[box, expect])
    page.locator('#%s-list .opt' % box).nth(idx).click()
def titles(page, mount): return page.locator('#%s .song .t' % mount).all_inner_texts()
def tiers(page): return page.locator('#cands .cand .tier').all_inner_texts()
def active(page): return page.evaluate("document.activeElement ? (document.activeElement.id || document.activeElement.tagName) : ''")
def idle(page): page.wait_for_function("() => !document.getElementById('go').disabled")
def opt_disabled(page, sel, val):
    return page.evaluate("([s, v]) => document.querySelector(s + ' option[value=\"' + v + '\"]').disabled", [sel, val])
def fill_form(page, tw=('JP', 'Osaka', '27', 'gemini'), my=('IN', 'Mumbai', '25', 'leo'), contact='@arceas_test'):
    page.select_option('#twCc', tw[0]); page.fill('#twCity', tw[1]); page.fill('#twAge', tw[2]); page.select_option('#twSign', tw[3])
    page.select_option('#myCc', my[0]); page.fill('#myCity', my[1]); page.fill('#myAge', my[2]); page.select_option('#mySign', my[3])
    page.fill('#contact', contact); page.check('#adult')

# ---------- running things ----------
fails = []
def check(name, cond, extra=''):
    print(('PASS ' if cond else 'FAIL ') + name + ('' if cond else '  -> ' + str(extra)[:300]))
    sys.stdout.flush()
    if not cond: fails.append(name)

class Servers:
    def __enter__(self):
        self.procs = [subprocess.Popen(['node', HERE + 'gas_server.js', GS, '8797'], stdout=subprocess.PIPE),
                      subprocess.Popen(['python3', '-m', 'http.server', '8801', '--directory', SITE], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)]
        self.procs[0].stdout.readline()
        time.sleep(0.8)
        mock('/__reset')
        return self
    def __exit__(self, *a):
        for p in self.procs: p.terminate()

def launch(p):
    path = os.environ.get('CHROME_PATH')
    try:
        if path: return p.chromium.launch(executable_path=path, args=['--no-sandbox'])
        return p.chromium.launch(args=['--no-sandbox'])
    except Exception:
        return p.chromium.launch(executable_path='/usr/bin/google-chrome', args=['--no-sandbox'])

def finish():
    print('\nFAILED:' if fails else '\nALL PASSED', fails or '')
    sys.exit(1 if fails else 0)
