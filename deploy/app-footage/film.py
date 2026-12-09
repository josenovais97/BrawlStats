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
ONLY = {'screens'}  # 2026-12-09 evening: 1.49 check (Games, Squad season, sets/maps)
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
private_file(f'{HERE}/film_backdrop.png', 'backdrop.png')
private_file(f'{HERE}/film_icon.png', 'player_icon.png')

yesterday = time.strftime('%Y-%m-%d', time.localtime(time.time() - 86400))
prefs('brawlzone-account', f'<string name="tag">{own}</string>')
prefs('brawlzone-friends', '<string name="tags">' + html.escape(json.dumps(friends)) + '</string>')
prefs('brawlzone-ads', f'<boolean name="removed" value="true" />\n<string name="token">qa-test-{own}</string>')
prefs('brawlzone-bubble-look', '<string name="ring">supporter</string>\n<string name="size">large</string>')
prefs('brawlzone-gifts', f'<string name="cal_day">{yesterday}</string>\n<int name="cal_count" value="5" />')
prefs('brawlzone-start', '<boolean name="hidden" value="true" />\n<boolean name="done" value="true" />')
prefs('brawlzone-onboarding', '<boolean name="done" value="true" />')
prefs('brawlzone-lang', '<string name="lang">en</string>')
prefs('brawlzone-welcome', '<boolean name="bubble_used" value="true" />')
prefs('brawlzone-pass', '<set name="owned">\n<string>prism</string>\n<string>sunrise</string>\n<string>galaxy</string>\n'
      '<string>lava</string>\n<string>spark</string>\n<string>ember</string>\n</set>')
sh('logcat -c; logcat -b crash -c')


# ------------------------------------------------------------------ the app, portrait
NAV_Y = 2252
NAV = {'home': 88, 'season': 268, 'builds': 448, 'feed': 628, 'squad': 808, 'profile': 988}


def nav(name, wait=3.5):
    tap(f'nav_{name}', wait=wait, xy=(NAV[name], NAV_Y))


def home():
    sh(f'am start -n {ACT}'); time.sleep(14)
    nav('home'); time.sleep(4)
    shot('a01_home')
    record('c01_home_scroll', 16, lambda: (time.sleep(2), swipe(1800, 900, 900), time.sleep(2.5), swipe(1800, 900, 900),
                                           time.sleep(2.5), swipe(1800, 900, 900), time.sleep(2.5), swipe(700, 2000, 900)))
    shot('a02_home_after')
    for i in range(4):
        swipe(1800, 800, 600)
        shot(f'a03_home_down{i}')
    swipe(600, 2100, 300); swipe(600, 2100, 300); swipe(600, 2100, 300)


def front():
    sh(f'am start -n {ACT}'); time.sleep(3)


def last(has):
    """The lowest node on screen whose text holds `has`."""
    best = None
    for n in nodes():
        if has.lower() in ((n.get('text') or '') + ' ' + (n.get('content-desc') or '')).lower():
            b = list(map(int, re.findall(r'-?\d+', n.get('bounds'))))
            if best is None or b[1] > best[1]:
                best = b
    return best


def sheet_open():
    return any((n.get('resource-id') or '').endswith('/design_bottom_sheet') or 'View profile' in (n.get('text') or '') for n in nodes())


def squad():
    front()
    nav('squad', wait=6)
    shot('a10_squad')
    if tap(has='This week', wait=3):
        shot('a10b_squad_week')
        tap(has='Season', wait=3)
    swipe(1700, 900, 600); shot('a11_squad_down'); swipe(900, 1700, 600)

    # The friends list is under the week table and the duel: Mika's row there opens the card.
    swipe(1900, 700, 700); swipe(1900, 900, 700)
    shot('a11b_friends')

    def sheet():
        time.sleep(1.5)
        b = last('Mika')
        if b:
            tap_xy((b[0] + b[2]) // 2, (b[1] + b[3]) // 2, wait=2.5)
        time.sleep(2)
        shot('a12_friend_card')
        if sheet_open():
            b = last('🔥')
            if b:
                tap_xy((b[0] + b[2]) // 2, (b[1] + b[3]) // 2, wait=2)
            time.sleep(2.5)
            shot('a12b_friend_card_cheered')
            sh('input keyevent 4'); time.sleep(1.5)
        else:
            say('friend card did not open')
    record('c10_friend_card', 16, sheet)
    shot('a13_squad_after')


def feed():
    front()
    nav('feed', wait=6)
    shot('a20_feed')
    record('c20_feed_scroll', 12, lambda: (time.sleep(1.5), swipe(1800, 900, 900), time.sleep(2.5), swipe(1800, 900, 900), time.sleep(2)))
    shot('a21_feed_down')
    swipe(700, 2000, 300); swipe(700, 2000, 300)
    for label in ('Friends', 'Me', 'Everyone'):
        if tap(has=label, wait=3):
            shot('a22_games_' + label.lower())


def season():
    front()
    nav('season', wait=7)
    shot('a30_season')
    record('c30_season_scroll', 14, lambda: (time.sleep(1.5), swipe(1800, 800, 900), time.sleep(2.5), swipe(1800, 800, 900), time.sleep(2.5), swipe(1800, 800, 900)))
    shot('a31_season_down')
    for label in ('Stats', 'Brawlers'):
        if tap(has=label, wait=3):
            shot('a32_season_' + label.lower())
            if label == 'Stats':
                for i in range(4):
                    swipe(1800, 800, 600)
                    shot(f'a33_stats_down{i}')
                swipe(600, 2100, 300); swipe(600, 2100, 300); swipe(600, 2100, 300); swipe(600, 2100, 300)


def pass_screen():
    sh(f'am start -n {PKG}/{APP}.PassActivity'); time.sleep(7)
    shot('a40_pass')
    record('c40_pass_scroll', 14, lambda: (time.sleep(1.5), swipe(1800, 800, 900), time.sleep(2.5), swipe(1800, 800, 900), time.sleep(2.5), swipe(1800, 800, 900)))
    shot('a41_pass_down')
    sh('input keyevent 4'); time.sleep(2)


def settings():
    sh(f'am start -n {ACT}'); time.sleep(3)
    nav('home'); time.sleep(2)
    if tap('home_settings', wait=4, xy=(1000, 180)):
        shot('a50_settings')
        for i in range(5):
            swipe(1800, 700, 600)
            shot(f'a51_settings_{i}')
    sh('input keyevent 4'); time.sleep(1.5)


def gift():
    stop()
    prefs('brawlzone-ads', '<boolean name="removed" value="false" />')
    sh(f'am start -n {ACT}'); time.sleep(30)  # the gift video loads first (test ad unit)
    nav('home'); time.sleep(3)
    shot('a60_gift_home')
    for i in range(3):
        swipe(1800, 1000, 600)
        shot(f'a61_gift_down{i}')
    stop()
    prefs('brawlzone-ads', f'<boolean name="removed" value="true" />\n<string name="token">qa-test-{own}</string>')


for name, f in (('home', home), ('squad', squad), ('feed', feed), ('season', season)):
    if 'screens' in ONLY:
        step(name, f)


# ------------------------------------------------------------------ the bubble, landscape, over a game
def backdrop():
    sh(f'am start -n {PKG}/{APP}.FilmBackdropActivity'); time.sleep(4)


def bubble_on():
    sh(f'am start-foreground-service -n {SVC}'); time.sleep(5)
    backdrop()


def bubble_off():
    sh(f'am stopservice {SVC}'); time.sleep(2)


def bubble():
    stop()
    backdrop()
    record('c60_bubble_fire', 24, lambda: (bubble_on(), time.sleep(14)))
    shot('b60_bubble_fire')
    record('c61_bubble_looks', 45, lambda: (sh(f'am startservice -n {SVC} -a {APP}.TEST_STREAK'), time.sleep(40)))
    bubble_off()


def rings():
    # The app's process (the backdrop is in it) keeps its settings in memory:
    # stop it before each ring is written, or the change never arrives.
    for ring in ('sunrise', 'prism', 'galaxy', 'supporter'):
        stop()
        prefs('brawlzone-bubble-look', f'<string name="ring">{ring}</string>\n<string name="size">large</string>\n<boolean name="streak_fx" value="false" />')
        backdrop()
        record(f'c62_ring_{ring}', 12, lambda: (bubble_on(), time.sleep(5)))
        shot(f'b62_ring_{ring}')
    stop()


if 'bubble' in ONLY:
    step('bubble', bubble)
if 'rings' in ONLY:
    step('rings', rings)
sh('input keyevent 3')

crash = sh('logcat -b crash -d')
open(f'{OUT}/crash.txt', 'w').write(crash)
log = sh('logcat -d -v brief', t=120)
open(f'{OUT}/errors.txt', 'w').write('\n'.join(l for l in log.splitlines() if re.search(
    r'AndroidRuntime|ClassNotFound|NoSuchMethod|FATAL|BubbleService|Film', l))[-200000:])
ours = len(re.findall(r'Process: ' + re.escape(PKG) + r'\b', crash))
open(f'{OUT}/result.txt', 'w').write(f'crashes of ours: {ours}\n')
say('crashes of ours:', ours)
