"""Tours every page of the Bubble 2.5 work in progress on an emulator with made-up players (film mode).

No real player anywhere: film_data.py invents Nova and her squad, the app
reads them from files/film.json instead of the site (Film.kt), and posts go
nowhere. Shoots the app's screens (stills + clips) in portrait, then the
bubble over a game scene in landscape (FilmBackdropActivity, test build
only): the live streak look, every look in turn, and a few rings.
Everything lands in out/ for the app film.
"""
import html, json, os, re, subprocess, time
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
        try:
            sh('timeout 12 uiautomator dump --compressed /sdcard/u.xml >/dev/null 2>&1', t=20)
        except subprocess.TimeoutExpired:
            continue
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
# Map check needs what the player owns: some of the maps' best picks at Power 11, not all.
picks = sorted({p[0] for m in json.load(open(f'{HERE}/maps-mythic.json'))['maps'] for p in m['p']})
for r in film['routes']:
    if r['path'] == '/api/bubble/roster':
        r['body']['brawlers'] = [{'id': b, 'power': 11 if i % 7 == 0 else 9} for i, b in enumerate(picks)]
        r['body']['free'] = picks[3:4]
# 2.7.1: Player Cards, the player's and a friend's whose card starts later, and the player's again from that day.
SINCE = time.strftime('%Y-%m-%d', time.gmtime(time.time() - 86400))
def card(tag, name, overall, wins, start, games):
    stats = [{'k': k, 's': v, 't': 40} for k, v in zip(('wins', 'damage', 'kills', 'survival', 'star', 'pool'), (wins, 66, 75, 79, 76, 80))]
    return {'tag': tag, 'name': name, 'rank': 'Mythic II', 'rankIndex': 13, 'rankIcon': None, 'brawler': None, 'supporter': False, 'theme': None,
            'players': 10406, 'days': 28, 'card': {'overall': overall, 'v': 2, 'type': 'complete', 'games': games, 'basis': 'ranked', 'from': start,
            'band': {'from': 72, 'to': 78, 'rank': 'Mythic', 'next': {'rank': 'Legendary', 'from': 79, 'icon': None}}, 'stats': stats}}
film['routes'] = [
    {'path': '/api/bubble/rating', 'q': {'tag': own, 'since': SINCE}, 'body': card(own, 'Nova', 75, 86, SINCE, 15)},
    {'path': '/api/bubble/rating', 'q': {'tag': friends[0]}, 'body': card(friends[0], 'Duo Friend', 75, 86, SINCE, 15)},
    {'path': '/api/bubble/rating', 'q': {'tag': own}, 'body': card(own, 'Nova', 74, 66, '2026-12-03', 200)},
] + film['routes']
json.dump(film, open('film.json', 'w'))
private_file('film.json', 'film.json')
coach_files()
private_file(f'{HERE}/maps-mythic.json', 'maps-mythic-en.json')
private_file(f'{HERE}/outdraft-mythic.json', 'outdraft-mythic-en.json')
private_file(f'{HERE}/film_backdrop.png', 'backdrop.png')
private_file(f'{HERE}/film_icon.png', 'player_icon.png')

yesterday = time.strftime('%Y-%m-%d', time.localtime(time.time() - 86400))
prefs('brawlzone-account', f'<string name="tag">{own}</string>')
prefs('brawlzone-friends', '<string name="tags">' + html.escape(json.dumps(friends)) + '</string>')
prefs('brawlzone-ads', f'<boolean name="removed" value="true" />\n<string name="token">qa-test-{own}</string>')
prefs('brawlzone-bubble-look', '<string name="ring">phoenix</string>\n<string name="size">large</string>\n<boolean name="winter_snow" value="false" />')
prefs('brawlzone-gifts', f'<string name="cal_day">{yesterday}</string>\n<int name="cal_count" value="5" />')
prefs('brawlzone-start', '<boolean name="hidden" value="true" />\n<boolean name="done" value="true" />')
prefs('brawlzone-onboarding', '<boolean name="done" value="true" />')
prefs('brawlzone-lang', '<string name="lang">en</string>')
prefs('brawlzone-welcome', '<boolean name="bubble_used" value="true" />')
prefs('brawlzone-pass', '<set name="owned">\n<string>prism</string>\n<string>sunrise</string>\n<string>galaxy</string>\n'
      '<string>lava</string>\n<string>spark</string>\n<string>ember</string>\n</set>')
sh('logcat -c; logcat -b crash -c')
live = subprocess.Popen(['adb', 'logcat', '-b', 'main,system,crash', '-v', 'time', '*:W', 'ActivityManager:I'], stdout=open(f'{OUT}/live.txt', 'w'))



# ------------------------------------------------------------------ the tour: every page, as a Supporter and as a free player
NAV_Y = 2252
NAV = {'home': 88, 'season': 268, 'builds': 448, 'feed': 628, 'squad': 808, 'profile': 988}


def nav(name, wait=3.5):
    for _ in range(3):  # a stray tap can have opened a page over the tabs
        on = sh('dumpsys activity activities | grep -m1 topResumedActivity')
        if 'MainActivity' in on:
            break
        if 'net.brawlzone' not in on:  # one back too many leaves the app: the tabs' taps then land on the launcher
            say('left the app, opening it again'); front(6); continue
        say('not on the tabs, going back')
        sh('input keyevent 4'); time.sleep(1.5)
    tap(f'nav_{name}', wait=wait, xy=(NAV[name], NAV_Y))


def front(wait=3):
    sh(f'am start -n {ACT}'); time.sleep(wait)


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


def page(k, n):
    shot(f'{k}0'); down(f'{k}_d', n); top()


def supporter_mode(on):
    stop()
    if on:
        prefs('brawlzone-ads', f'<boolean name="removed" value="true" />\n<string name="token">qa-test-{own}</string>')
    else:
        prefs('brawlzone-ads', '<boolean name="removed" value="false" />\n<int name="ad_days" value="3" />')


def walk(p):
    stop(); front(12)
    step(p + 'home', lambda: (nav('home', wait=5), page(p + 'a_home', 5)))
    def season():
        nav('season', wait=5); page(p + 'b_rank', 6)
        tap(has='Stats', wait=4, xy=(539, 551)); page(p + 'b_stats', 4)
        tap(has='Brawlers', wait=4, xy=(864, 551)); page(p + 'b_brawlers', 3)
        tap(has='Rank', wait=3)
    step(p + 'season', season)
    def battles():
        nav('feed', wait=10); page(p + 'c_list', 3)
        tap(has='Stats', wait=6, xy=(539, 760)); page(p + 'c_stats', 4)
        # 2.6: the other parts of Stats; the row stands under the view buttons.
        for part, x in (('Brawlers', 415), ('Maps', 665), ('Rivals', 910)):
            top(); tap(has=part, wait=4, xy=(x, 955)); page(p + 'c_' + part.lower(), 2)
        top()
        tap(has='Coach', wait=6, xy=(857, 760)); page(p + 'c_coach', 2)
        tap(has='Matches', wait=4, xy=(222, 760))
    step(p + 'battles', battles)
    def squad():
        nav('squad', wait=6); page(p + 'd_squad', 5)
    step(p + 'squad', squad)
    # 2.7: the two tabs the walk never reached.
    step(p + 'builds', lambda: (nav('builds', wait=10), page(p + 'e_builds', 4)))
    step(p + 'profile', lambda: (nav('profile', wait=10), page(p + 'e_profile', 4)))


def rest(p):
    stop(); front(12)
    if p == 's_':
        def match():
            nav('feed', wait=6)
            swipe(1500, 900, 600)
            tap_xy(540, 1500, wait=5)
            page('s_e_match', 4); back()
        step('match', match)
        step('builds', lambda: (nav('builds', wait=10), shot('s_f_builds')))
        step('profile', lambda: (nav('profile', wait=10), shot('s_f_profile')))
        def friend():
            nav('squad', wait=5)
            for _ in range(5):
                if find(has='Kiro'):
                    break
                swipe(1700, 1100, 600)
            if tap(has='Kiro', wait=3):
                shot('s_d_friend_card'); back()
        step('friend', friend)
    def settings():
        nav('home', wait=4)
        tap(id='home_settings', wait=4, xy=(980, 215))
        page(p + 'g_settings', 2)
        for i, (name, xy) in enumerate((('account', (540, 490)), ('alerts', (290, 800)), ('look', (790, 800)), ('widgets', (290, 1120)), ('app', (790, 1120)))):
            tap_xy(*xy, wait=3)
            page(f'{p}g{i + 1}_{name}', 3)
            back()
        back()
    step(p + 'settings', settings)
    def supporter():
        sh(f"am start -n {PKG}/{APP}.SupporterActivity --es from tour"); time.sleep(6)
        page(p + 'h_supporter', 5); back()
    step(p + 'supporter', supporter)
    def pass_page():
        sh(f"am start -n {PKG}/{APP}.PassActivity"); time.sleep(6)
        page(p + 'i_pass', 4); back()
    step(p + 'pass', pass_page)
    def feed():
        sh(f"am start -n {PKG}/{APP}.FeedActivity"); time.sleep(6)
        page(p + 'j_feed', 2); back()
    step(p + 'feed', feed)


def more(p):
    """The pages with an activity of their own."""
    for name, act, n, wait in (('k_stuck', 'StuckActivity', 2, 10), ('l_maps', 'MapsActivity', 1, 6), ('l_pool', 'PoolActivity', 2, 12), ('m_reader', 'ReaderActivity', 1, 14), ('n_levels', 'LevelsActivity', 2, 7),
                               ('o_weekly', 'WeeklyActivity', 1, 7), ('p_outdraft', 'OutdraftActivity', 1, 7), ('q_year', 'YearActivity', 0, 8), ('r_card', 'PlayerCardActivity', 4, 8), ('t_bar', 'BarActivity', 1, 6)):
        if os.environ.get('CARD_ONLY') and act != 'PlayerCardActivity':
            continue
        def one():
            sh(f"am start -n {PKG}/{APP}.{act} --es from tour --es tag {own}"); time.sleep(wait)
            page(p + name, n); back()
        step(p + name, one)
    # 2.7.1: a friend's card, compared on the same days (needs the player's own card from r_card first).
    def vs():
        sh(f"am start -n {PKG}/{APP}.PlayerCardActivity --es from tour --es tag {friends[0]}"); time.sleep(9)
        page(p + 's_cardvs', 4); back()
    step(p + 's_cardvs', vs)


PART = os.environ.get('PART', 's_')
supporter_mode(PART == 's_')
if os.path.exists(f'{HERE}/only-stats'):
    stop(); front(20); nav('squad', wait=10); nav('home', wait=8); nav('feed', wait=14); top()
    shot(PART + 'c_before')
    # The app's own way in: the Stats view, whatever stands above the buttons.
    sh(f'am start -n {ACT} -a net.brawlzone.bubble.OPEN_BESTS'); time.sleep(10); page(PART + 'c_stats', 7)
else:
    if os.environ.get('HALF', 'walk') == 'walk':
        walk(PART)
    elif os.environ.get('HALF') == 'rest':
        rest(PART)
    else:
        front(12)
        more(PART)


def onboarding():
    stop()
    prefs('brawlzone-onboarding', '<boolean name="done" value="false" />')
    sh(f"am start -n {PKG}/{APP}.OnboardingActivity"); time.sleep(6)
    page('o_onboarding', 2)
    prefs('brawlzone-onboarding', '<boolean name="done" value="true" />')
if PART == 'f_' and os.environ.get('HALF') != 'walk':
    step('onboarding', onboarding)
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
