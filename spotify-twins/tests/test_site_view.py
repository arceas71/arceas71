"""Layout, accessibility and looks: desktop columns, keyboard-only use, labels, contrast, reduced motion, screenshots.
Run: python3 tests/test_site_view.py   (screenshots go to $TWINS_OUT or a temp folder)"""
import re
from common import *
from playwright.sync_api import sync_playwright

def lum(h):
    h = h.lstrip('#'); h = ''.join(c * 2 for c in h) if len(h) == 3 else h
    c = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    c = [x / 12.92 if x <= .03928 else ((x + .055) / 1.055) ** 2.4 for x in c]
    return .2126 * c[0] + .7152 * c[1] + .0722 * c[2]
def ratio(a, b):
    la, lb = sorted([lum(a), lum(b)], reverse=True)
    return (la + .05) / (lb + .05)

with Servers(), sync_playwright() as p:
    b = launch(p)
    def new_ctx(w, h, scale=1, cfg=None, **kw):
        return wire_context(b.new_context(viewport={'width': w, 'height': h}, device_scale_factor=scale, locale='en-IN', **kw), None, cfg)

    seed(side('JP', 'Osaka', 27, 'gemini'), side('IN', 'Mumbai', 25, 'leo'), '@bob_osaka', gift='Levitating', tops=['Starboy', 'Heat Waves'])
    seed(side('JP', 'Osaka-shi'), side('IN', 'Pune', 25), '@cara_jp')
    seed(side('JP', 'Kyoto'), side('IN', 'Mumbai'), '@eve_kyoto')

    # ---------- desktop ----------
    d = new_ctx(1280, 900, cfg=cfg_js(60000)).new_page()
    errs = []; d.on('pageerror', lambda e: errs.append(str(e)))
    d.goto(WEB + '/index.html'); d.wait_for_timeout(300)
    check('desktop: the empty panel shows beside the form', d.locator('#empty').is_visible() and d.locator('#results').is_hidden())
    d.screenshot(path=OUT + '/desktop-empty.png')
    fill_form(d)
    pick(d, 'giftSearch', 'star', 'Starboy')
    for t, e in [('blind', 'Blinding'), ('levit', 'Levitating'), ('espresso', 'Espresso')]: pick(d, 'topSearch', t, e)
    d.click('#go'); d.wait_for_selector('#cands .cand'); idle(d); d.wait_for_timeout(1000)
    rect = d.evaluate("(() => { const r = document.getElementById('results').getBoundingClientRect(); return [r.top, r.bottom, window.innerHeight, window.scrollY]; })()")
    check('desktop: submitting from the bottom of the form leaves the results already in view', 0 <= rect[0] < rect[2] - 100, rect)
    d.evaluate('window.scrollTo(0, 0)'); d.wait_for_timeout(250)
    form_box, res_box = d.locator('.layout > .panel').first.bounding_box(), d.locator('#results').bounding_box()
    check('desktop: results sit in a second column, level with the top of the form', res_box['x'] > form_box['x'] + form_box['width'] - 2 and abs(res_box['y'] - form_box['y']) < 4, (form_box, res_box))
    check('desktop: no horizontal overflow', d.evaluate('document.documentElement.scrollWidth <= window.innerWidth'))
    d.evaluate('window.scrollTo(0, 700)'); d.wait_for_timeout(200)
    top = d.evaluate("document.getElementById('side').getBoundingClientRect().top")
    check('desktop: the results stay in view while the form scrolls', 0 <= top <= 24, top)
    check('desktop: a tall results column scrolls by itself, never off-screen', d.evaluate("(() => { const s = document.getElementById('side'); return s.getBoundingClientRect().bottom <= window.innerHeight + 1; })()"))
    d.evaluate('window.scrollTo(0, 0)'); d.wait_for_timeout(200)
    d.screenshot(path=OUT + '/desktop-results.png')

    # ---------- keyboard only ----------
    k = new_ctx(390, 844, cfg=cfg_js(60000)).new_page(); k.goto(WEB + '/index.html')
    k.keyboard.press('Tab')
    check('keyboard: the first Tab stop is a visible skip link', k.evaluate("document.activeElement.className") == 'skip' and k.evaluate("document.activeElement.getBoundingClientRect().left") >= 0)
    k.keyboard.press('Enter')
    check('keyboard: the skip link jumps to the main content', k.evaluate('location.hash') == '#main')
    k.keyboard.press('Tab')
    check('keyboard: next stop is the first form field', active(k) == 'twCc', active(k))
    k.select_option('#twCc', 'JP'); k.fill('#twCity', 'Osaka'); k.fill('#myCity', 'Mumbai'); k.check('#adult'); k.fill('#contact', '@kbd_user')
    k.focus('#contact'); k.keyboard.press('Enter')
    k.wait_for_selector('#results:not([hidden])'); idle(k)
    check('keyboard: Enter in the last text box submits, focus moves to the results', active(k) == 'results' or k.evaluate("document.getElementById('results').contains(document.activeElement)"), active(k))
    k.keyboard.press('Tab')
    check('keyboard: Tab from the results reaches Refresh', active(k) == 'refresh', active(k))
    k.keyboard.press('Tab'); k.keyboard.press('Tab')
    out = k.evaluate("(() => { const s = getComputedStyle(document.activeElement); return [s.outlineStyle, parseFloat(s.outlineWidth)]; })()")
    check('keyboard: focused buttons get a visible outline', out[0] != 'none' and out[1] >= 2, out)

    # ---------- labels, structure, ids ----------
    r = k.evaluate("""() => {
      const bad = [];
      document.querySelectorAll('input, select, textarea').forEach(e => { if (e.type === 'hidden') return; const ok = (e.labels && e.labels.length) || e.getAttribute('aria-label') || e.getAttribute('aria-labelledby'); if (!ok) bad.push('unlabelled ' + (e.id || e.tagName)); });
      document.querySelectorAll('button').forEach(e => { if (!(e.textContent.trim() || e.getAttribute('aria-label'))) bad.push('nameless button ' + (e.id || e.className)); });
      document.querySelectorAll('img').forEach(e => { if (!e.hasAttribute('alt')) bad.push('img without alt'); });
      const ids = {}; document.querySelectorAll('[id]').forEach(e => { ids[e.id] = (ids[e.id] || 0) + 1; });
      Object.keys(ids).forEach(i => { if (ids[i] > 1) bad.push('duplicate id ' + i); });
      document.querySelectorAll('[aria-controls],[aria-labelledby],[aria-describedby]').forEach(e => ['aria-controls', 'aria-labelledby', 'aria-describedby'].forEach(a => { const v = e.getAttribute(a); if (v && !document.getElementById(v)) bad.push('dangling ' + a + ' ' + v); }));
      return { bad, h1: document.querySelectorAll('h1').length, lang: document.documentElement.lang, main: !!document.querySelector('main'), banner: !!document.querySelector('header'), footer: !!document.querySelector('footer') };
    }""")
    check('a11y: every field and button has a name, ids are unique, ARIA targets exist', not r['bad'], r['bad'])
    check('a11y: one h1, lang, header, main and footer landmarks', r['h1'] == 1 and r['lang'] == 'en' and r['main'] and r['banner'] and r['footer'], r)
    check('a11y: live regions announce results and messages', k.get_attribute('#msg', 'aria-live') == 'polite' and k.get_attribute('#bigText', 'aria-live') == 'polite')

    # ---------- contrast, read from the real stylesheet ----------
    css = open(SITE + '/style.css').read()
    var = lambda n: re.search(r'--%s:\s*(#[0-9a-fA-F]{3,6})' % n, css).group(1)
    bgs = {'page': var('bg'), 'card': var('card'), 'inner card': var('card2'), 'input': '#070707'}
    for name in ('fg', 'dim', 'faint', 'acc', 'err'):
        for bn, bc in bgs.items():
            if name == 'acc' and bn == 'input': continue
            check('contrast >= 4.5: %s text on %s (%.1f)' % (name, bn, ratio(var(name), bc)), ratio(var(name), bc) >= 4.5, ratio(var(name), bc))
    check('contrast >= 4.5: black on the green buttons (%.1f)' % ratio('#000000', var('acc')), ratio('#000000', var('acc')) >= 4.5)
    check('contrast >= 4.5: setup banner text', ratio('#f1d98a', '#1a1505') >= 4.5)

    # ---------- reduced motion ----------
    rm = new_ctx(390, 844, cfg=cfg_js(60000), reduced_motion='reduce').new_page(); rm.goto(WEB + '/index.html')
    fill_form(rm); rm.click('#go'); rm.wait_for_selector('#cands .cand'); idle(rm)
    check('reduced motion: no animations or transitions run', rm.evaluate("[document.querySelector('.hero'), document.querySelector('.cand'), document.querySelector('.pulse'), document.getElementById('go')].every(e => getComputedStyle(e).animationName === 'none' && parseFloat(getComputedStyle(e).transitionDuration) === 0)"))

    # ---------- screenshots of the in-between states ----------
    m = new_ctx(390, 760, scale=2, cfg=cfg_js(60000)).new_page(); m.goto(WEB + '/index.html')
    m.fill('#topSearch', 'blind'); m.wait_for_function("() => document.querySelectorAll('#topSearch-list .opt .t').length > 0"); m.wait_for_timeout(1000)
    m.screenshot(path=OUT + '/mobile-suggestions.png')
    m.keyboard.press('Escape')
    fill_form(m, tw=('FR', 'Lyon', '31', 'virgo')); m.click('#go'); m.wait_for_selector('#results:not([hidden])'); idle(m); m.wait_for_timeout(1500)
    m.screenshot(path=OUT + '/mobile-nomatch.png')
    check('no unexpected page errors', not errs, errs)
    b.close()
print('screenshots:', OUT)
finish()
