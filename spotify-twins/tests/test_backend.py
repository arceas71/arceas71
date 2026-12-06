import json, os, subprocess, sys, urllib.request, secrets, base64, hashlib

HERE = os.path.dirname(os.path.abspath(__file__)) + '/'
GS = os.path.abspath(HERE + '../apps-script/Code.gs')
BASE = 'http://localhost:8797'

def post(body, raw=False, base=BASE):
    data = body if raw else json.dumps(body)
    req = urllib.request.Request(base + '/exec', data=data.encode(), method='POST', headers={'Content-Type': 'text/plain'})
    with urllib.request.urlopen(req) as r:
        return json.loads(r.read())
def ctl(path, base=BASE):
    with urllib.request.urlopen(base + path) as r:
        return json.loads(r.read())
def secret(): return base64.urlsafe_b64encode(secrets.token_bytes(32)).decode().rstrip('=')
def key(s): return hashlib.sha256(s.encode()).hexdigest()[:32]
def tick(sec=6, base=BASE): ctl('/__clock?add=%d' % (sec * 1000), base)

def side(c, city, age=None, sign=None):
    d = {'c': c, 'city': city}
    if age: d['age'] = age
    if sign: d['sign'] = sign
    return d
def entry(my, tw, g=None, t=None, contact='@me', adult=True):
    e = {'my': my, 'tw': tw, 'contact': contact, 'adult': adult}
    if g: e['g'] = key(g)
    if t is not None: e['t'] = [key(x) for x in t]
    return e
def save(s, e, base=BASE, wait=6):
    tick(wait, base)
    return post({'a': 'save', 's': s, 'e': e}, base=base)
def status(s, v=None):
    b = {'a': 'status', 's': s}
    if v is not None: b['v'] = v
    return post(b)
def confirm(s, pid): return post({'a': 'confirm', 's': s, 'pid': pid})
def dismiss(s, pid): return post({'a': 'dismiss', 's': s, 'pid': pid})
def pid_of(s): return status(s)['me']['pid']

fails = []
def check(name, cond, extra=''):
    print(('PASS ' if cond else 'FAIL ') + name + ('' if cond else '  -> ' + str(extra)[:300]))
    if not cond: fails.append(name)

def start(port, env=None):
    e = dict(os.environ); e.update(env or {})
    p = subprocess.Popen(['node', HERE + 'gas_server.js', GS, str(port)], stdout=subprocess.PIPE, env=e)
    p.stdout.readline()
    return p

srv = start(8797)
srv2 = start(8798, {'MAX_ROWS': '3'})
try:
    ctl('/__reset')
    bad = lambda r: r.get('ok') is False and r.get('e') == 'bad'
    A_my = side('IN', 'Chennai', 25, 'leo'); A_tw = side('JP', 'Osaka', 28, 'virgo')
    good = lambda **kw: entry(kw.get('my', A_my), kw.get('tw', A_tw), **{k: v for k, v in kw.items() if k not in ('my', 'tw')})
    SA = secret()

    # ---------- basics + validation ----------
    check('doGet health', json.loads(urllib.request.urlopen(BASE + '/exec').read())['ok'] is True)
    check('ping', post({'a': 'ping'})['ok'])
    check('rejects non-JSON', bad(post('nope', raw=True)))
    check('rejects array body', bad(post('[1]', raw=True)))
    check('rejects unknown action', bad(post({'a': 'drop'})))
    check('rejects huge body', bad(post({'a': 'status', 's': 'x' * 9000})))
    check('rejects bad secret', bad(post({'a': 'save', 's': 'short', 'e': good()})))
    r = save(SA, good(adult=False))
    check('needs the 18+ confirmation', r.get('e') == 'adult', r)
    check('age 17 rejected', bad(save(SA, entry(side('IN', 'Chennai', 17), A_tw))))
    check('age 100 rejected', bad(save(SA, entry(side('IN', 'Chennai', 100), A_tw))))
    check('age 25.5 rejected', bad(save(SA, entry(side('IN', 'Chennai', 25.5), A_tw))))
    check('bad sign rejected', bad(save(SA, entry(side('IN', 'Chennai', 25, 'dragon'), A_tw))))
    check('bad country rejected', bad(save(SA, entry(side('ZZ', 'Chennai'), A_tw))))
    check('lowercase country rejected', bad(save(SA, entry(side('in', 'Chennai'), A_tw))))
    check('same country on both sides rejected', bad(save(SA, entry(side('IN', 'Chennai'), side('IN', 'Delhi')))))
    check('empty city rejected', bad(save(SA, entry(side('IN', ' '), A_tw))))
    check('link as city rejected', bad(save(SA, entry(side('IN', 'http://evil.xyz'), A_tw))))
    check('email as city rejected', bad(save(SA, entry(side('IN', 'a@b'), A_tw))))
    check('link as contact rejected', bad(save(SA, good(contact='https://evil.xyz'))))
    check('www contact rejected', bad(save(SA, good(contact='www.evil.xyz'))))
    check('short contact rejected', bad(save(SA, good(contact='ab'))))
    check('6 top songs rejected', bad(save(SA, good(t=['a', 'b', 'c', 'd', 'e', 'f']))))
    check('bad song key rejected', bad(save(SA, {**good(), 'g': '../../etc'})))
    check('missing side rejected', bad(post({'a': 'save', 's': SA, 'e': {'my': A_my, 'contact': '@x', 'adult': True}})))
    check('nothing stored by bad requests', ctl('/__dump') == [], ctl('/__dump'))

    # ---------- the mirror match ----------
    B_my = side('JP', 'Osaka', 28, 'virgo'); B_tw = side('IN', 'Chennai', 25, 'leo')
    SB = secret()
    ea = good(g='gift-from-b', t=['a-top-1', 'gift-for-b'], contact='@arceas')
    eb = entry(B_my, B_tw, g='gift-for-b', t=['gift-from-b', 'b-top-2'], contact='ig:osaka_twin')
    check('save A', save(SA, ea)['ok'])
    check('save B', save(SB, eb)['ok'])
    ra, rb = status(SA), status(SB)
    check('A sees exactly one candidate', ra['ok'] and len(ra['cands']) == 1 and ra['total'] == 1, ra)
    c = ra['cands'][0]
    check('strong match with all clues', c['tier'] == 'strong' and set(c['why']) == {'city_a', 'city_b', 'age_a', 'age_b', 'sign_a', 'sign_b', 'gift_a', 'gift_b'} and c['bad'] == [], c)
    check('candidate has only safe fields', set(c) == {'pid', 'tier', 'why', 'bad', 'state'}, c)
    check('B sees A too (symmetric)', len(rb['cands']) == 1 and rb['cands'][0]['tier'] == 'strong' and rb['cands'][0]['pid'] == ra['me']['pid'])
    blob = json.dumps(ra) + json.dumps(rb)
    check('no raw details, contacts or secrets in responses', all(x not in blob for x in ['Osaka', 'Chennai', '@arceas', 'osaka_twin', SA, SB, 'virgo', 'leo']), blob[:200])
    check('no owner hash in responses', 'owner' not in blob and ctl('/__dump')[1][0] not in blob)
    dump = ctl('/__dump')
    check('owner stored as hash only', all(SA not in ''.join(r) for r in dump) and dump[1][0].startswith('o') and len(dump[1][0]) == 65)
    check('stats counts entries', post({'a': 'stats'})['n'] == 2)
    check('me is reported', ra['me'] is not None and len(ra['me']['pid']) == 12)
    check('status carries the server clock for the expiry countdown', ra.get('now') == ctl('/__clock')['clock'] and ra['me']['ts'] <= ra['now'], (ra.get('now'), ra['me']))

    # ---------- confirm flow and contact reveal ----------
    pa, pb = ra['me']['pid'], rb['me']['pid']
    r = confirm(SA, pb)
    check('A confirm -> sent, no contact', r.get('ok') and r['state'] == 'sent' and 'contact' not in r, r)
    check('A now sees sent', status(SA)['cands'][0]['state'] == 'sent')
    rb2 = status(SB)
    check('B sees incoming, still no contact', rb2['cands'][0]['state'] == 'incoming' and 'osaka' not in json.dumps(rb2).lower().replace('osaka_twin', '') and '@arceas' not in json.dumps(rb2), rb2)
    v1 = status(SB)['v']
    check('unchanged status is cheap', status(SB, v=v1) == {'ok': True, 'same': True, 'v': v1})
    r = confirm(SB, pa)
    check('B confirm -> mutual with A contact', r['state'] == 'mutual' and r['contact'] == '@arceas', r)
    ra3 = status(SA)
    check('A sees mutual + B contact', ra3['cands'][0]['state'] == 'mutual' and ra3['cands'][0]['contact'] == 'ig:osaka_twin', ra3)
    check('version moved after writes', status(SA, v=v1).get('same') is None)

    # ---------- the safety checks around confirm/dismiss ----------
    check('cannot confirm a random pid', confirm(SA, 'abcdef123456').get('e') == 'gone')
    check('cannot confirm with a bad pid format', bad(confirm(SA, 'zz')))
    check('cannot act without an entry', confirm(secret(), pb).get('e') == 'gone')
    check('dismiss of a stranger pid fails', dismiss(SA, 'abcdef123456').get('e') == 'gone')

    # ---------- who is (not) a candidate ----------
    ctl('/__reset')
    SA, SB = secret(), secret()
    save(SA, ea); save(SB, eb)
    def cands_for(e, label=None):
        s = secret(); save(s, e); return status(s)['cands']
    check('wrong country pair -> none', cands_for(entry(side('US', 'Austin'), side('DE', 'Berlin'))) == [])
    check('one country wrong -> none', cands_for(entry(side('JP', 'Osaka'), side('FR', 'Paris'))) == [])
    check('countries ok but cities differ -> none', cands_for(entry(side('JP', 'Kyoto'), side('IN', 'Kochi'))) == [])
    c = cands_for(entry(side('JP', 'Osaka'), side('IN', 'Chennai')))
    check('cities only -> possible', len(c) == 1 and c[0]['tier'] == 'possible', c)
    c = cands_for(entry(side('JP', 'Osaka', 29, 'virgo'), side('IN', 'Chennai', 25, 'leo')))
    check('one wrong age -> still listed with a mismatch', len(c) == 1 and 'age_b' in c[0]['bad'] or 'age_a' in c[0]['bad'], c)
    c = cands_for(entry(side('JP', 'Tokyo'), side('IN', 'Mumbai'), g='gift-for-b', t=['x']))
    check('gift alone (cities off) is not enough', c == [] or c[0]['tier'] == 'possible', c)
    c = cands_for(entry(side('JP', 'Tokyo'), side('IN', 'Mumbai'), g='a-top-1', t=['gift-from-b']))
    check('gift both ways links people even if cities were typed differently', len(c) == 1 and set(c[0]['why']) == {'gift_a', 'gift_b'}, c)

    # ---------- city comparison ----------
    ctl('/__reset')
    S1 = secret(); save(S1, entry(side('IN', 'Bengaluru'), side('JP', 'Osaka-shi')))
    def match_city(my_city, tw_city):
        s = secret(); save(s, entry(side('JP', tw_city), side('IN', my_city))); r = status(s)['cands']
        return bool(r) and 'city_a' in r[0]['why'] and 'city_b' in r[0]['why']
    check('Bangalore = Bengaluru, Osaka = Osaka-shi', match_city('Bangalore', 'Osaka'))
    check('case and accents ignored', match_city('BENGALURU', 'osaka'))
    ctl('/__reset')
    S1 = secret(); save(S1, entry(side('BR', 'São Paulo'), side('ES', 'Seville')))
    s = secret(); save(s, entry(side('ES', 'Sevilla'), side('BR', 'Sao Paulo')))
    c = status(s)['cands']
    check('Sao Paulo = Sao Paulo (accents), Seville = Sevilla (typo tolerance)', len(c) == 1 and set(c[0]['why']) == {'city_a', 'city_b'}, c)
    ctl('/__reset')
    S1 = secret(); save(S1, entry(side('IN', 'New Delhi'), side('US', 'Austin')))
    s = secret(); save(s, entry(side('US', 'Austin'), side('IN', 'Delhi')))
    check('New Delhi = Delhi', len(status(s)['cands']) == 1)
    ctl('/__reset')
    S1 = secret(); save(S1, entry(side('IN', 'Chennai'), side('US', 'Austin')))
    s = secret(); save(s, entry(side('US', 'Austin'), side('IN', 'Kochi')))
    c = status(s)['cands']
    check('one city fits, the other does not -> possible, with a mismatch flag',
          len(c) == 1 and c[0]['tier'] == 'possible' and c[0]['why'] == ['city_b'] and c[0]['bad'] == ['city_a'], c)

    # ---------- dismiss, delete, ownership ----------
    ctl('/__reset')
    SA, SB, SC = secret(), secret(), secret()
    save(SA, ea); save(SB, eb); save(SC, entry(B_my, B_tw, contact='@third'))
    pa, pb, pc = pid_of(SA), pid_of(SB), pid_of(SC)
    check('A sees B and C', {x['pid'] for x in status(SA)['cands']} == {pb, pc})
    check('dismiss works', dismiss(SA, pc)['state'] == 'dismissed')
    check('dismissed one is gone for A', {x['pid'] for x in status(SA)['cands']} == {pb})
    check('and A is gone for the one who was dismissed', {x['pid'] for x in status(SC)['cands']} == {pb} - {pb} or pa not in {x['pid'] for x in status(SC)['cands']})
    check('someone else cannot delete my entry', post({'a': 'del', 's': secret()})['removed'] == 0)
    check('still there', status(SA)['me'] is not None)
    tick()
    check('I can delete my entry', post({'a': 'del', 's': SB})['removed'] == 1)
    check('deleted entry vanishes for others', status(SA)['cands'] == [])
    check('deleted owner sees no entry', status(SB)['me'] is None)

    # ---------- editing ----------
    ctl('/__reset')
    SA, SB = secret(), secret()
    save(SA, ea); save(SB, eb); pa, pb = pid_of(SA), pid_of(SB)
    confirm(SA, pb)
    ea2 = {**ea, 'contact': '@new_handle'}
    save(SA, ea2)
    check('editing keeps one row per person', sum(1 for r in ctl('/__dump')[1:] if r[0]) == 2)
    check('editing keeps the earlier confirmation', status(SA)['cands'][0]['state'] == 'sent')
    confirm(SB, pa)
    check('edited contact is the one revealed', status(SB)['cands'][0]['contact'] == '@new_handle')
    ctl('/__hide?row=2')
    check('moderator hide removes the entry from matching', status(SB)['cands'] == [])
    save(SA, ea2)
    check('editing does not un-hide', status(SB)['cands'] == [])

    # ---------- limits and lifecycle ----------
    ctl('/__reset')
    s = secret(); save(s, ea)
    r = post({'a': 'save', 's': s, 'e': ea})
    check('per-person cooldown', r.get('e') == 'limit', r)
    tick(6)
    check('cooldown lifts', post({'a': 'save', 's': s, 'e': ea})['ok'])
    ctl('/__reset')
    ok = busy = 0
    for i in range(24):
        r = post({'a': 'save', 's': secret(), 'e': good(contact='@u%d' % i)})
        ok += r.get('ok') is True; busy += r.get('e') == 'busy'
    check('global per-minute cap (20)', ok == 20 and busy == 4, (ok, busy))
    tick(61)
    check('cap resets next minute', save(secret(), good())['ok'])

    ctl('/__reset')
    SA, SB = secret(), secret(); save(SA, ea); save(SB, eb); pb = pid_of(SB)
    n = 0
    for i in range(45):
        r = dismiss(SA, pb) if i % 2 else confirm(SA, pb)
        n += r.get('ok') is True
        if not r.get('ok') and r.get('e') != 'gone': break
    r = confirm(SA, pb)
    check('daily action limit is enforced', r.get('e') in ('limit', 'gone') and n <= 40, (n, r))

    ctl('/__reset')
    ctl('/__prop?k=PAUSED&v=1')
    SA = secret()
    check('pause blocks saves', save(SA, ea).get('e') == 'paused')
    ctl('/__prop?k=PAUSED&v=0'); save(SA, ea)
    check('resume works', status(SA)['me'] is not None)
    ctl('/__lock?fail=1')
    check('lock timeout -> busy', save(secret(), good()).get('e') == 'busy')
    ctl('/__lock?fail=0')
    check('status works during a lock outage', status(SA)['ok'])
    ctl('/__clock?add=%d' % (46 * 86400 * 1000))
    check('entries expire after 45 days', status(SA)['me'] is None)
    check('expired entries leave the stats', (ctl('/__clock?add=400000'), post({'a': 'stats'})['n'])[1] == 0)

    # ---------- text sanitising ----------
    ctl('/__reset')
    S7 = secret()
    r = save(S7, entry(side('IN', '=Chen‮nai<b>'), A_tw, contact='=+@h​andle'))
    row = ctl('/__dump')[1]
    check('sanitised entry saved', r['ok'], r)
    check('no angle brackets, bidi or zero-width stored', not any(c in row[5] + row[4] for c in '<>‮​'), row)
    check('leading formula characters stripped from contact, @ kept', row[4] == '@handle', row[4])

    # ---------- capacity ----------
    for _ in range(3): save(secret(), good(), base='http://localhost:8798')
    r = save(secret(), good(), base='http://localhost:8798')
    check('row cap refuses new people', r.get('e') == 'full', r)
finally:
    srv.terminate(); srv2.terminate()

print('\nFAILED:' if fails else '\nALL PASSED', fails or '')
sys.exit(1 if fails else 0)
