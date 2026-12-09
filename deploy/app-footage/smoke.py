"""Crash check of the Bubble test build on an emulator.

No account and no player tags: the app as a new install sees it, every tab
and screen it can open, the bubble with its panel, its test looks and a turn
to landscape. Writes screens, the crash buffer, runtime errors and the web
pages' console lines to out/, and the count of our crashes to out/result.txt.
"""
import re, subprocess, time
from xml.etree import ElementTree as ET

PKG = 'net.brawlzone.bubble.test'
APP = 'net.brawlzone.bubble'
ACT = f'{PKG}/{APP}.MainActivity'
SVC = f'{PKG}/{APP}.BubbleService'
OUT = 'out'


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


def nodes():
    for _ in range(4):
        sh('uiautomator dump --compressed /sdcard/u.xml >/dev/null 2>&1', t=40)
        x = adb('exec-out', 'cat', '/sdcard/u.xml')
        try:
            return list(ET.fromstring(x[x.index('<?xml'):] if '<?xml' in x else x).iter('node'))
        except Exception:
            time.sleep(1.2)
    return []


def tap(id, wait=2.5):
    for n in nodes():
        if (n.get('resource-id') or '').endswith('/' + id):
            a, b, c, d = map(int, re.findall(r'-?\d+', n.get('bounds')))
            sh(f'input tap {(a + c) // 2} {(b + d) // 2}')
            time.sleep(wait)
            return True
    say('not found', id)
    return False


def step(name, f):
    say('---', name)
    try:
        f()
    except Exception as e:
        say('FAILED', name, repr(e)[:300])


adb('root'); time.sleep(3); adb('wait-for-device')
say(adb('install', '-r', '-g', 'bubble-test.apk', t=180).strip())
sh('settings put system firebase.test.lab true')  # no usage counts from here
sh(f'appops set {PKG} SYSTEM_ALERT_WINDOW allow')
sh(f'pm grant {PKG} android.permission.POST_NOTIFICATIONS')
sh('settings put system accelerometer_rotation 0')
sh('settings put global stay_on_while_plugged_in 3; input keyevent 82; svc power stayon true')
sh('logcat -c; logcat -b crash -c')


def first_open():
    sh(f'am start -n {ACT}'); time.sleep(10)
    shot('01_first_open')
    sh('input keyevent 4'); time.sleep(2)
    sh(f'am start -n {ACT}'); time.sleep(6)
    shot('02_app')


def tabs():
    for i, id in enumerate(['nav_home', 'nav_season', 'nav_builds', 'nav_feed', 'nav_squad', 'nav_profile', 'nav_home']):
        if tap(id, wait=4):
            shot(f'1{i}_{id}')
            sh('input swipe 540 1800 540 600 300'); time.sleep(1.5)
            shot(f'1{i}_{id}_down')


def screens():
    for cls in ['PassActivity', 'FeedActivity', 'WidgetConfigActivity', 'OnboardingActivity']:
        sh(f'am start -n {PKG}/{APP}.{cls}'); time.sleep(6)
        shot('2_' + cls)
        sh('input keyevent 4'); time.sleep(1.5)


def bubble():
    sh('input keyevent 3'); time.sleep(1)
    sh(f'am start -n {ACT} -a {APP}.COUNTERS'); time.sleep(14)
    shot('30_bubble_panel')
    sh('input keyevent 3'); time.sleep(2)
    shot('31_bubble_home')
    sh(f'am startservice -n {SVC} -a {APP}.TEST_STREAK'); time.sleep(3)
    shot('32_streak_a'); time.sleep(4)
    shot('33_streak_b'); time.sleep(8)
    sh(f'am startservice -n {SVC} -a {APP}.TEST_REVIEW'); time.sleep(6)
    shot('34_review')
    sh('settings put system user_rotation 1'); time.sleep(4)
    shot('35_landscape')
    sh(f'am start -n {ACT} -a {APP}.COUNTERS'); time.sleep(8)
    shot('36_landscape_panel')
    sh('input keyevent 3'); time.sleep(1)
    sh('settings put system user_rotation 0'); time.sleep(4)
    shot('37_portrait_again')
    sh(f'am stopservice {SVC}'); time.sleep(1)


step('first open', first_open)
step('tabs', tabs)
step('screens', screens)
step('bubble', bubble)

crash = sh('logcat -b crash -d')
open(f'{OUT}/crash.txt', 'w').write(crash)
log = sh('logcat -d -v brief', t=120)
open(f'{OUT}/errors.txt', 'w').write('\n'.join(l for l in log.splitlines() if re.search(
    r'AndroidRuntime|ClassNotFound|NoSuchMethod|NoSuchField|VerifyError|NoClassDefFound|ProGuard|R8|missing_rules', l)))
open(f'{OUT}/console.txt', 'w').write('\n'.join(l for l in log.splitlines() if 'CONSOLE' in l or 'Uncaught' in l))
ours = len(re.findall(r'Process: ' + re.escape(PKG) + r'\b', crash))
open(f'{OUT}/result.txt', 'w').write(f'crashes of ours: {ours}\n')
say('crashes of ours:', ours)
