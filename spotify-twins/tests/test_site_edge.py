"""Edge cases for the page: hostile or broken server replies, bad storage, outages, setup mistakes, framing, many matches.
Run: python3 tests/test_site_edge.py"""
import json, re
from common import *
from playwright.sync_api import sync_playwright

def country_codes(src, start):
    i = src.index(start)
    j = src.index(').split', i)
    return re.findall(r"\b[A-Z]{2}\b", src[i:j])
check('the page and the server accept exactly the same countries',
      country_codes(open(SITE + '/util.js').read(), 'U.COUNTRIES') == country_codes(open(GS).read(), 'var COUNTRIES') and len(country_codes(open(GS).read(), 'var COUNTRIES')) > 230)

EVIL = {'ok': True, 'v': '<b>1</b>', 'now': 'x', 'me': {'pid': 'abcdefabcdef', 'ts': '<img>'}, 'total': 99999999, 'cands': [
    {'pid': '<img src=x onerror=__xss=1>', 'tier': 'strong', 'state': 'new', 'why': ['city_a'], 'bad': []},
    {'pid': 'aaaaaaaaaaaa', 'tier': '<script>', 'state': 'new', 'why': [], 'bad': []},
    {'pid': 'bbbbbbbbbbbb', 'tier': 'strong', 'state': 'mutual', 'why': ['city_a', '<img src=x onerror=__xss=1>', 'city_a', 'constructor'],
     'bad': ['age_a', 'gift_a'], 'contact': 'http://evil.example/phish'},
    {'pid': 'cccccccccccc', 'tier': 'good', 'state': 'mutual', 'why': ['gift_b'], 'bad': [], 'contact': '<img src=x onerror=__xss=1>'},
    {'pid': 'dddddddddddd', 'tier': 'possible', 'state': 'new', 'why': ['sign_a'], 'bad': [], 'contact': '@leak'},
    'garbage', None, 5, [1], {'pid': 'eeeeeeeeeeee'}]}

def fixed(body, status):
    return lambda route: reply(route, body, status)

def reply(route, obj, status=200):
    if isinstance(obj, str): route.fulfill(status=status, content_type='text/html', body=obj)
    else: route.fulfill(status=status, content_type='application/json', headers={'access-control-allow-origin': '*'}, body=json.dumps(obj))

with Servers(), sync_playwright() as p:
    b = launch(p)
    def new_ctx(w=390, h=844, cfg=None, wire=None, **kw):
        c = b.new_context(viewport={'width': w, 'height': h}, locale='en-IN', **kw)
        return wire_context(c, wire, cfg)

    # ---------- the server lies: hostile replies ----------
    replies = {'save': {'ok': True, 'pid': 'aaaaaaaaaaaa'}, 'status': EVIL, 'stats': {'ok': True, 'n': 'lots'}}
    hctx = new_ctx()
    hctx.add_init_script("window.__xss = undefined;")
    hctx.route(API, lambda r: reply(r, replies.get(json.loads(r.request.post_data or '{}').get('a'), {'ok': False})))
    h = hctx.new_page()
    h.goto(WEB + '/index.html')
    fill_form(h); h.click('#go'); h.wait_for_selector('#cands .cand'); idle(h)
    check('hostile: only well-formed candidates survive', tiers(h) == ['Strong match', 'Good match', 'Possible match'], tiers(h))
    check('hostile: nothing ran, nothing was injected', h.evaluate('window.__xss') is None and h.locator('#cands img, #cands script, #results a').count() == 0)
    text = h.inner_text('#results')
    check('hostile: link-like contact is blanked, odd codes dropped', 'evil.example' not in text and 'They did not leave a contact' in text and h.locator('#cands .cand').nth(0).locator('.clues li').count() == 2, text[:300])
    check('hostile: tags in a contact show as plain text only', 'img src=x onerror=__xss=1' in h.locator('#cands .cand').nth(1).inner_text())
    check('hostile: contact of a non-mutual card is never shown', '@leak' not in text)
    check('hostile: absurd totals are capped', h.inner_text('#big') == '9999' and 'best 3 of 9999' in h.inner_text('#notice'), h.inner_text('#notice'))
    check('hostile: junk counter is ignored', h.locator('#joined').is_hidden())
    replies['save'] = {'ok': False, 'e': '<script>' * 9, 'm': '<img src=x onerror=__xss=1> Boom'}
    h.click('#go'); idle(h)
    check('hostile: error text is shown as text', 'Boom' in h.inner_text('#msg') and '<' not in h.inner_text('#msg') and h.locator('#msg img').count() == 0 and h.evaluate('window.__xss') is None, h.inner_text('#msg'))
    for body, status, label in [('<html>Bad gateway</html>', 502, 'an HTML error page'), ([1, 2], 200, 'a JSON array'), ('', 200, 'an empty reply')]:
        h.route(API, fixed(body, status))
        h.click('#go'); idle(h)
        check('hostile: %s gives a plain error message' % label, h.inner_text('#msg') in ("Couldn't reach the server. Try again.", 'Something went wrong.'), h.inner_text('#msg'))
    h.close(); hctx.close()

    # ---------- bad or hostile saved data in this browser ----------
    good_secret = 'A' * 43
    for label, value in [('not JSON', '{nope'), ('wrong secret length', json.dumps({'secret': 'short'})), ('same country both sides', json.dumps({
            'secret': good_secret, 'my': {'c': 'IN', 'city': 'Mumbai'}, 'tw': {'c': 'IN', 'city': 'Pune'}, 'contact': '@abc'})),
            ('array', '[1,2,3]')]:
        sctx = new_ctx()
        sctx.add_init_script("localStorage.setItem('audiotwin.v1', %s);" % json.dumps(value))
        s = sctx.new_page(); errs = []
        s.on('pageerror', lambda e: errs.append(str(e)))
        s.goto(WEB + '/index.html'); s.wait_for_timeout(300)
        check('bad storage (%s): clean empty form, no errors' % label, s.locator('#results').is_hidden() and s.input_value('#twCity') == '' and not errs, errs)
        sctx.close()
    evil_save = {'secret': good_secret, 'my': {'c': 'IN', 'city': '<img src=x onerror=__xss=1>', 'age': 25, 'sign': 'leo'}, 'tw': {'c': 'JP', 'city': 'Osaka', 'age': 'x', 'sign': 'nope'},
                 'contact': '@a1b2', 'gift': {'t': '<b>x</b>', 'a': 'y', 'art': 'https://evil.example/x.png'}, 'tops': [{'t': 't' * 500, 'a': 'a'}, 7, None]}
    sctx = new_ctx(); sctx.add_init_script("window.__xss = undefined; localStorage.setItem('audiotwin.v1', %s);" % json.dumps(json.dumps(evil_save)))
    s = sctx.new_page(); s.goto(WEB + '/index.html'); s.wait_for_selector('#results:not([hidden])')
    check('hostile storage: cleaned, filled in, nothing injected', s.input_value('#myCity') == 'img src=x onerror=__xss=1' and s.input_value('#twAge') == '' and s.input_value('#twSign') == '' and s.locator('img[src*="evil"]').count() == 0 and s.evaluate('window.__xss') is None, s.input_value('#myCity'))
    check('hostile storage: an entry the server does not know says so', 'not listed' in s.inner_text('#bigText'), s.inner_text('#bigText'))
    sctx.close()

    # ---------- setup mistakes: the page refuses to talk to the wrong place ----------
    seen = []
    for url, ok in [('PASTE_YOUR_WEB_APP_URL_HERE', False), ('http://script.google.com/macros/s/AKfycbx123/exec', False),
                    ('https://script.google.com.evil.example/macros/s/AKfycbx123/exec', False), ('https://evil.example/?https://script.google.com/macros/s/AKfycbx/exec', False),
                    ('https://script.google.com/macros/s/AKfycbx_12-3/dev', False), ('https://script.google.com/macros/s/AKfycbx_12-3/exec', True),
                    ('https://script.google.com/a/macros/example.org/s/AKfycbx_12-3/exec', True)]:
        uctx = new_ctx(cfg="window.TWINS_CONFIG={API_URL:%s};" % json.dumps(url))
        uctx.route('https://script.google.com/**', lambda r: (seen.append(r.request.url), r.abort()))
        u = uctx.new_page(); u.on('request', lambda r: seen.append(r.url)); u.goto(WEB + '/index.html'); u.wait_for_timeout(250)
        check('API url accepted only when it is a real Apps Script /exec: %s' % url[:60], u.locator('#setup').is_visible() == (not ok), url)
        if not ok:
            fill_form(u); u.click('#go'); idle(u)
            check('  and saving then explains the setup step', 'Setup needed' in u.inner_text('#msg'), u.inner_text('#msg'))
            check('  without even trying to reach it', u.evaluate('window.__csp.length') == 0, u.evaluate('window.__csp'))
        uctx.close()
    check('  and no request went to a wrong host', not any('evil' in x for x in seen), [x for x in seen if 'evil' in x])

    # ---------- outages, pauses, the iTunes search being down ----------
    wire = Wire()
    octx = new_ctx(cfg=cfg_js(400), wire=wire)
    o = octx.new_page(); o.goto(WEB + '/index.html')
    fill_form(o); o.click('#go'); o.wait_for_selector('#results:not([hidden])'); idle(o)
    check('outage: working before the outage', 'not listed' not in o.inner_text('#bigText') and o.locator('#pulse.off').count() == 0)
    octx.route(API, lambda r: r.abort())
    o.wait_for_function("() => /reach the server|offline/i.test(document.getElementById('status').textContent)", timeout=8000)
    o.wait_for_function("() => document.getElementById('pulse').classList.contains('off')", timeout=8000)
    check('outage: error shown in the status line and polling gives up after three tries', True)
    octx.route(API, wire)
    o.click('#refresh'); o.wait_for_function("() => !/reach the server/i.test(document.getElementById('status').textContent) && !document.getElementById('pulse').classList.contains('off')", timeout=8000)
    check('outage: Refresh brings it back and restarts polling', True)
    mock('/__prop?k=PAUSED&v=1'); tick(6)
    o.click('#go'); idle(o)
    check('server pause is explained to the user', 'paused' in o.inner_text('#msg').lower(), o.inner_text('#msg'))
    mock('/__prop?k=PAUSED&v=0')
    octx.close()
    xctx = new_ctx()
    xctx.route('https://itunes.apple.com/**', lambda r: r.abort())
    x = xctx.new_page(); x.goto(WEB + '/index.html')
    x.fill('#giftSearch', 'star'); x.wait_for_selector('#giftSearch-list .opt[aria-disabled="true"]:not(:has-text("Searching"))')
    check('iTunes down: says so and points to add-by-hand', "isn't reachable" in x.inner_text('#giftSearch-list') and x.get_attribute('#giftSearch', 'aria-expanded') == 'true')
    x.locator('#giftMount button', has_text="Can't find it").click(); x.fill('#giftSearch-mt', 'Starboy'); x.fill('#giftSearch-ma', 'The Weeknd'); x.keyboard.press('Enter')
    check('iTunes down: a song can still be added by hand', titles(x, 'giftMount') == ['Starboy'])
    xctx.close()

    # ---------- the match disappears while I am deciding ----------
    gctx = new_ctx(cfg=cfg_js(60000))
    g = gctx.new_page(); g.goto(WEB + '/index.html')
    gb_s, gb_pid = seed(side('JP', 'Osaka', 27), side('IN', 'Mumbai', 25), '@gone_soon')
    fill_form(g); g.click('#go'); g.wait_for_selector('#cands .cand'); idle(g)
    g.get_by_role('button', name="Yes, that's them").click()
    api({'a': 'del', 's': gb_s})
    g.get_by_role('button', name='Yes, share').click()
    g.wait_for_function("() => /no longer available/.test(document.getElementById('status').textContent) && !document.querySelector('#cands .cand')", timeout=8000)
    check('vanished match: the card goes and the reason stays on screen', 'err' in g.get_attribute('#status', 'class') and 'No matches yet' in g.inner_text('#bigText'), g.inner_text('#status'))
    check('vanished match: focus lands somewhere sensible', active(g) in ('results', 'refresh', 'invite', 'removeMe', 'go'), active(g))
    gctx.close()

    # ---------- lots of matches ----------
    mctx = new_ctx(cfg=cfg_js(60000))
    m = mctx.new_page(); m.goto(WEB + '/index.html')
    for i in range(22): seed(side('JP', 'Osaka'), side('IN', 'Mumbai'), '@crowd%d' % i)
    fill_form(m); m.click('#go'); m.wait_for_selector('#cands .cand'); idle(m)
    check('22 matches: the best 20 are listed and the rest are counted', m.locator('#cands .cand').count() == 20 and m.inner_text('#big') == '22' and 'best 20 of 22' in m.inner_text('#notice'), m.inner_text('#notice'))
    mctx.close()

    # ---------- song search: Apple's script runs in a sandboxed frame, never in the page ----------
    sctx = new_ctx()
    seen_s, failed_s = [], []
    s = sctx.new_page(); s.on('request', lambda r: seen_s.append(r.url)); s.on('requestfailed', lambda r: failed_s.append(r.url)); s.goto(WEB + '/index.html')
    csp = s.get_attribute('meta[http-equiv="Content-Security-Policy"]', 'content')
    check('page CSP: Apple is not allowed as a script or connect source, only our own frame', 'itunes' not in csp and "frame-src 'self'" in csp and "script-src 'self';" in csp, csp)
    check('no search frame exists until someone searches', s.locator('iframe').count() == 0)
    s.evaluate("var x=document.createElement('script');x.src='https://itunes.apple.com/search?term=x&callback=alert';document.head.appendChild(x)")
    blocked = s.evaluate("fetch('https://itunes.apple.com/search?term=x').then(() => 'sent').catch(() => 'blocked')")
    s.wait_for_timeout(250)
    v = s.evaluate('window.__csp')
    check('the page itself cannot load Apple script or fetch from Apple (CSP blocks both)', blocked == 'blocked' and any(x.startswith('script-src') and 'itunes.apple.com' in x for x in v) and any(x.startswith('connect-src') for x in v), (blocked, v))
    check('  and the page got nothing from Apple (the attempts failed before any answer)', all(u in failed_s for u in seen_s if 'itunes.apple.com' in u), [u for u in seen_s if 'itunes' in u and u not in failed_s])
    s.fill('#giftSearch', 'star'); s.wait_for_selector('#giftSearch-list .opt .t')
    fr = [f for f in s.frames if f.url.endswith('search-frame.html')]
    check('searching creates exactly one hidden frame', s.locator('iframe').count() == 1 and len(fr) == 1 and s.get_attribute('iframe', 'aria-hidden') == 'true')
    sb = s.get_attribute('iframe', 'sandbox')
    check('the frame is sandboxed with scripts only (no same-origin, no forms, no popups)', sb == 'allow-scripts', sb)
    leak = fr[0].evaluate("(() => { try { return 'LEAK ' + parent.document.title; } catch (e) { return 'blocked ' + e.name; } })()")
    store = fr[0].evaluate("(() => { try { localStorage.getItem('audiotwin.v1'); return 'LEAK'; } catch (e) { return 'blocked ' + e.name; } })()")
    check('code inside the frame cannot read the page or its storage', leak.startswith('blocked') and store.startswith('blocked'), (leak, store))
    s.fill('#topSearch', 'levit'); s.wait_for_selector('#topSearch-list .opt .t')
    check('both pickers share the one frame', s.locator('iframe').count() == 1)
    sctx.close()

    # a page cannot pretend to be the frame; and a hostile answer is cleaned
    held, seen_h = [], []
    hctx2 = new_ctx()
    hctx2.route('https://itunes.apple.com/**', lambda r: held.append(r))
    h2 = hctx2.new_page(); h2.on('request', lambda r: seen_h.append(r.url)); h2.goto(WEB + '/index.html')
    h2.fill('#giftSearch', 'star')
    for _ in range(40):
        if held: break
        h2.wait_for_timeout(100)
    check('search request is waiting at Apple', len(held) == 1 and 'callback=cb1' in held[0].request.url and 'country=US' in held[0].request.url, [r.request.url for r in held])
    h2.evaluate("for (let i = 1; i <= 5; i++) window.postMessage({t: 'r', id: i, list: [{trackName: 'Spoofed', artistName: 'Nobody'}]}, '*')")
    h2.wait_for_timeout(300)
    check('an answer posted by the page itself (not the frame) is ignored', 'Spoofed' not in h2.inner_text('#giftSearch-list') and 'Searching' in h2.inner_text('#giftSearch-list'), h2.inner_text('#giftSearch-list'))
    evil = {'results': [
        {'trackName': '<img src=x onerror=__xss=1>', 'artistName': 'A' * 500, 'artworkUrl100': 'https://evil.example/pixel.png'},
        {'trackName': 'Fine Song', 'artistName': 'Fine Artist', 'artworkUrl100': 'https://is1-ssl.mzstatic.com/image/thumb/ok/100x100bb.jpg'},
        {'trackName': 123, 'artistName': 'Num'}, None, 'str', [], {'trackName': 'No Artist'},
        {'trackName': 'Js', 'artistName': 'javascript:alert(1)', 'artworkUrl100': 'javascript:alert(2)'}] +
        [{'trackName': 'Extra %d' % i, 'artistName': 'Filler'} for i in range(30)]}
    jsonp(held[0], evil)
    h2.wait_for_selector('#giftSearch-list .opt .t')
    names = h2.locator('#giftSearch-list .opt .t').all_inner_texts()
    arts = h2.locator('#giftSearch-list .opt img').evaluate_all('els => els.map(e => e.getAttribute("src") || "")')
    check('hostile results: at most six, junk entries dropped, tags are plain text', len(names) == 6 and names[0] == 'img src=x onerror=__xss=1' and 'Fine Song' in names and '123' not in names and h2.evaluate('window.__xss') is None, names)
    check('hostile results: artist trimmed, only Apple image hosts are used for artwork', max(len(a) for a in h2.locator('#giftSearch-list .opt .a').all_inner_texts()) <= 120 and all(a == '' or '.mzstatic.com/' in a for a in arts) and not any('evil.example' in u for u in seen_h), (arts, [u for u in seen_h if 'evil' in u]))
    hctx2.close()

    # the helper page opened on its own does nothing
    dctx2 = new_ctx(); seen_d = []
    d2 = dctx2.new_page(); d2.on('request', lambda r: seen_d.append(r.url)); d2.goto(WEB + '/search-frame.html')
    d2.evaluate("window.postMessage({t: 'q', id: 1, term: 'x', store: 'US'}, '*')"); d2.wait_for_timeout(400)
    check('search-frame.html opened directly makes no request to Apple', not any('itunes.apple.com' in u for u in seen_d), seen_d)
    dctx2.close()

    # ---------- framing ----------
    fctx = new_ctx()
    f = fctx.new_page(); f.set_content('<iframe id=f src="%s/index.html" width=400 height=300></iframe>' % WEB); f.wait_for_timeout(800)
    fr = f.frame_locator('#f')
    check('framed copy refuses to run and offers its own tab', 'own tab' in fr.locator('a').inner_text() and fr.locator('form').count() == 0)
    fctx.close(); b.close()
finish()
