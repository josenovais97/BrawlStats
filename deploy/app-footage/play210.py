"""Checks the ads of Bubble 2.1 on an emulator with made-up players (film mode) and Google's sample ads.

No real player anywhere: film_data.py invents Nova and her squad, the app
reads them from files/film.json instead of the site (Film.kt), and posts go
nowhere. Shoots the app's screens (stills + clips) in portrait, then the
bubble over a game scene in landscape (FilmBackdropActivity, test build
only): the live streak look, every look in turn, and a few rings.
Everything lands in out/ for the app film.
"""
import html, json, os, random, re, subprocess, time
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


def shot(name):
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


def put(local, path):
    """A file into the app's own storage without root: the check build is debuggable, so run-as may write there."""
    name = os.path.basename(path)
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
    adb('wait-for-device'); say(sh('pm path com.android.vending').strip())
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
json.dump(film, open('film.json', 'w'))
private_file('film.json', 'film.json')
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


def levels(k, deep=True):
    sh(f'am start -n {PKG}/{APP}.LevelsActivity >/dev/null')  # not exported: only the taps below open it
    nav('home', wait=5)
    for _ in range(4):
        if find(has='Brawler levels') or find(has='مستويات الأبطال'):
            break
        swipe(1700, 1000, 600)
    shot(f'{k}_home_levels')
    tap(has='مستويات الأبطال' if RTL else 'Brawler levels', wait=4); shot(f'{k}_lv0')
    if not deep:
        swipe(1900, 900, 700); shot(f'{k}_lv1'); back(); return
    time.sleep(3); shot(f'{k}_lv0b')
    for i in (1, 2, 3):
        swipe(1900, 900, 700); shot(f'{k}_lv{i}')
    top(); swipe(1900, 900, 700)
    tap_xy(200, 1500, wait=3); shot(f'{k}_lv_sheet'); back()
    ensure_levels = find(has='Almost there')
    if ensure_levels is not None:
        tap(has='Almost there', wait=2); shot(f'{k}_lv_next'); tap(has='Not played', wait=2); shot(f'{k}_lv_new')
    back()


def club(k):
    nav('squad', wait=7); shot(f'{k}_squad')
    tap(has='See all', wait=2) or tap(has='Show all', wait=2); shot(f'{k}_club_all')
    for i in range(2):
        swipe(1800, 900, 700); shot(f'{k}_club{i}')
    top()
    for _ in range(3):
        if find(has='Hide') is not None:
            break
        swipe(1600, 1000, 600)
    tap(has='Hide', wait=2); shot(f'{k}_club_hidden')


def club_switch(k):
    nav('home', wait=4); tap(id='home_settings', wait=4, xy=(980, 215)); shot(f'{k}_set_menu')
    for i in range(3):
        if find(has='Your club') is not None:
            break
        swipe(1800, 900, 700)
    shot(f'{k}_set_club'); tap(has='Your club', wait=2); shot(f'{k}_set_club_on'); back(); nav('squad', wait=4); shot(f'{k}_squad_back')


def pool_taps(n):
    """Taps [n] brawlers of the board that are still open, by name."""
    done = 0
    seen = [x for x in nodes() if (x.get('text') or '') in NAMES21 and bounds(x)[1] > 1000]
    random.Random(len(seen) + n).shuffle(seen)
    for x in seen[:n]:
        a, b, c, d = bounds(x); tap_xy((a + c) // 2, b - 60, wait=0.9); done += 1
    return done


def outdraft(k, deep=True):
    nav('home', wait=5)
    for _ in range(3):
        if find(has='تغلب على الفقاعة' if RTL else 'Outdraft the Bubble') is not None:
            break
        swipe(1600, 1000, 600)
    shot(f'{k}_home_od')
    tap(has='تغلب على الفقاعة' if RTL else 'Outdraft the Bubble', wait=5); shot(f'{k}_od_lobby')
    if deep:
        swipe(1800, 900, 600); shot(f'{k}_od_lobby2'); top()
    tap(has='ابدأ الاختيار' if RTL else 'Start the draft', wait=3); shot(f'{k}_od_bans')
    if not deep:
        back(); return
    texts('board'); pool_taps(3); shot(f'{k}_od_bans3')
    tap_xy(540, 2230, wait=0.6); shot(f'{k}_od_go'); time.sleep(3.2); shot(f'{k}_od_turn')
    for i in range(3):
        for _ in range(4):
            pool_taps(1); shot(f'{k}_od_pick{i}')
            if find(has='Pick ') is not None:
                break
            time.sleep(1.2)
        tap_xy(540, 2230, wait=0.5); shot(f'{k}_od_land{i}'); time.sleep(3.4)
    shot(f'{k}_od_end'); time.sleep(2); shot(f'{k}_od_result'); texts('result')
    swipe(1800, 900, 600); shot(f'{k}_od_result2')
    if find(has='Play again') is not None:
        tap(has='Share', wait=5); shot(f'{k}_od_share'); back()
    back()


def cards21(k):
    nav('home', wait=4); tap_xy(200 if RTL else 880, 620, wait=5); shot(f'{k}_card0')
    for i in range(3):
        swipe(1900, 900, 700); shot(f'{k}_card{i + 1}')
    back()
    if not RTL:
        nav('squad', wait=4); top(); tap_xy(560, 620, wait=5); shot(f'{k}_vs0'); swipe(1900, 1000, 700); shot(f'{k}_vs1'); back()


def season(k):
    nav('season', wait=7)
    tap(has='Brawlers', wait=5); shot(f'{k}_season_brawlers'); swipe(1800, 900, 600); shot(f'{k}_season_brawlers2'); top()
    tap(has='Stats', wait=6)
    for i in range(3):
        swipe(1900, 900, 700); shot(f'{k}_stats{i}')


def winter(k):
    """Two weeks on, for the snow. Without root the clock may refuse: the log says."""
    sh('settings put global auto_time 0')
    ms = int(time.time() * 1000) + 5 * 86400_000
    say('clock', sh(f'cmd alarm set-time {ms}').strip()[:200], sh(f'cmd time_detector set_auto_detection_enabled false').strip()[:120], sh('date').strip())
    stop(); front(12); nav('home', wait=5); shot(f'{k}_snow'); texts('winter'); time.sleep(1); shot(f'{k}_snow1')
    record('snow', 8, lambda: swipe(1500, 1100, 900))
    top(); tap(has='Equip', wait=3); shot(f'{k}_snow2')
    tap(id='home_settings', wait=4, xy=(980, 215)); tap_xy(790, 800, wait=4); shot(f'{k}_snow_look'); swipe(1800, 1000, 600); shot(f'{k}_snow_look2'); back(); back()
    sh(f'am start-foreground-service -n {SVC}'); time.sleep(5); sh('input keyevent 3'); time.sleep(3); shot(f'{k}_snow_bubble')
    sh(f'am stopservice {SVC}'); time.sleep(2); front(4)
    sh(f'am start -n {PKG}/{APP}.PassActivity'); time.sleep(5)
    for i in range(4):
        swipe(1900, 900, 700); shot(f'{k}_snow_pass{i}')
    back()


supporter_mode(False); card_days(True); levels_prefs()
prefs('brawlzone-news', '<int name="seen_code" value="68" />')
front(28)
step('news', lambda: (shot('f_news'), tap(has='See my levels', wait=4), shot('f_news_levels'), back()))
step('card', lambda: cards21('f'))
step('levels', lambda: levels('f'))
step('club', lambda: club('f'))
step('switch', lambda: club_switch('f'))
step('outdraft', lambda: outdraft('f'))
step('season', lambda: season('f'))
supporter_mode(True); levels_prefs(); front(15)
step('sup levels', lambda: levels('s'))
step('sup clip', lambda: (nav('home', wait=3), [swipe(1700, 1000, 600) for _ in range(2) if find(has='Brawler levels') is None], tap(has='Brawler levels', wait=3), record('frames', 8, lambda: swipe(1500, 900, 900)), back()))
stop(); lang('ar'); RTL = True; front(15)
step('ar levels', lambda: levels('ar', False)); step('ar outdraft', lambda: outdraft('ar', False)); step('ar squad', lambda: (nav('squad', wait=6), shot('ar_squad')))
RTL = False; stop(); lang('en')
step('winter', lambda: winter('w'))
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
