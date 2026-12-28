"""Checks the draft reader (Bubble 2.6) end to end on an emulator.

2.6: the reasons under the picks, the player's good brawler second, and the
orange light on the bubble while a draft is read (pictures 05_read, 08a_you).

Android's screen-share question, the capture, the read loop and the board in
the panel. There is no game here: the test build's backdrop screen
(FilmBackdropActivity) shows a draft screenshot, the core module's fixture
with the player names scrambled, and the screen is set to that screenshot's
own size so the capture is the picture. Results in out/result.txt.
"""
import json, os, re, subprocess, time, urllib.request
from xml.etree import ElementTree as ET

PKG = 'net.brawlzone.bubble.test'
APP = 'net.brawlzone.bubble'
SVC = f'{PKG}/{APP}.BubbleService'
BACK = f'{PKG}/{APP}.FilmBackdropActivity'
OUT = 'out'
HERE = 'deploy/app-footage'
T0 = time.time()
RESULTS = []

RICO, EDGAR, EMZ, LUMI, MORTIS, SHADE, FROGS = 16000004, 16000043, 16000030, 16000091, 16000011, 16000086, 16000111
LILY, SPIKE, BROCK, HANK, MICO, PIERCE, PEARL, GROM = 16000081, 16000005, 16000003, 16000069, 16000075, 16000099, 16000072, 16000048
# The game's draft screen since late 2026, from a Pixel 10a, names scrambled, padded to this screen's shape.
# Diamond, Gem Grab on Undermine: our rows Mortis, Shade, Thunder Frogs; bans Rico, Edgar, Emz / Emz, Lumi, Edgar.
DIAMOND = {RICO, EDGAR, EMZ, LUMI, MORTIS, SHADE, FROGS}
# Mythic, Knockout on Goldarm Gulch: Lily, Spike, Brock; their Rico; bans Hank, Edgar, Mico / Pierce, Pearl, Grom.
MYTHIC = {LILY, SPIKE, BROCK, RICO, HANK, EDGAR, MICO, PIERCE, PEARL, GROM}
# The Ranked maps as the panel sends them.
MAPS = json.dumps([
    {'mode': 'knockout', 'maps': ['Out in the Open', 'Flaring Phoenix', 'New Horizons', 'Goldarm Gulch']},
    {'mode': 'bounty', 'maps': ['Hideout', 'Dry Season', 'Shooting Star', 'Layer Cake']},
    {'mode': 'brawlBall', 'maps': ['Center Stage', 'Sneaky Fields', 'Triple Dribble', 'Pinball Dreams']},
    {'mode': 'gemGrab', 'maps': ['Gem Fort', 'Hard Rock Mine', 'Double Swoosh', 'Undermine']},
    {'mode': 'heist', 'maps': ['Hot Potato', 'Bridge Too Far', 'Kaboom Canyon', 'Safe Zone']},
    {'mode': 'hotZone', 'maps': ['Dueling Beetles', 'Open Business', 'Ring of Fire', 'Parallel Plays']},
], separators=(',', ':'))


def adb(*a, raw=False, t=60):
    r = subprocess.run(['adb', *a], capture_output=True, timeout=t)
    return r.stdout if raw else r.stdout.decode('utf-8', 'replace')


def sh(cmd, t=60):
    return adb('shell', cmd, t=t)


def say(*a):
    print(time.strftime('%H:%M:%S'), round(time.time() - T0), *a, flush=True)


def result(name, ok, detail=''):
    RESULTS.append(f"{'PASS' if ok else 'FAIL'} {name} {detail}".strip())
    say('RESULT', RESULTS[-1])


def shot(name):
    png = adb('exec-out', 'screencap', '-p', raw=True)
    if len(png) > 2000:
        open(f'{OUT}/{name}.png', 'wb').write(png)
    say('shot', name, len(png))


def nodes():
    for _ in range(3):
        sh('rm -f /sdcard/u.xml')
        try:
            sh('uiautomator dump /sdcard/u.xml >/dev/null 2>&1', t=25)
        except subprocess.TimeoutExpired:
            continue
        x = adb('exec-out', 'cat', '/sdcard/u.xml')
        try:
            return list(ET.fromstring(x[x.index('<?xml'):] if '<?xml' in x else x).iter('node'))
        except Exception:
            time.sleep(1)
    return []


def texts(name):
    ns = nodes()
    lines = [f"{n.get('class')} | {n.get('resource-id')} | {n.get('text')} | {n.get('content-desc')} | {n.get('bounds')}" for n in ns]
    open(f'{OUT}/{name}.txt', 'w').write('\n'.join(lines))
    return ns


def centre(n):
    a, b, c, d = map(int, re.findall(r'-?\d+', n.get('bounds')))
    return (a + c) // 2, (b + d) // 2


def tap_node(n, wait=1.8):
    x, y = centre(n)
    sh(f'input tap {x} {y}')
    time.sleep(wait)


def find(ns, *words, cls=None):
    for w in words:
        for n in ns:
            if cls and n.get('class') != cls:
                continue
            label = ((n.get('text') or '') + ' ' + (n.get('content-desc') or '')).strip().lower()
            if label == w.lower() or (len(w) > 6 and w.lower() in label):
                return n
    return None


def put(local, path):
    name = os.path.basename(path)
    adb('push', local, f'/data/local/tmp/{name}', t=120)
    out = sh(f'chmod 644 /data/local/tmp/{name}; run-as {PKG} mkdir -p {os.path.dirname(path)}; run-as {PKG} cp /data/local/tmp/{name} {path} && echo in')
    say('put', path, out.strip()[-20:])


def prefs(name, body):
    xml = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n" + body + '\n</map>\n'
    open(f'{name}.xml', 'w').write(xml)
    put(f'{name}.xml', f'shared_prefs/{name}.xml')


def payloads():
    log = adb('logcat', '-d', '-v', 'time', '-s', 'BrawlZoneReader:*', t=60)
    out = []
    for line in log.splitlines():
        m = re.search(r'payload (\{.*\})\s*$', line)
        if m:
            try:
                out.append(json.loads(m.group(1)))
            except Exception:
                pass
    return out


def wait_payload(test, limit):
    end = time.time() + limit
    while time.time() < end:
        for p in reversed(payloads()):
            if test(p):
                return p
        time.sleep(3)
    ps = payloads()
    return None if not ps else {'last': ps[-1]}


def service_types():
    d = sh(f'dumpsys activity services {PKG}', t=60)
    m = re.findall(r'(?:foregroundServiceType|types)=\S+', d)
    return ' '.join(sorted(set(m)))[:300]


# ------------------------------------------------------------------ setup
adb('wait-for-device', t=120)
say(adb('install', '-r', '-g', 'bubble-test.apk', t=180).strip())
sh('settings put system firebase.test.lab true')
sh(f'appops set {PKG} SYSTEM_ALERT_WINDOW allow')
sh(f'pm grant {PKG} android.permission.POST_NOTIFICATIONS')
sh('settings put global stay_on_while_plugged_in 3; input keyevent 82; svc power stayon true')
sh('settings put secure immersive_mode_confirmations confirmed')
sh('cmd uimode night yes')
# Play updating Play Services mid-run kills every app that uses it.
say(sh('pm disable-user --user 0 com.android.vending').strip())
adb('logcat', '-c')

# ------------------------------------------------------------------ the app's new pages (2.5)
sh('settings put system accelerometer_rotation 0; settings put system user_rotation 0')
# The emulator's own "System isn't responding" box once covered two pages.
sh('settings put global hide_error_dialogs 1')
time.sleep(3)
put(f'{HERE}/maps-mythic.json', 'files/maps-mythic-en.json')
# Forty made-up Ranked games of nobody: one brawler and one map lose, one enemy wins.
GUIDE = json.load(open(f'{HERE}/maps-mythic.json'))
IDS = [b['id'] for b in GUIDE['brawlers']]

# 2.6: the brawler the player wins with ("You win 7 of 10") is one close to the best pick on Undermine with no
# enemy in yet (the Diamond board below). The bar takes the site's numbers when it reaches it (it did on 2026-12-24),
# and those differ from Outdraft's: the same question the app asks (Shade is the player's own row), and the lowest
# of the first six within three points of the best, so it is seen moving up beside it.
OD = json.load(open(f'{HERE}/outdraft-mythic.json'))
UNDER = next(m for m in OD['maps'] if m['k'] == 'Undermine')
GONE = {RICO, EDGAR, EMZ, LUMI, MORTIS, SHADE, FROGS}
OPEN = sorted(((r, i) for i, r in zip(UNDER['pool'], UNDER['rate']) if i not in GONE), reverse=True)
GOOD = next((i for r, i in OPEN[3:] if r >= OPEN[0][0] - 30 and r >= 500), OPEN[1][1])
try:
    import urllib.request
    q = f'map=Undermine&rank=mythic&allies={MORTIS},{FROGS}&bans={RICO},{EDGAR},{EMZ},{LUMI}&n=60'
    req = urllib.request.Request(f'https://brawlzone.net/api/v1/draft-suggest?{q}', headers={'User-Agent': 'BrawlZoneBubble'})
    SITE = [(p['total'], p['brawlerId']) for p in json.load(urllib.request.urlopen(req, timeout=20))['picks'] if p['brawlerId'] not in GONE][:6]
    near = [i for t, i in SITE[1:] if t >= SITE[0][0] - 0.03 and t >= 0.5]
    if near:
        GOOD = near[-1]
    say('site picks', SITE, 'brawler they win with from them:', bool(near))
except Exception as e:
    say('site not reached for the brawler they win with:', e)
OTHER = next(i for i in IDS[5:] if i != GOOD and i not in GONE)

# 40 Ranked games: one brawler that loses (the report's problem), and GOOD and OTHER that win two of three.
games = []
now = time.time() - 3600
for i in range(40):
    bad = i % 4 == 0
    at = time.strftime('%Y%m%dT%H%M%S.000Z', time.gmtime(now - i * 7200))
    games.append({'t': at, 'kind': 'R', 'win': (i % 12 == 0) if bad else i % 3 != 0, 'm': GUIDE['maps'][0]['m'], 'mk': GUIDE['maps'][0 if bad else 1 + i % 5]['k'], 's': 95, 'vt': None,
                  'mine': [{'b': IDS[4] if bad else (GOOD if i % 2 else OTHER), 'r': 5, 'k': 1, 'd': 3, 'dm': 9000, 'you': 1}, {'b': IDS[8], 'r': 5}, {'b': IDS[9], 'r': 5}],
                  'foes': [{'b': IDS[12 if bad else 13 + i % 7], 'r': 5}, {'b': IDS[21 + i % 5], 'r': 5}, {'b': IDS[27 + i % 5], 'r': 5}]})
json.dump(games, open('g.json', 'w'))
json.dump({'brawlers': {str(b['id']): {'n': b['n'], 'i': b['i']} for b in GUIDE['brawlers']}}, open('n.json', 'w'))
put('g.json', 'files/battles/00000.json')
put('n.json', 'files/battles/names-en.json')
prefs('brawlzone-account', '<string name="tag">00000</string>')
mine = [g for g in games if g['mine'][0]['b'] == GOOD]
say('brawler they win with', GOOD, sum(1 for g in mine if g['win']), 'of', len(mine), '; open here, best first', OPEN[:7])

# A roster of nobody with everyone at Power 11.
json.dump({'tag': '00000', 'p': [b['id'] for b in OD['brawlers']], 'f': []}, open('roster.json', 'w'))
put('roster.json', 'files/roster.json')
sh(f'am start-foreground-service -n {SVC}')
time.sleep(6)
for name, act, page in (('10_maps', 'MapsActivity', 'maps'), ('11_reader', 'ReaderActivity', 'reader'), ('12_stuck', 'StuckActivity', 'stuck'), ('13_supporter', 'SupporterActivity', 'supporter')):
    taps = page == 'maps'
    # Android lets an app open its own page only while it is in front.
    sh(f'am start -W -n {PKG}/{APP}.MainActivity', t=60)
    time.sleep(5)
    shot(name + '_before')
    say(sh(f"am startservice -n {SVC} -a {APP}.TEST_MAPS --es page {page}").strip()[-200:])
    time.sleep(6)
    shot(name)
    ns = texts(name)
    result(f'{act} opened', act in sh('dumpsys activity activities | grep -i topResumed'), '')
    if taps:
        m = find(ns, 'Undermine', 'New Horizons', 'Out In The Open')
        if m is not None:
            tap_node(m, wait=4)
            shot(name + '_open')
    if act == 'ReaderActivity':
        time.sleep(9)
        shot(name + '_demo')
    if page in ('maps', 'stuck', 'supporter'):
        time.sleep(8)
        a = ' '.join(str(n.get('text')) for n in texts(name + '_still'))
        shot(name + '_still')
        sh('input swipe 540 1700 540 500 900')
        time.sleep(4)
        shot(name + '_down')
        b = ' '.join(str(n.get('text')) for n in texts(name + '_moved'))
        # The Supporter page never stands still long enough for its texts: its pictures are looked at.
        if page != 'supporter':
            result(f'{act} scrolls', a != b, b[:160])
    if page == 'stuck':
        result('report names a problem', 'You lose' in a or 'You lose' in b, a[:300])

# Stopped whole, so the switches written below are read afresh.
sh('input keyevent 3')
sh(f'am force-stop {PKG}')
time.sleep(3)

# The screen at the screenshot's size: 1560x720 in landscape, at the same dp size as before.
sh('wm size 720x1560; wm density 280')
sh('settings put system accelerometer_rotation 0; settings put system user_rotation 1')
time.sleep(3)
say('screen', sh('wm size').strip().replace('\n', ' '), sh('wm density').strip().replace('\n', ' '))

put(f'{HERE}/draft-rows.png', 'files/backdrop.png')
prefs('brawlzone-reader', '<boolean name="on" value="true" /><string name="rank">mythic</string>')
# 2.5: the map guide and Outdraft's numbers, as the phone keeps them (the site refuses the emulator).
put(f'{HERE}/maps-mythic.json', 'files/maps-mythic-en.json')
put(f'{HERE}/outdraft-mythic.json', 'files/outdraft-mythic-en.json')

sh(f'am start -W -n {BACK}', t=60)
time.sleep(3)
shot('01_backdrop')

# ------------------------------------------------------------------ the question
sh(f'am start-foreground-service -n {SVC}')
time.sleep(7)
shot('02_explain')
ns = texts('02_explain')
go = find(ns, 'Continue')
result('explanation shown first', go is not None)
if go is not None:
    tap_node(go, wait=3)
shot('03_android')
ns = texts('03_android')
# Android 14: one app or the entire screen. The entire screen, as on Android 10-13.
spin = next((n for n in ns if n.get('class') == 'android.widget.Spinner'), None)
if spin is not None:
    tap_node(spin, wait=2)
    ns = texts('03b_options')
    whole = find(ns, 'Entire screen', 'Share entire screen', 'entire screen')
    if whole is not None:
        tap_node(whole, wait=2)
    ns = texts('03c_chosen')
    shot('03c_chosen')
start = find(ns, 'Start', 'Share screen', 'Start now', 'Start recording')
result('Android asked to share the screen', start is not None)
if start is not None:
    tap_node(start, wait=4)
shot('04_after_yes')

started = wait_payload(lambda p: p.get('status') in ('preparing', 'waiting', 'draft'), 60)
result('session started', bool(started) and 'last' not in started, json.dumps(started)[:300])
types = service_types()
bits = [int(x, 16) for x in re.findall(r'types=(?:0x)?([0-9a-fA-F]+)', types)]
# 0x20 is FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION.
result('foreground with the capture type', any(b & 0x20 for b in bits) or 'mediaProjection' in types, types)

# The map list, as the panel hands it over (the panel's page cannot load here).
sh(f"am startservice -n {SVC} -a {APP}.TEST_MAPS --es json '{MAPS}'")


def wrong_ids(right):
    # Every id any payload so far named that is not on the board. The bar is none, ever.
    bad = set()
    for q in payloads():
        for i in (q.get('bans') or []) + (q.get('allies') or []) + (q.get('enemies') or []):
            if i is not None and i not in right:
                bad.add(i)
    return bad


# ------------------------------------------------------------------ the read
p = wait_payload(lambda p: p.get('status') == 'draft' and MORTIS in (p.get('allies') or []), 240)
ok = bool(p) and 'last' not in p
result('draft read', ok, json.dumps(p)[:400])
if ok:
    # A sure read shows at once; the rest follow on the second look. The whole board within 10 s.
    first = time.time()
    full = wait_payload(lambda q: q.get('draft') == p.get('draft') and all(x in (q.get('allies') or []) for x in (MORTIS, SHADE))
                        and all(b in (q.get('bans') or []) for b in (EDGAR, EMZ, LUMI)) and q.get('map') == 'Undermine', 10)
    if full and 'last' not in full:
        p = full
        say('whole board %.1f s after the first pick showed' % (time.time() - first))
    allies, bans = p.get('allies') or [], p.get('bans') or []
    result('allies Mortis + Shade', MORTIS in allies and SHADE in allies, str(allies))
    say('third row (Thunder Frogs, or empty):', allies[2:] if len(allies) > 2 else None)
    result('bans Edgar, Emz, Lumi', all(b in bans for b in (EDGAR, EMZ, LUMI)), str(bans))
    result('map Undermine, Gem Grab', p.get('map') == 'Undermine' and p.get('mode') == 'gemGrab', f"{p.get('map')} {p.get('mode')}")
    result('your row', p.get('self') == 1, str(p.get('self')))
    bad = wrong_ids(DIAMOND)
    result('no wrong brawler', not bad, str(sorted(bad)))
time.sleep(4)
shot('05_read')
time.sleep(1)
shot('05b_read_again')

# ------------------------------------------------------------------ the panel
sh(f'am startservice -n {SVC} -a {APP}.OPEN_PANEL --es tab draft')
time.sleep(14)
shot('06_panel_draft')
ns = texts('06_panel_draft')
labels = ' '.join(((n.get('text') or '') + ' ' + (n.get('content-desc') or '')) for n in ns)
# Cloudflare keeps the panel's page from the emulator, so its line is only noted; the window is still there.
say('panel text:', re.sub(r'\s+', ' ', labels)[:300])
# Reading under the open panel must never change what was read.
time.sleep(8)
q = payloads()[-1] if payloads() else {}
result('board kept with the panel open', bool(p) and 'last' not in p and set(x for x in q.get('allies', []) if x) >= set(x for x in p.get('allies', []) if x), json.dumps(q)[:300])
sh(f'am startservice -n {SVC} -a {APP}.TOGGLE_PANEL')
time.sleep(4)
shot('06b_panel_closed')


# ------------------------------------------------------------------ the screen locking and back
sh('input keyevent 26')
time.sleep(6)
sh('input keyevent 224; wm dismiss-keyguard')
time.sleep(5)
sh(f'am start -W -n {BACK}', t=60)
time.sleep(6)
shot('07_after_lock')
last = payloads()[-1] if payloads() else {}
say('after the lock:', json.dumps(last)[:300])
# Back on the same draft within seconds: the same draft, its board kept, status "draft" again.
result('same draft after the lock', last.get('status') == 'draft' and last.get('draft') == (p or {}).get('draft') and SHADE in (last.get('allies') or []), json.dumps(last)[:300])

# ------------------------------------------------------------------ a new draft
# Away from the draft for 25 s (the home screen), then another draft: the
# board starts again and reads the new one (the Mythic board, turn by turn).
seen_before = max([q.get('draft', 0) for q in payloads()] or [0])
sh('input keyevent 3')
time.sleep(26)
put(f'{HERE}/draft-rows-mythic.png', 'files/backdrop.png')
n_before = len(payloads())
sh(f'am start -W -n {BACK} -f 0x10008000', t=60)
# The panel open over the new draft from the start: it stands on the map plate,
# so the map can only come from the reader's quick look without our windows.
sh(f'am startservice -n {SVC} -a {APP}.OPEN_PANEL --es tab draft')
p2 = wait_payload(lambda q: q.get('draft', 0) > seen_before and q.get('status') == 'draft' and LILY in (q.get('allies') or []), 90)
ok2 = bool(p2) and 'last' not in p2
result('new draft read', ok2, json.dumps(p2)[:400])
if ok2:
    # The earlier draft's picks (Mortis, Shade) must not carry over.
    result('new draft starts clean', not ({MORTIS, SHADE} & set(p2.get('allies') or [])), str(p2.get('allies')) + ' ' + str(p2.get('bans')))
    full2 = wait_payload(lambda q: q.get('draft') == p2.get('draft') and all(x in (q.get('allies') or []) for x in (LILY, SPIKE, BROCK))
                         and RICO in (q.get('enemies') or []) and q.get('map') == 'Goldarm Gulch', 20)
    if full2 and 'last' not in full2:
        p2 = full2
    result('Mythic board: Lily, Spike, Brock, their Rico', all(x in (p2.get('allies') or []) for x in (LILY, SPIKE, BROCK)) and RICO in (p2.get('enemies') or []), json.dumps(p2)[:300])
    result('map Goldarm Gulch, Knockout, with the panel over it', p2.get('map') == 'Goldarm Gulch' and p2.get('mode') == 'knockout', f"{p2.get('map')} {p2.get('mode')}")
    shot('08b_panel_over_new_draft')
    later = [q for q in payloads()[n_before:] if q.get('draft', 0) > seen_before]
    bad2 = set(i for q in later for i in (q.get('bans') or []) + (q.get('allies') or []) + (q.get('enemies') or []) if i is not None and i not in MYTHIC)
    result('no wrong brawler in the new draft', not bad2, str(sorted(bad2)))
    maps_seen = set(q.get('map') for q in payloads() if q.get('map'))
    result('no wrong map', maps_seen <= {'Undermine', 'Goldarm Gulch'}, str(maps_seen))
sh(f'am startservice -n {SVC} -a {APP}.TOGGLE_PANEL')
time.sleep(5)
shot('08_new_draft')

# Their first pick in and the player's own only looked at, on a map the kept numbers have: "You" stands first.
sh(f"am startservice -n {SVC} -a {APP}.TEST_MAPS --es foes {RICO} --es map Undermine")
time.sleep(6)
shot('08a_you')

# 2.6: a word on the brawler the player is about to lock, on this board (the site's numbers, as the bar asks them).
OUT_D = json.load(open(f'{HERE}/outdraft-mythic.json'))
ALL_B = [x['id'] if isinstance(x, dict) else x for x in OUT_D['brawlers']]
row = OUT_D['vs'][ALL_B.index(SPIKE)]
free = sorted((i for i in ALL_B if i not in MYTHIC), key=lambda i: row[ALL_B.index(i)])
BEST, HARD = 16000031, free[0]
try:
    q2 = f'map=Undermine&rank=mythic&allies={LILY},{BROCK}&enemies={RICO}&bans={HANK},{EDGAR},{MICO},{PIERCE},{PEARL},{GROM}&n=60'
    req = urllib.request.Request(f'https://brawlzone.net/api/v1/draft-suggest?{q2}', headers={'User-Agent': 'BrawlZoneBubble'})
    P2 = json.load(urllib.request.urlopen(req, timeout=20))['picks']
    BEST = next(p['brawlerId'] for p in P2 if p['brawlerId'] != SPIKE)
    say('08 board, best first', [(round(p['total'], 3), p['brawlerId']) for p in P2[:5]], 'Spike', next((round(p['total'], 3) for p in P2 if p['brawlerId'] == SPIKE), None))
except Exception as e:
    say('site not reached for the 08 board:', e)
# For the store: the game's own map (Goldarm Gulch), with their Rico in, exactly as it stands on the screen.
# The best pick by the numbers: "Good pick" (green).
sh(f"am startservice -n {SVC} -a {APP}.TEST_MAPS --es foes {RICO} --es map Undermine --es mine {BEST}")
time.sleep(6)
shot('08d_good')
# The brawler they win with, close to the best: "You win 13 of 20" (gold).
sh(f"am startservice -n {SVC} -a {APP}.TEST_MAPS --es foes {RICO} --es map Undermine --es mine {GOOD}")
time.sleep(6)
shot('08e_yours')
# The bans: the enemy brawler they lose to most comes second, "Beats you 5 of 8" (red).
sh(f"am startservice -n {SVC} -a {APP}.TEST_MAPS --es foes none --es map Undermine --es banning 1")
time.sleep(6)
shot('08f_bans')
# Spike against the enemy that beats it hardest: "<name> counters it" (red, the site's losesTo).
say('hardest on Spike', HARD, row[ALL_B.index(HARD)])
sh(f"am startservice -n {SVC} -a {APP}.TEST_MAPS --es foes {HARD} --es map Undermine --es mine {SPIKE}")
time.sleep(6)
shot('08g_countered')
# Back to the board of 08a, for the rank badge.
sh(f"am startservice -n {SVC} -a {APP}.TEST_MAPS --es foes {RICO} --es map Undermine --es mine {SPIKE}")
time.sleep(6)

# The bar's rank badge: a tap shows the ranks, a tap on one asks again and shows its badge.
# The bar starts at 0.80 of the game's height since 2.6 (it was 1.045), so both taps are 176 px left of where they were.
adb('shell', 'input', 'tap', '600', '675')
time.sleep(2)
shot('08a_ranks')
ns = texts('08a_ranks')
chip = find(ns, 'Legendary')
# The bar never takes the focus, so its texts are usually not listed: then a place along it.
if chip is not None:
    tap_node(chip, wait=6)
else:
    sh('input tap 854 675')
    time.sleep(6)
shot('08a_chosen')
chosen = sh(f'run-as {PKG} cat shared_prefs/brawlzone-reader.xml')
result('a rank chosen on the bar is kept', '"rank-chosen">' in chosen, chosen[-300:].replace('\n', ' '))

# The match plan, with all six in: the player's hardest two and easiest enemy, in the kept numbers.
say('plan enemies', [(i, row[ALL_B.index(i)]) for i in (free[0], free[1], free[-1])])
sh(f"am startservice -n {SVC} -a {APP}.TEST_MAPS --es foes {free[0]},{free[1]},{free[-1]} --es map Undermine")
time.sleep(12)
shot('08c_plan')
# One bar only (2.6): the numbers and the chance come close together, and the second once left a first bar behind.
def windows():
    return len(re.findall(r'Window #\d+ Window\{[^}]*' + re.escape(PKG) + r'\}', sh('dumpsys window windows')))
one = windows()
for i in range(6):
    for m_ in ('Hideout', 'Undermine'):
        sh(f"am startservice -n {SVC} -a {APP}.TEST_MAPS --es foes {RICO} --es map '{m_}' --es mine {SPIKE}")
        time.sleep(1.5)
time.sleep(5)
shot('20_one_bar')
result('one bar after quick changes', one > 0 and windows() <= one, f'{one} -> {windows()}')
sh('input keyevent 3')
time.sleep(5)
shot('09_home_no_strip')


def upright():
    """Home in portrait at the phone's own size: checked on a picture, since the settings alone did not always turn it."""
    import struct
    sh('input keyevent 3; wm size reset; wm density reset')
    for how in ('settings put system accelerometer_rotation 0; settings put system user_rotation 0',
                'cmd window user-rotation lock 1; sleep 2; cmd window user-rotation lock 0',
                'cmd window fixed-to-user-rotation enabled; cmd window user-rotation lock 0',
                'wm size 1080x2400; wm density 420; settings put system user_rotation 0'):
        sh(how); time.sleep(3)
        sh(f'am start -W -n {PKG}/{APP}.MainActivity', t=60); time.sleep(4)
        shot('_upright')
        with open(f'{OUT}/_upright.png', 'rb') as f:
            w, h = struct.unpack('>II', f.read(24)[16:24])
        say('upright', w, h, how[:50])
        if h > w:
            break
    result('portrait again', h > w, f'{w}x{h}')
    sh(f'am force-stop {PKG}'); time.sleep(2)

# ------------------------------------------------------------------ after a loss (2.6)
# A free player whose newest match is a loss that a better pick would have helped: Home says so.
sh(f'am force-stop {PKG}')
upright()
lost = dict(games[1], t=time.strftime('%Y%m%dT%H%M%S.000Z', time.gmtime(time.time() - 600)), win=False)
lost['mine'] = [dict(x, r=5) for x in lost['mine']]
json.dump([lost] + games, open('g2.json', 'w'))
put('g2.json', 'files/battles/00000.json')
had = lost['mine'][0]['b']
json.dump({lost['t']: {'chance': 44.2, 'pick': {'id': had, 'chance': 44.2}, 'better': [{'id': LILY if had != LILY else SPIKE, 'chance': 57.6}]}}, open('c2.json', 'w'))
put('c2.json', 'files/battles/coach-00000.json')
prefs('brawlzone-ads', '<boolean name="removed" value="false" /><int name="ad_days" value="3" />')
prefs('brawlzone-onboarding', '<boolean name="done" value="true" />')
prefs('brawlzone-welcome', '<boolean name="bubble_used" value="true" />')
sh(f'am start -W -n {PKG}/{APP}.MainActivity', t=60)
time.sleep(14)
shot('19_home')
# Home snows, so its texts cannot be read here: the picture shows the card, and a tap where its button stands opens the page.
for i in range(4):
    sh('input swipe 540 1700 540 1100 700')
    time.sleep(2)
shot('19_home_lost')
sh('input tap 540 1542')
time.sleep(5)
shot('19_offer')
result('the loss card opens the Supporter page', 'SupporterActivity' in sh('dumpsys activity activities | grep -i topResumed'))

# ------------------------------------------------------------------ one tap from the app (2.6)
# A Supporter who never turned the reader on: the button on the Supporter page and on the reader's page.
sh(f'am force-stop {PKG}')
upright()
prefs('brawlzone-ads', '<boolean name="removed" value="true" /><string name="token">qa-test-00000</string>')
prefs('brawlzone-reader', '<boolean name="on" value="false" />')
sh(f'am start-foreground-service -n {SVC}')
time.sleep(6)
for name, page in (('21_stuck_sup', 'stuck'), ('14_sup_start', 'supporter'), ('15_reader_start', 'reader')):
    sh(f'am start -W -n {PKG}/{APP}.MainActivity', t=60)
    time.sleep(5)
    sh(f"am startservice -n {SVC} -a {APP}.TEST_MAPS --es page {page}")
    time.sleep(7)
    shot(name)
for i in range(4):
    ns = texts('15_reader_start')
    b = find(ns, 'Turn on the draft reader')
    if b is not None:
        break
    sh('input swipe 540 900 540 400 700')
    time.sleep(2)
result('turn-on button on the reader page', b is not None)
if b is not None:
    adb('logcat', '-c')
    tap_node(b, wait=5)
    shot('16_turned_on')
    ns = texts('16_turned_on')
    go = find(ns, 'Continue')
    result('one tap brings the question', go is not None)
    if go is not None:
        tap_node(go, wait=3)
        ns = texts('17_android')
        spin = next((n for n in ns if n.get('class') == 'android.widget.Spinner'), None)
        if spin is not None:
            tap_node(spin, wait=2)
            whole = find(nodes(), 'Entire screen', 'Share entire screen', 'entire screen')
            if whole is not None:
                tap_node(whole, wait=2)
            ns = nodes()
        start = find(ns, 'Start', 'Share screen', 'Start now', 'Start recording')
        if start is not None:
            tap_node(start, wait=5)
        shot('18_reading')
        got = wait_payload(lambda q: q.get('status') in ('preparing', 'waiting', 'draft'), 60)
        result('reading after one tap from the app', bool(got) and 'last' not in got, json.dumps(got)[:200])

# ------------------------------------------------------------------ first setup (2.6)
# A phone that never allowed the bubble: the row to look for, Android's page, and back by itself once it is on.
sh(f'am force-stop {PKG}; appops set {PKG} SYSTEM_ALERT_WINDOW deny')
prefs('brawlzone-onboarding', '<boolean name="done" value="false" />')
sh(f'am start -W -n {PKG}/{APP}.MainActivity', t=60)
time.sleep(6)
shot('22_setup')
allow = find(texts('22_setup'), 'Allow')
result('Allow is on the first screen of the setup', allow is not None)
if allow is not None:
    tap_node(allow, wait=5)
    shot('23_android_list')
    top = sh('dumpsys activity activities | grep -i topResumed')
    result('Android\'s page opens', 'settings' in top.lower(), top[:160])
    sh(f'appops set {PKG} SYSTEM_ALERT_WINDOW allow')
    time.sleep(6)
    shot('24_back')
    top = sh('dumpsys activity activities | grep -i topResumed')
    result('back in the app by itself', 'OnboardingActivity' in top, top[:160])

# ------------------------------------------------------------------ crashes and the log
crash = adb('logcat', '-d', '-b', 'crash', t=60)
result('no crash', PKG not in crash and APP + '.' not in crash, crash[-600:].replace('\n', ' | '))
open(f'{OUT}/crash.txt', 'w').write(crash)
open(f'{OUT}/live.txt', 'w').write(adb('logcat', '-d', '-v', 'time', t=120))
open(f'{OUT}/result.txt', 'w').write('\n'.join(RESULTS) + '\n')
sh('wm size reset; wm density reset')
say('done', len([r for r in RESULTS if r.startswith('PASS')]), 'of', len(RESULTS), 'passed')
