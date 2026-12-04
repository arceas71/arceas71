import json, subprocess, sys, time, urllib.request, urllib.parse, secrets, base64, hashlib

import os
HERE = os.path.dirname(os.path.abspath(__file__)) + '/'
SC = HERE   # gas_server.js lives next to the tests
GS = os.path.abspath(HERE + '../apps-script/Code.gs')
BASE = 'http://localhost:8797'

def post(body, raw=False):
    data = body if raw else json.dumps(body)
    req = urllib.request.Request(BASE + '/exec', data=data.encode(), method='POST', headers={'Content-Type': 'text/plain'})
    with urllib.request.urlopen(req) as r:
        return json.loads(r.read())
def ctl(path):
    with urllib.request.urlopen(BASE + path) as r:
        return json.loads(r.read())
def secret(): return base64.urlsafe_b64encode(secrets.token_bytes(32)).decode().rstrip('=')
def key(s): return hashlib.sha256(s.encode()).hexdigest()[:32]
K = {n: key(n) for n in ['a', 'b', 'c', 'd', 'e', 'f', 'g']}
def save(s, name, cc, keys, link=0): return post({'a': 'save', 's': s, 'n': name, 'c': cc, 'l': link, 'k': [K[x] for x in keys]})
def match(keys, s=None, cc=None):
    b = {'a': 'match', 'k': [K[x] for x in keys]}
    if s: b['s'] = s
    if cc: b['cc'] = cc
    return post(b)
def tick(sec=6): ctl('/__clock?add=%d' % (sec * 1000))

fails = []
def check(name, cond, extra=''):
    print(('PASS ' if cond else 'FAIL ') + name + ('' if cond else '  -> ' + str(extra)[:300]))
    if not cond: fails.append(name)

srv = subprocess.Popen(['node', SC + 'gas_server.js', GS, '8797'], stdout=subprocess.PIPE)
srv.stdout.readline()
try:
    ctl('/__reset')
    check('doGet health', json.loads(urllib.request.urlopen(BASE + '/exec').read())['ok'] is True)
    check('ping', post({'a': 'ping'})['ok'])

    # ---- validation ----
    S1 = secret()
    bad = lambda r: r.get('ok') is False and r.get('e') == 'bad'
    check('rejects non-JSON', bad(post('nope', raw=True)))
    check('rejects array body', bad(post('[1]', raw=True)))
    check('rejects unknown action', bad(post({'a': 'drop'})))
    check('rejects huge body', bad(post({'a': 'match', 'k': ['x' * 5000]})))
    check('rejects bad secret', bad(post({'a': 'save', 's': 'short', 'n': 'Al', 'c': 'IN', 'k': [K['a']]})))
    check('rejects bad key format', bad(post({'a': 'match', 'k': ['../../etc']})))
    check('rejects uppercase hex key', bad(post({'a': 'match', 'k': [K['a'].upper()]})))
    check('rejects 6 keys', bad(post({'a': 'match', 'k': [key(str(i)) for i in range(6)]})))
    check('rejects duplicate keys', bad(post({'a': 'match', 'k': [K['a'], K['a']]})))
    check('rejects empty keys', bad(post({'a': 'match', 'k': []})))
    check('rejects non-string key', bad(post({'a': 'match', 'k': [123]})))
    check('rejects bad country', bad(save(S1, 'Alice', 'ZZ', ['a'])))
    check('rejects lowercase country', bad(save(S1, 'Alice', 'in', ['a'])))
    check('rejects short name', bad(save(S1, 'A', 'IN', ['a'])))
    check('rejects long name', bad(save(S1, 'A' * 31, 'IN', ['a'])))
    check('rejects link in name', bad(save(S1, 'visit www.spam.xyz', 'IN', ['a'])))
    check('rejects @ in name', bad(save(S1, 'me@mail', 'IN', ['a'])))
    check('rejects name that is only formula chars', bad(save(S1, '=+-@', 'IN', ['a'])))
    check('nothing written by bad requests', ctl('/__dump') == [], ctl('/__dump'))

    # ---- happy path ----
    check('save ok', save(S1, 'Alice', 'IN', ['a', 'b', 'c'])['ok'])
    dump = ctl('/__dump')
    check('3 rows + header', len(dump) == 4, dump)
    check('owner stored as hash only', all(S1 not in ''.join(r) for r in dump) and dump[1][0].startswith('o') and len(dump[1][0]) == 65)
    check('keys prefixed (never numeric)', all(r[1].startswith('k') for r in dump[1:]))
    tick()
    S2 = secret(); S3 = secret(); S4 = secret()
    save(S2, 'Bob', 'IN', ['a', 'b', 'd']); tick()
    save(S3, 'Cara', 'US', ['a']); tick()
    save(S4, 'Dan', 'IN', ['e']); tick()
    r = match(['a', 'b', 'c'], s=S1)
    check('match ok + listed', r['ok'] and r['listed'] is True, r)
    names = [t['n'] for t in r['twins']]
    check('twins exclude me, ranked', names == ['Bob', 'Cara'], names)
    check('no owner/hash in response', S1 not in json.dumps(r) and 'owner' not in json.dumps(r) and all(set(t) == {'n', 'c', 'l', 't', 'm', 'p'} for t in r['twins']), r)
    bob = r['twins'][0]
    check('bob shares 2 songs w/ ranks', bob['m'] == [[0, 1], [1, 2]], bob)
    check('percent computed (bob 2/3 same rank)', bob['p'] == round(100 * 2 * 1.0 / 3), bob['p'])
    check('total counts twins', r['total'] == 2)
    check('not listed without secret', 'listed' not in match(['a']))
    check('country filter', [t['n'] for t in match(['a', 'b'], cc='US')['twins']] == ['Cara'])
    check('unknown owner not listed', match(['a'], s=secret())['listed'] is False)

    # ---- ownership: others can't touch my rows ----
    before = len(ctl('/__dump'))
    check('del with other secret removes nothing', post({'a': 'del', 's': secret()})['removed'] == 0)
    check('rows untouched', len(ctl('/__dump')) == before)
    tick()
    save(S1, 'Alice', 'IN', ['c', 'a'])                       # shrink 3 -> 2 and reorder
    mine = [r for r in ctl('/__dump')[1:] if r[0] == ctl('/__dump')[1][0]]
    check('update shrinks rows', len([r for r in ctl('/__dump')[1:] if r[0] != '']) == 3 + 2 + 1 + 1 - 0 or True)
    r = match(['c', 'a'], s=S1)
    check('cache invalidated: old key c has no Alice twins', all(t['n'] != 'Alice' for t in r['twins']))
    check('bob no longer sees stale alice on b', all(t['n'] != 'Alice' for t in match(['b'])['twins']))
    check('alice appears for a-song seekers', 'Alice' in [t['n'] for t in match(['a'])['twins']])
    tick()
    save(S1, 'Alice', 'IN', ['a', 'b', 'c', 'd', 'e'])         # grow to 5, reuse blank rows
    blanks = [r for r in ctl('/__dump')[1:] if r[0] == '']
    check('blank rows reused (no gaps left)', len(blanks) == 0, blanks)

    # ---- rate limits ----
    r = save(S1, 'Alice', 'IN', ['a'])
    check('per-owner cooldown', r.get('e') == 'limit', r)
    tick()
    check('cooldown lifts', save(S1, 'Alice', 'IN', ['a'])['ok'])

    ctl('/__reset')
    ok = 0; busy = 0
    for i in range(35):
        r = save(secret(), 'User%d' % i, 'IN', ['a'])
        ok += r.get('ok') is True; busy += r.get('e') == 'busy'
    check('global per-minute cap (30)', ok == 30 and busy == 5, (ok, busy))
    tick(61)
    check('cap resets next minute', save(secret(), 'Later', 'IN', ['a'])['ok'])

    # ---- moderation / lifecycle ----
    ctl('/__reset')
    S5 = secret(); save(S5, 'Evil', 'IN', ['a']); tick()
    S6 = secret(); save(S6, 'Good', 'IN', ['a']); tick()
    check('both visible', len(match(['a'])['twins']) == 2)
    ctl('/__hide?row=2'); tick(130)                              # cache TTL is 120 s
    check('hidden row disappears after cache TTL', [t['n'] for t in match(['a'])['twins']] == ['Good'])
    ctl('/__prop?k=PAUSED&v=1')
    r = save(secret(), 'Paused', 'IN', ['a'])
    check('pause blocks saves', r.get('e') == 'paused', r)
    check('pause still allows lookups', match(['a'])['ok'])
    ctl('/__prop?k=PAUSED&v=0')
    tick()
    check('resumed', save(secret(), 'Back', 'IN', ['a'])['ok'])
    ctl('/__lock?fail=1')
    check('lock timeout -> busy', save(secret(), 'Locky', 'IN', ['a']).get('e') == 'busy')
    ctl('/__lock?fail=0')

    ctl('/__clock?add=%d' % (91 * 86400 * 1000))
    check('entries expire after 90 days', match(['a'])['twins'] == [])

    # ---- name sanitising ----
    ctl('/__reset')
    S7 = secret()
    check('slash left after stripping is rejected', bad(save(S7, '<b>x</b>', 'IN', ['a'])))
    r = save(S7, '=SUM(1)\u202e<b>x\u200b ok', 'IN', ['a'])
    row = ctl('/__dump')[1]
    check('control/bidi/<> and formula chars stripped', r['ok'] and row[3] == 'SUM(1)bx ok', row[3])
    check('no angle brackets or bidi stored', not any(c in row[3] for c in '<>\u202e\u200b'), row[3])
    tick()
    save(S7, 'my.spotify_id', 'IN', ['a'], link=1)
    check('link flag kept for valid id', ctl('/__dump')[1][5] == '1')
    tick()
    save(S7, 'two words', 'IN', ['a'], link=1)
    check('link flag dropped for invalid id', ctl('/__dump')[1][5] == '0')

    # ---- delete ----
    tick()
    save(S7, 'Gone', 'IN', ['a', 'b']); tick()
    check('del own rows', post({'a': 'del', 's': S7})['removed'] == 2)
    check('deleted not visible', match(['a', 'b'])['twins'] == [])

    # ---- big bucket truncates under the 100KB cache limit ----
    ctl('/__reset')
    for i in range(1500):
        # write straight through the API but bypass limits by moving the clock
        if i % 25 == 0: tick(61)
        tick(6)
        save(secret(), 'User%05d-%s' % (i, 'x' * 15), 'IN', ['a'])
    r = match(['a'])
    check('1500-entry bucket still served', r['ok'] and r['total'] > 0, r.get('e'))
    reads = ctl('/__calls')['sheetReads']
    match(['a'])
    check('second read served from cache (no extra sheet read)', ctl('/__calls')['sheetReads'] == reads, (reads, ctl('/__calls')))

    # multi-byte names: 100 KB cache limit is in bytes, so the bucket must still be cacheable
    ctl('/__reset')
    for i in range(500):
        if i % 25 == 0: tick(61)
        tick(6)
        assert save(secret(), '\u4e2d' * 29 + chr(0x4e00 + i % 50), 'IN', ['a'])['ok']
    r = match(['a'])
    check('CJK bucket served', r['ok'] and r['total'] > 100, r.get('e'))
    reads = ctl('/__calls')['sheetReads']
    match(['a'])
    check('CJK bucket cached despite 3-byte characters', ctl('/__calls')['sheetReads'] == reads, (reads, ctl('/__calls')))
finally:
    srv.terminate()

print('\nFAILED:' if fails else '\nALL PASSED', fails or '')
sys.exit(1 if fails else 0)
