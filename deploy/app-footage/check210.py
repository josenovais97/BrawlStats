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
STORE = """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="test.store" android:versionCode="84000000" android:versionName="40.0.0">
  <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="34"/>
  <application android:hasCode="false" android:label="Store">
    <activity android:name="test.store.Store" android:exported="true">
      <intent-filter><action android:name="android.intent.action.VIEW"/><category android:name="android.intent.category.DEFAULT"/><category android:name="android.intent.category.BROWSABLE"/><data android:scheme="market"/></intent-filter>
      <intent-filter><action android:name="android.intent.action.VIEW"/><category android:name="android.intent.category.DEFAULT"/><category android:name="android.intent.category.BROWSABLE"/><data android:scheme="https" android:host="play.google.com"/></intent-filter>
    </activity>
  </application>
</manifest>
"""


def store():
    """The rooted emulator has no Play Store, and Google refuses a native ad whose click has nowhere to go
    ("Click actions were not properly specified"): an empty app that answers to market:// stands in for it."""
    say('store there:', sh('pm path com.android.vending').strip() or 'no')
    os.makedirs('st', exist_ok=True)
    open('st/AndroidManifest.xml', 'w').write(STORE)
    home = os.environ['ANDROID_HOME']
    r = subprocess.run(f"""set -e; B=$(ls -d {home}/build-tools/* | sort -V | tail -1); echo $B
[ -f st/s.apk ] || {{ $B/aapt2 link --manifest st/AndroidManifest.xml -I {home}/platforms/android-34/android.jar -o st/u.apk
$B/zipalign -f 4 st/u.apk st/s.apk
keytool -genkeypair -keystore st/k.jks -storepass android -keypass android -alias k -keyalg RSA -validity 999 -dname CN=test
$B/apksigner sign --ks st/k.jks --ks-pass pass:android st/s.apk; }}""", shell=True, executable='/bin/bash', capture_output=True, text=True)
    say('store built', r.returncode, (r.stdout + r.stderr).strip()[-400:])
    say('store in:', adb('install', '-r', 'st/s.apk', t=90).strip()[-300:])
    say(sh("cmd package resolve-activity --brief -a android.intent.action.VIEW -d 'market://details?id=a.b'").strip())


def device():
    adb('root'); time.sleep(3); adb('wait-for-device')
    store()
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
    card(own, 'Nova', 'Mythic III', 14, 16000005, 'Spike', ART['Spike'], 84, 'damage', (86, 93, 81, 72, 84, 66), '', True),
    card(friends[0], 'Kiro', 'Legendary I', 15, 16000011, 'Mortis', ART['Mortis'], 87, 'kills', (85, 74, 96, 63, 90, 58), 'galaxy', True),
    card(friends[1], 'Luna', 'Mythic III', 14, 16000015, 'Piper', ART['Piper'], 79, 'survival', (72, 81, 70, 91, 68, 77)),
    card(friends[2], 'Zed', 'Diamond II', 10, 16000014, 'Bo', ART['Bo'], 67, 'complete', (64, 66, 63, 69, 61, 70)),
    card(friends[3], 'Mika', 'Masters I', 18, 16000023, 'Leon', ART['Leon'], 91, 'star', (93, 85, 90, 84, 97, 82), 'ruby', True),
]
PRIZE = {'giveaway': 'gw2', 'draw': 9, 'prize': 'Whale Watch Nita', 'url': 'https://brawlzone.net/giveaway', 'until': '2026-12-31T20:00:00Z'}
film['routes'] = cards + [r for r in film['routes'] if r['path'] not in ('/api/bubble/keep', '/api/bubble/kept', '/api/bubble/prize')] + [
    {'path': '/api/bubble/keep', 'body': {'ok': True, 'count': 2840, 'since': '2026-09-02T18:00:00Z'}},
    {'path': '/api/bubble/kept', 'body': kept},
    {'path': '/api/bubble/prize', 'body': {'prizes': [PRIZE]}},
]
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
            for key in ([url, 'big:' + url] if folder == 'skin' else [url]):
                if folder == 'skin' and not any(f in v for v in ART.values()):
                    continue
                shutil.copy(f'{pub}/fankit/{folder}/{f}', 'pics/' + hashlib.sha1(('v2:' + key).encode()).hexdigest() + '.png'); n += 1
    with tarfile.open('pics.tar', 'w') as t:
        t.add('pics', arcname='widget-images')
    adb('push', 'pics.tar', '/data/local/tmp/pics.tar')
    d = f'/data/data/{PKG}/files'
    sh(f"u=$(stat -c %u /data/data/{PKG}); tar -xf /data/local/tmp/pics.tar -C {d}; chown -R $u:$u {d}/widget-images; chmod 771 {d}/widget-images; restorecon -R {d}")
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


# Not a Supporter: the banner, the card in Games and Season, and the ring's video.
supporter_mode(False); card_days(True)
prefs('brawlzone-news', '<int name="seen_code" value="69" />')
front(30)
say('card:', [l.split('BubbleAds')[1][:120] for l in open(f'{OUT}/live.txt', errors='replace') if 'BubbleAds' in l])
step('free', lambda: ads('f'))
step('again', lambda: (time.sleep(95), nav('feed', wait=8), swipe(1900, 900, 700), shot('f2_feed0'), swipe(1900, 900, 700), shot('f2_feed1')))
step('rings', lambda: rings('f'))
stop(); lang('ar'); RTL = True; front(20); step('ar', lambda: ads('ar', False)); RTL = False; stop(); lang('en')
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
