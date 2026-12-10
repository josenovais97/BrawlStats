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


import threading


def host():
    """What the emulator itself takes on the machine, every two seconds."""
    with open(f'{OUT}/host.txt', 'w') as f:
        while True:
            r = subprocess.run("ps -eo pid,rss,vsz,nlwp,comm | grep -E 'qemu|emulator' | grep -v grep; free -m | sed -n 2p", shell=True, capture_output=True, text=True).stdout
            f.write(time.strftime('%H:%M:%S ') + ' | '.join(r.split('\n')) + '\n'); f.flush()
            time.sleep(2)


threading.Thread(target=host, daemon=True).start()


def mem(tag):
    m = sh(f'dumpsys meminfo {PKG}', t=40)
    g = sh(f'dumpsys gfxinfo {PKG}', t=40)
    def grab(rx, text):
        hit = re.search(rx, text)
        return hit.group(1).strip() if hit else '?'
    say('mem', tag, 'pss', grab(r'TOTAL PSS:\s+(\d+)', m), 'graphics', grab(r'Graphics:\s+(\d+)', m), 'java', grab(r'Java Heap:\s+(\d+)', m),
        'native', grab(r'Native Heap:\s+(\d+)', m), 'views', grab(r' Views:\s+(\d+)', m), 'activities', grab(r'Activities:\s+(\d+)', m),
        'gpu', grab(r'Total GPU memory usage:\s*\n\s*([^\n]+)', g), 'p50', grab(r'50th percentile: (\S+)', g), 'p90', grab(r'90th percentile: (\S+)', g))



import glob, os, sys
CASE = os.environ['CASE']
PAGES = {
    'plain': f"am start -n {PKG}/{APP}.SupporterActivity --es from film",
    'nostretch': f"am start -n {PKG}/{APP}.SupporterActivity --es from film --ez nostretch true",
    'still': f"am start -n {PKG}/{APP}.SupporterActivity --es from film --ez still true",
    'pass': f"am start -n {PKG}/{APP}.PassActivity",
    'settings': "am start -a android.settings.SETTINGS",
}


def alive():
    return subprocess.run("pgrep -f qemu-system", shell=True, capture_output=True, text=True).stdout.strip() != ''


def scrolls(page, minutes):
    """The scroll that broke: pulled down at the top, then up by 500, until it breaks or the time is up."""
    sh(PAGES[page]); time.sleep(6); shot(f'{page}_start'); mem(f'{page} start')
    end = time.time() + minutes * 60
    n = 0
    while time.time() < end:
        try:
            for _ in range(5):
                sh('input swipe 540 700 540 2100 120', t=15); time.sleep(0.3)
            time.sleep(1)
            sh('input swipe 540 1800 540 1300 900', t=15); time.sleep(0.5)
        except Exception as e:
            say('BROKE', page, 'at scroll', n, repr(e)[:120]); return False
        n += 1
        if n % 10 == 0:
            if not alive():
                say('BROKE', page, 'at scroll', n, 'emulator gone'); return False
            say(page, n, 'scrolls'); mem(f'{page} {n}')
    say('HELD', page, n, 'scrolls'); shot(f'{page}_end')
    return True


scrolls(CASE.split('-')[0], 14)
time.sleep(60)
