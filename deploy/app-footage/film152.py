"""Films the Bubble test build on an emulator with made-up players (film mode).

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


# ------------------------------------------------------------------ 1.51: the coach, the rings, what Supporters get
import os
ONLY = {'home', 'feed', 'perks', 'ar', 'narrow', 'free'}
NAV_Y = 2252
NAV = {'home': 88, 'season': 268, 'builds': 448, 'feed': 628, 'squad': 808, 'profile': 988}
film = json.load(open('film.json'))
battles = next(r['body']['players'] for r in film['routes'] if r['path'] == '/api/bubble/battles')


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


def match_page(tag, games, name, n=4):
    sh(f"am start -n {PKG}/{APP}.BattleActivity --es tag {tag} --esa games {','.join(g['t'] for g in games)}"); time.sleep(6)
    shot(name)
    down(name + '_down', n)
    back()


def a_set(tag):
    """Nova's newest best of three that went to three games."""
    run = []
    for g in battles[tag]:
        if g['kind'] != 'R':
            run = []
            continue
        if run and (run[-1]['mk'] != g['mk'] or [q['b'] for q in run[-1]['mine']] != [q['b'] for q in g['mine']]):
            run = []
        run.append(g)
        if len(run) == 3:
            return run
    return battles[tag][:2]


def lost_set(tag):
    """The newest lost match of two or three games, as one list."""
    runs, run = [], []
    for g in battles[tag]:
        if run and (g['kind'] != 'R' or run[-1]['mk'] != g['mk'] or [q['b'] for q in run[-1]['mine']] != [q['b'] for q in g['mine']]):
            runs.append(run); run = []
        if g['kind'] == 'R':
            run.append(g)
    runs.append(run)
    said = json.load(open(f'coach-{tag}.json'))
    lost = [r for r in runs if len(r) > 1 and sum(g['win'] for g in r) * 2 < len(r)]
    return next((r for r in lost if len(said[r[-1]['t']]['better']) > 1 and len(said[r[0]['t']]['better']) > 1), lost[0] if lost else runs[0])


def won_set(tag):
    return a_set(tag)


def home():
    front(14); nav('home'); time.sleep(3)
    shot('a00_home')
    down('a01_home_down', 3)
    top()


def feed(k='b', scrolls=5, at=None):
    front()
    tap_xy(452, NAV_Y, 8) if k.startswith('h_ar') else nav('feed', wait=8)
    shot(f'{k}00_matches')
    if k == 'b':
        # A mode, then Ranked again: all of Ranked has to come back.
        tap_xy(660, 645, 4); shot('b02_mode'); tap_xy(120, 645, 4); shot('b03_ranked_again')
    down(f'{k}01_matches_down', 2)
    top()
    tap_xy(*(at or (856, 797)), wait=6)
    shot(f'{k}10_coach')
    down(f'{k}11_coach_down', scrolls)
    match_page(own, lost_set(own), f'{k}20_lost', 3)


def won():
    match_page(own, won_set(own), 'b30_won', 3)
    front(); nav('feed', wait=6); top()
    if tap(has='Kiro', wait=4):
        shot('b40_kiro_coach')


def supporter(k='c', lead=None):
    extra = f" --es lead '{lead}'" if lead else ''
    sh(f"am start -n {PKG}/{APP}.SupporterActivity --es from film{extra}"); time.sleep(6)
    shot(f'{k}00_supporter')
    down(f'{k}01_supporter_down', 2)
    top()


def perks():
    supporter()
    tap_xy(725, 1365, 2.5); shot('c10_diamond')
    tap_xy(656, 1800, 2.5); shot('c20_ruby')
    tap_xy(892, 1800, 2.5); shot('c21_galaxy')
    for x, name in ((185, 'confetti'), (422, 'gems'), (658, 'stars'), (892, 'hearts')):
        top(); swipe(1800, 1300, 900)
        shot(f'c30_{name}_before')
        record(f'c3_{name}', 14, lambda: (time.sleep(3), sh(f'input tap {x} 1730')))
    back()


def rings_page():
    sh(f'am start -n {PKG}/{APP}.PassActivity'); time.sleep(6)
    shot('d00_pass'); down('d01_pass_down', 4)
    record('d02_rings', 8, lambda: None)
    back()


def squad():
    front(); nav('squad', wait=7)
    shot('e00_squad')
    down('e01_squad_down', 4)
    top()
    nav('home'); tap('home_settings', wait=3, xy=(1000, 180)); shot('e10_settings')
    if tap(has='Bubble', wait=3):
        shot('e11_look'); down('e12_look_down', 3)


def bubble():
    """Over a game: each ring at its real size, still and turning."""
    for ring in ('ember', 'frost', 'phoenix', 'eclipse', 'royal', 'storm'):
        stop()
        prefs('brawlzone-bubble-look', f'<string name="ring">{ring}</string>\n<string name="size">normal</string>\n<boolean name="streak_fx" value="false" />')
        prefs('brawlzone-pass', '<set name="owned">\n<string>ember</string>\n<string>frost</string>\n<string>royal</string>\n<string>storm</string>\n</set>')
        sh(f'am start -n {PKG}/{APP}.FilmBackdropActivity'); time.sleep(4)
        sh(f'am start-foreground-service -n {SVC}'); time.sleep(5)
        sh(f'am start -n {PKG}/{APP}.FilmBackdropActivity'); time.sleep(3)
        shot(f'f_{ring}')
        sh(f'am stopservice {SVC}')
    stop()
    prefs('brawlzone-bubble-look', '<string name="ring">phoenix</string>\n<string name="size">large</string>')


def language(code):
    stop()
    prefs('brawlzone-lang', f'<string name="lang">{code}</string>')
    front(12)
    feed(f'h_{code}_b', 3, (224, 797) if code == 'ar' else None)
    supporter(f'h_{code}_c'); back()


def narrow(density=540, scale=1.15):
    stop(); prefs('brawlzone-lang', '<string name="lang">en</string>')
    sh(f'wm density {density}; settings put system font_scale {scale}'); time.sleep(3)
    front(12)
    tap('nav_feed', wait=6); shot('i_matches')
    feed('i_b', 5, (843, 998))
    supporter('i_c'); back()
    sh('wm density reset; settings put system font_scale 1.0'); time.sleep(2)


def free():
    """Before buying: what a locked thing opens."""
    stop()
    prefs('brawlzone-lang', '<string name="lang">en</string>')
    prefs('brawlzone-ads', '<boolean name="removed" value="false" />\n<int name="ad_days" value="1" />')
    prefs('brawlzone-bubble-look', '<string name="size">large</string>')
    front(10); nav('home'); down('j00_home_down', 4)
    supporter('j_c', 'Friends list full. Supporters have room for 15.')
    back()


def season():
    """1.52: the rank badges at the side of the elo chart, and in what a finger on it reads."""
    front(6); nav('season', wait=8)
    shot('k00_season')
    down('k01_season_down', 2, 1700, 1000)
    top()
    for y in (1750, 1900, 2000):
        p = subprocess.Popen(['adb', 'shell', f'input swipe 500 {y} 640 {y + 4} 2600'])
        time.sleep(1.7)
        shot(f'k10_hold_{y}')
        p.wait(timeout=20)
        time.sleep(0.8)


def daily():
    """The site's puzzles inside the app: each button on top, then one guess in each."""
    stop(); front(30); tap_xy(NAV['home'], NAV_Y, 4); shot('l00_home')
    tap_xy(290, 1470, 1.5)  # the Daily challenge tile, under the rank, Play and the streak
    shot('l00_daily_opening'); time.sleep(9); shot('l01_daily')
    say('texts', [n.get('text') for n in nodes() if n.get('text')][:40])
    time.sleep(12); shot('l02_daily_later')
    # By place: the page's own text says "shadow" and "zoom" before the buttons do.
    for i, (name, x) in enumerate((('shadow', 540), ('zoom', 887), ('classic', 193))):
        tap_xy(x, 866, 6); shot(f'l1{i}_{name}')
        on = []
        for n in nodes():
            b_ = list(map(int, re.findall(r'-?\d+', n.get('bounds') or '')))
            if (n.get('class') or '').endswith('Button') and len(b_) == 4 and 120 < b_[2] - b_[0] < 210 and 1300 < b_[1] < 2050:
                on.append((n.get('text') or n.get('content-desc'), b_))
        say(name, 'faces on screen', on[:8])
        if on:
            b_ = on[0][1]
            tap_xy((b_[0] + b_[2]) // 2, (b_[1] + b_[3]) // 2, 5)
        shot(f'l2{i}_{name}_guessed')


def faces():
    front(4); nav('squad', wait=6); shot('m00_squad'); down('m01_squad_down', 2)
    nav('home'); tap('home_settings', wait=3, xy=(1000, 180)); shot('m10_settings')


for name, f in (('daily', daily),):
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
# Left running it holds tee's pipe open, and the job hangs until GitHub's limit (2026-12-11).
live.terminate()
