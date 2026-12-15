"""Does Google's native test ad load on an emulator with the real Play Store? No root there, so no made-up
players: the app is opened fresh, the setup skipped, and only its own log and a few pictures are kept."""
import re, subprocess, time
from xml.etree import ElementTree as ET

PKG = 'net.brawlzone.bubble.test'
OUT = 'out'


def adb(*a, raw=False, t=60):
    r = subprocess.run(['adb', *a], capture_output=True, timeout=t)
    return r.stdout if raw else r.stdout.decode('utf-8', 'replace') + r.stderr.decode('utf-8', 'replace')


def sh(c, t=60):
    return adb('shell', c, t=t)


def say(*a):
    print(time.strftime('%H:%M:%S'), *a, flush=True)


def shot(name):
    open(f'{OUT}/{name}.png', 'wb').write(adb('exec-out', 'screencap', '-p', raw=True))
    say('shot', name)


def tap(id):
    try:
        sh('uiautomator dump --compressed /sdcard/u.xml', t=40)
        x = adb('exec-out', 'cat', '/sdcard/u.xml')
        for n in ET.fromstring(x[x.index('<?xml'):]).iter('node'):
            if (n.get('resource-id') or '').endswith('/' + id):
                a, b, c, d = map(int, re.findall(r'-?\d+', n.get('bounds')))
                sh(f'input tap {(a + c) // 2} {(b + d) // 2}')
                return True
    except Exception as e:
        say('tap', id, repr(e)[:150])
    return False


adb('wait-for-device'); time.sleep(20)
say(sh('pm path com.android.vending').strip())
say(sh("cmd package resolve-activity --brief -a android.intent.action.VIEW -d 'market://details?id=a.b'").strip())
sh('settings put system firebase.test.lab true')
say(adb('install', '-r', '-g', 'bubble-test.apk', t=200).strip()[-200:])
live = subprocess.Popen(['adb', 'logcat', '-b', 'main,system,crash', '-v', 'time', '*:W', 'Ads:I', 'BubbleAds:V'], stdout=open(f'{OUT}/live.txt', 'w'))
sh(f'am start -n {PKG}/net.brawlzone.bubble.MainActivity'); time.sleep(15); shot('p0')
for i in range(5):
    if tap('onb_skip_all'):
        say('setup skipped'); break
    sh('input swipe 540 1800 540 500 300'); time.sleep(2)
time.sleep(25); shot('p1')
for i in range(2):
    sh(f'am force-stop {PKG}'); time.sleep(2)
    sh(f'am start -n {PKG}/net.brawlzone.bubble.MainActivity'); time.sleep(30); shot(f'p{i + 2}')
live.terminate()
lines = [l.strip()[:220] for l in open(f'{OUT}/live.txt', errors='replace') if re.search(r'BubbleAds|Click actions|Ad failed|FATAL', l)]
print('\n'.join(lines))
open(f'{OUT}/result.txt', 'w').write(f"cards ready: {sum('card ready' in l for l in lines)}, refused: {sum('card: ' in l for l in lines)}\n")
