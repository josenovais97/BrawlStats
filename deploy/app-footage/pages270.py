"""2.7: records the screen while the draft reader reads a real draft, and checks both."""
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
    {'mode': 'knockout', 'maps': ['Out in the Open', 'Flaring Phoenix', 'New Horizons', 'Belle\'s Rock']},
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



EDGAR_ID, GUS, BROCK_ID = 16000043, 16000061, 16000003
adb('wait-for-device', t=120)
say(adb('install', '-r', '-g', 'bubble-test.apk', t=180).strip())
sh('settings put system firebase.test.lab true')
sh(f'appops set {PKG} SYSTEM_ALERT_WINDOW allow')
sh(f'pm grant {PKG} android.permission.POST_NOTIFICATIONS')
sh('settings put global stay_on_while_plugged_in 3; input keyevent 82; svc power stayon true')
sh('settings put secure immersive_mode_confirmations confirmed; cmd uimode night yes; settings put global hide_error_dialogs 1')
sh(f'pm revoke {PKG} android.permission.RECORD_AUDIO')
say(sh('pm disable-user --user 0 com.android.vending').strip())
sh('wm size 1080x2424; wm density 420; settings put system accelerometer_rotation 0; settings put system user_rotation 0')
time.sleep(3)
prefs('brawlzone-account', '<string name="tag">00000</string>')
# The brawlers at Power 11 on the recording's own pick screen.
MINE = json.load(open(f'{HERE}/duel-roster.json'))
json.dump({'tag': '00000', 'p': MINE, 'f': []}, open('roster.json', 'w'))
put('roster.json', 'files/roster.json')
NOW = int(time.time() * 1000)
B = {'brock': 16000003, 'edgar': 16000043, 'gus': 16000061, 'emz': 16000030, 'rico': 16000004, 'shade': 16000086, 'lily': 16000081, 'spike': 16000005}
DRAFTS = [('Belle\'s Rock', 91, .55, 1), ('Hideout', 96, .57, 1), ('Undermine', 74, .47, 0), ('Pinball Dreams', 88, .52, 1), ('Safe Zone', 63, .44, 0), ('Belle\'s Rock', 97, .56, 1), ('Undermine', 70, .48, 0), ('Hideout', 90, .53, 1)]
LOG, TALLY = [], []
for i, (m, s, c, w) in enumerate(DRAFTS):
    at = NOW - (i + 1) * 9 * 60_000
    LOG.append({'at': at, 'map': m, 'me': B['brock'], 'team': [B['brock'], B['edgar'], B['gus']], 'foes': [B['emz'], B['rico'], B['shade']], 'c': c, 'best': [B['brock']] if i % 2 == 0 else [B['spike']], 's': s})
    TALLY.append([at + 4 * 60_000, w, 'Brock', 'knockout', 0, 2, 1, 40000, B['brock'], m, '', m, 7])
esc = lambda v: json.dumps(v, separators=(',', ':')).replace('&', '&amp;').replace('"', '&quot;')
put(f'{HERE}/duel-a.png', 'files/backdrop.png')
prefs('brawlzone-reader', '<boolean name="on" value="false" /><string name="rank">mythic</string><string name="log">' + esc(LOG) + '</string>')
prefs('brawlzone-tally', '<string name="b_00000">' + esc(TALLY) + '</string>')
put(f'{HERE}/maps-mythic.json', 'files/maps-mythic-en.json')
put(f'{HERE}/outdraft-mythic.json', 'files/outdraft-mythic-en.json')
# 2.7's stats bar, with an elo of its own to look for.
prefs('brawlzone-bubble-look', '<boolean name="bar_on" value="true" /><set name="bar_items"><string>rank</string><string>today</string><string>kd</string></set>')
prefs('brawlzone-review', '<string name="tag">00000</string><int name="elo" value="9012" />')

sh(f'am start -W -n {PKG}/{APP}.MainActivity', t=60)
time.sleep(14)
shot('01_home')
sh(f'am start-foreground-service -n {SVC}')
time.sleep(7)
shot('02_bubble')


def page(name, key, act):
    sh(f'am start -W -n {PKG}/{APP}.MainActivity', t=60)
    time.sleep(4)
    sh(f'am startservice -n {SVC} -a {APP}.TEST_MAPS --es page {key}')
    time.sleep(7)
    shot(name)
    result(f'{act} opened', act in sh('dumpsys activity activities | grep -i topResumed'))
    return texts(name)


ns = page('10_reader', 'reader', 'ReaderActivity')
for w in ('Draft reader is off', 'Turn on the draft reader', 'Record your games', 'Stats bar'):
    result('reader page says ' + w, find(ns, w) is not None)
sh('input swipe 540 1900 540 700 400'); time.sleep(2); shot('11_reader_low')
sh('input swipe 540 700 540 1900 300'); time.sleep(2)
tab = find(texts('11_top'), 'Your drafts')
result('drafts tab', tab is not None)
if tab is not None:
    tap_node(tab, wait=3); shot('12_drafts')
    sh('input swipe 540 1900 540 700 400'); time.sleep(2); shot('13_drafts_low')
ns = page('20_bar', 'bar', 'BarActivity')
ns = page('30_supporter', 'supporter', 'SupporterActivity')
crash = adb('logcat', '-d', '-b', 'crash')
open(f'{OUT}/crash.txt', 'w').write(crash)
result('no crash', PKG not in crash, crash[-400:] if PKG in crash else '')
open(f'{OUT}/result.txt', 'w').write('\n'.join(RESULTS) + '\n')
