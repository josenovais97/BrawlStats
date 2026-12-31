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
sh('wm size 1080x2424; wm density 420; settings put system accelerometer_rotation 0; settings put system user_rotation 1')
time.sleep(3)
prefs('brawlzone-account', '<string name="tag">00000</string>')
# The brawlers at Power 11 on the recording's own pick screen.
MINE = json.load(open(f'{HERE}/duel-roster.json'))
json.dump({'tag': '00000', 'p': MINE, 'f': []}, open('roster.json', 'w'))
put('roster.json', 'files/roster.json')
put(f'{HERE}/duel-a.png', 'files/backdrop.png')
prefs('brawlzone-reader', '<boolean name="on" value="true" /><boolean name="own" value="false" /><string name="rank">mythic</string>')
put(f'{HERE}/maps-mythic.json', 'files/maps-mythic-en.json')
put(f'{HERE}/outdraft-mythic.json', 'files/outdraft-mythic-en.json')
# 2.7's stats bar, with an elo of its own to look for.
prefs('brawlzone-bubble-look', '<boolean name="bar_on" value="true" /><set name="bar_items"><string>rank</string><string>today</string><string>kd</string></set>')
prefs('brawlzone-review', '<string name="tag">00000</string><int name="elo" value="9012" />')
adb('logcat', '-b', 'main', '-c')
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

def board(pic, who, name, limit=90):
    """Another draft on the screen: does the reader see it?"""
    adb('logcat', '-b', 'main', '-c')
    put(f'{HERE}/{pic}.png', 'files/backdrop.png')
    sh(f'am start -W -n {BACK} -f 0x10008000', t=60)
    p = wait_payload(lambda p: p.get('status') == 'draft' and who in (p.get('allies') or []), limit)
    result(name, bool(p) and 'last' not in p, json.dumps(p)[:260])


def log_has(word, limit):
    end = time.time() + limit
    while time.time() < end:
        x = [l for l in adb('logcat', '-d', '-v', 'time', '-s', 'BrawlZoneRecord:*', 'BrawlZoneReader:*').splitlines() if word in l]
        if x:
            return x[-1]
        time.sleep(1)
    return ''


def videos():
    return sorted(x for x in sh('ls /sdcard/Movies/Bubble').replace('\r', '').split('\n') if x.endswith('.mp4') and not x.startswith('.'))


def check_video(name, least):
    v = videos()
    if not v:
        return result(name, False, 'no file')
    adb('pull', '/sdcard/Movies/Bubble/' + v[-1], f'{OUT}/{name}.mp4', t=120)
    r = subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'stream=codec_name,width,height,duration,nb_frames', '-of', 'json', f'{OUT}/{name}.mp4'], capture_output=True, text=True)
    st = json.loads(r.stdout or '{}').get('streams', [])
    kinds = {x['codec_name']: x for x in st}
    # The picture ends with the last change on a still screen, so the sound may go on a little.
    ok = 'h264' in kinds and 'aac' in kinds and float(kinds['h264'].get('duration', 0)) >= least and -1 < float(kinds['aac']['duration']) - float(kinds['h264']['duration']) + 1.5 < 4
    result(name, ok, json.dumps(st))
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', f'{OUT}/{name}.mp4', '-vf', 'fps=1/3,scale=640:-2', f'{OUT}/{name}_%02d.jpg'])


def over(test):
    """The frame of one of our windows over the screen, by its size (uiautomator does not see them)."""
    for w in sh('dumpsys window windows', t=60).split('Window #'):
        if PKG not in w[:200] or 'APPLICATION_OVERLAY' not in w or 'mViewVisibility=0x0' not in w:
            continue
        f = re.search(r'(?:mF|\bf)rame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', w)
        if f:
            x0, y0, x1, y1 = map(int, f.groups())
            if test(x1 - x0, y1 - y0):
                return x0, y0, x1, y1
    return None


REC = f'am start-foreground-service -n {SVC} -a {APP}.RECORD'
sh("am startservice -n " + SVC + " -a " + APP + ".TEST_MAPS --es json '" + MAPS.replace("'", "'\\''") + "'")
board('duel-a', EDGAR_ID, 'reads before recording', 150)

# ---- a video: the sound question, Android's question, then the reader and the recorder together
sh(REC)
time.sleep(4)
shot('10_explain')
ns = texts('10_explain')
go = find(ns, 'Continue')
result('recording explained first', go is not None and find(ns, 'Record your games') is not None)
if go is not None:
    tap_node(go, wait=3)
shot('11_sound')
ns = texts('11_sound')
yes = find(ns, 'While using the app', 'Only this time', 'Allow')
result('Android asked about sound', yes is not None)
if yes is not None:
    tap_node(yes, wait=3)
shot('12_share')
ns = texts('12_share')
start = find(ns, 'Start', 'Share screen', 'Start now', 'Start recording')
result('Android asked to share again', start is not None)
adb('logcat', '-b', 'main', '-c')
began = time.time()
if start is not None:
    tap_node(start, wait=5)
shot('13_recording')
on = False
for _ in range(20):
    on = 'Stop recording' in sh('dumpsys notification --noredact', t=60)
    if on:
        break
    time.sleep(3)
result('notification can stop it', on, f'{round(time.time() - began)} s after yes')
say('process', sh(f'pidof {PKG}').strip() or 'GONE')
say('exits', sh(f'dumpsys activity exit-info {PKG}', t=60)[:1500])
board('duel-b', BROCK_ID, 'reads while recording')
time.sleep(4)
shot('14_recording_b')
board('duel-a', EDGAR_ID, 'reads the next draft while recording')
time.sleep(3)
long = time.time() - began
adb('logcat', '-b', 'main', '-c')
sh(REC)
line = log_has('recording closed', 60)
result('video closed', 'saved true' in line, line[-90:])
time.sleep(2)
shot('15_saved')
check_video('video1', long * 0.6)
board('duel-b', BROCK_ID, 'reads after recording')

# ---- a second one, no questions, stopped from the bubble's menu
adb('logcat', '-b', 'main', '-c')
sh(REC)
time.sleep(8)
result('second video needs no question', find(texts('20_second'), 'Start', 'Start now', 'Continue') is None)
board('duel-a', EDGAR_ID, 'reads in the second video')
b = None
for w in sh('dumpsys window windows', t=60).split('Window #'):
    if PKG in w[:200] and 'APPLICATION_OVERLAY' in w:
        f = re.search(r'(?:mF|\bf)rame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', w)
        if f:
            x0, y0, x1, y1 = map(int, f.groups())
            if 60 < x1 - x0 < 330 and abs((x1 - x0) - (y1 - y0)) < 30:
                b = ((max(x0, 0) + min(x1, 2424)) // 2, (y0 + y1) // 2)
say('bubble at', b)
if b:
    # A slow emulator can take a short hold for a tap (the panel opens): held longer each time.
    menu = None
    for ms in (1500, 3000, 5000):
        sh(f'input swipe {b[0]} {b[1]} {b[0]} {b[1]} {ms}')
        time.sleep(1.5)
        shot(f'21_menu_{ms}')
        menu = over(lambda w, h: 300 < w < 1000 and h > 400)
        if menu is not None:
            break
        if over(lambda w, h: w > 1000 and h > 600):
            sh(f'input tap {b[0]} {b[1]}')
        time.sleep(2)
    result('the bubble menu opens', menu is not None, str(menu))
    if menu is not None:
        # "Stop recording" is the first line while it records.
        sh(f'input tap {(menu[0] + menu[2]) // 2} {menu[1] + 60}')
    else:
        sh(REC)
else:
    result('the bubble menu opens', False, 'no bubble window found')
    sh(REC)
line = log_has('recording closed', 60)
result('second video closed', 'saved true' in line, line[-90:])
time.sleep(1)
check_video('video2', 5)

# ---- the stats bar: away in a draft, back once the draft is gone
BAR = lambda w, h: 122 <= h <= 130 and 120 < w < 1500
PILL = lambda w, h: 88 <= h < 200 and not 122 <= h <= 130 and 400 < w < 1000
board('duel-b', BROCK_ID, 'reads after the second video')
time.sleep(2)
shot('30_draft')
result('bar away in a draft', over(BAR) is None, str(over(BAR)))
# 2.7.1: the arrow at the end of the draft bar opens the next best picks over it; a tap on them closes them.
STRIP = lambda w, h: 74 <= h <= 121 and 500 < w < 1600
MORE = lambda w, h: 85 < h < 330 and w > 500 and not 74 <= h <= 121
strip = over(STRIP)
result('draft bar up', strip is not None, str(strip))
if strip is not None:
    sh(f'input tap {strip[2] - 88} {(strip[1] + strip[3]) // 2}')
    time.sleep(3)
    shot('30_more')
    more = over(MORE)
    result('the arrow opens more picks', more is not None and more[3] <= strip[1], str(more))
    board('duel-a', EDGAR_ID, 'reads with the list open')
    time.sleep(3)
    shot('30_more_next')
    more = over(MORE)
    if more is None:
        strip = over(STRIP) or (0, 983, 2012, 1069)
        sh(f'input tap {strip[2] - 88} {(strip[1] + strip[3]) // 2}')
        time.sleep(3)
        more = over(MORE)
    if more is not None:
        sh(f'input tap {(more[0] + more[2]) // 2} {(more[1] + more[3]) // 2}')
        time.sleep(3)
    shot('30_more_closed')
    result('a tap closes the list', more is not None and over(MORE) is None and over(STRIP) is not None, str(over(STRIP)))
subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'lavfi', '-i', 'color=c=0x2f6b4f:s=2424x1080', '-frames:v', '1', 'plain.png'])
put('plain.png', 'files/backdrop.png')
sh(f'am start -W -n {BACK} -f 0x10008000', t=60)
bar = None
for _ in range(15):
    bar = over(BAR)
    if bar is not None:
        break
    time.sleep(3)
shot('31_bar')
HOOK = f'am startservice -n {SVC} -a {APP}.TEST_MAPS '
sh(HOOK + '--es bar 1955,0,2,-118'); time.sleep(5); shot('31_bar_full')
sh(HOOK + '--es bar 2055,1,2,-18 --es ended 1'); time.sleep(4); shot('31_bar_won')
time.sleep(7); shot('31_bar_after')
result('bar back after the draft', bar is not None, str(bar))
if bar is not None:
    x, y = (bar[0] + bar[2]) // 2, (bar[1] + bar[3]) // 2
    sh(f'input swipe {x} {y} {x - 500} {y - 600} 1500')
    time.sleep(2)
    moved = over(BAR)
    shot('31_moved')
    result('bar can be dragged', moved is not None and abs((moved[0] + moved[2]) // 2 - x + 500) < 80, str(moved))
    # 2.7.1: dropped on the X it goes, and the switch with it.
    if moved is not None:
        mx, my = (moved[0] + moved[2]) // 2, (moved[1] + moved[3]) // 2
        tx, ty = 1212, 1080 - 273
        drag = subprocess.Popen(['adb', 'shell', f'input motionevent DOWN {mx} {my}; input motionevent MOVE {mx + 60} {my + 60}; sleep 1; input motionevent MOVE {tx} {ty}; sleep 4; input motionevent UP {tx} {ty}'])
        time.sleep(4)
        shot('31_on_x')
        drag.wait(timeout=60)
        time.sleep(2)
        shot('31_closed')
        off = 'name="bar_on" value="false"' in sh(f'run-as {PKG} cat shared_prefs/brawlzone-bubble-look.xml')
        result('dropped on the X it closes', over(BAR) is None and off, f'{over(BAR)} off {off}')

# ---- the reader ended from outside: the button by the bubble starts it again
sh(f'am startservice -n {SVC} -a {APP}.TEST_MAPS --es lose 1')
time.sleep(4)
shot('32_stopped')
pill = over(PILL)
result('says the reader stopped', pill is not None, str(pill))
if pill is not None:
    sh(f'input tap {(pill[0] + pill[2]) // 2} {(pill[1] + pill[3]) // 2}')
    time.sleep(4)
    shot('33_again')
    ns = texts('33_again')
    go = find(ns, 'Continue')
    if go is not None:
        tap_node(go, wait=3)
        shot('33_android')
        ns = texts('33_android')
    spin = next((n for n in ns if n.get('class') == 'android.widget.Spinner'), None)
    if spin is not None:
        tap_node(spin, wait=2)
        whole = find(texts('33b'), 'Entire screen', 'Share entire screen')
        if whole is not None:
            tap_node(whole, wait=2)
        ns = texts('33c')
    ask = find(ns, 'Start', 'Start now', 'Share screen')
    result('the button asks Android again', ask is not None)
    if ask is not None:
        tap_node(ask, wait=5)
    result('no button once it reads', over(PILL) is None)

# ---- another app in front, as the game always is: is there still sound?
sh(REC)
time.sleep(4)
shot('35_ask')
yes = find(texts('35_ask'), 'Start', 'Start now', 'Share screen')
if yes is not None:
    # One app was shared: a video asks for the whole screen, and starts from our own window.
    tap_node(yes, wait=8)
# Without the question (Android 11) it is recording already: stopped either way.
sh(REC)
log_has('recording closed', 60)
adb('logcat', '-b', 'main', '-c')
sh('input keyevent 3')
time.sleep(4)
sh(REC)
line = log_has('recording started', 60)
result('starts with another app in front', bool(line), line[-60:])
time.sleep(8)
shot('36_other_app')
sh(REC)
line = log_has('recording closed', 60)
result('sound with another app in front', 'sound true' in line and 'saved true' in line, line[-90:])
had = len(videos())

# ---- the bubble closed in the middle of a video: still a whole file
sh(REC)
time.sleep(12)
sh(f'am startservice -n {SVC} -a {APP}.STOP')
time.sleep(5)
result('closing the bubble keeps the video', len(videos()) == had + 1, ' '.join(videos()))
check_video('video3', 4)
open(f'{OUT}/exits.txt', 'w').write(sh(f'dumpsys activity exit-info {PKG}', t=60))
open(f'{OUT}/crash.txt', 'w').write(adb('logcat', '-d', '-b', 'crash', t=60))
open(f'{OUT}/system.txt', 'w').write(adb('logcat', '-d', '-b', 'system,events', '-v', 'time', t=120)[-900000:])
crash = adb('logcat', '-d', '-b', 'crash')
result('no crash', PKG not in crash, crash[-400:] if PKG in crash else '')
open(f'{OUT}/live.txt', 'w').write(adb('logcat', '-d', '-v', 'time', t=120))
open(f'{OUT}/result.txt', 'w').write('\n'.join(RESULTS) + '\n')
