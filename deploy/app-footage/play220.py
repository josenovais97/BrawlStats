"""Checks Bubble 2.2 (map levels, redraft, Weekly Outdraft) on an emulator with made-up players (film mode) and Google's sample ads.

No real player anywhere: film_data.py invents Nova and her squad, the app
reads them from files/film.json instead of the site (Film.kt), and posts go
nowhere. Shoots the app's screens (stills + clips) in portrait, then the
bubble over a game scene in landscape (FilmBackdropActivity, test build
only): the live streak look, every look in turn, and a few rings.
Everything lands in out/ for the app film.
"""
import struct
import html, json, os, random, re, subprocess, sys, time
from xml.etree import ElementTree as ET

PKG = 'net.brawlzone.bubble.test'
APP = 'net.brawlzone.bubble'
ACT = f'{PKG}/{APP}.MainActivity'
SVC = f'{PKG}/{APP}.BubbleService'
OUT = 'out'
T0 = time.time()
# Which parts run: screens, bubble, rings (2026-12-09: the third run only re-shot the rings).
HERE = 'deploy/app-footage'


def adb(*a, raw=False, t=60):
    r = subprocess.run(['adb', *a], capture_output=True, timeout=t)
    return r.stdout if raw else r.stdout.decode('utf-8', 'replace')


def sh(cmd, t=60):
    return adb('shell', cmd, t=t)


def say(*a):
    print(time.strftime('%H:%M:%S'), *a, flush=True)


NOTED = [0]


def stuck():
    """A freeze: what every thread of the app is busy with, then the dialog away."""
    w = sh('dumpsys window windows | grep -c "Application Not Responding"', t=40).strip()
    if w in ('', '0'):
        return False
    NOTED[0] += 1
    pid = sh(f'pidof {PKG}').split()[:1]
    say('NOT RESPONDING', NOTED[0], 'load', sh('cat /proc/loadavg').strip())
    if pid and NOTED[0] <= 6:
        open(f'{OUT}/top{NOTED[0]}.txt', 'w').write(sh(f'top -H -b -n 2 -d 1 -p {pid[0]}; top -b -n 1 | head -25', t=60))
        open(f'{OUT}/anr{NOTED[0]}.txt', 'w').write(sh('dumpsys dropbox --print data_app_anr', t=60)[-400000:])
    sh('am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1')
    tap_xy(540, 1365, wait=2)  # Wait
    return True


def settle(limit=300):
    """A phone that has just started updates itself for a while: not before that is over."""
    for _ in range(limit // 10):
        l = float(sh('cat /proc/loadavg').split()[0])
        if l < 3:
            break
        time.sleep(10)
    say('settled, load', l)


def shot(name):
    stuck()
    png = adb('exec-out', 'screencap', '-p', raw=True)
    if len(png) < 2000:
        raise RuntimeError('no picture: ' + name)
    open(f'{OUT}/{name}.png', 'wb').write(png)
    say('shot', name, len(png))


def nodes(tries=2):
    for _ in range(tries):
        sh('rm -f /sdcard/u.xml')  # a screen that never stops moving gives no dump: not the last one's
        sh('uiautomator dump --compressed /sdcard/u.xml >/dev/null 2>&1', t=25)
        x = adb('exec-out', 'cat', '/sdcard/u.xml')
        try:
            return list(ET.fromstring(x[x.index('<?xml'):] if '<?xml' in x else x).iter('node'))
        except Exception:
            time.sleep(1)
    return []


def find(id=None, has=None):
    for n in nodes():
        if id and (n.get('resource-id') or '').endswith('/' + id):
            return n
        if has and has.lower() in ((n.get('text') or '') + ' ' + (n.get('content-desc') or '')).lower():
            return n
    return None


def tap_xy(x, y, wait=1.5):
    sh(f'input tap {x} {y}')
    time.sleep(wait)


def tap(id=None, has=None, wait=1.8, xy=None):
    n = find(id, has)
    if n is None:
        say('not found', id or has, '-> fallback' if xy else '')
        if xy:
            tap_xy(*xy, wait=wait)
            return True
        return False
    a, b, c, d = map(int, re.findall(r'-?\d+', n.get('bounds')))
    tap_xy((a + c) // 2, (b + d) // 2, wait=wait)
    return True


def swipe(y1, y2, ms=500, x=540):
    sh(f'input swipe {x} {y1} {x} {y2} {ms}')
    time.sleep(1.2)


def record(name, seconds, act):
    p = subprocess.Popen(['adb', 'shell', f'screenrecord --bit-rate 12000000 --time-limit {seconds} /sdcard/{name}.mp4'])
    time.sleep(1.2)
    try:
        act()
    except Exception as e:
        say('record act failed', name, repr(e)[:200])
    finally:
        p.wait(timeout=seconds + 40)
    time.sleep(1)
    adb('pull', f'/sdcard/{name}.mp4', f'{OUT}/{name}.mp4', t=120)
    say('recorded', name)


def step(name, f):
    say('---', name, round(time.time() - T0), 's in')
    for go in (1, 2):
        try:
            f()
        except Exception as e:
            say('FAILED', name, repr(e)[:300])
        if alive():
            return
        revive(name)
        if go == 1:
            front(15)


PUT = {}


def put(local, path):
    """A file into the app's own storage without root: the check build is debuggable, so run-as may write there."""
    name = os.path.basename(path)
    PUT[path] = local
    adb('push', local, f'/data/local/tmp/{name}', t=120)
    out = sh(f'chmod 644 /data/local/tmp/{name}; run-as {PKG} mkdir -p {os.path.dirname(path)}; run-as {PKG} cp /data/local/tmp/{name} {path} && echo in')
    if 'in' not in out.split():
        say('NOT IN', path, out.strip()[:200])


def prefs(name, body):
    xml = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n" + body + '\n</map>\n'
    open(f'{name}.xml', 'w').write(xml)
    put(f'{name}.xml', f'shared_prefs/{name}.xml')


def private_file(local, name):
    put(local, f'files/{name}')


def coach_files():
    for tag in (own, friends[0]):
        put(f'coach-{tag}.json', f'files/battles/coach-{tag}.json')


def stop():
    sh(f'am force-stop {PKG}')
    time.sleep(1)


def demo_bar():
    sh('settings put global sysui_demo_allowed 1')
    for c in ('enter', 'clock -e hhmm 2003', 'battery -e level 87 -e plugged false', 'network -e wifi show -e level 4',
              'network -e mobile show -e datatype 5g -e level 4', 'notifications -e visible false'):
        sh('am broadcast -a com.android.systemui.demo -e command ' + c + ' >/dev/null')


# ------------------------------------------------------------------ setup
def device():
    for _ in range(6):
        try:
            adb('wait-for-device', t=40); break
        except subprocess.TimeoutExpired:
            say('no device yet:', adb('devices').strip()[-80:]); adb('kill-server'); adb('start-server')
    say(sh('pm path com.android.vending').strip())
    for _ in (1, 2):
        say(adb('install', '-r', '-g', 'bubble-test.apk', t=180).strip())
    sh('settings put system firebase.test.lab true')  # no usage counts from here
    sh(f'appops set {PKG} SYSTEM_ALERT_WINDOW allow')
    sh(f'pm grant {PKG} android.permission.POST_NOTIFICATIONS')
    sh('settings put system accelerometer_rotation 0; settings put system user_rotation 0')
    sh('settings put global stay_on_while_plugged_in 3; input keyevent 82; svc power stayon true')
    sh('cmd uimode night yes')
    sh('settings put secure immersive_mode_confirmations confirmed')
    demo_bar()


EMU = None
GPUS = ['swangle_indirect', 'swangle_indirect']


def alive():
    try:
        return adb('shell', 'echo ok', t=20).strip() == 'ok'
    except Exception:
        return False


def revive(why):
    """The emulator's software GPU dies now and then, taking the whole machine: start it again and go on."""
    global EMU, live
    say('EMULATOR DIED:', why, 'exit', EMU.poll() if EMU else '?')
    subprocess.run('pkill -9 -f qemu-system; sleep 3; rm -f ~/.android/avd/phone.avd/*.lock', shell=True)
    gpu = GPUS.pop(0) if GPUS else 'swiftshader_indirect'
    EMU = subprocess.Popen([os.environ['ANDROID_HOME'] + '/emulator/emulator', '-avd', 'phone', '-no-window', '-no-audio', '-no-boot-anim', '-no-snapshot',
                            '-gpu', gpu, '-cores', '4', '-memory', '4096'], stdout=open(f'{OUT}/emulator-{int(time.time())}.log', 'w'), stderr=subprocess.STDOUT)
    for _ in range(60):
        time.sleep(4)
        try:
            if adb('shell', 'getprop sys.boot_completed', t=15).strip() == '1':
                break
        except Exception:
            pass
    time.sleep(8)
    device()
    live = subprocess.Popen(['adb', 'logcat', '-b', 'main,system,crash', '-v', 'time', '*:W', 'ActivityManager:I', 'Ads:I', 'BubbleAds:V'], stdout=open(f'{OUT}/live.txt', 'a'))
    say('emulator back with', gpu)


device()
sh(f'am start -n {ACT}'); time.sleep(6)  # creates the app's folders
stop()

made = subprocess.run(['python3', f'{HERE}/film_data.py', f'{HERE}/film_meta.json', 'film.json'], capture_output=True, text=True)
say(made.stdout.strip(), made.stderr.strip()[-500:])
tags = re.search(r'TAGS (.+)', made.stdout).group(1).split()
own, friends = tags[0], tags[1:]
# 1.53: the site's answers for every game kept and a won skin (posts in film mode take the route's body).
film = json.load(open('film.json'))
bb = next(r['body'] for r in film['routes'] if r['path'] == '/api/bubble/battles')
kept = {k: v for k, v in bb.items() if k != 'players'}
# 2.0: older games for the calendar: the film's own, on other days of the last hundred.
def older(games, n=230):
    import copy, calendar
    rnd, out, now = random.Random(7), [], time.time()
    for i in range(n):
        g = copy.deepcopy(rnd.choice(games))
        day = 4 + int(rnd.random() ** 1.2 * 100)
        if day % 9 in (3, 4):
            continue
        g['t'] = time.strftime('%Y%m%dT%H%M%S.', time.gmtime(now - day * 86400 - rnd.randint(0, 9 * 3600))) + f'{i % 1000:03d}Z'
        won = rnd.random() < (0.68 if day % 7 in (0, 2, 5) else 0.42)
        if won != bool(g.get('win')):
            g['win'] = won
            g['mine'], g['foes'] = g['mine'], g['foes']
        out.append(g)
    return sorted(out, key=lambda g: g['t'], reverse=True)


bb['players'][own] = bb['players'][own] + older(bb['players'][own])
kept.update(games=bb['players'][own][:60], more=False, count=2840, since='2026-09-02T18:00:00Z')


badge = {}
for r in film['routes']:
    def walk(o):
        if isinstance(o, dict):
            if o.get('rankIcon') and o.get('rank'):
                badge[o['rank']] = o['rankIcon']
            for v in o.values(): walk(v)
        elif isinstance(o, list):
            for v in o: walk(v)
    walk(r['body'])
def badge_of(rank):
    return badge.get(rank) or OPP.get(rank.split()[0])


OPP = {r['n']: r['i'] for r in json.load(open(f'{HERE}/outdraft-mythic.json'))['ranks']}


def card(tag, name, rank, ri, b, bn, art, overall, kind, scores, theme=None, sup=False):
    tops = {99: 1, 95: 4, 90: 9, 85: 17, 80: 27, 75: 38, 70: 49, 65: 60, 60: 71, 55: 80, 50: 88}
    return {'path': '/api/bubble/rating', 'q': {'tag': tag}, 'body': {
        'tag': tag, 'name': name, 'rank': rank, 'rankIndex': ri, 'rankIcon': None,
        'brawler': {'id': b, 'name': bn, 'art': 'https://brawlzone.net' + art, 'icon': None},
        'supporter': sup, 'theme': theme, 'players': 30463, 'days': 28,
        'card': {'overall': overall, 'type': kind, 'games': 86, 'basis': 'ranked',
                 'stats': [{'k': k, 's': v, 't': tops[min(tops, key=lambda x: abs(x - v))]} for k, v in zip(('wins', 'damage', 'kills', 'survival', 'star', 'pool'), scores)]}}}


ART = json.load(open(f'{HERE}/film_art.json'))
cards = [
    card(own, 'Nova', 'Mythic III', 14, 16000005, 'Spike', ART['Spike'], 77, 'damage', (83, 90, 80, 72, 82, 70), '', True),
    card(friends[0], 'Kiro', 'Legendary I', 15, 16000011, 'Mortis', ART['Mortis'], 82, 'kills', (84, 76, 94, 68, 88, 66), 'galaxy', True),
    card(friends[1], 'Luna', 'Mythic III', 14, 16000015, 'Piper', ART['Piper'], 76, 'survival', (72, 80, 70, 88, 68, 77)),
    card(friends[2], 'Zed', 'Gold III', 8, 16000014, 'Bo', ART['Bo'], 64, 'kills', (77, 78, 77, 76, 78, 59)),
    card(friends[3], 'Mika', 'Masters I', 18, 16000023, 'Leon', ART['Leon'], 91, 'star', (93, 88, 92, 86, 98, 84), 'ruby', True),
]
BANDS = [('Bronze', 40, 48), ('Silver', 49, 56), ('Gold', 57, 64), ('Diamond', 65, 71), ('Mythic', 72, 78), ('Legendary', 79, 86), ('Masters', 87, 94), ('Pro', 95, 99)]
for c in cards:
    k = min(c['body']['rankIndex'] // 3, 7)
    n, f, t = BANDS[k]
    c['body']['players'] = 8971
    c['body']['rankIcon'] = badge_of(c['body']['rank'])
    c['body']['card'].update(v=2, band={'from': f, 'to': t, 'rank': n, 'next': None if k == 7 else {'rank': BANDS[k + 1][0], 'from': BANDS[k + 1][1], 'icon': badge_of(BANDS[k + 1][0] + ' I')}})
PRIZE = {'giveaway': 'gw2', 'draw': 9, 'prize': 'Whale Watch Nita', 'url': 'https://brawlzone.net/giveaway', 'until': '2026-12-31T20:00:00Z'}
film['routes'] = cards + [r for r in film['routes'] if r['path'] not in ('/api/bubble/keep', '/api/bubble/kept', '/api/bubble/prize')] + [
    {'path': '/api/bubble/keep', 'body': {'ok': True, 'count': 2840, 'since': '2026-09-02T18:00:00Z'}},
    {'path': '/api/bubble/kept', 'body': kept},
    {'path': '/api/bubble/prize', 'body': {'prizes': [PRIZE]}},
]
# 2.1: every brawler, the numbers Outdraft goes by and a made-up club.
LEAGUE = [('Masters I', 18), ('Legendary III', 17), ('Legendary II', 16), ('Legendary I', 15), ('Mythic III', 14), ('Mythic II', 13), ('Mythic I', 12), ('Diamond III', 11), ('Diamond II', 10), ('Gold III', 8)]
CLUB = ['Mika', 'Orbit', 'Kiro', 'Sunny', 'Pixel', 'Juno', 'Nova', 'Luna', 'Echo', 'Rook', 'Zed', 'Tango', 'Wisp', 'Comet']
say('badges', badge)
BADGES = ''
club = {'club': {'name': 'Night Shift', 'members': [
    {'key': f'm{i}', 'name': n, 'elo': None if i > 12 else 8412 - i * 431, 'rank': None if i > 12 else LEAGUE[min(i * 3 // 4, 9)][0], 'rankIcon': None if i > 12 else badge_of(LEAGUE[min(i * 3 // 4, 9)][0])} for i, n in enumerate(CLUB)]}, 'you': 'm6'}
club['club']['you'] = 'm6'
film['routes'] += [{'path': '/api/bubble/club', 'body': club}, {'path': '/api/bubble/brawlers', 'body': json.load(open(f'{HERE}/brawlers.json'))}]
film['routes'] += [{'path': '/api/bubble/outdraft', 'q': {'rank': r}, 'body': json.load(open(f'{HERE}/outdraft-{r}.json'))} for r in ('mythic', 'legendary', 'masters')]
# 2.2: this week's five maps, the squad's points, and a lost game to draft again.
def monday(plus=0):
    t = time.gmtime()
    return time.strftime('%Y-%m-%d', time.gmtime(time.time() - t.tm_wday * 86400 + plus * 86400))


WK = json.load(open(f'{HERE}/outdraft-mythic.json'))
WK['maps'] = WK['maps'][:5]
WK.update(week=monday(), next=monday(7))
rnd22 = random.Random(22)
IDS = [b['id'] for b in json.load(open(f'{HERE}/brawlers.json'))['brawlers']]


def score(n, low=330, high=690):
    return [{'p': rnd22.randint(low, high), 'b': rnd22.sample(IDS, 3)} if i < n else None for i in range(5)]


SCORES = {friends[0]: score(5), friends[1]: score(3), friends[3]: score(5, 420, 740)}


def weekly_routes(done):
    results = dict(SCORES)
    if done:
        results[own] = score(5, 450, 700)
    return [{'path': '/api/bubble/weekly', 'body': WK},
            {'path': '/api/bubble/weekly/scores', 'body': {'week': WK['week'], 'results': results, 'place': {'n': 212, 'of': 4830} if done else None}}]


coach = json.load(open(f'coach-{own}.json')) if os.path.exists(f'coach-{own}.json') else {}
LOST = next((g for g in bb['players'][own] if g.get('win') is False and g['kind'] == 'R' and len(g['mine']) == 3 and g['t'] in coach), None) or next(
    g for g in bb['players'][own] if g.get('win') is False and g['kind'] == 'R' and len(g['mine']) == 3)
SET = [g['t'] for g in bb['players'][own] if g['mk'] == LOST['mk'] and [x['t'] for x in g['foes']] == [x['t'] for x in LOST['foes']]]
say('lost', LOST['t'], LOST['t'] in coach, 'games', len(SET))


def tries(g, i):
    out = [x['b'] for x in g['mine'] + g['foes']]
    free = [b for b in IDS if b not in out]
    foes = [x['b'] for x in g['foes']]
    l = [{'id': b, 'c': round(rnd22.gauss(40.5, 5), 1), 'm': round(rnd22.uniform(44, 58), 1) if rnd22.random() > .1 else None, 'b': rnd22.sample(foes, rnd22.choice((0, 0, 1, 1, 2)))} for b in rnd22.sample(free, 62 if i else 41)]
    return sorted(l, key=lambda x: -x['c'])


film['routes'].append({'path': '/api/bubble/redraft', 'body': {'chance': 41.3, 'theirs': [x['b'] for x in LOST['foes']],
    'slots': [{'id': x['b'], 'm': 49.2, 'tries': tries(LOST, i)} for i, x in enumerate(sorted(LOST['mine'], key=lambda x: -x.get('you', 0)))],
    'brawlers': json.load(open(f'{HERE}/brawlers.json'))['brawlers']}})


def film_in(done=False):
    json.dump({**film, 'routes': weekly_routes(done) + film['routes']}, open('film.json', 'w'))
    private_file('film.json', 'film.json')


film_in()
coach_files()
private_file(f'{HERE}/film_backdrop.png', 'backdrop.png')
private_file(f'{HERE}/film_icon.png', 'player_icon.png')


def pictures():
    """Cloudflare stops most of the emulator's picture requests: the site's own art goes in beforehand, under the names Widgets.file gives it."""
    import hashlib, shutil, tarfile
    pub = os.path.abspath(f'{HERE}/../../public')
    shutil.rmtree('pics', ignore_errors=True); os.makedirs('pics')
    n = 0
    for folder in ('icon', 'rank', 'player', 'skin'):
        for f in os.listdir(f'{pub}/fankit/{folder}'):
            url = f'https://brawlzone.net/fankit/{folder}/{f}'
            for key in ([url, 'big:' + url] if folder in ('skin', 'icon') else [url]):
                if folder == 'skin' and not any(f in v for v in ART.values()):
                    continue
                shutil.copy(f'{pub}/fankit/{folder}/{f}', 'pics/' + hashlib.sha1(('v2:' + key).encode()).hexdigest() + '.png'); n += 1
    with tarfile.open('pics.tar', 'w') as t:
        t.add('pics', arcname='widget-images')
    adb('push', 'pics.tar', '/data/local/tmp/pics.tar')
    say('tar', sh(f'chmod 644 /data/local/tmp/pics.tar; run-as {PKG} tar -xf /data/local/tmp/pics.tar -C files 2>&1 | tail -2', t=120).strip())
    say('pictures', n)


pictures()

yesterday = time.strftime('%Y-%m-%d', time.localtime(time.time() - 86400))
prefs('brawlzone-account', f'<string name="tag">{own}</string>')
prefs('brawlzone-friends', '<string name="tags">' + html.escape(json.dumps(friends)) + '</string>')
prefs('brawlzone-ads', f'<boolean name="removed" value="true" />\n<string name="token">qa-test-{own}</string>')
prefs('brawlzone-bubble-look', '<string name="ring">phoenix</string>\n<string name="size">large</string>')
prefs('brawlzone-gifts', f'<string name="cal_day">{yesterday}</string>\n<int name="cal_count" value="5" />\n<string name="offered">{time.strftime("%Y-%m-%d")}</string>')
prefs('brawlzone-start', '<boolean name="hidden" value="true" />\n<boolean name="done" value="true" />')
prefs('brawlzone-onboarding', '<boolean name="done" value="true" />')
prefs('brawlzone-lang', '<string name="lang">en</string>')
prefs('brawlzone-welcome', '<boolean name="bubble_used" value="true" />')
prefs('brawlzone-pass', '<set name="owned">\n<string>sunrise</string>\n<string>galaxy</string>\n'
      '<string>lava</string>\n<string>spark</string>\n<string>ember</string>\n</set>')
sh('logcat -c; logcat -b crash -c')
live = subprocess.Popen(['adb', 'logcat', '-b', 'main,system,crash', '-v', 'time', '*:W', 'ActivityManager:I', 'Ads:I', 'BubbleAds:V'], stdout=open(f'{OUT}/live.txt', 'w'))



# ------------------------------------------------------------------ 2.0
NAV_Y = 2252
NAV = {'home': 88, 'season': 268, 'builds': 448, 'feed': 628, 'squad': 808, 'profile': 988}


RTL = False


def nav(name, wait=3.5):
    ensure()
    x = NAV[name]
    # Arabic turns the bar around.
    tap_xy(1080 - x if RTL else x, NAV_Y, wait=wait)


def front(wait=3):
    sh(f'am start -n {ACT}'); time.sleep(wait)


def ensure():
    """Back in the app if a tap too many left it, and an end to the run if the emulator is gone."""
    f = sh('dumpsys window | grep mCurrentFocus', t=40)
    if not f.strip():
        raise RuntimeError('emulator gone')
    if f'{PKG}/{APP}.MainActivity' not in f and f'{PKG}/{APP}.HomeActivity' not in f:
        say('outside:', f.strip()[:140]); back(); front(6)


def down(name, n, a=1900, b=650):
    for i in range(n):
        swipe(a, b, 700)
        shot(f'{name}{i}')


def top():
    for _ in range(6):
        sh('input swipe 540 700 540 2100 120'); time.sleep(0.3)
    time.sleep(1.2)


def back():
    sh('input keyevent 4'); time.sleep(1.8)


def texts(label):
    say(label, [n.get('text') for n in nodes() if n.get('text')][:40])


def supporter_mode(on):
    stop()
    if on:
        prefs('brawlzone-ads', f'<boolean name="removed" value="true" />\n<string name="token">qa-test-{own}</string>')
    else:
        prefs('brawlzone-ads', '<boolean name="removed" value="false" />\n<int name="ad_days" value="3" />')


def lang(code):
    prefs('brawlzone-lang', f'<string name="lang">{code}</string>')


def card_days(opened):
    """The overall day by day for the last 24 days, and whether the card has been opened."""
    today = int(time.time() // 86400)
    days = []
    for k, v in enumerate((76, 76, 77, 79, 78, 78, 77, 79, 80, 81, 80, 80, 82, 81, 82, 83, 82, 81, 82, 83, 83, 84)):
        days += [today - 24 + k, v]
    body = f'<string name="days_{own}">{json.dumps(days)}</string>'
    if opened:
        body += f'\n<boolean name="open_{own}" value="true" />'
    prefs('brawlzone-card', body)


def skin(id):
    prefs('brawlzone-skin', f'<string name="skin">{id}</string>')


def card_page(k, first):
    """Home's card, opened. [first]: face down, filmed while it turns over."""
    nav('home', wait=5); shot(f'{k}_home')
    if first:
        record('reveal', 14, lambda: (tap_xy(880, 620, wait=3.2), shot(f'{k}_facedown'), tap_xy(540, 900, wait=6)))
    else:
        tap_xy(200 if RTL else 880, 620, wait=4)
    time.sleep(2); shot(f'{k}_card0'); texts(k)
    down(f'{k}_card', 5)
    back()


def climb(k):
    time.sleep(3); nav('season', wait=3); nav('season', wait=6); shot(f'{k}_climb')
    sh('input swipe 800 900 300 900 300'); time.sleep(1.5); shot(f'{k}_climb2')
    tap_xy(700, 800, wait=1.5); shot(f'{k}_climb3')


def battles(k, deep):
    nav('feed', wait=8)
    tap_xy(539, 800, wait=6); shot(f'{k}_heat')
    if not deep:
        return
    swipe(1700, 900, 600); shot(f'{k}_heat2')
    top()
    step('day', lambda: (tap_xy(620, 1500, wait=4), shot(f'{k}_day')))
    step('match', lambda: (nav('feed', wait=4), top(), tap_xy(260, 800, wait=4), tap_xy(540, 1640, wait=5), shot(f'{k}_match'), down(f'{k}_match', 3), back()))


def squad(k):
    nav('squad', wait=8); shot(f'{k}_squad')
    tap_xy(520 if RTL else 560, 620, wait=5); shot(f'{k}_friendcard'); down(f'{k}_friendcard', 2); back()


def supporter_page(k):
    sh(f"am start -n {PKG}/{APP}.SupporterActivity --es from tour"); time.sleep(6)
    shot(f'{k}_sup0'); down(f'{k}_sup', 6); top()
    for _ in range(5):
        if find(has='Ruby') is not None:
            break
        swipe(1500, 900, 600)
    tap(has='Ruby', wait=4); shot(f'{k}_sup_ruby'); back()


def settings_look(k):
    nav('home', wait=4)
    tap(id='home_settings', wait=4, xy=(980, 215)); tap_xy(790, 800, wait=4); shot(f'{k}_look'); back(); back()


def widget(k):
    """The Player Card on the launcher, through the app's own Add button."""
    nav('home', wait=4)
    tap(id='home_settings', wait=4, xy=(980, 215)); tap_xy(290, 1120, wait=4); shot(f'{k}_widgets')
    tap(has='Add', wait=4); shot(f'{k}_widget_ask')
    tap(has='Add automatically', wait=3) or tap(has='Add to', wait=3)
    sh('input keyevent 3'); time.sleep(4); shot(f'{k}_widget'); front(4); back(); back()


def panel(k):
    """The panel over a home screen, phone on its side. Cloudflare keeps its page away: this is about the bar and the frame."""
    sh(f'am start-foreground-service -n {SVC}'); time.sleep(4)
    sh('input keyevent 3'); time.sleep(2)
    sh('settings put system user_rotation 1'); time.sleep(4)
    sh(f'am startservice -n {SVC} -a {APP}.OPEN_PANEL --es tab meta'); time.sleep(9); shot(f'{k}_panel')
    sh('settings put system user_rotation 0'); time.sleep(4); shot(f'{k}_panel_up')
    sh(f'am stopservice {SVC}'); time.sleep(2)



# ------------------------------------------------------------------ 2.1


def ads(k, full=True):
    nav('home', wait=9); shot(f'{k}_home')
    nav('feed', wait=10); shot(f'{k}_feed')
    for i in range(3):
        swipe(1900, 900, 700); shot(f'{k}_feed{i}')
    nav('home', wait=5); shot(f'{k}_home_again')
    nav('season', wait=8); shot(f'{k}_season')
    for i in range(4 if full else 2):
        swipe(1900, 900, 700); shot(f'{k}_season{i}')
    if not full:
        return
    top()
    tap_xy(540, 484, wait=4); tap_xy(540, 546, wait=4); shot(f'{k}_stats')
    for i in range(2):
        swipe(1900, 900, 700); shot(f'{k}_stats{i}')
    nav('squad', wait=5); shot(f'{k}_squad')


def rings(k):
    sh(f'am start -n {PKG}/{APP}.PassActivity'); time.sleep(4); shot(f'{k}_pass_first'); tap_xy(540, 1840, wait=2); shot(f'{k}_pass_shut')
    time.sleep(6)
    for i in range(4):
        swipe(1900, 900, 700); shot(f'{k}_pass{i}')
    back()


NAMES21 = [b['name'] for b in json.load(open(f'{HERE}/brawlers.json'))['brawlers']]


def levels_prefs(seen=True):
    """A collection of forty: a diamond or two, some gold, the rest on the way."""
    ids = [b['id'] for b in json.load(open(f'{HERE}/brawlers.json'))['brawlers']]
    rnd = random.Random(11); rnd.shuffle(ids)
    first = [16000005, 16000011, 16000015, 16000023, 16000014, 16000000, 16000001]
    ids = first + [i for i in ids if i not in first]
    wins = [141, 97, 79, 52, 37, 31, 29, 26, 22, 19, 17, 16, 14, 12, 11, 10, 9, 8, 7, 7, 6, 5, 5, 4, 4, 3, 3, 2, 2, 2, 1, 1, 1, 1, 0, 0]
    led = {'2026-02-05': {str(i): [int(w * 1.7) + 2, w, w // 6] for i, w in zip(ids, wins)}}
    body = f'<string name="l_{own}">{html.escape(json.dumps(led))}</string>\n<boolean name="full_{own}" value="true" />'
    if seen:
        steps = [1, 2, 3, 5, 8, 11, 15, 20, 25, 30, 38, 47, 57, 68, 80, 95, 112, 132, 155, 180]
        lv = {str(i): sum(w >= s for s in steps) for i, w in zip(ids, wins)}
        for i in (16000015, 16000001, 16000011):
            lv[str(i)] = max(0, lv[str(i)] - 1)
        body += f'\n<string name="seen_{own}">{html.escape(json.dumps(lv))}</string>'
    prefs('brawlzone-levels', body)


def bounds(n):
    return list(map(int, re.findall(r'-?\d+', n.get('bounds'))))


def inner(name, extra='', wait=5):
    say(sh(f'am start -n {PKG}/{APP}.{name} {extra}').strip()[-120:]); time.sleep(wait)


def levels(k, deep=True):
    inner('LevelsActivity', '--es from tour'); shot(f'{k}_lv0')
    if not deep:
        swipe(1900, 900, 700); shot(f'{k}_lv1'); back(); return
    time.sleep(3); shot(f'{k}_lv0b')
    for _ in range(3):
        tap_xy(540, 1754, wait=2.4)  # Got it, for each level-up
    for i in (1, 2, 3):
        swipe(1900, 900, 700); shot(f'{k}_lv{i}')
    top(); swipe(1900, 900, 700)
    tap_xy(200, 1500, wait=3); shot(f'{k}_lv_sheet'); back(); back()


def club(k):
    nav('squad', wait=5); tap_xy(945, 956, wait=1); shot(f'{k}_club_early')  # while the page still loads
    time.sleep(8); shot(f'{k}_club_hidden')
    nav('home', wait=4); tap_xy(990, 215, wait=4); tap_xy(540, 420, wait=4); shot(f'{k}_set_club')
    tap_xy(930, 719, wait=2); shot(f'{k}_set_club1'); back(); back()
    nav('squad', wait=8); shot(f'{k}_club_back')
    tap_xy(945, 956, wait=2); shot(f'{k}_club_hidden2')


COL = [114 + 170 * i for i in range(6)]
ROWS = (1170, 1380, 1590, 1800)


def gold(low=0):
    """The middle of the first wide gold button on the screen at or under `low`, or None."""
    raw = adb('exec-out', 'screencap', raw=True)
    w, h = struct.unpack('<II', raw[:8])
    px = raw[len(raw) - w * h * 4:]
    xs = [w * n // 40 for n in range(5, 36)]
    rows = []
    for y in range(low, h, 4):
        n = 0
        for x in xs:
            o = (y * w + x) * 4
            n += px[o] > 225 and 140 < px[o + 1] < 235 and px[o + 2] < 150
        if n >= len(xs) * 0.8:
            rows.append(y)
        elif rows and y - rows[0] > 150:
            break
    return (rows[0] + min(rows[-1], rows[0] + 150)) // 2 if rows else None


def press(low=0, wait=1.0):
    y = gold(low)
    say('gold button', y)
    if y:
        tap_xy(540, y, wait=wait)
    return bool(y)


def play(k):
    """A whole draft: three bans, then whatever is still free, until three are picked."""
    for c in (0, 2, 4):
        tap_xy(COL[c], ROWS[0], wait=0.7)
    if k: shot(f'{k}_od_bans3')
    press(2000)
    if k: shot(f'{k}_od_go')
    free = [(c, y) for y in ROWS[1:] for c in range(6)] + [(c, ROWS[0]) for c in (1, 3, 5)]
    picked = 0
    for c, y in free * 2:
        if picked == 3:
            break
        tap_xy(COL[c], y, wait=0.7)
        if gold(2000):
            if k: shot(f'{k}_od_pick{picked}')
            press(2000, wait=0.6); picked += 1
            if k: shot(f'{k}_od_land{picked}')
        else:
            time.sleep(0.6)
    say('picked', picked)


def outdraft(k, deep=True, rank=None):
    inner('OutdraftActivity', '--es from tour', 8); shot(f'{k}_od_lobby')
    if rank is not None:
        tap_xy((200, 540, 880)[rank], 900, wait=5); shot(f'{k}_od_rank')
    press(wait=3); shot(f'{k}_od_bans')
    if not deep:
        back(); return
    play(k)
    time.sleep(3); shot(f'{k}_od_end'); time.sleep(3); shot(f'{k}_od_result')
    swipe(1800, 900, 600); shot(f'{k}_od_result2')
    press(wait=3); shot(f'{k}_od_after'); back(); back()


def cards21(k):
    nav('home', wait=6); tap_xy(200 if RTL else 880, 420, wait=5); shot(f'{k}_card0')
    for i in range(3):
        swipe(1900, 900, 700); shot(f'{k}_card{i + 1}')
    back()


def winter(k):
    """Five days on, for the snow: `cmd alarm set-time` works without root here."""
    sh('settings put global auto_time 0')
    ms = int(time.time() * 1000) + 5 * 86400_000
    sh(f'cmd alarm set-time {ms}'); say('clock', sh('date').strip())
    stop(); front(14); nav('home', wait=5); shot(f'{k}_snow')
    tap_xy(790, 1400, wait=3); shot(f'{k}_snow2')
    record('snow', 7, lambda: time.sleep(5))
    tap_xy(540, 940, wait=7); shot(f'{k}_snow_on'); sh('input keyevent 3'); time.sleep(3); shot(f'{k}_snow_bubble')
    front(4)
    inner('PassActivity'); tap_xy(540, 1655, wait=2); tap_xy(540, 1655, wait=2)
    for i in range(3):
        swipe(1900, 900, 700); shot(f'{k}_snow_pass{i}')
    back()


def maps(k, deep=True):
    inner('LevelsActivity', '--es from tour --ez maps true', 7); shot(f'{k}_mp0')
    for n in range(3):
        if not gold():
            break
        press(wait=2.6); shot(f'{k}_mp_up{n}')
    swipe(1900, 900, 700); shot(f'{k}_mp1')
    if deep:
        tap_xy(200, 1300, wait=3); shot(f'{k}_mp_sheet'); back()
        swipe(1900, 900, 700); shot(f'{k}_mp2')
    back()


def weekly_page(k, name, n=2):
    inner('WeeklyActivity', '--es from tour', 8); shot(f'{k}_{name}0')
    for i in range(1, n + 1):
        swipe(1900, 900, 700); shot(f'{k}_{name}{i}')


def weekly(k):
    weekly_page(k, 'wk')
    back()
    inner('OutdraftActivity', '--es from tour --ei weekly_map 0', 5); shot(f'{k}_wd_bans')
    play(None); time.sleep(6); shot(f'{k}_wd_end'); swipe(1800, 900, 600); shot(f'{k}_wd_end2')
    back(); back()
    # One left in the middle: the Bubble starts on the second map.
    inner('OutdraftActivity', '--es from tour --ei weekly_map 1', 5); shot(f'{k}_wd2_bans')
    for c in (0, 2, 4):
        tap_xy(COL[c], ROWS[0], wait=0.7)
    press(2000, wait=4)
    for c, y in [(c, y) for y in ROWS[1:] for c in range(6)]:
        tap_xy(COL[c], y, wait=0.7)
        if gold(2000):
            press(2000, wait=4); break
    shot(f'{k}_wd2_mid'); stop(); front(8)
    weekly_page(k, 'wkmid', 1); back()
    inner('OutdraftActivity', '--es from tour --ei weekly_map 1', 5); shot(f'{k}_wd2_again'); back()


def friend_sheet(k):
    """The week with all five drafted, and a friend's picks beside the player's."""
    film_in(True); stop(); front(8)
    weekly_page(k, 'wkdone', 2)
    tap_xy(540, 1305, wait=3); shot(f'{k}_wk_friend'); swipe(1700, 900, 600); shot(f'{k}_wk_friend2')
    back(); back()


def redraft(k, deep=True):
    t = LOST['t']
    if deep:
        inner('BattleActivity', f'--es tag {own} --esa games {",".join(SET)}', 7); shot(f'{k}_lost0')
        for i in (1, 2):
            swipe(1900, 1000, 700); shot(f'{k}_lost{i}')
        back()
    inner('RedraftActivity', f'--es tag {own} --es games {t}', 8); shot(f'{k}_rd0')
    tap_xy(300, 1500, wait=2.5); shot(f'{k}_rd1')
    if not deep:
        back(); return
    tap_xy(660, 1700, wait=2.5); shot(f'{k}_rd2')
    swipe(1900, 1000, 700); shot(f'{k}_rd3')
    top()
    tap_xy(790, 640, wait=2); shot(f'{k}_rd_slot'); back()


settle()
supporter_mode(False); card_days(True); levels_prefs()
WEEKS = {monday(-7 * i): {m: [g + 3, g, 1] for m, g in zip(list(kept['maps']), [max(0, 7 - i - j) for j in range(12)])} for i in range(1, 9)}
made_levels = open('brawlzone-levels.xml').read().split('<map>\n')[1].rsplit('\n</map>')[0]
prefs('brawlzone-levels', made_levels + f'\n<string name="m_{own}">{html.escape(json.dumps(WEEKS))}</string>\n<string name="mseen_{own}">{html.escape(json.dumps({m: 2 for m in list(kept["maps"])[:9]}))}</string>')
def cold(n, label):
    """Opens the app from nothing n times: a start that never draws its first screen has frozen."""
    froze, times = 0, []
    for i in range(n):
        sh(f'am force-stop {PKG}'); time.sleep(1.5)
        try:
            o = sh(f'timeout 16 am start -W -n {ACT}', t=40)
        except Exception as e:
            o = repr(e)[:80]
        m = re.search(r'TotalTime: (\d+)', o)
        if 'Status: ok' in o and m:
            times.append(int(m.group(1)))
        else:
            froze += 1
            say('cold start froze', label, i + 1, ' '.join(o.split())[:160])
            stuck()
        time.sleep(3)
    say(f'cold starts {label}: {froze} of {n} froze, ms', times)


def same(apk, label, n=6):
    """The same account in a fresh install of either version, then opened from nothing."""
    sh('am force-stop ' + PKG); adb('uninstall', PKG); say(label, adb('install', '-g', apk, t=180).strip()[-20:])
    sh(f'am start -n {ACT}'); time.sleep(6); stop()
    for path, local in list(PUT.items()):
        put(local, path)
    adb('push', 'pics.tar', '/data/local/tmp/pics.tar'); sh(f'chmod 644 /data/local/tmp/pics.tar; run-as {PKG} tar -xf /data/local/tmp/pics.tar -C files', t=120)
    sh(f'am start -n {ACT}'); time.sleep(20); shot('cold_' + label.replace('.', '').replace(' ', '_')); cold(n, label)


prefs('brawlzone-news', '<int name="seen_code" value="70" />')
COLD_ONLY = os.path.exists(f'{HERE}/cold-only')
if COLD_ONLY:
    for apk, label in (('bubble-test.apk', '2.2 a'), ('old-test.apk', '2.1 a'), ('old-test.apk', '2.1 b'), ('bubble-test.apk', '2.2 b')):
        same(apk, label)
    say('freezes', NOTED[0]); open(f'{OUT}/result.txt', 'w').write('crashes of ours: ' + str(len(re.findall(r'Process: ' + re.escape(PKG) + r'\b', sh('logcat -b crash -d')))) + '\n')
    live.terminate(); sys.exit(0)
prefs('brawlzone-news', '<int name="seen_code" value="68" />')
front(30); shot('f_news'); swipe(1500, 800, 500); shot('f_news2')
sh('input keyevent 4'); time.sleep(1); front(4)
settle(120); nav('home', wait=6); shot('f_home0'); swipe(1900, 900, 700); shot('f_home1'); swipe(1900, 900, 700); shot('f_home2'); top()
step('maps', lambda: maps('f'))
step('weekly', lambda: weekly('f'))
step('battles', lambda: (nav('feed', wait=9), shot('f_battles0'), swipe(1500, 1000, 600), shot('f_battles1')))
def between(k):
    """2.3: leaving a match page is a pause for a full-screen ad (Google's sample in the test build), then the app goes on."""
    t = LOST['t']
    inner('BattleActivity', f'--es tag {own} --esa games {",".join(SET)}', 9); shot(f'{k}_bt0')
    sh('input keyevent 4'); time.sleep(5); shot(f'{k}_bt_ad')
    say('between top', sh('dumpsys activity activities | grep -m2 -E "topResumedActivity|ResumedActivity"').strip()[:200])
    for i in range(3):
        sh('input keyevent 4'); time.sleep(2.5)
    shot(f'{k}_bt_after')
    say('after top', sh('dumpsys activity activities | grep -m2 -E "topResumedActivity|ResumedActivity"').strip()[:200])
    front(4)


step('between', lambda: between('f'))


def rank_page(k):
    """2.3: the Season tab's Rank page: the rank-up card (a sample in test builds), then the season goal under the daily goal."""
    nav('season', wait=3); nav('season', wait=8); shot(f'{k}_rank0')
    for i in range(1, 6):
        swipe(1900, 900, 700); shot(f'{k}_rank{i}')
    top()


step('rank', lambda: rank_page('f'))
step('redraft', lambda: redraft('f'))
step('lobby', lambda: (inner('OutdraftActivity', '--es from tour', 8), shot('f_lobby'), back()))
step('friend', lambda: friend_sheet('f'))
RTL = True
stop(); lang('ar'); front(8)
step('ar', lambda: (nav('home', wait=6), shot('ar_home0'), swipe(1900, 900, 700), shot('ar_home1'), top(), maps('ar', False), weekly_page('ar', 'wk', 2), back(), redraft('ar', False)))


RTL = False
stop(); cold(15, '2.2')
if os.path.exists('old-test.apk'):
    sh('am force-stop ' + PKG); adb('uninstall', PKG); say('2.1:', adb('install', '-g', 'old-test.apk', t=120).strip())
    sh(f'am start -n {ACT}'); time.sleep(20); cold(15, '2.1')
open(f'{OUT}/anr-all.txt', 'w').write(sh('dumpsys dropbox --print data_app_anr', t=60)[-600000:])
say('freezes', NOTED[0])
sh('input keyevent 3')

crash = sh('logcat -b crash -d')
open(f'{OUT}/crash.txt', 'w').write(crash)
log = sh('logcat -d -v brief', t=120)
open(f'{OUT}/errors.txt', 'w').write('\n'.join(l for l in log.splitlines() if re.search(
    r'AndroidRuntime|ClassNotFound|NoSuchMethod|FATAL|BubbleService|Film', l))[-200000:])
ours = len(re.findall(r'Process: ' + re.escape(PKG) + r'\b', crash))
open(f'{OUT}/result.txt', 'w').write(f'crashes of ours: {ours}\n')
say('crashes of ours:', ours)
live.terminate()
