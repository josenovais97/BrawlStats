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


# ------------------------------------------------------------------ 1.50, page by page
import os
ONLY = set(os.environ.get('FILM_ONLY', '').split()) or None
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


def home():
    front(14); nav('home'); time.sleep(3)
    shot('a00_home')
    down('a01_home_down', 4)
    top()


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


def feed():
    front(); nav('feed', wait=7)
    shot('b00_battles')
    down('b01_battles_down', 3)
    top()
    if tap(has='Stats', wait=4):
        shot('b10_stats')
        down('b11_stats_down', 6)
        top()
        tap(has='Matches', wait=3)
    if tap(has='Kiro', wait=4):
        shot('b20_kiro')
        tap(has='Kiro', wait=3)
    if tap(has='Trophies', wait=4):
        shot('b21_trophies')
        tap(has='All', wait=3)
    swipe(1700, 1200, 600)
    n = next((x for x in (find(has='Victory'), find(has='Defeat')) if x is not None), None)
    if n is not None:
        a, b, c, d = map(int, re.findall(r'-?\d+', n.get('bounds')))
        tap_xy((a + c) // 2, (b + d) // 2, wait=6)
        shot('b30_tapped')
        back()
    else:
        say('no match row found')
    match_page(own, a_set(own), 'b40_set', 5)
    trophies = [g for g in battles[own] if g['kind'] == 'T']
    match_page(own, trophies[:1], 'b50_trophy', 3)


def season():
    front(); nav('season', wait=7)
    shot('c00_rank')
    swipe(1800, 1300, 700)
    n = find(has='Highest elo')
    if n is not None:
        b = list(map(int, re.findall(r'-?\d+', n.get('bounds'))))
        y = b[1] - 380
        p = subprocess.Popen(['adb', 'shell', f'input swipe 300 {y} 640 {y} 4000'])
        time.sleep(2.6); shot('c01_chart_touch'); p.wait(); time.sleep(1)
        shot('c01b_still_rank')
    if tap(has='7 days', wait=3):
        shot('c02_week')
        tap(has='Season', wait=2)
    down('c03_rank_down', 4)
    top()
    for label in ('Stats', 'Brawlers'):
        if tap(has=label, wait=3):
            shot('c10_' + label.lower())
    tap(has='Rank', wait=2)


def squad():
    front(); nav('squad', wait=7)
    shot('d00_squad')
    down('d01_squad_down', 5)
    top()
    if tap(has='Star Player', wait=3):
        shot('d02_by_star')
    if tap(has='This week', wait=3):
        shot('d03_week')
        tap(has='Season', wait=2)
    n = find(has='Mika')
    if n is not None:
        a, b, c, d = map(int, re.findall(r'-?\d+', n.get('bounds')))
        tap_xy((a + c) // 2, (b + d) // 2, wait=3)
        shot('d04_mika')
        back()
    sh(f'am start -n {PKG}/{APP}.FeedActivity'); time.sleep(5)
    shot('d05_news'); back()


def settings():
    front(); nav('home')
    if tap('home_settings', wait=3, xy=(1000, 180)):
        shot('e00_settings'); down('e01_settings_down', 2); top()
        for i, label in enumerate(('Nova', 'Notifications', 'Bubble', 'Widgets', 'App')):
            if tap(has=label, wait=3):
                shot(f'e1{i}_{label.lower()}'); down(f'e1{i}_{label.lower()}_down', 2)
                back()
        shot('e20_back_at_menu')
        back()
        shot('e21_back_at_home')


def daily():
    front(); nav('home'); top()
    if tap(has='Daily challenge', wait=12):
        shot('f00_daily')
        for i, label in enumerate(('Shadow', 'Zoom', 'Classic')):
            if tap(has=label, wait=3):
                shot(f'f1{i}_{label.lower()}')
        back(); shot('f20_back')


def others():
    sh(f'am start -n {PKG}/{APP}.PassActivity'); time.sleep(6)
    shot('g00_pass'); down('g01_pass_down', 2); back()


def language(code):
    stop()
    prefs('brawlzone-lang', f'<string name="lang">{code}</string>')
    front(12)
    for i, name in enumerate(('home', 'season', 'feed', 'squad')):
        nav(name, wait=5); shot(f'h_{code}_{i}_{name}')
        swipe(1800, 700, 700); shot(f'h_{code}_{i}_{name}_down')
    tap('home_settings', wait=3); shot(f'h_{code}_5_settings')
    match_page(own, a_set(own), f'h_{code}_6_set', 2)


def narrow(density=540, scale=1.15, k='i'):
    """A 320 dp wide phone with large text, or a common 360 dp one."""
    stop(); prefs('brawlzone-lang', '<string name="lang">en</string>')
    sh(f'wm density {density}; settings put system font_scale {scale}'); time.sleep(3)
    front(12)
    for i, name in enumerate(('home', 'season', 'feed', 'squad')):
        tap(f'nav_{name}', wait=5); shot(f'{k}_{i}_{name}')
        swipe(1800, 700, 700); shot(f'{k}_{i}_{name}_down')
    tap('home_settings', wait=3); shot(f'{k}_5_settings')
    match_page(own, a_set(own), f'{k}_6_set', 3)
    sh('wm density reset; settings put system font_scale 1.0'); time.sleep(2)


def nobody():
    """No tag yet, then a tag without friends."""
    stop()
    prefs('brawlzone-lang', '<string name="lang">en</string>')
    prefs('brawlzone-friends', '<string name="tags">[]</string>')
    front(10)
    for name in ('home', 'feed', 'squad'):
        nav(name, wait=5); shot(f'j_alone_{name}')
    stop()
    prefs('brawlzone-account', '<string name="tag"></string>')
    front(8)
    for name in ('home', 'season', 'feed', 'squad'):
        nav(name, wait=4); shot(f'j_new_{name}')
    tap('home_settings', wait=3); shot('j_new_settings')


for name, f in (('home', home), ('feed', feed), ('season', season), ('squad', squad), ('settings', settings), ('daily', daily), ('others', others),
                ('ar', lambda: language('ar')), ('de', lambda: language('de')), ('ja', lambda: language('ja')), ('narrow', narrow), ('common', lambda: narrow(480, 1.0, 'k')), ('nobody', nobody)):
    if ONLY is None or name in ONLY:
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
