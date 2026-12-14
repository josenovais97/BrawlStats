"""Checks the Bubble 1.53 test build on an emulator with made-up players (film mode).

No real player anywhere: film_data.py invents Nova and her squad, the app
reads them from files/film.json instead of the site (Film.kt), and posts go
nowhere. Shoots the app's screens (stills + clips) in portrait, then the
bubble over a game scene in landscape (FilmBackdropActivity, test build
only): the live streak look, every look in turn, and a few rings.
Everything lands in out/ for the app film.
"""
import html, json, re, subprocess, time
from xml.etree import ElementTree as ET

PKG = 'net.brawlzone.bubble.test'
APP = 'net.brawlzone.bubble'
ACT = f'{PKG}/{APP}.MainActivity'
SVC = f'{PKG}/{APP}.BubbleService'
OUT = 'out'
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
    open(f'{OUT}/{name}.png', 'wb').write(png)
    say('shot', name, len(png))


def nodes(tries=3):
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
    say('---', name)
    try:
        f()
    except Exception as e:
        say('FAILED', name, repr(e)[:300])


def prefs(name, body):
    xml = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n" + body + '\n</map>\n'
    open('p.xml', 'w').write(xml)
    adb('push', 'p.xml', '/data/local/tmp/p.xml')
    d = f'/data/data/{PKG}/shared_prefs'
    sh(f"u=$(stat -c %u /data/data/{PKG}); mkdir -p {d}; cp /data/local/tmp/p.xml {d}/{name}.xml; "
       f"chown -R $u:$u {d}; chmod 771 {d}; chmod 660 {d}/*.xml; restorecon -R {d}")


def private_file(local, name):
    adb('push', local, f'/data/local/tmp/{name}')
    d = f'/data/data/{PKG}/files'
    sh(f"u=$(stat -c %u /data/data/{PKG}); mkdir -p {d}; cp /data/local/tmp/{name} {d}/{name}; "
       f"chown -R $u:$u {d}; chmod 771 {d}; chmod 660 {d}/{name}; restorecon -R {d}")


def coach_files():
    d = f'/data/data/{PKG}/files/battles'
    for tag in (own, friends[0]):
        adb('push', f'coach-{tag}.json', f'/data/local/tmp/coach-{tag}.json')
        sh(f"u=$(stat -c %u /data/data/{PKG}); mkdir -p {d}; cp /data/local/tmp/coach-{tag}.json {d}/; chown -R $u:$u {d}; chmod 771 {d}; chmod 660 {d}/*; restorecon -R {d}")


def stop():
    sh(f'am force-stop {PKG}')
    time.sleep(1)


def demo_bar():
    sh('settings put global sysui_demo_allowed 1')
    for c in ('enter', 'clock -e hhmm 2003', 'battery -e level 87 -e plugged false', 'network -e wifi show -e level 4',
              'network -e mobile show -e datatype 5g -e level 4', 'notifications -e visible false'):
        sh('am broadcast -a com.android.systemui.demo -e command ' + c + ' >/dev/null')


# ------------------------------------------------------------------ setup
adb('root'); time.sleep(3); adb('wait-for-device')
say(adb('install', '-r', '-g', 'bubble-test.apk', t=180).strip())
sh('settings put system firebase.test.lab true')  # no usage counts from here
sh(f'appops set {PKG} SYSTEM_ALERT_WINDOW allow')
sh(f'pm grant {PKG} android.permission.POST_NOTIFICATIONS')
sh('settings put system accelerometer_rotation 0; settings put system user_rotation 0')
sh('settings put global stay_on_while_plugged_in 3; input keyevent 82; svc power stayon true')
sh('cmd uimode night yes')
sh('settings put secure immersive_mode_confirmations confirmed')
demo_bar()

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
kept.update(games=bb['players'][own][:60], more=False, count=2840, since='2026-09-02T18:00:00Z')
PRIZE = {'giveaway': 'gw2', 'draw': 9, 'prize': 'Whale Watch Nita', 'url': 'https://brawlzone.net/giveaway', 'until': '2026-12-31T20:00:00Z'}
film['routes'] = [r for r in film['routes'] if r['path'] not in ('/api/bubble/keep', '/api/bubble/kept', '/api/bubble/prize')] + [
    {'path': '/api/bubble/keep', 'body': {'ok': True, 'count': 2840, 'since': '2026-09-02T18:00:00Z'}},
    {'path': '/api/bubble/kept', 'body': kept},
    {'path': '/api/bubble/prize', 'body': {'prizes': [PRIZE]}},
]
json.dump(film, open('film.json', 'w'))
private_file('film.json', 'film.json')
coach_files()
private_file(f'{HERE}/film_backdrop.png', 'backdrop.png')
private_file(f'{HERE}/film_icon.png', 'player_icon.png')

yesterday = time.strftime('%Y-%m-%d', time.localtime(time.time() - 86400))
prefs('brawlzone-account', f'<string name="tag">{own}</string>')
prefs('brawlzone-friends', '<string name="tags">' + html.escape(json.dumps(friends)) + '</string>')
prefs('brawlzone-ads', f'<boolean name="removed" value="true" />\n<string name="token">qa-test-{own}</string>')
prefs('brawlzone-bubble-look', '<string name="ring">phoenix</string>\n<string name="size">large</string>')
prefs('brawlzone-gifts', f'<string name="cal_day">{yesterday}</string>\n<int name="cal_count" value="5" />')
prefs('brawlzone-start', '<boolean name="hidden" value="true" />\n<boolean name="done" value="true" />')
prefs('brawlzone-onboarding', '<boolean name="done" value="true" />')
prefs('brawlzone-lang', '<string name="lang">en</string>')
prefs('brawlzone-welcome', '<boolean name="bubble_used" value="true" />')
prefs('brawlzone-pass', '<set name="owned">\n<string>prism</string>\n<string>sunrise</string>\n<string>galaxy</string>\n'
      '<string>lava</string>\n<string>spark</string>\n<string>ember</string>\n</set>')
sh('logcat -c; logcat -b crash -c')
live = subprocess.Popen(['adb', 'logcat', '-b', 'main,system,crash', '-v', 'time', '*:W', 'ActivityManager:I'], stdout=open(f'{OUT}/live.txt', 'w'))


# ------------------------------------------------------------------ 1.53: every game kept, a won skin, four rings, three effects
NAV_Y = 2252
NAV = {'home': 88, 'season': 268, 'builds': 448, 'feed': 628, 'squad': 808, 'profile': 988}


def nav(name, wait=3.5):
    tap(f'nav_{name}', wait=wait, xy=(NAV[name], NAV_Y))


def front(wait=3):
    sh(f'am start -n {ACT}'); time.sleep(wait)


def down(name, n, a=1800, b=700):
    for i in range(n):
        swipe(a, b, 700)
        shot(f'{name}{i}')


def top():
    for _ in range(5):
        sh('input swipe 540 700 540 2100 120'); time.sleep(0.3)
    time.sleep(1.2)


def back():
    sh('input keyevent 4'); time.sleep(1.8)


def texts(label):
    say(label, [n.get('text') for n in nodes() if n.get('text')][:30])


def prize_check():
    """The hourly job: asks for prizes (and restores kept games); a new skin is announced."""
    front(10)
    out = sh(f'cmd jobscheduler run -f {PKG} 4711')
    say('job', out.strip())
    time.sleep(20)
    got = sh(f'cat /data/data/{PKG}/shared_prefs/brawlzone-prize.xml')
    say('prize prefs', 'list' in got)
    if 'name="list"' not in got:
        prefs('brawlzone-prize', '<string name="list">' + html.escape(json.dumps([PRIZE])) + '</string>')
        say('prize seeded by hand')
    sh('cmd statusbar expand-notifications'); time.sleep(3); shot('a00_notifications')
    sh('cmd statusbar collapse'); time.sleep(1.5)


def home(k='a1'):
    stop(); front(12); nav('home', wait=4)
    shot(f'{k}0_home'); texts('home')
    down(f'{k}1_home_down', 3)
    top()


def history(k='b'):
    front(); nav('feed', wait=10)
    shot(f'{k}0_history'); texts('history')
    down(f'{k}1_history_down', 2)
    top()


def supporter(k='c'):
    sh(f"am start -n {PKG}/{APP}.SupporterActivity --es from film"); time.sleep(6)
    shot(f'{k}0_supporter'); texts('supporter')
    down(f'{k}1_supporter_down', 3)
    top()


def rings_and_effects():
    supporter()
    for ring in ('Sakura', 'Volt', 'Abyss', 'Shadow King'):
        for _ in range(4):
            if find(has=ring):
                break
            swipe(1700, 1200, 700)
        if tap(has=ring, wait=2.5):
            shot('c2_' + ring.split()[0].lower())
    for fx in ('Lightning', 'Crowns', 'Snow'):
        top()
        for _ in range(5):
            if find(has=fx):
                break
            swipe(1700, 1200, 700)
        n = find(has=fx)
        if n is None:
            say('not found', fx)
            continue
        a, b, c, d = map(int, re.findall(r'-?\d+', n.get('bounds')))
        record('c3_' + fx.lower(), 10, lambda: (time.sleep(2), sh(f'input tap {(a + c) // 2} {(b + d) // 2}')))
    back()


def bubble():
    for ring in ('sakura', 'volt', 'abyss', 'shadow'):
        stop()
        prefs('brawlzone-bubble-look', f'<string name="ring">{ring}</string>\n<string name="size">large</string>\n<boolean name="streak_fx" value="false" />')
        sh(f'am start -n {PKG}/{APP}.FilmBackdropActivity'); time.sleep(4)
        sh(f'am start-foreground-service -n {SVC}'); time.sleep(5)
        sh(f'am start -n {PKG}/{APP}.FilmBackdropActivity'); time.sleep(3)
        shot(f'd_{ring}')
        record(f'd_{ring}_turning', 5, lambda: None)
        sh(f'am stopservice {SVC}')
    stop()
    prefs('brawlzone-bubble-look', '<string name="ring">phoenix</string>\n<string name="size">large</string>')


def language(code):
    stop()
    prefs('brawlzone-lang', f'<string name="lang">{code}</string>')
    home(f'e_{code}_a')
    history(f'e_{code}_b')
    supporter(f'e_{code}_c'); back()


def free():
    """Before buying: the locked line, and what it opens. No prize card either."""
    stop()
    prefs('brawlzone-lang', '<string name="lang">en</string>')
    prefs('brawlzone-ads', '<boolean name="removed" value="false" />\n<int name="ad_days" value="1" />')
    home('f_a')
    history('f_b')
    if tap(has='older than 100 days', wait=6):
        shot('f_c_offer'); texts('offer'); down('f_c_offer_down', 2); back()
    else:
        say('locked line not found')


def year(k='y'):
    """The year in review: Home's card, then every page of the story."""
    stop(); front(12); nav('home', wait=6)
    shot(f'{k}0_home0')
    for i in range(1, 3):
        swipe(1700, 1000, 700)
        shot(f'{k}0_home{i}')
    sh(f'am start -n {PKG}/{APP}.YearActivity'); time.sleep(6)
    for i in range(9):
        shot(f'{k}1_page{i}')
        x = 160 if k.startswith('ar') else 900
        tap_xy(x, 1600, wait=2.5)
    back()


def stats(k='s'):
    front(); nav('feed', wait=10)
    tap(has='Stats', wait=6, xy=(539, 726))
    shot(f'{k}0_stats')
    down(f'{k}1_stats_down', 2)
    top()


def rings_line(k='r'):
    sh(f"am start -n {PKG}/{APP}.SupporterActivity --es from film"); time.sleep(6)
    down(f'{k}_supporter_down', 3)
    back()


def free_year():
    stop()
    prefs('brawlzone-lang', '<string name="lang">en</string>')
    prefs('brawlzone-ads', '<boolean name="removed" value="false" />\n<int name="ad_days" value="1" />')
    year('f_y')
    stats('f_s')


def arabic_year():
    stop()
    prefs('brawlzone-lang', '<string name="lang">ar</string>')
    year('ar_y')
    prefs('brawlzone-lang', '<string name="lang">en</string>')


def settings_pages():
    """Settings: the list, then each group."""
    stop(); front(12); nav('home', wait=5)
    tap(id='home_settings', wait=4, xy=(980, 215))
    shot('g0_settings'); down('g0_settings_down', 2); top()
    for i, name in enumerate(('Account', 'Alerts', 'Look', 'Widgets', 'App')):
        if tap(has=name, wait=3):
            shot(f'g{i + 1}_{name.lower()}'); down(f'g{i + 1}_{name.lower()}_down', 2)
            back()
    back()


def daily_tab():
    """The daily challenge as the app shows it: open, type, guess, the other puzzles."""
    stop(); front(12); nav('home', wait=5)
    tap(has='Daily challenge', wait=10, xy=(290, 1760))
    shot('h0_daily'); down('h0_daily_down', 3)
    top()
    tap(has='Tap a face', wait=2, xy=(540, 1580))
    sh('input text Sh'); time.sleep(2)
    shot('h1_typing')
    sh('input keyevent 66'); time.sleep(3)
    shot('h2_guess')
    back(); time.sleep(1)
    shot('h3_after_back')
    for i in range(3):
        swipe(1700, 900, 600)
        shot(f'h4_scroll{i}')
    record('h5_daily_clip', 20, lambda: (time.sleep(1), [swipe(1800, 700, 500) for _ in range(4)], [swipe(700, 1800, 500) for _ in range(4)]))


def home_full(k='k'):
    stop(); front(12); nav('home', wait=6)
    shot(f'{k}0_home')
    down(f'{k}0_home_down', 3)


def story(k='w'):
    """The Wrapped-style story: each page twice (while it moves, then settled), then a clip of it turning by itself."""
    stop(); front(10)
    sh(f'am start -n {PKG}/{APP}.YearActivity'); time.sleep(1.2)
    for i in range(9):
        shot(f'{k}{i}_a')
        time.sleep(1.8)
        shot(f'{k}{i}_b')
        tap_xy(900, 1600, wait=0.8)
    back()
    sh(f'am start -n {PKG}/{APP}.YearActivity'); time.sleep(0.5)
    record(f'{k}_clip', 28, lambda: time.sleep(27))
    back()


def settings_look(k='g'):
    stop(); front(12); nav('home', wait=5)
    tap(id='home_settings', wait=4, xy=(980, 215))
    shot(f'{k}0_settings'); down(f'{k}0_settings_down', 2); top()
    for i, (name, xy) in enumerate((('account', (540, 490)), ('alerts', (290, 800)), ('look', (790, 800)), ('widgets', (290, 1120)), ('app', (790, 1120)))):
        tap_xy(*xy, wait=3)
        shot(f'{k}{i + 1}_{name}'); down(f'{k}{i + 1}_{name}_down', 2)
        back()
    back()


def free_look():
    stop()
    prefs('brawlzone-lang', '<string name="lang">en</string>')
    prefs('brawlzone-ads', '<boolean name="removed" value="false" />\n<int name="ad_days" value="1" />')
    home_full('fk')
    settings_look('fg')
    story('fw')


def profile_tab():
    nav('profile', wait=6)
    shot('p0_profile_tab')


for name, f in (('home', home_full), ('profile', profile_tab)):
    step(name, f)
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
