"""The daily viral Short (2026-10-22): one of four formats, drawn frame by frame.

    python make.py <kind> <data.json> <prev.json|-> <state.json> <out dir> [--only SECONDS ...]

kind     quiz    "Guess the brawler #N": five rounds, medium to expert, each a
                 shadow, a pixelated model or an extreme zoom, 3-2-1, reveal.
         shadowquiz / zoomquiz  the quiz with one kind of clue throughout
                 (2026-10-28): "Guess the brawler by its SHADOW #N" and "from
                 this ZOOM #N", their own episode numbers, the same answer
                 history as the quiz so no brawler repeats across the three.
         giveaway  the weekly giveaway reminder (2026-10-28, Fridays at 14:00
                 until it closes): the prize, the days left, how to enter.
                 Never asks for a subscription: YouTube counts rewarded
                 subscriptions as fake engagement. Exits 3 once it has closed.
         broken  "Who got BROKEN this week?": the three biggest win-rate
                 climbers and the two biggest fallers, last 3 days against the
                 same 3 days a week before (prev.json; without one, against
                 the 7-day window).
         ranks   most-picked in Diamond and below against Masters+.
         modes   the brawler that is top 3 on the most live maps of each mode.
         newbrawler  "Is <new brawler> broken?": tier after their first
                 battles, best maps, the build; data is then
                 scripts/new-brawler-report.ts output, art beside it in OUT.
         everyrank  "Every brawler ranked from worst to best" (2026-10-26):
                 the whole roster by this week's meta score, the best Short
                 of the channel's first month made a weekly format.
         classrank  the same countdown inside one class or rarity ("every
                 assassin ranked"), the next group each episode.
         seasonclimb  the countdown's top 10 on the day a Ranked season
                 starts ("the 10 best brawlers to climb", 2026-11-03).
         stop    "STOP picking these brawlers": the most-picked that lose,
                 then the least-picked that win.
         drops   "1,000 Chaos Drops with the real drop rates" (2026-10-29): what
                 a thousand give, rolled from the wiki's tables in data['drops'],
                 seeded by date. Exits 3 without the table or the drop's art.
         daily   "Can you guess today's brawler?" (2026-10-23): the first four
                 steps of the site's Zoom puzzle and its Shadow, never the
                 answer, which is at brawlzone.net/daily-challenge. data is
                 {"date", "number"}; zoom-0..3 and shadow images beside it in
                 OUT, fetched from the site by the caller.
         numbers bans, kills, deaths and damage in Ranked (2026-11-25): NUMBERS=<episode>
                 or the next in turn. data is the site's /api/ranked-numbers.
         worlds  the World Finals 2026 series (2026-11-25): WORLDS=<episode> or the
                 next one not out yet. data is /data/worlds2026.json.
         gwdraw  the giveaway draw, replayed (2026-11-25): every ticket running
                 past until the winning one. data is giveaway-draw.ts's VIDEO line.
data     scripts/viral-data.ts output.
state    what earlier episodes used (episode numbers, recent quiz answers);
         read only here, deploy/bin/brawlzone-viral updates it after posting.

Writes <out>/frames/NNNN.jpg (PART/PARTS split the frames between processes)
and <out>/meta.json (title, description, duration). Exits 3 when the format
has nothing worth saying today (a flat week for `broken`), so the caller can
draw the quiz instead. --only draws preview stills at those seconds.

The selection is seeded with the data's date, so parallel PARTs agree on it.
"""
import json, math, os, random, sys, wave
from PIL import Image, ImageDraw, ImageFilter

from engine import (W, H, FPS, P, WHITE, GOLD_TOP, NAVY, TIER, F, G, Timeline, art, arrow, background, card, clamp,
                    confetti, crown, finish, follow_cta, grey, hits, impact, has_art, has_model, load_face, load_model, nice, out_back,
                    out_cubic, pill, put, put_rays, rounded_mask, silhouette, slam, text_sprite, tier_pill, vgrad,
                    put_panel, ribbon, burst, timer_bar, count_badge, search_cta, panel, shade, mixc, INK)

KIND, DATA, PREV, STATE, OUT = sys.argv[1:6]
ONLY = [float(x) for x in sys.argv[7:]] if len(sys.argv) > 6 and sys.argv[6] == '--only' else None
data = json.load(open(DATA))
prev = json.load(open(PREV)) if PREV != '-' else None
try:
    state = json.load(open(STATE))
except (OSError, ValueError):
    state = {}
rnd = random.Random(f"{data.get('date', '')}/{KIND}")
# Mythic and up (2026-11-23, owner: "avoid doing posts with all ranks, it ends
# up not being real. most people are mythic +"): with the Mythic+ roster in
# the snapshot (viral-data.ts), every format reads it in place of every rank's.
MYTHIC_PLUS = bool(data.get('mythicPlus'))
if MYTHIC_PLUS:
    data['all'] = data['mythicPlus']
    data['recent'] = data.get('mythicPlusRecent') or data.get('recent', [])
    if data.get('mythicPlusStart'): data['seasonStart'] = data['mythicPlusStart']
    if data.get('mythicPlusTrends'): data['trends'] = data['mythicPlusTrends']
    if prev and prev.get('mythicPlus'):
        prev['all'] = prev['mythicPlus']
        prev['recent'] = prev.get('mythicPlusRecent') or prev.get('recent', [])
RANKS = 'in Mythic and above' if MYTHIC_PLUS else 'across all ranks'
by_id = {b['id']: b for b in data.get('all', [])}
# Slower since 2026-10-23 (see Timeline): half-time where you guess, longer
# holds where you read.
PACING = {'quiz': {'pace': 2}, 'shadowquiz': {'pace': 2}, 'zoomquiz': {'pace': 2}, 'skinquiz': {'pace': 2}, 'iconquiz': {'pace': 2},
          'daily': {'pace': 2}, 'everyrank': {'hold': 1.2}, 'seasonclimb': {'hold': 1.2}, 'newseason': {'hold': 1.2},
          'bubblepromo': {'pace': 2}, 'appfilm': {'hold': 1.0}, 'appnew': {'hold': 1.0}, 'higherlower': {'pace': 2}, 'pickrow': {'pace': 2}, 'wrrace': {'hold': 1.0},
          'gwdraw': {'pace': 2}, 'worlds': {'pace': 2}, 'numbers': {'pace': 2}}
tl = Timeline(**PACING.get(KIND, {'hold': 1.5}))
FOOTER = '\nUnofficial fan project, not affiliated with Supercell.'


def more_titles(**titles):
    """YouTube titles in Indonesian, German, Turkish and Polish (2026-11-04):
    after English, the people who look the site up come most from Indonesia,
    the Philippines, Germany, Turkey and Poland (Search Console, 4 weeks), and
    YouTube shows each viewer the title in their own language. Keyed by
    YouTube's language codes, beside the pt-BR and es-419 every format has."""
    return {k: v for k, v in titles.items() if v}

# Under the follow button of every ranking video (2026-11-03, owner): the
# videos are what send people to the site, and the site is where the ads are.
# The quizzes (2026-11-04) point at the site's own daily puzzle instead.
def site_cta(canvas, u, y, lead='FULL TIER LIST'):
    follow_cta(canvas, u, y, lead, sub='BRAWLZONE.NET')


def episode(kind):
    return int(state.get('episodes', {}).get(kind, 0)) + 1


SHOWN = []
def fresh_or_exit(keys, repeat=0.6):
    """Exit 3 when a weekly format would mostly repeat its last episode.

    YouTube stops showing a Short that looks like one the channel already
    posted: the daily counter, map-pick and teaser templates fell from ~1,000
    views to ~20, and the 3 Nov "STOP picking these brawlers", 8 of whose 10
    brawlers were the 27 Oct one's, got 3 views to its predecessor's 1,182.
    So these formats remember what they showed (meta.json `shown`, kept in
    state.json by brawlzone-viral after posting) and step aside when 60% of it
    would come back; the job then draws something else (2026-11-04)."""
    global SHOWN
    SHOWN = [str(k) for k in keys]
    last = set(state.get('last_shown', {}).get(KIND, []))
    same = sum(1 for k in SHOWN if k in last)
    if SHOWN and same >= repeat * len(SHOWN):
        print(f'too close to the last {KIND}: {same} of {len(SHOWN)} repeat'); sys.exit(3)


def pct(x, sign=False):
    return f"{'+' if sign and x >= 0 else ''}{x * 100:.1f}%"


# ================================================================ quiz
EASY, MEDIUM, HARD, EXPERT = (60, 210, 110), (255, 180, 40), (255, 60, 90), (190, 70, 255)
CLUES = {'shadow': 'WHO IS THIS?', 'pixel': 'WHO IS THIS?', 'zoom': 'ZOOMED IN: WHO?', 'skin': 'WHOSE SKIN IS THIS?'}
# The quiz is the channel's best format (2026-10-28: 1,676 views in a day
# against ~900 for the rest), so it runs daily; the themed episodes give it
# a new title hook on the days between the mixed ones.
QUIZ_STYLE = {'quiz': None, 'shadowquiz': 'shadow', 'zoomquiz': 'zoom', 'skinquiz': 'skin', 'iconquiz': 'icon'}
# The skin quiz (2026-11-02): each brawler in one of its skins, from the Fan
# Kit renders -- in plain sight at MEDIUM, pixelated at HARD, zoomed in at
# EXPERT. Not the true gold and silver ones, which are the default in a colour.
SKIN_CLUE = {'MEDIUM': 'skin', 'HARD': 'pixel', 'EXPERT': 'zoom'}
SKIN_SKIP = {'truegold', 'truesilver', 'classic'}
# The ability quiz (2026-11-02): one of the brawler's ability icons from the
# Fan Kit -- a gadget or star power at MEDIUM, the hypercharge at HARD, and at
# EXPERT a gadget or star power pixelated, sharper each beat.
ICON_LABEL = {'gadget': 'GADGET', 'starPower': 'STAR POWER', 'hyperCharge': 'HYPERCHARGE'}
ICON_COL = {'gadget': (60, 200, 110), 'starPower': (255, 190, 40), 'hyperCharge': (255, 80, 200)}
ICON_PIXELS = (5, 8, 12, 18)
ASSET_DIR = os.environ.get('ASSETS', '.')


def skin_model(bid, key, src):
    """The skin's Fan Kit render, trimmed, cached as models/<id>.png; fetched
    here, on the day, because only five of a thousand are needed.

    Both PARTs get here at the same moment and draw alternate frames, so they
    must end up with the same picture. Until 2026-11-13 each wrote to
    <path>.<pid>.png, and the pid is the same in both containers: one part's
    rename failed, it drew the brawler's default look with a pixel clue, and
    the skin quizzes flickered frame by frame between the two versions (the
    skin in plain sight mid-round, clues that did not match the reveal). Now
    one part downloads under a lock while the other waits for it, and a
    download that fails leaves a marker the other part obeys."""
    import fcntl, time, uuid
    sid = f'skin_{bid}_{key}'
    path = f'{ASSET_DIR}/models/{sid}.png'
    failed = f'{path}.failed'
    with open(f'{ASSET_DIR}/models/.skin.lock', 'w') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        if os.path.exists(path):
            return sid
        if os.path.exists(failed) and time.time() - os.path.getmtime(failed) < 3600:
            raise RuntimeError('the other part could not download it')
        try:
            import io, urllib.request
            url = f"{src['url']}?width={min(src['w'], 2400)}"
            body = urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': 'BrawlZone (https://brawlzone.net)'}), timeout=60).read()
            img = Image.open(io.BytesIO(body)).convert('RGBA')
            img = img.crop(img.getchannel('A').point(lambda v: 255 if v > 12 else 0).getbbox())
            img.thumbnail((2000, 2000), Image.LANCZOS)
            tmp = f'{path}.{uuid.uuid4().hex}.png'
            img.save(tmp); os.replace(tmp, path)
        except Exception:
            open(failed, 'w').close()
            raise
    return sid


_icons = {}
def ability_icon(a, size=620):
    """An ability's Fan Kit icon, cached by brawlzone-viral in abilities/."""
    if a['file'] not in _icons:
        im = Image.open(f"{ASSET_DIR}/{a['file']}").convert('RGBA')
        sc = size / max(im.size)
        _icons[a['file']] = im.resize((int(im.width * sc), int(im.height * sc)), Image.LANCZOS)
    return _icons[a['file']]
# Harder from 2026-10-30, when the owner called the quizzes "really easy":
# no EASY round, an EXPERT one last, rarer brawlers, and every clue tighter
# per level. Harder again from 2026-11-02 ("people are getting everything"):
# two EXPERT rounds, no popular pick, and every clue tighter still -- the
# Fan Kit's large renders keep a deep zoom sharp. Where the zoom starts and
# how far it pulls back per beat:
ZOOM_FROM = {'MEDIUM': 5.6, 'HARD': 6.8, 'EXPERT': 8.2}
ZOOM_PULL = 0.4
# Pixel blocks across on each beat (was 7, 10, 14, 22 for every round).
PIXEL_STEPS = {'MEDIUM': (4, 6, 9, 12), 'HARD': (3, 5, 7, 10), 'EXPERT': (3, 4, 6, 8)}
# How much of the shadow shows, from the top: MEDIUM loses the feet, HARD
# the legs, EXPERT is head and shoulders, mirrored.
SHADOW_KEEP = {'MEDIUM': 0.8, 'HARD': 0.62, 'EXPERT': 0.52}

if KIND in QUIZ_STYLE:
    STYLE = QUIZ_STYLE[KIND]
    N = episode(KIND)
    recent = set(state.get('quiz_recent', [])[-45:])
    if KIND == 'skinquiz':
        try:
            SKINS = json.load(open(f'{ASSET_DIR}/skins/sources.json'))
        except (OSError, ValueError):
            print('no skin list'); sys.exit(3)
        by_brawler = {}
        for key, src in SKINS.items():
            bid, variant = key.split('|')
            if variant not in SKIN_SKIP:
                by_brawler.setdefault(int(bid), []).append((variant, src))
        eligible = lambda b: b['id'] in by_brawler
    elif KIND == 'iconquiz':
        try:
            ABILITIES = json.load(open(f'{ASSET_DIR}/abilities/index.json'))
        except (OSError, ValueError):
            print('no ability list'); sys.exit(3)
        by_brawler = {}
        for a in ABILITIES:
            if os.path.exists(f"{ASSET_DIR}/{a['file']}"):
                by_brawler.setdefault(a['bid'], []).append(a)
        eligible = lambda b: any(a['kind'] != 'hyperCharge' for a in by_brawler.get(b['id'], []))
    else:
        eligible = lambda b: True
    pool = sorted((b for b in data['all'] if has_model(b) and eligible(b) and b['id'] not in recent),
                  key=lambda b: -(b['use'] or 0))
    if len(pool) < 15:  # the history ate the roster: start over
        pool = sorted((b for b in data['all'] if has_model(b) and eligible(b)), key=lambda b: -(b['use'] or 0))
    third = len(pool) // 3
    # Two from the middle, three rarely played (a popular one was a free point).
    picks = rnd.sample(pool[third:2 * third], 2) + rnd.sample(pool[2 * third:], 3)
    levels = ['MEDIUM', 'HARD', 'HARD', 'EXPERT', 'EXPERT']
    # The intro's sliding shadows were the five answers -- a free look at
    # every one before round 1. Five others now.
    chosen = {b['id'] for b in picks}
    decoys = rnd.sample([b for b in data['all'] if b['id'] not in chosen and has_model(b)], 5)
    rounds = list(picks)  # what each round shows; the answers stay `picks`
    if KIND == 'skinquiz':
        clues = [SKIN_CLUE[l] for l in levels]
        for j, b in enumerate(picks):
            variant, src = rnd.choice(sorted(by_brawler[b['id']]))
            try:
                rounds[j] = {**b, 'id': skin_model(b['id'], variant, src), 'skin': src['name'].upper()}
            except Exception as e:  # a skin that will not download: the brawler as it is
                print(f"no skin {variant} for {b['n']}: {e}")
                clues[j] = 'pixel'
    elif KIND == 'iconquiz':
        clues = ['icon'] * 5
        for j, (b, lvl) in enumerate(zip(picks, levels)):
            mine = by_brawler[b['id']]
            hc = [a for a in mine if a['kind'] == 'hyperCharge']
            other = [a for a in mine if a['kind'] != 'hyperCharge']
            a = rnd.choice(hc) if lvl == 'HARD' and hc else rnd.choice(other)
            rounds[j] = {**b, 'ability': a, 'pixelate': lvl == 'EXPERT' and a['kind'] != 'hyperCharge'}
    elif STYLE:
        clues = [STYLE] * 5
    else:
        clues = ['shadow', 'pixel', 'zoom'] + rnd.sample(['shadow', 'pixel', 'zoom'], 2)
        rnd.shuffle(clues)
    tl.add(4, 'q_intro', n=N, faces=decoys, style=STYLE)
    for i, (b, lvl, clue) in enumerate(zip(rounds, levels, clues)):
        tl.add(6, 'q', b=b, i=i, lvl=lvl, clue=clue, style=STYLE)
    tl.add(8, 'q_outro', n=N, picks=picks)
    names = ', '.join(nice(b['n']) for b in picks)
if KIND == 'quiz':
    META = {
        'title': f'Guess the brawler #{N} 👀 Only real fans get 5/5',
        'titles': {'pt-BR': f'Adivinhe o brawler #{N} 👀 Só fãs de verdade acertam 5/5', 'es-419': f'Adivina el brawler #{N} 👀 Solo los verdaderos fans aciertan 5/5',
                   **more_titles(id=f'Tebak brawler-nya #{N} 👀 Cuma fans sejati yang dapat 5/5',
                                 de=f'Errate den Brawler #{N} 👀 Nur echte Fans schaffen 5/5',
                                 tr=f"Brawler'ı tahmin et #{N} 👀 Sadece gerçek hayranlar 5/5 yapar",
                                 pl=f'Zgadnij brawlera #{N} 👀 Tylko prawdziwi fani mają 5/5')},
        'description': f'Guess the brawler #{N}: 5 rounds, medium to expert. Shadows, pixels and zoom-ins. '
                       f'How many did you get? Comment your score 👇 New quiz every day.\n\n'
                       f'3 more to guess today (shadow, zoom, clues): https://brawlzone.net/daily-challenge{FOOTER}\n'
                       '#brawlstars #brawlstarsquiz #guessthebrawler #brawlstarsgame #brawlzone',
        'used': [b['id'] for b in picks],
        'answers': names,
    }
elif KIND == 'skinquiz':
    META = {
        'title': f'Guess the brawler by its SKIN #{N} 👀 Only real fans get 5/5',
        'titles': {'pt-BR': f'Adivinhe o brawler pela SKIN #{N} 👀 Só fãs de verdade acertam 5/5', 'es-419': f'Adivina el brawler por su SKIN #{N} 👀 Solo los verdaderos fans aciertan 5/5',
                   **more_titles(id=f'Tebak brawler dari SKIN-nya #{N} 👀 Cuma fans sejati yang dapat 5/5',
                                 de=f'Errate den Brawler am SKIN #{N} 👀 Nur echte Fans schaffen 5/5',
                                 tr=f"Brawler'ı SKIN'inden tahmin et #{N} 👀 Sadece gerçek hayranlar 5/5 yapar",
                                 pl=f'Zgadnij brawlera po SKINIE #{N} 👀 Tylko prawdziwi fani mają 5/5')},
        'description': f'Guess the brawler by its skin #{N}: 5 rounds, medium to expert, in skins from the Brawl Stars Fan Kit. '
                       f'How many did you get? Comment your score 👇 New quiz every day.\n\n'
                       f"Today's puzzles on the site: https://brawlzone.net/daily-challenge{FOOTER}\n"
                       '#brawlstars #brawlstarsquiz #guessthebrawler #brawlstarsskins #brawlzone',
        'used': [b['id'] for b in picks],
        'answers': names,
    }
elif KIND == 'iconquiz':
    META = {
        'title': f'Guess the brawler from its GADGET #{N} 🧩 Only real fans get 5/5',
        'titles': {'pt-BR': f'Adivinhe o brawler pelo GADGET #{N} 🧩 Só fãs de verdade acertam 5/5', 'es-419': f'Adivina el brawler por su GADGET #{N} 🧩 Solo los verdaderos fans aciertan 5/5',
                   **more_titles(id=f'Tebak brawler dari GADGET-nya #{N} 🧩 Cuma fans sejati yang dapat 5/5',
                                 de=f'Errate den Brawler am GADGET #{N} 🧩 Nur echte Fans schaffen 5/5',
                                 tr=f"Brawler'ı GADGET'ından tahmin et #{N} 🧩 Sadece gerçek hayranlar 5/5 yapar",
                                 pl=f'Zgadnij brawlera po GADŻECIE #{N} 🧩 Tylko prawdziwi fani mają 5/5')},
        'description': f'Guess the brawler from its gadget, star power or hypercharge #{N}: 5 rounds, medium to expert. '
                       f'How many did you get? Comment your score 👇 New quiz every day.\n\n'
                       f"Today's puzzles on the site: https://brawlzone.net/daily-challenge{FOOTER}\n"
                       '#brawlstars #brawlstarsquiz #guessthebrawler #brawlstarsgadgets #brawlzone',
        'used': [b['id'] for b in picks],
        'answers': names,
    }
elif KIND == 'shadowquiz':
    META = {
        'title': f'Guess the brawler by its SHADOW #{N} 👤 Only real fans get 5/5',
        'titles': {'pt-BR': f'Adivinhe o brawler pela SOMBRA #{N} 👤 Só fãs de verdade acertam 5/5', 'es-419': f'Adivina el brawler por su SOMBRA #{N} 👤 Solo los verdaderos fans aciertan 5/5',
                   **more_titles(id=f'Tebak brawler dari BAYANGAN-nya #{N} 👤 Cuma fans sejati yang dapat 5/5',
                                 de=f'Errate den Brawler am SCHATTEN #{N} 👤 Nur echte Fans schaffen 5/5',
                                 tr=f"Brawler'ı GÖLGESİNDEN tahmin et #{N} 👤 Sadece gerçek hayranlar 5/5 yapar",
                                 pl=f'Zgadnij brawlera po CIENIU #{N} 👤 Tylko prawdziwi fani mają 5/5')},
        'description': f'Guess the brawler by its shadow #{N}: 5 silhouettes, medium to expert. '
                       f'How many did you get? Comment your score 👇 New quiz every day.\n\n'
                       f"Today's shadow puzzle on the site: https://brawlzone.net/daily-challenge{FOOTER}\n"
                       '#brawlstars #brawlstarsquiz #guessthebrawler #brawlstarsgame #brawlzone',
        'used': [b['id'] for b in picks],
        'answers': names,
    }
elif KIND == 'zoomquiz':
    META = {
        'title': f'Guess the brawler from this ZOOM #{N} 🔍 Only real fans get 5/5',
        'titles': {'pt-BR': f'Adivinhe o brawler pelo ZOOM #{N} 🔍 Só fãs de verdade acertam 5/5', 'es-419': f'Adivina el brawler por el ZOOM #{N} 🔍 Solo los verdaderos fans aciertan 5/5',
                   **more_titles(id=f'Tebak brawler dari ZOOM ini #{N} 🔍 Cuma fans sejati yang dapat 5/5',
                                 de=f'Errate den Brawler im ZOOM #{N} 🔍 Nur echte Fans schaffen 5/5',
                                 tr=f"Bu ZOOM'dan brawler'ı tahmin et #{N} 🔍 Sadece gerçek hayranlar 5/5 yapar",
                                 pl=f'Zgadnij brawlera z tego ZBLIŻENIA #{N} 🔍 Tylko prawdziwi fani mają 5/5')},
        'description': f'Guess the brawler from an extreme zoom #{N}: 5 rounds, medium to expert. '
                       f'How many did you get? Comment your score 👇 New quiz every day.\n\n'
                       f"Today's zoom puzzle on the site: https://brawlzone.net/daily-challenge{FOOTER}\n"
                       '#brawlstars #brawlstarsquiz #guessthebrawler #brawlstarsgame #brawlzone',
        'used': [b['id'] for b in picks],
        'answers': names,
    }


HI_ZOOM = 2.4
_zoom_at = {}
def zoom_center(b, m, lvl):
    """Where to zoom: the head for MEDIUM; for HARD and EXPERT a spot on the
    body (seeded by brawler, so every frame agrees) that is mostly model
    rather than background."""
    key = (b['id'], lvl)
    if key not in _zoom_at:
        alpha = m.getchannel('A')
        a = alpha.getbbox() or (0, 0, m.width, m.height)
        at = ((a[0] + a[2]) / 2, a[1] + (a[3] - a[1]) * 0.22)
        if lvl in ('HARD', 'EXPERT'):
            pick = random.Random(f"{b['id']}/{lvl}")
            side = 760 / ZOOM_FROM[lvl]
            for _ in range(40):
                x = a[0] + (a[2] - a[0]) * pick.uniform(0.25, 0.75)
                y = a[1] + (a[3] - a[1]) * pick.uniform(0.3, 0.75)
                box = tuple(int(v) for v in (x - side / 2, y - side / 2, x + side / 2, y + side / 2))
                hist = alpha.crop(box).histogram()
                if sum(hist[128:]) > 0.7 * sum(hist):
                    at = (x, y)
                    break
        _zoom_at[key] = at
    return _zoom_at[key]


def fit_in(img, side):
    k = min(1.0, side / max(img.size))
    return img if k == 1.0 else img.resize((int(img.width * k), int(img.height * k)), Image.LANCZOS)


def zoom_view(b, z, lvl='MEDIUM', framed=True):
    """The model cropped at z times around zoom_center, inside a rounded window
    (framed), or bare and sized to the quiz card's inside (2026-11-13)."""
    m = art(b, 900)
    cx, cy = zoom_center(b, m, lvl)
    # Cropped from the body at 2.4x that size, so a deep zoom shows the Fan
    # Kit render's own detail instead of a blown-up 900px picture.
    hi = art(b, 900 * HI_ZOOM, 900 * HI_ZOOM)
    k = hi.width / m.width
    win = 760; side = win / z * k
    box = (cx * k - side / 2, cy * k - side / 2, cx * k + side / 2, cy * k + side / 2)
    crop = hi.crop(tuple(int(v) for v in box)).resize((win, win), Image.BILINEAR)
    if not framed:  # the same view, filling the card's 828px inside
        inner = Image.new('RGBA', (win, win), (30, 34, 80, 255)); inner.alpha_composite(crop)
        return inner.resize((828, 828), Image.BILINEAR)
    frame = Image.new('RGBA', (win + 24, win + 24), (0, 0, 0, 0)); d = ImageDraw.Draw(frame)
    d.rounded_rectangle((0, 0, win + 23, win + 23), 70, fill=(12, 14, 34, 255), outline=WHITE, width=10)
    inner = Image.new('RGBA', (win, win), (30, 34, 80, 255)); inner.alpha_composite(crop)
    frame.paste(inner, (12, 12), rounded_mask(win, win, 60))
    return frame


def pixelated(img, blocks):
    w = max(2, blocks); h = max(2, int(blocks * img.height / img.width))
    return img.resize((w, h), Image.BILINEAR).resize(img.size, Image.NEAREST)


_partial = {}
def partial_shadow(b, a, lvl):
    """The silhouette with only its top SHADOW_KEEP showing; EXPERT mirrored."""
    key = (b['id'], lvl)
    if key not in _partial:
        sil = silhouette(a, (200, 180, 255))
        keep = SHADOW_KEEP[lvl]
        if keep < 1:
            # The kept part, blown up to the full shadow's height so it fills
            # the frame rather than floating small at the top of it.
            box = sil.getchannel('A').getbbox() or (0, 0, sil.width, sil.height)
            bottom = int(box[1] + (box[3] - box[1]) * keep)
            part = sil.crop((box[0], box[1], box[2], bottom))
            k = min((box[3] - box[1]) * 0.85 / part.height, 900 / part.width)
            sil = part.resize((int(part.width * k), int(part.height * k)), Image.LANCZOS)
        if lvl == 'EXPERT':
            sil = sil.transpose(Image.FLIP_LEFT_RIGHT)
        _partial[key] = sil
    return _partial[key]


_shadows = {}
def shadow_face(b):
    if b['id'] not in _shadows:
        _shadows[b['id']] = silhouette(art(b, 300, 260), (200, 180, 255))
    return _shadows[b['id']]


def quiz_scene(s, t, bt, lt):
    k = s['kind']; shake = flash = 0.0; mark = True
    if k == 'q_intro':
        canvas = background(t, (150, 90, 255)).convert('RGBA')
        for j, b in enumerate(s['faces']):  # the five answers, hidden as shadows, sliding past
            x = (j * 260 + t * 160) % (W + 260) - 130
            put(canvas, shadow_face(b), x, 1400 + 40 * math.sin(t * 3 + j), alpha=0.9)
        if s.get('style') == 'shadow':
            slam(canvas, 'GUESS THE', 180, WHITE, W / 2, 560, bt)
            slam(canvas, 'SHADOW', 250, None, W / 2, 770, bt - 1, gold=True)
        elif s.get('style') == 'zoom':
            slam(canvas, 'ZOOMED IN', 190, WHITE, W / 2, 560, bt)
            slam(canvas, 'WHO IS IT?', 210, None, W / 2, 770, bt - 1, gold=True)
        elif s.get('style') == 'skin':
            slam(canvas, 'WHOSE SKIN', 190, WHITE, W / 2, 560, bt)
            slam(canvas, 'IS THIS?', 230, None, W / 2, 770, bt - 1, gold=True)
        elif s.get('style') == 'icon':
            slam(canvas, 'WHOSE GADGET', 150, WHITE, W / 2, 560, bt)
            slam(canvas, 'IS THIS?', 230, None, W / 2, 770, bt - 1, gold=True)
        else:
            slam(canvas, 'GUESS THE', 180, WHITE, W / 2, 560, bt)
            slam(canvas, 'BRAWLER', 250, None, W / 2, 770, bt - 1, gold=True)
        if bt > 2: put(canvas, pill(f"#{s['n']}", (255, 60, 100), size=90), W / 2, 990, scale=out_back((bt - 2) / 0.4, 2.2), rot=-6)
        if bt > 3: put(canvas, text_sprite('ONLY REAL FANS GET 5/5', 66, WHITE, stroke=7), W / 2, 1160, scale=out_back((bt - 3) / 0.4))
        shake, flash = hits(bt, (0, 1, 2, 3), 1.2, 0.5)
    elif k == 'q':
        # 2026-11-13 look: the clue inside a framed card with a timer bar
        # draining under it and the countdown on a badge at its top; at the
        # reveal the brawler breaks out of the card and the name lands on a
        # ribbon.
        b = s['b']; reveal = bt >= 4
        lcol = {'EASY': EASY, 'MEDIUM': MEDIUM, 'HARD': HARD, 'EXPERT': EXPERT}[s['lvl']]
        col = TIER.get(b.get('tier') or 'B', (150, 90, 255)) if reveal else (110, 80, 230)
        canvas = background(t, col).convert('RGBA')
        for j in range(5):  # progress: one dot per round, done ones gold, this one pulsing
            r = 22 if j != s['i'] else 22 + 6 * abs(math.sin(t * 6))
            d = ImageDraw.Draw(canvas); x = W / 2 + (j - 2) * 80
            d.ellipse((x - r, 330 - r, x + r, 330 + r), fill=GOLD_TOP if j < s['i'] or (j == s['i'] and reveal) else (60, 60, 110), outline=(10, 12, 28), width=5)
        put(canvas, text_sprite(f"#{s['i'] + 1}", 150, gold=True), 170, 450)
        put(canvas, pill(s['lvl'], lcol, size=56), W - 220, 450)
        a = art(b, 820)
        PX, PY, PW = W / 2, 960, 860
        if not reveal:
            put_rays(canvas, (160, 140, 255), t, PX, PY, speed=10, alpha=0.35)
            pop = 1 + 0.25 * (1 - out_back(bt / 0.5, 1.4))
            label = CLUES.get(s['clue'], 'WHO IS THIS?')
            if s.get('style') == 'skin':
                label = CLUES['skin']
            tab = None
            if s['clue'] == 'skin':
                content = fit_in(a, 780)
            elif s['clue'] == 'icon':
                ab = b['ability']; kind = ab['kind']
                content = ability_icon(ab)
                if b.get('pixelate'):
                    content = pixelated(content, ICON_PIXELS[min(3, int(bt))])
                tab = pill(ICON_LABEL[kind], ICON_COL[kind], size=60)
                label = f'WHOSE {ICON_LABEL[kind]}?'
            elif s['clue'] == 'shadow':
                content = fit_in(partial_shadow(b, a, s['lvl']), 800)
            elif s['clue'] == 'pixel':
                step = min(3, int(bt))  # sharper on every beat, never sharp
                content = pixelated(fit_in(a, 790), PIXEL_STEPS[s['lvl']][step])
            else:
                z = ZOOM_FROM[s['lvl']] - ZOOM_PULL * min(bt, 3.6)  # slowly pulling back
                content = zoom_view(b, z, s['lvl'], framed=False)
            put_panel(canvas, PW, PW, lcol, PX, PY, content, scale=pop, inner=(95, 135, 255))  # blue inside: clues read on it
            if tab is not None:
                put(canvas, tab, PX, PY + PW / 2 + 4, scale=out_back(bt / 0.4, 1.8))
            timer_bar(canvas, 1 - bt / 4, PX, PY + PW / 2 + (110 if tab is not None else 80))
            put(canvas, fit(label, 104, 1000, WHITE), W / 2, PY + PW / 2 + (215 if tab is not None else 190), scale=out_back(bt / 0.4))
            n = 4 - int(bt) if bt >= 1 else None; u = bt % 1
            put(canvas, count_badge(n if n else '?', (255, 70, 100) if n == 1 else (40, 44, 90)), PX, PY - PW / 2 - 6,
                scale=1 + 0.5 * (1 - out_back(u / 0.4, 1.3)) if n else out_back(bt / 0.4, 1.6))
            if n and u < 0.3: shake = max(shake, impact(u * P, 0.4))
            shake = max(shake, impact(lt, 0.8))
        else:
            u = bt - 4
            put_rays(canvas, col, t, PX, PY, speed=40, alpha=0.9)
            put_panel(canvas, PW, PW, col, PX, PY, None, lit=True)
            burst(canvas, u * P, PX, PY)
            put(canvas, art(b, 960, 1000), PX, PY - 40, scale=1 + 0.25 * (1 - out_back(u / 0.4, 1.6)))
            put(canvas, ribbon(nice(b['n']).upper(), col if col != (110, 80, 230) else (150, 90, 255), 140), W / 2, PY + PW / 2 + 90,
                scale=out_back(u / 0.35, 1.6))
            extra = (f"{b['skin']} SKIN" if b.get('skin') else
                     f"{ICON_LABEL[b['ability']['kind']]}: {b['ability']['name'].upper()}" if b.get('ability') and b['ability'].get('name') else None)
            if extra:
                put(canvas, fit(extra, 64, 980, GOLD_TOP, stroke=7), W / 2, PY + PW / 2 + 225, scale=out_back((u - 0.25) / 0.35, 1.6))
            shake = impact(u * P, 1.4); flash = impact(u * P) * 0.8
    else:  # q_outro
        canvas = background(t, (150, 90, 255)).convert('RGBA'); mark = False
        confetti(canvas, lt)
        slam(canvas, 'HOW MANY', 190, WHITE, W / 2, 400, bt)
        slam(canvas, 'DID YOU GET?', 160, None, W / 2, 590, bt - 0.6, gold=True)
        for j, b in enumerate(s['picks']):  # the answers, for anyone scrolling back
            u = (bt - 1.2 - j * 0.15) / 0.35
            if u > 0:
                f = load_face(b).resize((170, 170), Image.LANCZOS)
                x = W / 2 + (j - 2) * 195
                put(canvas, f, x, 810, scale=out_back(u))
                put(canvas, text_sprite(nice(b['n']).upper()[:9], 34, WHITE, stroke=5, shadow=False), x, 920, alpha=clamp(u))
        slam(canvas, 'COMMENT YOUR SCORE', 92, WHITE, W / 2, 1050, bt - 2.2)
        site_cta(canvas, bt - 3.4, 1260, "PLAY TODAY'S PUZZLE")
        shake, flash = hits(bt, (0, 0.6, 2.2, 3.4), 0.8, 0.3)
    return finish(canvas, shake, flash, mark)


# ================================================================ broken
UP, DOWN = (60, 220, 120), (255, 70, 90)

if KIND == 'broken':
    # Without last week's snapshot the only baseline is the 7-day window,
    # which contains the 3 days being measured: every change comes out half
    # its size, too small to call anything broken.
    if not prev:
        print('no snapshot from a week ago yet'); sys.exit(3)
    base = {b['id']: b for b in prev['recent']}
    rows = []
    for b in data['recent']:
        o = base.get(b['id'])
        if not o or not b.get('tier') or (b.get('battles') or 0) < 3000 or (o.get('battles') or 0) < 3000:
            continue
        rows.append({**b, 'was': o['tier'], 'd': b['wr'] - o['wr']})
    rows.sort(key=lambda r: -r['d'])
    # "Broken" is a strong pick getting stronger, not an F tier getting less
    # bad; "fell off" is a pick people trust getting worse.
    up = [r for r in rows if r['tier'] in 'SAB' and r['d'] > 0][:3]
    down = [r for r in reversed(rows) if r['was'] in 'SABC' and r['d'] < 0][:2]
    if len(up) < 3 or len(down) < 2 or up[0]['d'] < 0.015 or up[2]['d'] < 0.005:
        print('a flat week: nothing got broken'); sys.exit(3)
    fresh_or_exit(r['id'] for r in up + down)
    battles = sum(b.get('battles') or 0 for b in data['recent']) // 6  # six brawlers a battle
    tl.add(4, 'b_intro')
    for i, r in enumerate(reversed(up)):  # #3, #2, then #1
        tl.add(6, 'b_up', r=r, rank=3 - i)
    tl.add(3, 'b_turn')
    for r in down:
        tl.add(5, 'b_down', r=r)
    tl.add(7, 'b_outro')
    N = episode('broken')
    line = lambda r: f"{nice(r['n'])} {pct(r['d'], True)}" + (f" ({r['was']} → {r['tier']})" if r['was'] != r['tier'] else '')
    META = {
        'title': 'Who got BROKEN this week? 📈 Brawl Stars Ranked',
        'titles': {'pt-BR': 'Quem ficou QUEBRADO esta semana? 📈 Brawl Stars Ranqueado', 'es-419': '¿Quién está ROTO esta semana? 📈 Brawl Stars Competitivo',
                   **more_titles(id='Siapa yang BROKEN minggu ini? 📈 Brawl Stars Ranked',
                                 de='Wer ist diese Woche BROKEN? 📈 Brawl Stars Ranked',
                                 tr='Bu hafta kim OP oldu? 📈 Brawl Stars Ranked',
                                 pl='Kto jest OP w tym tygodniu? 📈 Brawl Stars Ranked')},
        'description': 'Biggest win-rate climbers in Brawl Stars Ranked this week: '
                       + ', '.join(line(r) for r in up) + '. And who fell off: '
                       + ', '.join(line(r) for r in down)
                       + f'. From {battles:,} Ranked battles, last 3 days against the same days a week before. '
                       'Who is next? 👇\n\n'
                       f'Live tier list: https://brawlzone.net/tier-list/ranked{FOOTER}\n'
                       '#brawlstars #brawlstarsranked #brawlstarsmeta #brawlstarstierlist #brawlzone',
    }


ARROW_R = Image.new('RGBA', (120, 110), (0, 0, 0, 0))
ImageDraw.Draw(ARROW_R).polygon([(6, 30), (60, 30), (60, 4), (114, 55), (60, 106), (60, 80), (6, 80)], fill=WHITE, outline=(10, 12, 28), width=7)


def counter_text(d, u, col):
    v = d * out_cubic(u)
    return text_sprite(pct(v, True), 170, col)


def tier_change(canvas, was, now, u, y):
    if was == now:
        put(canvas, tier_pill(now), W / 2, y, scale=out_back(u / 0.4))
        return
    put(canvas, tier_pill(was), W / 2 - 250, y, scale=0.8 * out_back(u / 0.4))
    if u > 0.4: put(canvas, ARROW_R, W / 2, y - 6, scale=out_back((u - 0.4) / 0.3))
    if u > 0.7: put(canvas, tier_pill(now), W / 2 + 250, y, scale=0.8 * (1 + 0.6 * (1 - out_back((u - 0.7) / 0.4, 1.4))))


def broken_scene(s, t, bt, lt):
    k = s['kind']; shake = flash = 0.0; mark = True
    if k == 'b_intro':
        canvas = background(t, DOWN).convert('RGBA')
        slam(canvas, 'WHO GOT', 190, WHITE, W / 2, 560, bt)
        if bt > 1:
            jit = math.sin(t * 60) * 8 * max(0, 1 - (bt - 1) / 2)
            put(canvas, text_sprite('BROKEN', 280, DOWN), W / 2 + jit, 800, scale=1 + 1.8 * (1 - out_back((bt - 1) / 0.55, 1.2)) if bt - 1 < 0.55 else 1, rot=-4)
        slam(canvas, 'THIS WEEK?', 170, None, W / 2, 1040, bt - 2, gold=True)
        if bt > 3: put(canvas, pill('REAL RANKED DATA', (30, 40, 90), size=58), W / 2, 1260, scale=out_back((bt - 3) / 0.4))
        shake, flash = hits(bt, (0, 1, 2), 1.3, 0.5)
    elif k == 'b_up':
        r = s['r']; col = TIER.get(r['tier'], UP)
        canvas = background(t, col).convert('RGBA')
        put_rays(canvas, UP, t, W / 2, 780, speed=30, alpha=0.7)
        put(canvas, text_sprite(f"#{s['rank']}", 170, gold=True), 170, 400, scale=out_back(bt / 0.4))
        u = (lt - 0.1) / 0.4
        put(canvas, art(r, 680, 760), W / 2, 760, scale=(1 + 0.5 * (1 - out_back(u, 1.6))) if u > 0 else 0)
        put(canvas, text_sprite(nice(r['n']).upper(), 160, WHITE), W / 2, 1150, scale=out_back((bt - 0.5) / 0.4, 1.5))
        if bt > 1.5:
            put(canvas, counter_text(r['d'], (bt - 1.5) / 1.2, UP), W / 2 - 60, 1320, scale=out_back((bt - 1.5) / 0.4))
            arrow(canvas, W / 2 + 330, 1310 - 30 * abs(math.sin(t * 5)), UP, flip=True)
            put(canvas, text_sprite('WIN RATE', 54, (200, 210, 235), stroke=5, font=G), W / 2, 1430, alpha=clamp(bt - 1.7))
        if bt > 3: tier_change(canvas, r['was'], r['tier'], bt - 3, 1570)
        if s['rank'] == 1 and bt > 4:
            st = text_sprite('BROKEN!' if r['tier'] == 'S' else 'RISING!', 190, DOWN if r['tier'] == 'S' else UP)
            put(canvas, st, W / 2, 640, scale=1 + 1.6 * (1 - out_back((bt - 4) / 0.4, 1.0)), rot=12)
            if bt - 4 < 0.5: shake = max(shake, impact((bt - 4) * P, 1.4)); flash = max(flash, impact((bt - 4) * P) * 0.5)
        sh, fl = hits(bt, (0, 1.5, 3), 0.9, 0.3); shake = max(shake, sh); flash = max(flash, fl)
    elif k == 'b_turn':
        canvas = background(t, (60, 60, 90)).convert('RGBA')
        slam(canvas, 'AND WHO', 170, WHITE, W / 2, 760, bt)
        slam(canvas, 'FELL OFF?', 210, DOWN, W / 2, 980, bt - 1)
        if bt > 1: arrow(canvas, W / 2, 1300 + 40 * out_cubic(bt - 1), DOWN)
        shake, flash = hits(bt, (0, 1), 1.0, 0.3)
    elif k == 'b_down':
        r = s['r']
        canvas = background(t, (70, 70, 100)).convert('RGBA')
        u = (lt - 0.1) / 0.4
        drop = 60 * out_cubic(bt / 4)
        put(canvas, grey(art(r, 680, 760)), W / 2, 740 + drop, scale=(1 + 0.4 * (1 - out_back(u, 1.4))) if u > 0 else 0)
        put(canvas, text_sprite(nice(r['n']).upper(), 160, WHITE), W / 2, 1150, scale=out_back((bt - 0.5) / 0.4, 1.5))
        if bt > 1.5:
            put(canvas, counter_text(r['d'], (bt - 1.5) / 1.2, DOWN), W / 2 - 60, 1320, scale=out_back((bt - 1.5) / 0.4))
            arrow(canvas, W / 2 + 330, 1310 + 30 * abs(math.sin(t * 5)), DOWN)
            put(canvas, text_sprite('WIN RATE', 54, (200, 210, 235), stroke=5, font=G), W / 2, 1430, alpha=clamp(bt - 1.7))
        if bt > 3: tier_change(canvas, r['was'], r['tier'], bt - 3, 1570)
        shake, flash = hits(bt, (0, 1.5), 0.8, 0.2)
    else:  # b_outro
        canvas = background(t, (255, 170, 40)).convert('RGBA'); mark = False
        confetti(canvas, lt)
        bounce = abs(math.sin(bt * math.pi)) * 26
        put(canvas, text_sprite('AGREE?', 260, gold=True), W / 2, 520 - bounce, scale=out_back(bt / 0.6))
        slam(canvas, "WHO'S BROKEN NEXT?", 100, WHITE, W / 2, 770, bt - 0.8)
        slam(canvas, 'TELL US IN THE COMMENTS', 70, WHITE, W / 2, 880, bt - 1.4)
        site_cta(canvas, bt - 2.6, 1200)
        shake, flash = hits(bt, (0, 0.8, 2.6), 0.8, 0.3)
    return finish(canvas, shake, flash, mark)


# ================================================================ ranks
LOWC, LEGC = (70, 150, 255), (255, 175, 40)

if KIND == 'ranks':
    BR = data['brackets']
    low = BR['low']['top'][:5]; leg = BR['pro']['top'][:5]
    leg_ids = {b['id'] for b in BR['pro']['top']}
    fresh_or_exit([f"low:{b['id']}" for b in low] + [f"pro:{b['id']}" for b in leg])
    tl.add(4, 'p_intro')
    tl.add(6, 'p_list', side='low', items=low)
    tl.add(6, 'p_list', side='leg', items=leg)
    tl.add(5, 'p_reveal', low1=low[0], leg1=leg[0], missing=low[0]['id'] not in leg_ids)
    tl.add(7, 'p_outro')
    META = {
        'title': 'What you pick vs what MASTERS pick 😳',
        'titles': {'pt-BR': 'O que você escolhe vs o que os MESTRES escolhem 😳', 'es-419': 'Lo que tú eliges vs lo que eligen los MAESTROS 😳',
                   **more_titles(id='Pilihanmu vs pilihan pemain MASTERS 😳',
                                 de='Was du pickst vs was MASTERS picken 😳',
                                 tr="Senin seçtiğin vs MASTERS oyuncularının seçtiği 😳",
                                 pl='Co ty wybierasz vs co wybierają gracze MASTERS 😳')},
        'description': f"What you pick vs what MASTERS pick in Brawl Stars Ranked this week. "
                       f"Diamond & below: {', '.join(nice(b['n']) for b in low[:3])}. "
                       f"Masters+: {', '.join(nice(b['n']) for b in leg[:3])}. What rank are you? 👇\n\n"
                       f'Tier list for YOUR rank: https://brawlzone.net/tier-list/ranked{FOOTER}\n'
                       '#brawlstars #brawlstarsranked #brawlstarsmeta #brawlstarstips #brawlzone',
    }


def ranks_scene(s, t, bt, lt):
    k = s['kind']; shake = flash = 0.0; mark = True
    if k == 'p_intro':
        canvas = background(t, (40, 40, 90)).convert('RGBA')
        left = Image.new('RGBA', (W // 2, H), LOWC + (60,)); right = Image.new('RGBA', (W // 2, H), LEGC + (60,))
        canvas.alpha_composite(left, (int(-W // 2 * (1 - out_cubic(bt / 0.6))), 0)); canvas.alpha_composite(right, (int(W // 2 + W // 2 * (1 - out_cubic(bt / 0.6))), 0))
        slam(canvas, 'WHAT YOU', 120, LOWC, W / 2, 460, bt)
        slam(canvas, 'PICK', 200, LOWC, W / 2, 620, bt)
        slam(canvas, 'VS', 220, WHITE, W / 2, 900, bt - 1, k=2.5)
        slam(canvas, 'WHAT MASTERS', 120, LEGC, W / 2, 1160, bt - 2)
        slam(canvas, 'PICK', 200, None, W / 2, 1320, bt - 2, gold=True)
        shake, flash = hits(bt, (0, 1, 2), 1.0, 0.3)
    elif k == 'p_list':
        low = s['side'] == 'low'; col = LOWC if low else LEGC
        canvas = background(t, col).convert('RGBA')
        slam(canvas, 'DIAMOND & BELOW' if low else 'MASTERS+', 110, col, W / 2, 360, bt)
        put(canvas, text_sprite('most picked this week', 50, (200, 210, 235), stroke=5, font=G), W / 2, 460, alpha=clamp(bt * 2))
        for j, b in enumerate(s['items']):
            u = (bt - 0.5 - j * 0.6) / 0.4
            if u <= 0: continue
            y = 600 + j * 205
            row = Image.new('RGBA', (940, 200), (0, 0, 0, 0)); d = ImageDraw.Draw(row)
            row.paste(vgrad(940, 200, tuple(min(255, int(c * 0.5 + 60)) for c in col), tuple(int(c * 0.3) for c in col)).convert('RGBA'), (0, 0), rounded_mask(940, 200, 40))
            d.rounded_rectangle((0, 0, 939, 199), 40, outline=WHITE, width=5)
            row.alpha_composite(load_face(b).resize((170, 170), Image.LANCZOS), (16, 15))
            d.text((210, 22), f'#{j + 1}', font=F(60), fill=GOLD_TOP, stroke_width=5, stroke_fill=(10, 12, 28))
            d.text((210, 90), nice(b['n']), font=F(84), fill=WHITE, stroke_width=6, stroke_fill=(10, 12, 28))
            p = pct(b['use']); d.text((910 - F(90).getlength(p), 50), p, font=F(90), fill=WHITE, stroke_width=6, stroke_fill=(10, 12, 28))
            put(canvas, row, W / 2 + (900 if low else -900) * (1 - out_back(u, 1.3)), y)
            if u < 0.5: shake = max(shake, impact(u * 0.4, 0.4))
    elif k == 'p_reveal':
        canvas = background(t, (40, 40, 90)).convert('RGBA')
        a1, a2 = s['low1'], s['leg1']
        put(canvas, art(a1, 640, 480), W * 0.27, 760, scale=out_back(bt / 0.5))
        put(canvas, art(a2, 640, 480), W * 0.73, 760, scale=out_back((bt - 0.5) / 0.5))
        put(canvas, text_sprite(nice(a1['n']).upper(), 100, LOWC), W * 0.27, 1130, scale=out_back(bt / 0.5))
        put(canvas, text_sprite(nice(a2['n']).upper(), 100, LEGC), W * 0.73, 1130, scale=out_back((bt - 0.5) / 0.5))
        put(canvas, text_sprite('#1 LOW RANKS', 54, WHITE, stroke=5), W * 0.27, 1230, alpha=clamp(bt * 2))
        put(canvas, text_sprite('#1 MASTERS+', 54, WHITE, stroke=5), W * 0.73, 1230, alpha=clamp(bt * 2 - 1))
        slam(canvas, 'VS', 120, WHITE, W / 2, 1135, bt - 1, k=2)
        if s['missing'] and bt > 2.2:
            put(canvas, text_sprite(f"{nice(a1['n']).upper()} ISN'T EVEN", 92, (255, 90, 110)), W / 2, 1400, scale=out_back((bt - 2.2) / 0.4))
            put(canvas, text_sprite('TOP 8 IN MASTERS+', 92, (255, 90, 110)), W / 2, 1510, scale=out_back((bt - 2.4) / 0.4))
            if bt - 2.2 < 0.5: shake = max(shake, impact((bt - 2.2) * P, 1.1)); flash = max(flash, impact((bt - 2.2) * P) * 0.3)
        if bt < 0.5: shake = max(shake, impact(lt, 0.8))
    else:  # p_outro
        canvas = background(t, (255, 170, 40)).convert('RGBA'); mark = False
        slam(canvas, 'WHAT RANK', 190, WHITE, W / 2, 470, bt)
        slam(canvas, 'ARE YOU?', 230, None, W / 2, 690, bt - 0.6, gold=True)
        slam(canvas, 'TELL US + YOUR MAIN', 96, WHITE, W / 2, 910, bt - 1.2)
        site_cta(canvas, bt - 2.4, 1200)
        shake, flash = hits(bt, (0, 0.6, 1.2, 2.4), 0.8, 0.3)
    return finish(canvas, shake, flash, mark)


# ================================================================ modes
MODE_COL = {'hotZone': (255, 70, 70), 'heist': (255, 90, 190), 'knockout': (255, 160, 40), 'brawlBall': (60, 150, 255),
            'gemGrab': (170, 90, 255), 'bounty': (40, 210, 230), 'wipeout': (120, 220, 90)}
MODE_NAME = {'hotZone': 'HOT ZONE', 'heist': 'HEIST', 'knockout': 'KNOCKOUT', 'brawlBall': 'BRAWL BALL',
             'gemGrab': 'GEM GRAB', 'bounty': 'BOUNTY', 'wipeout': 'WIPEOUT'}


def mode_key(m):
    return {k.lower(): k for k in MODE_COL}.get(m.replace('-', '').replace('_', '').lower())


if KIND == 'modes':
    import collections
    best = []
    for e in data['pool']:
        mk = mode_key(e['mode'])
        if not mk: continue
        c = collections.Counter(); pos = collections.defaultdict(int); maps = 0
        for m in e['maps']:
            if not m['picks']: continue
            maps += 1
            for i, p in enumerate(m['picks'][:3]): c[p['id']] += 1; pos[p['id']] += 3 - i
        if not c: continue
        top = sorted(c, key=lambda i: (-c[i], -pos[i]))[0]
        best.append((mk, by_id.get(top) or {'id': top, 'n': '?', 'tier': 'B'}, c[top], maps))
    if len(best) < 4:
        print('not enough live modes'); sys.exit(3)
    fresh_or_exit(f"{mk}:{b['id']}" for mk, b, _, _ in best)
    tl.add(5, 'm_intro', modes=[b[0] for b in best])
    seen = set()
    for mk, b, n_hits, maps in best:
        tl.add(4, 'm_mode', mode=mk, b=b, hits=n_hits, maps=maps, again=b['id'] in seen); seen.add(b['id'])
    tl.add(7, 'm_outro')
    META = {
        'title': 'The BEST brawler for EVERY mode 🏆',
        'titles': {'pt-BR': 'O MELHOR brawler para CADA modo 🏆', 'es-419': 'El MEJOR brawler para CADA modo 🏆',
                   **more_titles(id='Brawler TERBAIK untuk SETIAP mode 🏆',
                                 de='Der BESTE Brawler für JEDEN Modus 🏆',
                                 tr='HER mod için EN İYİ brawler 🏆',
                                 pl='NAJLEPSZY brawler do KAŻDEGO trybu 🏆')},
        'description': 'The best brawler for every Ranked mode right now: '
                       + ', '.join(f"{MODE_NAME[mk].title()}: {nice(b['n'])}" for mk, b, _, _ in best)
                       + ". The pick that is top 3 on the most live maps of each mode. Save this for your next game 👇\n\n"
                       f'Best picks for every map: https://brawlzone.net/maps{FOOTER}\n'
                       '#brawlstars #brawlstarsranked #brawlstarsmeta #brawlstarstips #brawlzone',
    }


def modes_scene(s, t, bt, lt):
    k = s['kind']; shake = flash = 0.0; mark = True
    if k == 'm_intro':
        canvas = background(t, (255, 170, 40)).convert('RGBA')
        slam(canvas, 'THE BEST', 210, WHITE, W / 2, 470, bt)
        slam(canvas, 'BRAWLER', 210, WHITE, W / 2, 680, bt - 1)
        slam(canvas, 'FOR EVERY MODE', 130, None, W / 2, 880, bt - 2, gold=True)
        for i, m in enumerate(s['modes']):
            u = bt - 3 - i * 0.25
            if u > 0: put(canvas, pill(MODE_NAME[m], MODE_COL[m], size=46), W / 2 + (i % 2 - 0.5) * 440, 1110 + (i // 2) * 130, scale=out_back(u / 0.35))
        shake, flash = hits(bt, (0, 1, 2), 0.8, 0.3)
    elif k == 'm_mode':
        col = MODE_COL[s['mode']]; b = s['b']
        canvas = background(t, col).convert('RGBA')
        put_rays(canvas, col, t, W / 2, 900, speed=20, alpha=0.8)
        slam(canvas, MODE_NAME[s['mode']], 150, col, W / 2, 400, bt)
        u = (lt - 0.12) / 0.4
        put(canvas, art(b, 760), W / 2, 880, scale=(1 + 0.5 * (1 - out_back(u, 1.6))) if u > 0 else 0)
        put(canvas, text_sprite(nice(b['n']).upper(), 170, WHITE), W / 2, 1340, scale=out_back((bt - 0.5) / 0.4, 1.5))
        if bt > 1.2:
            put(canvas, pill(f"TOP 3 ON {s['hits']} OF {s['maps']} MAPS", (30, 40, 90), size=54), W / 2, 1490, scale=out_back((bt - 1.2) / 0.35))
        if s.get('again') and bt > 2:
            st = text_sprite(f"{nice(b['n']).upper()} AGAIN?!", 110, GOLD_TOP).rotate(-10, expand=True)
            put(canvas, st, W / 2, 620, scale=1 + 1.4 * (1 - out_back((bt - 2) / 0.4, 1.0)))
            if bt - 2 < 0.5: shake = max(shake, impact((bt - 2) * P, 1.2))
        shake = max(shake, impact(lt, 1.0)); flash = max(flash, impact(lt) * 0.35)
    else:  # m_outro
        canvas = background(t, (255, 170, 40)).convert('RGBA'); mark = False
        slam(canvas, 'SAVE THIS', 230, None, W / 2, 480, bt, gold=True)
        slam(canvas, 'FOR YOUR NEXT GAME', 104, WHITE, W / 2, 700, bt - 0.7)
        slam(canvas, 'WHO DO YOU MAIN?', 90, WHITE, W / 2, 860, bt - 1.4)
        site_cta(canvas, bt - 2.6, 1200)
        shake, flash = hits(bt, (0, 0.7, 1.4, 2.6), 0.8, 0.3)
    return finish(canvas, shake, flash, mark)


# ================================================================ newbrawler
# data is scripts/new-brawler-report.ts output; deploy/bin/brawlzone-viral
# leaves the art next to it in OUT: hero.png (model, else portrait, else the
# profile icon) and, when Brawlify has them yet, gadget.png and starpower.png.
VERDICT = {'S': ('BROKEN!', (255, 60, 100)), 'A': ('STRONG', (255, 140, 40)), 'B': ('SOLID', (255, 205, 40)),
           'C': ('MID', (70, 215, 120)), 'D': ('MID', (60, 170, 255)), 'E': ('WEAK...', (150, 105, 255)),
           'F': ('WEAK...', (125, 135, 170))}


def mode_label(m):
    return ''.join(' ' + c if c.isupper() else c for c in m).strip().upper()


def optional(path):
    return Image.open(path).convert('RGBA') if os.path.exists(path) else None


if KIND == 'newbrawler':
    R = data
    if not R.get('tier') or not R.get('name'):
        print('no tier yet'); sys.exit(3)
    HERO = optional(f'{OUT}/hero.png')
    if HERO is None:
        print('no art'); sys.exit(1)
    sc = min(820 / HERO.height, 860 / HERO.width)
    HERO = HERO.resize((int(HERO.width * sc), int(HERO.height * sc)), Image.LANCZOS)
    if HERO.getpixel((2, 2))[3] == 255:
        # The profile icon, a square: framed as a card, and hidden behind a
        # blurred "?" for the intro since its shadow would be a black box.
        w, h = HERO.size
        framed = Image.new('RGBA', (w + 28, h + 28), (0, 0, 0, 0))
        ImageDraw.Draw(framed).rounded_rectangle((0, 0, w + 27, h + 27), 70, fill=WHITE, outline=(10, 12, 28), width=8)
        framed.paste(HERO, (14, 14), rounded_mask(w, h, 58))
        HERO = framed
        MYSTERY = Image.blend(HERO.filter(ImageFilter.GaussianBlur(36)), Image.new('RGBA', HERO.size, (20, 20, 50, 255)), 0.45)
        MYSTERY.putalpha(HERO.getchannel('A'))
        q = text_sprite('?', 520, WHITE)
        MYSTERY.alpha_composite(q, ((MYSTERY.width - q.width) // 2, (MYSTERY.height - q.height) // 2))
    else:
        MYSTERY = silhouette(HERO, (255, 255, 255))
    ICONS = {'gadget': optional(f'{OUT}/gadget.png'), 'starPower': optional(f'{OUT}/starpower.png')}
    # Its best maps against each map's average, one per mode, on enough battles.
    maps, modes_seen = [], set()
    for m in sorted(R.get('maps') or [], key=lambda m: -(m['wr'] - m['base'])):
        if m['n'] >= 2000 and m['mode'] not in modes_seen and len(maps) < 3:
            maps.append(m); modes_seen.add(m['mode'])
    build = [(k, (R.get('build') or {}).get(k) or []) for k in ('gadget', 'starPower')]
    build = [(k, v[0]) for k, v in build if v and v[0].get('name')]
    NAME = R['name'].upper()
    tl.add(5, 'n_intro')
    tl.add(5, 'n_reveal')
    tl.add(6, 'n_tier')
    if maps: tl.add(6, 'n_maps', maps=maps)
    if build: tl.add(6, 'n_build', build=build)
    tl.add(7, 'n_outro')
    META = {
        'title': f"Is {R['name']} broken? {R['tier']} tier after {R['battles']:,} battles 😳",
        'titles': {'pt-BR': f"{R['name']} está quebrado? Tier {R['tier']} depois de {R['battles']:,} partidas 😳".replace(',', '.'),
                   'es-419': f"¿{R['name']} está roto? Tier {R['tier']} tras {R['battles']:,} partidas 😳",
                   **more_titles(id=f"Apakah {R['name']} broken? Tier {R['tier']} setelah {R['battles']:,} pertandingan 😳".replace(',', '.'),
                                 de=f"Ist {R['name']} broken? {R['tier']}-Tier nach {R['battles']:,} Matches 😳".replace(',', '.'),
                                 tr=f"{R['name']} OP mi? {R['battles']:,} maçtan sonra {R['tier']} tier 😳".replace(',', '.'),
                                 pl=f"Czy {R['name']} jest OP? Tier {R['tier']} po {R['battles']:,} meczach 😳".replace(',', ' '))},
        'description': f"{R['name']}, the new {R.get('rarity') or ''} {R.get('class') or 'brawler'}: "
                       f"{R['tier']} tier, #{R['rank']} of {R['of']} brawlers after {R['battles']:,} real battles since release. "
                       + (f"Best maps so far: {', '.join(m['map'] for m in maps)}. " if maps else '')
                       + (f"Most players run {' + '.join(b['name'] for _, b in build)}. " if build else '')
                       + f"Are you buying {R['name']}? 👇\n\n"
                       f"Full stats: https://brawlzone.net/brawlers/{'-'.join(''.join(c if c.isalnum() else ' ' for c in R['name'].lower()).split())}{FOOTER}\n"
                       f"#brawlstars #{''.join(ch for ch in R['name'].lower() if ch.isalnum())} #brawlstarsnewbrawler #brawlstarsmeta #brawlzone",
    }


def nb_scene(s, t, bt, lt):
    k = s['kind']; shake = flash = 0.0; mark = True
    tier = R['tier']; tcol = TIER.get(tier, (255, 60, 100))
    if k == 'n_intro':
        siren = (255, 50, 70) if int(t * 4) % 2 == 0 else (60, 120, 255)
        canvas = background(t, siren).convert('RGBA')
        put_rays(canvas, siren, t, W / 2, 960, speed=60, alpha=0.6)
        put(canvas, MYSTERY, W / 2, 980, scale=0.9 + 0.05 * math.sin(t * 8), alpha=0.95)
        slam(canvas, 'NEW', 230, None, W / 2, 380, bt, gold=True)
        slam(canvas, 'BRAWLER', 200, WHITE, W / 2, 590, bt - 1)
        slam(canvas, 'IS IT BROKEN?', 120, WHITE, W / 2, 1520, bt - 3)
        shake, flash = hits(bt, (0, 1, 3), 1.3, 0.5)
    elif k == 'n_reveal':
        canvas = background(t, tcol).convert('RGBA')
        put_rays(canvas, tcol, t, W / 2, 900, speed=40, alpha=0.9)
        put(canvas, HERO, W / 2, 880, scale=1 + 0.35 * (1 - out_back(bt / 0.45, 1.6)))
        nm = 220 if len(NAME) <= 7 else 160
        put(canvas, text_sprite(NAME, nm, gold=True), W / 2, 1360, scale=1 + 1.2 * (1 - out_back((bt - 0.3) / 0.5, 1.2)) if bt > 0.3 else 0)
        tags = [x for x in (R.get('rarity'), R.get('class')) if x]
        for j, tag in enumerate(tags):
            u = (bt - 1.5 - j * 0.4) / 0.35
            if u > 0: put(canvas, pill(tag.upper(), (30, 40, 90), size=52), W / 2 + (j - (len(tags) - 1) / 2) * 420, 1540, scale=out_back(u))
        shake = impact(lt, 1.5); flash = impact(lt) * 0.9
    elif k == 'n_tier':
        canvas = background(t, tcol).convert('RGBA')
        put(canvas, text_sprite('AFTER', 90, WHITE), W / 2, 380, alpha=clamp(bt * 3))
        n = int(R['battles'] * out_cubic(bt / 1.2))
        put(canvas, text_sprite(f'{n:,}', 200, gold=True), W / 2, 540)
        put(canvas, text_sprite('REAL BATTLES', 90, WHITE), W / 2, 700, alpha=clamp(bt * 3))
        if bt > 1.5:
            u = bt - 1.5
            put(canvas, tier_pill(tier), W / 2, 960, scale=1.9 * (1 + 1.2 * (1 - out_back(u / 0.5, 1.2))) if u < 0.5 else 1.9)
        if bt > 2.6:
            put(canvas, text_sprite(f"#{R['rank']} OF {R['of']} BRAWLERS", 96, WHITE), W / 2, 1180, scale=out_back((bt - 2.6) / 0.4))
        if bt > 3.8:
            word, col = VERDICT[tier]
            put(canvas, text_sprite(word, 210, col), W / 2, 1420, scale=1 + 1.6 * (1 - out_back((bt - 3.8) / 0.4, 1.0)), rot=-8)
            if tier in 'SA': confetti(canvas, (bt - 3.8) * P)
        shake, flash = hits(bt, (1.5, 2.6, 3.8), 1.3, 0.5)
    elif k == 'n_maps':
        canvas = background(t, (40, 150, 255)).convert('RGBA')
        slam(canvas, 'BEST MAPS', 170, None, W / 2, 380, bt, gold=True)
        put(canvas, text_sprite(f"where {R['name']} wins most", 54, (200, 210, 235), stroke=5, font=G), W / 2, 500, alpha=clamp(bt * 2))
        for j, m in enumerate(s['maps']):
            u = (bt - 0.8 - j * 0.7) / 0.4
            if u <= 0: continue
            row = Image.new('RGBA', (940, 230), (0, 0, 0, 0)); d = ImageDraw.Draw(row)
            row.paste(vgrad(940, 230, (60, 110, 200), (20, 40, 100)).convert('RGBA'), (0, 0), rounded_mask(940, 230, 44))
            d.rounded_rectangle((0, 0, 939, 229), 44, outline=WHITE, width=5)
            d.text((40, 30), f'#{j + 1}', font=F(80), fill=GOLD_TOP, stroke_width=6, stroke_fill=(10, 12, 28))
            name = m['map']; fs = 84
            while F(fs).getlength(name) > 720 and fs > 44: fs -= 4
            d.text((180, 30), name, font=F(fs), fill=WHITE, stroke_width=6, stroke_fill=(10, 12, 28))
            d.text((182, 140), mode_label(m['mode']), font=F(50), fill=(170, 200, 255), stroke_width=4, stroke_fill=(10, 12, 28))
            put(canvas, row, W / 2 + 900 * (1 - out_back(u, 1.3)), 720 + j * 270)
            if u < 0.5: shake = max(shake, impact(u * 0.4, 0.5))
    elif k == 'n_build':
        canvas = background(t, (150, 90, 255)).convert('RGBA')
        slam(canvas, 'THE BUILD', 170, None, W / 2, 380, bt, gold=True)
        put(canvas, text_sprite('what most players run', 54, (200, 210, 235), stroke=5, font=G), W / 2, 500, alpha=clamp(bt * 2))
        for j, (kind, b) in enumerate(s['build']):
            u = (bt - 0.8 - j * 1.2) / 0.45
            if u <= 0: continue
            y = 800 + j * 420
            col = (60, 200, 110) if kind == 'gadget' else (255, 190, 40)
            icon = ICONS.get(kind)
            if icon is not None:
                put(canvas, icon.resize((220, 220), Image.LANCZOS), W / 2, y - 40, scale=out_back(u, 1.8))
            else:
                put(canvas, pill('GADGET' if kind == 'gadget' else 'STAR POWER', col, size=70), W / 2, y - 40, scale=out_back(u, 1.8))
            put(canvas, text_sprite(b['name'].upper(), 96 if len(b['name']) <= 14 else 74, WHITE), W / 2, y + 130, scale=out_back((u - 0.3) / 0.8))
            put(canvas, text_sprite(f"{('GADGET' if kind == 'gadget' else 'STAR POWER')} · {b['share'] * 100:.0f}% PICK IT", 50, col, stroke=5),
                W / 2, y + 230, alpha=clamp(u - 0.6))
            if u < 0.5: shake = max(shake, impact(u * 0.45 * P, 0.9))
    else:  # n_outro
        canvas = background(t, (255, 170, 40)).convert('RGBA'); mark = False
        put(canvas, HERO.resize((HERO.width // 2, HERO.height // 2)), W / 2, 470, scale=out_back(bt / 0.5))
        slam(canvas, 'BUYING', 170, WHITE, W / 2, 780, bt - 0.5)
        slam(canvas, f'{NAME}?', 170 if len(NAME) <= 8 else 130, None, W / 2, 950, bt - 1, gold=True)
        slam(canvas, 'YES OR NO IN THE COMMENTS', 64, WHITE, W / 2, 1080, bt - 1.6)
        site_cta(canvas, bt - 2.6, 1320)
        shake, flash = hits(bt, (0.5, 1, 2.6), 0.9, 0.3)
    return finish(canvas, shake, flash, mark)


# ================================================================ daily
# The site's own puzzle as a dare. Every other format gives its answers away,
# so nobody needs the site; this one stops before the answer and says where
# it is. Four of the six zoom steps, so the site still has two to give.
ZOOM_STEPS = 4

if KIND == 'daily':
    N = data['number']
    ZOOMS = [Image.open(f'{OUT}/zoom-{i}.webp').convert('RGBA') for i in range(ZOOM_STEPS)]
    SHADOW = Image.open(f'{OUT}/shadow.webp').convert('RGBA')
    sc = 760 / max(SHADOW.size)
    SHADOW = silhouette(SHADOW.resize((int(SHADOW.width * sc), int(SHADOW.height * sc)), Image.LANCZOS), (200, 180, 255))
    tl.add(4, 'd_intro')
    for i in range(ZOOM_STEPS):
        tl.add(3, 'd_zoom', i=i)
    tl.add(4, 'd_stuck')
    tl.add(4, 'd_shadow')
    tl.add(7, 'd_outro')
    META = {
        'title': f"Can you guess today's brawler? 🔍 BrawlZone Daily #{N}",
        'titles': {'pt-BR': f'Você consegue adivinhar o brawler de hoje? 🔍 BrawlZone Daily #{N}',
                   'es-419': f'¿Adivinas el brawler de hoy? 🔍 BrawlZone Daily #{N}'},
        'description': f"Today's Zoom puzzle: an extreme close-up that pulls back with every wrong guess. "
                       f"Who is it? Comment your guess 👇 No spoilers in the comments for 24 hours 😉\n\n"
                       f"The answer, two more zoom steps and today's Shadow and Classic puzzles: "
                       f"https://brawlzone.net/daily-challenge (new every day at midnight UTC){FOOTER}\n"
                       '#brawlstars #brawlstarsquiz #guessthebrawler #brawldle #brawlzone',
    }


def zoom_frame(img):
    """One zoom step from the site, in the same rounded white frame the site uses."""
    win = 760
    frame = Image.new('RGBA', (win + 24, win + 24), (0, 0, 0, 0)); d = ImageDraw.Draw(frame)
    d.rounded_rectangle((0, 0, win + 23, win + 23), 70, fill=(12, 14, 34, 255), outline=WHITE, width=10)
    frame.paste(img.resize((win, win), Image.LANCZOS), (12, 12), rounded_mask(win, win, 60))
    return frame


_heart = {}
def heart(full):
    if full not in _heart:
        im = Image.new('RGBA', (96, 90), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
        col = (255, 60, 100) if full else (70, 70, 110)
        for c in ((6, 6, 50, 50), (46, 6, 90, 50)):
            d.ellipse(c, fill=col, outline=(10, 12, 28), width=6)
        d.polygon([(10, 36), (86, 36), (48, 84)], fill=col, outline=(10, 12, 28))
        d.line([(10, 38), (48, 84), (86, 38)], fill=(10, 12, 28), width=6)
        d.ellipse((12, 12, 46, 46), fill=col); d.ellipse((50, 12, 84, 46), fill=col)
        d.polygon([(16, 34), (80, 34), (48, 76)], fill=col)
        _heart[full] = im
    return _heart[full]


def daily_scene(s, t, bt, lt):
    k = s['kind']; shake = flash = 0.0; mark = True
    if k == 'd_intro':
        canvas = background(t, (60, 170, 255)).convert('RGBA')
        put_rays(canvas, (60, 170, 255), t, W / 2, 1300, speed=10, alpha=0.5)
        put(canvas, zoom_frame(ZOOMS[0]), W / 2, 1330, scale=0.55 * out_back((bt - 0.5) / 0.5), rot=-6)
        slam(canvas, "TODAY'S", 170, WHITE, W / 2, 420, bt)
        slam(canvas, 'BRAWLER', 240, None, W / 2, 620, bt - 1, gold=True)
        if bt > 2: put(canvas, pill(f'DAILY #{N}', (255, 60, 100), size=80), W / 2, 820, scale=out_back((bt - 2) / 0.4, 2.2), rot=-5)
        if bt > 3: put(canvas, text_sprite('CAN YOU GUESS IT?', 80, WHITE, stroke=8), W / 2, 960, scale=out_back((bt - 3) / 0.4))
        shake, flash = hits(bt, (0, 1, 2, 3), 1.2, 0.5)
    elif k == 'd_zoom':
        i = s['i']
        canvas = background(t, (60, 170, 255)).convert('RGBA')
        put_rays(canvas, (80, 150, 255), t, W / 2, 960, speed=12, alpha=0.5)
        for j in range(6):  # the site's six hearts, one lost per zoom step
            put(canvas, heart(j >= i), W / 2 + (j - 2.5) * 110, 330, scale=1.25 if j == i - 1 and bt < 0.5 else 1)
        put(canvas, pill(f'ZOOM {i + 1}/6', (60, 170, 255), size=60), W / 2, 470)
        put(canvas, zoom_frame(ZOOMS[i]), W / 2, 960, scale=1 + 0.35 * (1 - out_back(bt / 0.5, 1.4)))
        put(canvas, text_sprite('WHO IS THIS?', 120, WHITE), W / 2, 1480, scale=out_back(bt / 0.4) if i == 0 else 1)
        n = 3 - int(bt); u = bt % 1
        put(canvas, text_sprite(str(n), 220, (255, 90, 110) if n == 1 else WHITE), W - 140, 700, scale=1 + 0.8 * (1 - out_back(u / 0.4, 1.3)))
        shake = impact(lt, 1.0); flash = impact(lt) * 0.5
        if u < 0.3: shake = max(shake, impact(u * P, 0.4))
    elif k == 'd_stuck':
        canvas = background(t, (255, 90, 120)).convert('RGBA')
        z = zoom_frame(ZOOMS[-1]).filter(ImageFilter.GaussianBlur(4 + 10 * clamp(bt / 2)))
        put(canvas, z, W / 2, 1000, scale=0.85)
        put(canvas, text_sprite('?', 520, WHITE), W / 2, 1000, scale=out_back((bt - 0.5) / 0.4, 2.0), rot=8)
        slam(canvas, 'STILL NO', 170, WHITE, W / 2, 330, bt)
        slam(canvas, 'IDEA?', 230, None, W / 2, 520, bt - 1, gold=True)
        slam(canvas, '2 MORE CLUES ON THE SITE', 70, WHITE, W / 2, 1520, bt - 2)
        shake, flash = hits(bt, (0, 1, 2), 1.1, 0.4)
    elif k == 'd_shadow':
        canvas = background(t, (150, 90, 255)).convert('RGBA')
        put_rays(canvas, (150, 90, 255), t, W / 2, 1020, speed=20, alpha=0.7)
        slam(canvas, '+ A SHADOW', 170, WHITE, W / 2, 380, bt)
        slam(canvas, 'TO GUESS', 150, None, W / 2, 560, bt - 0.7, gold=True)
        put(canvas, SHADOW, W / 2, 1050, scale=out_back((bt - 1) / 0.5, 1.6))
        slam(canvas, '+ THE CLASSIC PUZZLE', 76, WHITE, W / 2, 1560, bt - 2.2)
        shake, flash = hits(bt, (0, 0.7, 1, 2.2), 1.0, 0.4)
    else:  # d_outro
        canvas = background(t, (60, 170, 255)).convert('RGBA'); mark = False
        slam(canvas, 'ANSWER ON', 150, WHITE, W / 2, 360, bt)
        search_cta(canvas, bt - 0.6, 540)
        if bt > 1.2: put(canvas, pill('DAILY CHALLENGE', (255, 60, 100), size=76), W / 2, 720, scale=out_back((bt - 1.2) / 0.4, 2.2), rot=-4)
        slam(canvas, 'COMMENT YOUR GUESS', 92, WHITE, W / 2, 920, bt - 2)
        follow_cta(canvas, bt - 3.2, 1220, 'NEW PUZZLE EVERY DAY')
        shake, flash = hits(bt, (0, 0.6, 1.2, 2, 3.2), 0.9, 0.3)
    return finish(canvas, shake, flash, mark)


# ================================================================ countdowns
# "Every brawler ranked from worst to best" was the best Short the channel
# had (2026-10-22: 2.2k views, 63 likes, made by hand in ~/shots/viral2), so
# it is a format now: `everyrank` weekly on fresh data, and `classrank`, the
# same countdown inside one class or rarity -- a different group each
# episode, so it is a series rather than a repeat. Both end on the question
# the original ended on, because its comments were the point.
GROUPS = [  # field, value, headline, plural in English / Brazilian Portuguese / Spanish
    ('cls', 'Assassin', 'ASSASSIN', 'assassins', 'assassinos', 'asesinos'),
    ('cls', 'Tank', 'TANK', 'tanks', 'tanques', 'tanques'),
    ('cls', 'Marksman', 'SNIPER', 'snipers', 'atiradores', 'francotiradores'),
    ('rar', 'Legendary', 'LEGENDARY', 'Legendary brawlers', 'brawlers lendários', 'brawlers legendarios'),
    ('cls', 'Support', 'SUPPORT', 'supports', 'suportes', 'soportes'),
    ('cls', 'Controller', 'CONTROLLER', 'controllers', 'controladores', 'controladores'),
    ('cls', 'Artillery', 'THROWER', 'throwers', 'arremessadores', 'lanzadores'),
    ('cls', 'Damage Dealer', 'DAMAGE DEALER', 'damage dealers', 'brawlers de dano', 'brawlers de daño'),
]
# The class countdown's group in the four extra title languages (more_titles);
# Polish carries its own "all", whose form depends on the noun.
GROUP_L10N = {
    'ASSASSIN': {'id': 'assassin', 'de': 'Assassinen', 'tr': 'suikastçılar', 'pl': 'Wszyscy asasyni'},
    'TANK': {'id': 'tank', 'de': 'Tanks', 'tr': 'tanklar', 'pl': 'Wszystkie tanki'},
    'SNIPER': {'id': 'sniper', 'de': 'Scharfschützen', 'tr': 'keskin nişancılar', 'pl': 'Wszyscy snajperzy'},
    'LEGENDARY': {'id': 'brawler Legendaris', 'de': 'legendären Brawler', 'tr': 'Efsanevi brawlerlar', 'pl': 'Wszyscy legendarni brawlerzy'},
    'SUPPORT': {'id': 'support', 'de': 'Supporter', 'tr': 'destekçiler', 'pl': 'Wszystkie supporty'},
    'CONTROLLER': {'id': 'controller', 'de': 'Controller', 'tr': 'kontrolcüler', 'pl': 'Wszyscy kontrolerzy'},
    'THROWER': {'id': 'thrower', 'de': 'Werfer', 'tr': 'atıcılar', 'pl': 'Wszyscy miotacze'},
    'DAMAGE DEALER': {'id': 'damage dealer', 'de': 'Damage Dealer', 'tr': 'hasarcılar', 'pl': 'Wszyscy damage dealerzy'},
}
COUNT_HASHTAGS = '#brawlstars #brawlstarstierlist #brawlstarsranked #tierlist #brawlzone'

if KIND in ('everyrank', 'classrank', 'seasonclimb', 'newseason'):
    N_EP = episode(KIND)
    OLD_RANK = {}
    if KIND == 'newseason':
        # "The new season so far" (2026-11-19, owner: "we need to do content on
        # the new season"): the top ten on the games since the reset only
        # (viral-data seasonStart), each with its rank in the week-ago
        # snapshot, which is the old season's last week.
        SS = data.get('seasonStart') or {}
        ranked = sorted(SS.get('all') or [], key=lambda b: -(b['score'] or 0))
        if len(ranked) < 10 or (SS.get('games') or 0) < 20000:
            print('not enough games since the reset yet'); sys.exit(3)
        WORD, BEST_LINE = 'BRAWLER', 'WINNING THE NEW SEASON'
        if prev:
            OLD_RANK = {b['id']: i + 1 for i, b in enumerate(sorted(prev['all'], key=lambda b: -(b['score'] or 0)))}
    elif KIND in ('everyrank', 'seasonclimb'):
        ranked = sorted(data['all'], key=lambda b: -(b['score'] or 0))
        WORD, BEST_LINE = 'BRAWLER', 'THE BEST IN RANKED'
    else:
        # Episode N takes group N, skipping a group the data cannot fill (a
        # class the catalogue did not label, or fewer than five brawlers).
        ranked = None
        for k in range(len(GROUPS)):
            field, value, WORD, en_pl, pt_pl, es_pl = GROUPS[(N_EP - 1 + k) % len(GROUPS)]
            members = [b for b in data['all'] if b.get(field) == value]
            if len(members) >= 5:
                ranked = sorted(members, key=lambda b: -(b['score'] or 0))
                break
        if ranked is None:
            print('no class or rarity group has five brawlers today'); sys.exit(3)
        BEST_LINE = f'THE BEST {WORD}'
    NB = len(ranked)
    tl.add(6, 'c_intro')
    if KIND in ('seasonclimb', 'newseason'):  # only the top ten, one at a time
        singles = range(10, 1, -1)
    elif NB > 20:  # the original's shape: tier pages, then the top 20 in rows, then one at a time
        bottom = [(i + 1, b) for i, b in enumerate(ranked) if i + 1 > 20][::-1]
        groups = []
        for r, b in bottom:
            if not groups or groups[-1][0] != b['tier']: groups.append((b['tier'], []))
            groups[-1][1].append((r, b))
        for tier, items in groups:
            tl.add(1, 'c_slam', tier=tier)
            for i in range(0, len(items), 9):
                tl.add(2, 'c_page', tier=tier, items=items[i:i + 9])
        mid = [(i + 1, ranked[i]) for i in range(10, 20)][::-1]
        tl.add(1, 'c_slam', tier=mid[0][1]['tier'], label='TOP 20')
        for i in range(0, 10, 5):
            tl.add(3, 'c_rows', label='TOP 20', items=mid[i:i + 5])
        tl.add(1, 'c_slam', tier=ranked[3]['tier'], label='TOP 10')
        singles = range(10, 1, -1)
    else:  # a class: everything below the top five in rows, then one at a time
        rest = [(i + 1, ranked[i]) for i in range(5, NB)][::-1]
        for i in range(0, len(rest), 5):
            tl.add(3, 'c_rows', label=f'#{rest[i][0]} TO #{rest[min(i + 4, len(rest) - 1)][0]}', items=rest[i:i + 5])
        tl.add(1, 'c_slam', tier=ranked[1]['tier'], label='TOP 5')
        singles = range(5, 1, -1)
    for r in singles:
        tl.add(3 if r <= 3 else 2, 'c_big', rank=r, b=ranked[r - 1], heavy=r <= 3, was=OLD_RANK.get(ranked[r - 1]['id']))
    tl.add(4, 'c_tease', b=ranked[0])
    tl.add(7, 'c_one', b=ranked[0], was=OLD_RANK.get(ranked[0]['id']))
    tl.add(7, 'c_outro')
    top3 = ', '.join(nice(b['n']) for b in ranked[:3])
    if KIND == 'seasonclimb':
        # The first season under the Ranked Refresh (19 November 2026) says so.
        refresh = str(data.get('date', '')) <= '2026-11-30'
        META = {
            'title': 'NEW Ranked season: the 10 BEST brawlers to climb 🏆 #Shorts',
            'titles': {'pt-BR': 'NOVA temporada do Ranqueado: os 10 MELHORES brawlers para subir 🏆 #Shorts',
                       'es-419': 'NUEVA temporada de Competitivo: los 10 MEJORES brawlers para subir 🏆 #Shorts',
                       **more_titles(id='Season Ranked BARU: 10 brawler TERBAIK buat naik rank 🏆 #Shorts',
                                     de='NEUE Ranked-Saison: die 10 BESTEN Brawler zum Aufsteigen 🏆 #Shorts',
                                     tr='YENİ Ranked sezonu: rank atlamak için EN İYİ 10 brawler 🏆 #Shorts',
                                     pl='NOWY sezon Ranked: 10 NAJLEPSZYCH brawlerów do wbijania rangi 🏆 #Shorts')},
            'description': 'A new Ranked season starts today. '
                           + ('It is the first under the Ranked Refresh: Power 11 at every rank, and the reset only '
                              'drops you 2 ranks. ' if refresh else '')
                           + f"The 10 best brawlers to climb with, from this week's Ranked games {RANKS}. Top 3: {top3}. "
                             f'Who are you climbing with? Comment below 👇\n\n'
                             f'Full tier list for your rank: https://brawlzone.net/tier-list/ranked{FOOTER}\n{COUNT_HASHTAGS}',
        }
    elif KIND == 'newseason':
        climbers = sorted(((OLD_RANK[b['id']] - (i + 1), b, OLD_RANK[b['id']], i + 1) for i, b in enumerate(ranked[:10]) if b['id'] in OLD_RANK),
                          key=lambda x: -x[0])
        big = climbers[0] if climbers and climbers[0][0] >= 3 else None
        META = {
            'title': "NEW Ranked season: what's actually winning so far 🔥 #Shorts",
            'titles': {'pt-BR': 'NOVA temporada do Ranqueado: o que está ganhando até agora 🔥 #Shorts',
                       'es-419': 'NUEVA temporada de Competitivo: lo que está ganando hasta ahora 🔥 #Shorts',
                       **more_titles(id='Season Ranked BARU: yang paling menang sejauh ini 🔥 #Shorts',
                                     de='NEUE Ranked-Saison: was bisher wirklich gewinnt 🔥 #Shorts',
                                     tr='YENİ Ranked sezonu: şu ana kadar ne kazanıyor 🔥 #Shorts',
                                     pl='NOWY sezon Ranked: co naprawdę wygrywa do tej pory 🔥 #Shorts')},
            'description': f"The new Ranked season started on {SS.get('startedOn')}. The 10 brawlers winning most since the reset, "
                           f"from {SS.get('games', 0):,} Ranked games {RANKS}. Top 3: {top3}. "
                           + (f"Biggest climber against last season: {nice(big[1]['n'])} (#{big[2]} → #{big[3]}). " if big else '')
                           + f'Who are you climbing with? Comment below 👇\n\n'
                             f'Tier list for the last 24 hours: https://brawlzone.net/tier-list/ranked/24h{FOOTER}\n{COUNT_HASHTAGS}',
        }
    elif KIND == 'everyrank':
        META = {
            'title': 'Every brawler ranked from WORST to BEST 😳 #Shorts',
            'titles': {'pt-BR': 'Todos os brawlers do PIOR ao MELHOR 😳 #Shorts',
                       'es-419': 'Todos los brawlers del PEOR al MEJOR 😳 #Shorts',
                       **more_titles(id='Semua brawler dari TERBURUK ke TERBAIK 😳 #Shorts',
                                     de='Alle Brawler vom SCHLECHTESTEN zum BESTEN 😳 #Shorts',
                                     tr='Tüm brawlerlar EN KÖTÜDEN EN İYİYE 😳 #Shorts',
                                     pl='Wszyscy brawlerzy od NAJGORSZEGO do NAJLEPSZEGO 😳 #Shorts')},
            'description': f"All {NB} brawlers ranked by this week's Ranked games {RANKS} (Season {data.get('season')}). "
                           f'Top 3: {top3}. Where is your main? Comment below 👇 New ranking every week.\n\n'
                           f'Full tier list for your rank: https://brawlzone.net/tier-list/ranked{FOOTER}\n{COUNT_HASHTAGS}',
        }
    else:
        META = {
            'title': f'Every {en_pl.split()[0] if en_pl[0].isupper() else en_pl[:-1]} ranked from WORST to BEST 😳 #Shorts',
            'titles': {'pt-BR': f'Todos os {pt_pl} do PIOR ao MELHOR 😳 #Shorts',
                       'es-419': f'Todos los {es_pl} del PEOR al MEJOR 😳 #Shorts',
                       **more_titles(**{lang: t.format(GROUP_L10N[WORD][lang]) for lang, t in (
                           ('id', 'Semua {} dari TERBURUK ke TERBAIK 😳 #Shorts'),
                           ('de', 'Alle {} vom SCHLECHTESTEN zum BESTEN 😳 #Shorts'),
                           ('tr', 'Tüm {} EN KÖTÜDEN EN İYİYE 😳 #Shorts'),
                           ('pl', '{} od NAJGORSZEGO do NAJLEPSZEGO 😳 #Shorts'))} if WORD in GROUP_L10N else {})},
            'description': f"All {NB} {en_pl} ranked by this week's Ranked games {RANKS} (Season {data.get('season')}). "
                           f'Top 3: {top3}. Which one do you main? Comment below 👇 Another class next time.\n\n'
                           f'Full tier list for your rank: https://brawlzone.net/tier-list/ranked{FOOTER}\n{COUNT_HASHTAGS}',
        }


def count_row(rank, b):
    """One brawler as a wide row: portrait, rank, name, tier."""
    row = Image.new('RGBA', (940, 210), (0, 0, 0, 0)); d = ImageDraw.Draw(row)
    tc = TIER[b['tier']]
    row.paste(vgrad(940, 210, tuple(min(255, int(c * 0.5 + 60)) for c in tc), tuple(int(c * 0.35) for c in tc)).convert('RGBA'),
              (0, 0), rounded_mask(940, 210, 40))
    d.rounded_rectangle((0, 0, 939, 209), 40, outline=WHITE, width=5)
    row.alpha_composite(load_face(b).resize((176, 176), Image.LANCZOS), (18, 17))
    d.text((220, 22), f'#{rank}', font=F(64), fill=GOLD_TOP, stroke_width=5, stroke_fill=(10, 12, 28))
    name = nice(b['n']); fs = 88
    while F(fs).getlength(name) > 520 and fs > 48: fs -= 4
    d.text((220, 96), name, font=F(fs), fill=WHITE, stroke_width=6, stroke_fill=(10, 12, 28))
    d.text((900 - F(150).getlength(b['tier']), 18), b['tier'], font=F(150), fill=WHITE, stroke_width=8, stroke_fill=(10, 12, 28))
    return row


_wall = None
def count_wall():
    """The intro's tilted wall of every portrait in the countdown, faded."""
    global _wall
    if _wall is None:
        cols, size = 9, 170
        rows = math.ceil(max(NB, 27) / cols) + 2
        wall = Image.new('RGBA', (cols * size, rows * size), (0, 0, 0, 0))
        for i in range(cols * rows):
            f = load_face(ranked[i % NB]).resize((size - 12, size - 12), Image.LANCZOS)
            wall.alpha_composite(f, ((i % cols) * size + 6, (i // cols) * size + 6))
        wall = wall.rotate(-14, expand=True, resample=Image.BILINEAR)
        wall.putalpha(wall.getchannel('A').point(lambda v: int(v * 0.32)))
        _wall = wall
    return _wall


def count_scene(s, t, bt, lt):
    k = s['kind']; shake = flash = 0.0; mark = True
    col = TIER.get(s.get('tier') or (s.get('b') or {}).get('tier', 'S'), TIER['S'])
    if k in ('c_intro', 'c_outro'): col = (255, 170, 40)
    if k == 'c_tease': col = (40, 40, 80)
    canvas = background(t, col).convert('RGBA')
    if k == 'c_intro':
        canvas.alpha_composite(count_wall(), (int(-300 - (t * 60) % 170), int(-200 - (t * 90) % 170)))
        word_size = min(200, int(200 * 7 / max(7, len(WORD))))  # BRAWLER fits at 200, the original's size
        climb = KIND == 'seasonclimb'
        words = ((('NEW', 0, False, 360, 200), ('SEASON', 1, False, 560, 200), ('TOP 10', 2, True, 790, 250)) if climb else
                 (('EVERY', 0, False, 360, 200), (WORD, 1, False, 560, word_size), ('RANKED', 2, True, 790, 250)))
        for w_, at, gold, y, size in words:
            slam(canvas, w_, size, WHITE, W / 2, y, bt - at, gold=gold, k=1.4)
        shake, flash = hits(bt, (0, 1, 2), 0.8, 0.4)
        if bt >= 3 and climb:
            put(canvas, text_sprite('BEST TO CLIMB', 110, (90, 230, 140)), W / 2, 1040, scale=out_back((bt - 3) / 0.5))
        elif bt >= 3:
            u = bt - 3
            put(canvas, text_sprite('WORST', 110, (255, 90, 100)), W / 2 - 230 - 300 * (1 - out_back(u / 0.5)), 1040)
            put(canvas, text_sprite('BEST', 110, (90, 230, 140)), W / 2 + 250 + 300 * (1 - out_back(u / 0.5)), 1040)
            put(canvas, text_sprite('>', 120, WHITE), W / 2 + 10, 1040, scale=out_back(u / 0.5))
        if bt >= 4:
            put(canvas, text_sprite("FROM THIS WEEK'S RANKED GAMES" if climb else f"THIS WEEK IN RANKED · SEASON {data.get('season')}",
                                    56, GOLD_TOP, stroke=7), W / 2, 1210, scale=out_back((bt - 4) / 0.4))
        if bt >= 4.5:
            put(canvas, text_sprite('wait for #1...', 92, WHITE), W / 2, 1380, alpha=0.65 + 0.35 * math.sin(t * 14),
                scale=out_back((bt - 4.5) / 0.4))
        mark = False
    elif k == 'c_slam':
        label = s.get('label') or f"{s['tier']} TIER"
        put_rays(canvas, col, t, W / 2, 860, speed=30, alpha=0.7)
        big = s['tier'] if not s.get('label') else label.split()[-1]
        put(canvas, text_sprite(big, 520 if not s.get('label') else 380, col), W / 2, 820, scale=1 + 2.2 * (1 - out_back(bt / 0.6, 1.0)))
        put(canvas, text_sprite(label, 110, WHITE), W / 2, 1180, scale=out_back((bt - 0.15) / 0.5))
        shake = impact(lt, 1.3); flash = impact(lt) * 0.7
    elif k == 'c_page':
        items = s['items']; n = len(items)
        put(canvas, text_sprite(f"{s['tier']} TIER", 86, col), W / 2, 330)
        for j, (rank, b) in enumerate(items):
            r_, c_ = divmod(j, 3)
            in_row = min(3, n - r_ * 3)
            x = W / 2 + (c_ - (in_row - 1) / 2) * 320; y = 980 - ((n + 2) // 3 - 1) * 200 + r_ * 400  # centred (2026-11-13)
            u = (lt - j * 0.075) / 0.32
            if u <= 0: continue
            dy = 260 * (1 - out_cubic(u))
            put(canvas, card(rank, b), x, y + dy, scale=out_back(u, 2.2), rot=(1 - out_cubic(u)) * (12 if c_ == 0 else -12 if c_ == 2 else 0))
        shake = impact(lt, 0.25)
    elif k == 'c_rows':
        put(canvas, text_sprite(s['label'], 86, GOLD_TOP), W / 2, 330)
        for j, (rank, b) in enumerate(s['items']):
            u = (lt - j * 0.11) / 0.35
            if u <= 0: continue
            put(canvas, count_row(rank, b), W / 2 + 900 * (1 - out_back(u, 1.4)), 500 + j * 238)
    elif k == 'c_tease':
        b = s['b']; pulse = 1 + 0.06 * max(0.0, 1 - (bt % 1) / 0.35)
        put(canvas, text_sprite('AND THE BEST', 130, WHITE), W / 2, 420, scale=pulse)
        put(canvas, text_sprite(f'{WORD} IS...', min(130, int(130 * 12 / max(12, len(WORD) + 6))), GOLD_TOP), W / 2, 580, scale=pulse)
        sil = silhouette(art(b, 900, 1000), (255, 200, 60))
        put(canvas, sil, W / 2, 1300, scale=pulse)
        shake = impact((bt % 1) * P, 0.35)
    elif k in ('c_big', 'c_one'):
        b = s['b']; one = k == 'c_one'; heavy = s.get('heavy') or one
        tcol = TIER[b['tier']]
        put_rays(canvas, tcol, t, W / 2, 1050, speed=40 if one else 18, alpha=0.9 if heavy else 0.6)
        u = lt / 0.4
        put(canvas, art(b, 980 if one else 900, 1000), W / 2, 1060 if one else 1000,
            scale=1 + 0.5 * (1 - out_back(u, 1.6)) + 0.03 * (lt / (s['len'] * tl.step)))
        if one:
            put(canvas, crown(260), W / 2, 470 + 18 * math.sin(t * 5), scale=out_back((lt - 0.2) / 0.4))
            put(canvas, text_sprite('#1', 230, gold=True), 230, 540, scale=out_back(u))
            put(canvas, text_sprite(BEST_LINE, 84 if len(BEST_LINE) <= 20 else 70, GOLD_TOP), W / 2, 330, scale=out_back((lt - 0.1) / 0.4))
            confetti(canvas, lt)
        else:
            put(canvas, text_sprite(f"#{s['rank']}", 240, gold=True), 250 - 500 * (1 - out_back(u, 1.2)), 420)
            put(canvas, tier_pill(b['tier']), W - 250 + 500 * (1 - out_back((lt - 0.08) / 0.4, 1.2)), 420)
        burst(canvas, lt, W / 2, 1000, GOLD_TOP if one else mixc(tcol, (255, 255, 255), 0.3))
        put(canvas, ribbon(nice(b['n']).upper(), tcol, 150 if len(b['n']) <= 7 else 130 if len(b['n']) <= 10 else 110),
            W / 2, 1540, scale=out_back((lt - 0.1) / 0.4, 1.5))
        shake = impact(lt, 1.6 if heavy else 0.9); flash = impact(lt) * (0.9 if one else 0.6 if heavy else 0.35)
    else:  # c_outro: the question that made the original's comments
        mark = False
        bounce = abs(math.sin(bt * math.pi)) * 26
        put(canvas, text_sprite("WHERE'S YOUR", 120, WHITE), W / 2, 460 - bounce * 0.4, scale=out_back(bt / 0.6))
        put(canvas, text_sprite('MAIN?', 300, gold=True), W / 2, 700 - bounce, scale=out_back((bt - 0.3) / 0.6))
        put(canvas, text_sprite('COMMENT BELOW', 96, WHITE), W / 2, 990, scale=out_back((bt - 1) / 0.5))
        if bt > 1.3: arrow(canvas, W / 2, 1180 + abs(math.sin(t * 6)) * 40)
        site_cta(canvas, bt - 2.2, 1420)
        shake, flash = hits(bt, (0, 0.3, 1), 0.7, 0.3)
    return finish(canvas, shake, flash, mark)


# ================================================================ stop
# "STOP picking these brawlers" (2026-10-24, by hand in ~/shots/viral2/stop.py):
# the five most-picked brawlers that win least, then the five least-picked
# that win most, from the week's Ranked games. Made to be argued with.
RED, GREEN = (255, 55, 75), (50, 225, 120)

if KIND == 'stop':
    a = [b for b in data['all'] if b['wr'] and b['use']]
    by_use = sorted(a, key=lambda b: -b['use'])
    use_rank = {b['id']: i + 1 for i, b in enumerate(by_use)}
    uses = sorted(b['use'] for b in a)
    q75 = uses[int(len(uses) * 0.75)]; med = uses[len(uses) // 2]
    # Overrated has to mean it: below 50% even though everyone picks them.
    over = [b for b in sorted((b for b in a if b['use'] >= q75), key=lambda b: b['wr']) if b['wr'] < 0.5][:5][::-1]
    gems = [b for b in sorted((b for b in a if b['use'] <= med), key=lambda b: -b['wr']) if b['wr'] > 0.5][:5][::-1]
    if len(over) < 3 or len(gems) < 3:
        print('not enough overrated or hidden brawlers this week'); sys.exit(3)
    fresh_or_exit([f"over:{b['id']}" for b in over] + [f"gem:{b['id']}" for b in gems])
    TOTAL = len(a)
    tl.add(6, 's_intro')
    for i, b in enumerate(over): tl.add(3, 's_over', b=b, n=len(over) - i)
    tl.add(3, 's_switch')
    for i, b in enumerate(gems): tl.add(3, 's_gem', b=b, n=len(gems) - i)
    tl.add(7, 's_outro')
    worst, best = nice(over[-1]['n']), nice(gems[-1]['n'])
    META = {
        'title': 'STOP picking these brawlers 🛑 #Shorts',
        'titles': {'pt-BR': 'PARE de escolher esses brawlers 🛑 #Shorts', 'es-419': 'DEJA de elegir estos brawlers 🛑 #Shorts',
                   **more_titles(id='BERHENTI pakai brawler ini 🛑 #Shorts',
                                 de='HÖR AUF, diese Brawler zu picken 🛑 #Shorts',
                                 tr='Bu brawlerları SEÇMEYİ BIRAK 🛑 #Shorts',
                                 pl='PRZESTAŃ wybierać tych brawlerów 🛑 #Shorts')},
        'description': f"Everyone picks them, and they lose: this week's most overrated brawlers in Ranked (worst: {worst}, "
                       f"{over[-1]['wr'] * 100:.1f}% wins), and the hidden gems almost nobody picks (best: {best}, "
                       f"{gems[-1]['wr'] * 100:.1f}%). Agree? Defend your main in the comments 👇\n\n"
                       f'The full hidden meta: https://brawlzone.net/hidden-meta{FOOTER}\n'
                       '#brawlstars #brawlstarsranked #brawlstarstips #overrated #brawlzone',
    }


_stamps = {}
def stamp(label, col):
    if label not in _stamps:
        txt = text_sprite(label, 120, col, stroke=8)
        w, h = txt.width + 70, txt.height + 50
        im = Image.new('RGBA', (w, h), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
        d.rounded_rectangle((4, 4, w - 5, h - 5), 30, outline=col, width=14)
        im.alpha_composite(txt, ((w - txt.width) // 2, (h - txt.height) // 2 + 4))
        _stamps[label] = im.rotate(-12, expand=True, resample=Image.BICUBIC)
    return _stamps[label]


def stop_scene(s, t, bt, lt):
    k = s['kind']; shake = flash = 0.0; mark = True
    col = {'s_intro': RED, 's_over': RED, 's_switch': GREEN, 's_gem': GREEN, 's_outro': (255, 170, 40)}[k]
    canvas = background(t, col).convert('RGBA')
    if k == 's_intro':
        slam(canvas, 'STOP', 300, RED, W / 2, 430, bt)
        slam(canvas, 'PICKING', 190, WHITE, W / 2, 680, bt - 1)
        slam(canvas, 'THESE BRAWLERS', 120, WHITE, W / 2, 880, bt - 2)
        shake, flash = hits(bt, (0, 1, 2), 1.0, 0.4)
        for i, b in enumerate(over[::-1]):
            u = bt - 3 - i * 0.5
            if u < 0: continue
            x = W / 2 + (i - (len(over) - 1) / 2) * 190
            put(canvas, card(use_rank[b['id']], b, 160, 190), x, 1230, scale=out_back(u / 0.3))
            if u > 0.25: put(canvas, text_sprite('X', 170, RED, stroke=10), x, 1220, scale=1 + 1.2 * (1 - out_back((u - 0.25) / 0.3, 1.0)))
        if bt > 4.6:
            put(canvas, text_sprite('everyone plays them. they LOSE.', 58, (255, 200, 205), stroke=6), W / 2, 1480, scale=out_back((bt - 4.6) / 0.4))
    elif k in ('s_over', 's_gem'):
        b = s['b']; good = k == 's_gem'; c = GREEN if good else RED
        put_rays(canvas, c, t, W / 2, 1000, speed=16 if good else -16, alpha=0.75)
        u = lt / 0.4
        put(canvas, art(b, 860, 900), W / 2, 1000, scale=1 + 0.45 * (1 - out_back(u, 1.6)) + 0.03 * bt)
        put(canvas, text_sprite(f"#{s['n']}", 200, gold=True), 190 - 400 * (1 - out_back(u, 1.2)), 400)
        r = use_rank[b['id']]
        put(canvas, pill(f'#{r} MOST PICKED' if not good else f'#{r} OF {TOTAL} IN PICKS', (40, 50, 110), size=54),
            W - 300 + 600 * (1 - out_back((lt - 0.1) / 0.4, 1.2)), 400)
        put(canvas, text_sprite(nice(b['n']).upper(), 160 if len(b['n']) <= 8 else 120, WHITE), W / 2, 1490, scale=out_back((lt - 0.1) / 0.4, 1.5))
        if bt >= 0.9:
            v = 50 + (b['wr'] * 100 - 50) * out_cubic((bt - 0.9) / 0.8)
            put(canvas, text_sprite(('WINS ' if good else 'WINS ONLY ') + f'{v:.1f}%', 100, c, stroke=9), W / 2, 1650, scale=out_back((bt - 0.9) / 0.3))
        if bt >= 1.9:
            uu = (bt - 1.9) / 0.35
            put(canvas, stamp('HIDDEN GEM' if good else 'OVERRATED', c), W / 2 + 40, 1190, scale=1 + 1.6 * (1 - out_back(uu, 1.0)))
            if uu < 1.2: shake = max(shake, impact((bt - 1.9) * tl.step, 1.3)); flash = max(flash, impact((bt - 1.9) * tl.step) * 0.35)
        shake = max(shake, impact(lt, 0.8)); flash = max(flash, impact(lt) * 0.25)
    elif k == 's_switch':
        put_rays(canvas, GREEN, t, W / 2, 900, speed=40, alpha=0.8)
        slam(canvas, 'PICK THESE', 190, WHITE, W / 2, 760, bt)
        slam(canvas, 'INSTEAD', 260, GREEN, W / 2, 1010, bt - 1)
        if bt > 1.8:
            put(canvas, text_sprite('nobody picks them. they WIN.', 58, (200, 255, 215), stroke=6), W / 2, 1250, scale=out_back((bt - 1.8) / 0.4))
        shake, flash = hits(bt, (0, 1), 1.2, 0.5)
    else:  # s_outro
        mark = False
        bounce = abs(math.sin(bt * math.pi)) * 26
        put(canvas, text_sprite('AGREE?', 280, gold=True), W / 2, 520 - bounce, scale=out_back(bt / 0.6))
        put(canvas, text_sprite('DEFEND YOUR MAIN', 104, WHITE), W / 2, 780, scale=out_back((bt - 0.6) / 0.5))
        put(canvas, text_sprite('IN THE COMMENTS', 104, WHITE), W / 2, 910, scale=out_back((bt - 0.9) / 0.5))
        if bt > 1.4: arrow(canvas, W / 2, 1130 + abs(math.sin(t * 6)) * 40)
        site_cta(canvas, bt - 2.2, 1400, 'THE HIDDEN META')
        shake, flash = hits(bt, (0, 0.6, 0.9), 0.7, 0.3)
    return finish(canvas, shake, flash, mark)


# ================================================================ giveaway
# The second giveaway (2026-12-03, lib/giveaway gw2): eight Whale Watch Nita
# skins from the owner's Supercell Creators vouchers, two drawn every Thursday
# at 20:00 UTC until New Year. Launched with this Short on 2026-12-04, then a
# reminder on Fridays (brawlzone-viral). The first giveaway (a Brawl Pass
# gift card) closed 2026-11-30. Thirteen Tabby Kit skins joined on 2026-12-10,
# drawn on Sundays to 2027-01-17, and five packs of Starr Drops on 2026-12-16,
# one a day between the skins: a draw every day from Dec 20 to 27. The same list as lib/giveaway GIVEAWAY.draws
# (giveaway.test.ts compares them): day, prize, winners.
GW_DRAWS = [
    ('2026-12-10', 'Whale Watch Nita', 2), ('2026-12-13', 'Tabby Kit', 2), ('2026-12-17', 'Whale Watch Nita', 2),
    ('2026-12-20', 'Tabby Kit', 2), ('2026-12-21', '5 Super Rare Starr Drops', 1), ('2026-12-22', '5 Super Rare Starr Drops', 1),
    ('2026-12-23', '5 Super Rare Starr Drops', 1), ('2026-12-24', 'Whale Watch Nita', 2), ('2026-12-25', '5 Super Rare Starr Drops', 1),
    ('2026-12-26', '5 Super Rare Starr Drops', 1), ('2026-12-27', 'Tabby Kit', 2),
    ('2026-12-31', 'Whale Watch Nita', 2), ('2027-01-03', 'Tabby Kit', 2), ('2027-01-10', 'Tabby Kit', 2),
    ('2027-01-17', 'Tabby Kit', 3),
]
GW_DROPS = '5 Super Rare Starr Drops'
# Each prize's art in the cache, fetched from the Fan Kit by brawlzone-viral.
GW_ART = {'Whale Watch Nita': 'whale-watch-nita.png', 'Tabby Kit': 'tabby-kit.png', GW_DROPS: 'starr-drop.png'}

if KIND == 'giveaway':
    import datetime
    _today = datetime.date.today()
    _next = [(datetime.date.fromisoformat(d), s, n) for d, s, n in GW_DRAWS if d >= _today.isoformat()]
    if not _next:
        print('the giveaway has closed'); sys.exit(3)
    NEXT = _next[0][0]
    DAYS = (NEXT - _today).days
    LEFT = sum(n for _, _, n in _next)
    GW_SKINS = list(dict.fromkeys(s for _, s, _ in _next))  # the next draw's first
    SKINS = ' + '.join(s for s in GW_SKINS if s != GW_DROPS)
    # A draw every day from Dec 20 to 27, while the Starr Drops are still to come (2026-12-16).
    GW_DAILY = GW_DROPS in GW_SKINS
    _last = _next[-1][0]
    NEXT_EN = f"{NEXT.strftime('%b')} {NEXT.day}"
    GW_TEXT = {
        'chip': 'WIN A FREE SKIN' if len(GW_SKINS) > 1 else f'WIN {GW_SKINS[0].upper()}',
        'big': LEFT,
        'big_label': 'SKINS TO WIN',
        'days_chip': 'NEW WINNERS EVERY WEEK',
        'days_chip2': 'DRAW TONIGHT' if DAYS == 0 else f"NEXT DRAW: {NEXT.strftime('%a').upper()} {NEXT_EN.upper()}",
        'outro_note': 'DRAW TONIGHT, 20:00 UTC' if DAYS == 0 else f"NEXT DRAW: {NEXT.strftime('%a').upper()} {NEXT_EN.upper()}",
    }
    if GW_DAILY:
        GW_TEXT.update(chip='SKINS + STARR DROPS', big_label='PRIZES TO WIN', days_chip='A WINNER EVERY DAY')
        if _today.isoformat() < '2026-12-20': GW_TEXT['days_chip2'] = 'DEC 20 TO DEC 27'
    tl.add(4, 'g_intro')
    tl.add(3, 'g_days')
    tl.add(7, 'g_how')
    tl.add(4, 'g_more')
    tl.add(5, 'g_outro')
    _pl = 'skiny' if LEFT % 10 in (2, 3, 4) and LEFT % 100 not in (12, 13, 14) else 'skinów'
    META = {
        'title': f'FREE skin giveaway: {SKINS} 🎁 {LEFT} skins to win! #Shorts',
        'titles': {'pt-BR': f'Sorteio de visuais GRÁTIS: {SKINS} 🎁 {LEFT} para ganhar! #Shorts',
                   'es-419': f'Sorteo de aspectos GRATIS: {SKINS} 🎁 ¡{LEFT} para ganar! #Shorts',
                   **more_titles(id=f'GIVEAWAY skin GRATIS: {SKINS} 🎁 {LEFT} skin untuk dimenangkan! #Shorts',
                                 de=f'GRATIS Skins gewinnen: {SKINS} 🎁 {LEFT} Skins! #Shorts',
                                 tr=f'ÜCRETSİZ kostüm çekilişi: {SKINS} 🎁 {LEFT} kostüm! #Shorts',
                                 pl=f'DARMOWE skiny: {SKINS} 🎁 {LEFT} {_pl} do wygrania! #Shorts')},
        'description': f"Win a free Brawl Stars skin: {SKINS}! {LEFT} skins to give away, new winners every week "
                       f"until {_last.strftime('%B')} {_last.day} (next draw: {NEXT_EN} at 20:00 UTC). The skins come from the Supercell "
                       'Creators program. Free to enter, no login: just your player tag and an email. Enter once and you are in every draw. '
                       'More points = more chances: +2 for joining our Discord, +1 a day for the daily puzzle, +1 for '
                       'Telegram, +1 for every friend who enters with your link. Drawn with public '
                       'randomness anyone can check.\n\n'
                       f'Enter: https://brawlzone.net/giveaway\nRules: https://brawlzone.net/giveaway/rules{FOOTER}\n'
                       '#brawlstars #freeskins #giveaway #brawlstarsgiveaway #brawlzone',
    }
    if GW_DAILY:
        META['title'] = f'FREE skins + Starr Drops: a winner EVERY DAY, Dec 20-27 🎁 #Shorts'
        META['titles'] = {'pt-BR': 'Visuais + Sorteios Starr GRÁTIS: um vencedor POR DIA, 20 a 27 de dezembro 🎁 #Shorts',
                          'es-419': 'Aspectos + premios Starr GRATIS: un ganador CADA DÍA, del 20 al 27 de diciembre 🎁 #Shorts',
                          **more_titles(id='Skin + Starr Drop GRATIS: pemenang SETIAP HARI, 20-27 Desember 🎁 #Shorts',
                                        de='GRATIS Skins + Starr-Drops: JEDEN TAG ein Gewinner, 20.-27. Dezember 🎁 #Shorts',
                                        tr='ÜCRETSİZ kostüm + Starr Hediyesi: HER GÜN bir kazanan, 20-27 Aralık 🎁 #Shorts',
                                        pl='DARMOWE skiny + Starr Dropy: zwycięzca KAŻDEGO DNIA, 20-27 grudnia 🎁 #Shorts')}
        META['description'] = (f'A prize every day from December 20 to 27: {SKINS} skins and packs of 5 Super Rare Starr Drops. '
                               f"{LEFT} prizes left to win until {_last.strftime('%B')} {_last.day} (next draw: {NEXT_EN} at 20:00 UTC). The prizes come from the "
                               'Supercell Creators program. Free to enter, no login: just your player tag and an email. Enter once and you are in every draw. '
                               'More points = more chances: +2 for joining our Discord, +1 a day for the daily puzzle, +1 for '
                               'Telegram, +1 for every friend who enters with your link.\n\n'
                               f'Enter: https://brawlzone.net/giveaway\nRules: https://brawlzone.net/giveaway/rules{FOOTER}\n'
                               '#brawlstars #starrdrops #freeskins #giveaway #brawlstarsgiveaway #brawlzone')


# ================================================================ worlds
# The World Finals 2026 series (2026-11-25, owner: "lots of content on the
# brawl championship that ended this weekend"). Remotion only (src/Worlds.tsx).
# data is /data/worlds2026.json: every game of the event, read from the
# players' battle logs (the official API: picks, the bans of each set, kills,
# deaths, damage), all 24 series checked against the official results, beside
# 7,700 ordinary Ranked games read the same week. The two brawlers each team
# bans for a whole match are not in the API, so nothing here says why a brawler
# was not played, only that it was not (owner: "i don't want assumptions, you
# need to be certain"). Bans are of the sets whose bans were recorded, and the
# players' numbers are of the final day, the one day proven complete.
if KIND == 'worlds':
    WF = data
    WF_ORDER = ['pros', 'picks', 'never', 'best', 'draft', 'final', 'players', 'duos', 'bans']
    EP = os.environ.get('WORLDS') or next((e for e in WF_ORDER if e not in state.get('worlds', [])), None)
    if EP not in WF_ORDER:
        print('every Worlds video is out'); sys.exit(5)
    P_ = {b['n']: b for b in WF['picked']}
    MN = {'gemGrab': 'GEM GRAB', 'brawlBall': 'BRAWL BALL', 'heist': 'HEIST', 'bounty': 'BOUNTY', 'hotZone': 'HOT ZONE', 'knockout': 'KNOCKOUT'}
    def wb(n): return {'id': P_[n]['id'], 'n': n}
    def rec(b): return f"{b['wins']}-{b['picks'] - b['wins']}"
    def pc0(x): return f'{x * 100:.0f}%'
    how, you, pro = WF['how'], WF['how']['mythic'], WF['how']['worlds']
    less = lambda a, b: round((1 - b / a) * 100)
    W_TAGS = '#brawlstars #worldfinals2026 #brawlstarsworldfinals #brawlstarschampionship #brawlstarsesports #brawlzone'
    W_SRC = (f"From the official Brawl Stars API: the {WF['series']} matches and {WF['sets']} sets of the Brawl Stars World Finals 2026 "
             f"(Tokyo, Nov 20 to 22)")
    W_GAMES = f"{WF['gamesWithStats']} games of the Brawl Stars World Finals 2026 (Tokyo, Nov 20 to 22), from the official Brawl Stars API"
    def meta(title, pt, es, idn, de, tr, pl, desc):
        return {'title': title + ' #Shorts', 'titles': {'pt-BR': pt + ' #Shorts', 'es-419': es + ' #Shorts',
                **more_titles(id=idn + ' #Shorts', de=de + ' #Shorts', tr=tr + ' #Shorts', pl=pl + ' #Shorts')},
                'description': f'{desc}\n\nFree stats for every brawler and every rank: https://brawlzone.net{FOOTER}\n{W_TAGS}', 'worlds': EP}

    if EP == 'pros':
        tl.add(4, 'wf_intro', lines=['THE PROS DEAL', 'LESS', 'DAMAGE THAN YOU'], gold=1, chip=f"{WF['gamesWithStats']} WORLDS GAMES, {you['games']:,} MYTHIC GAMES", color='#ff3c64')
        tl.add(5, 'wf_compare', title='DAMAGE', sub='PER MINUTE', color='#7a3cff', you={'name': 'YOU (MYTHIC)', 'v': you['dmgMin']}, pro={'name': 'THE PROS', 'v': pro['dmgMin']},
               note=f"{less(you['dmgMin'], pro['dmgMin'])}% LESS")
        tl.add(5, 'wf_compare', title='DEATHS', sub='PER MINUTE', color='#e0264f', you={'name': 'YOU (MYTHIC)', 'v': you['deathsMin'], 'f': '2'}, pro={'name': 'THE PROS', 'v': pro['deathsMin'], 'f': '2'},
               note=f"{less(you['deathsMin'], pro['deathsMin'])}% FEWER DEATHS")
        hy, hp = you['byMode']['hotZone']['deathsMin'], pro['byMode']['hotZone']['deathsMin']
        tl.add(5, 'wf_compare', title='IN HOT ZONE', sub='DEATHS PER MINUTE', color='#ff5a28', you={'name': 'YOU (MYTHIC)', 'v': hy, 'f': '2'}, pro={'name': 'THE PROS', 'v': hp, 'f': '2'}, note='ALMOST HALF')
        tl.add(5, 'wf_compare', title='GAMES WITHOUT DYING', color='#22b866', you={'name': 'YOU (MYTHIC)', 'v': you['deathless'] * 100, 'f': '%'}, pro={'name': 'THE PROS', 'v': pro['deathless'] * 100, 'f': '%'},
               note=f"{pro['deathless'] / you['deathless']:.1f}X MORE OFTEN")
        tl.add(4, 'wf_say', lines=[{'t': 'FIGHT LESS.'}, {'t': 'STAY', 'big': True}, {'t': 'ALIVE', 'big': True}], step=.6)
        tl.add(6, 'wf_outro', big='YOUR K/D?', line1='COMMENT HOW OFTEN', line2='YOU DIE')
        META = meta('The pros deal LESS damage than you (and win) 🏆', 'Os pros dão MENOS dano que você (e ganham) 🏆', 'Los pros hacen MENOS daño que tú (y ganan) 🏆',
                    'Pro player kasih damage LEBIH KECIL dari kamu 🏆', 'Profis machen WENIGER Schaden als du 🏆', 'Profesyoneller senden DAHA AZ hasar veriyor 🏆', 'Zawodowcy zadają MNIEJ obrażeń niż ty 🏆',
                    f"{W_GAMES}, next to {you['games']:,} Mythic Ranked games from the same week. Pros deal {less(you['dmgMin'], pro['dmgMin'])}% less damage a minute, and die {less(you['deathsMin'], pro['deathsMin'])}% less. "
                    'Averaged over the six modes, so the mode mix is the same on both sides.')
    elif EP == 'picks':
        top = WF['picked'][:5]; r = top[0]
        tl.add(4, 'wf_intro', lines=['MOST PICKED', 'AT WORLDS', 'AND IT LOST'], gold=1, chip=f"ALL {WF['sets']} SETS", color='#7a3cff', faces=[wb(b['n']) for b in top])
        tl.add(8, 'wf_rows', title='MOST PICKED', sub=f"OF {WF['sets']} SETS", up=True, step=1.0,
               rows=[{'rank': i + 1, 'b': wb(b['n']), 'name': nice(b['n']).upper(), 'sub': 'NOBODY ELSE CAME CLOSE' if False else f"PICKED IN {pc0(b['picks'] / WF['sets'])}", 'val': str(b['picks']), 'valSub': 'SETS', 'color': '#ffc72c' if i == 0 else '#cfd6ff', 'hot': i == 0} for i, b in enumerate(top)])
        tl.add(6, 'wf_hero', title='BUT...', b=wb(r['n']), color='#ff8c28', stamp='LOST',
               lines=[{'t': f"{r['wins']} WINS, {r['picks'] - r['wins']} LOSSES", 'c': '#ffe45a'}, {'t': f"WON ONLY {pc0(r['wins'] / r['picks'])} OF THE SETS"}])
        tl.add(6, 'wf_rows', title='WHO WON MORE', sub='SETS WON, OF THE 5 MOST PICKED', step=.9,
               rows=[{'b': wb(b['n']), 'name': nice(b['n']).upper(), 'sub': f"{rec(b)} IN SETS", 'val': pc0(b['wins'] / b['picks']), 'color': '#7dff9b' if b['wins'] * 2 > b['picks'] else '#ff9aa9' if b['wins'] * 2 < b['picks'] else '#ffffff'} for b in sorted(top, key=lambda b: -b['wins'] / b['picks'])])
        tl.add(5, 'wf_hero', title='AND IN YOUR RANKED?', b=wb(r['n']), color='#3c7bff', stamp=f"{r['ladderTier']} TIER",
               lines=[{'t': f"ONLY #{r['ladderRank']} IN PICKS"}, {'t': f"WINS {r['ladderWr'] * 100:.1f}% IN MYTHIC+", 'c': '#ff9aa9'}])
        tl.add(6, 'wf_outro', big='WHY?', line1=f"WHY DO PROS LOVE", line2=f"{nice(r['n']).upper()}?")
        META = meta(f"The most picked brawler at Worlds LOST 😱 {nice(r['n'])}", f"O brawler mais escolhido do Mundial PERDEU 😱", f"El brawler más elegido del Mundial PERDIÓ 😱", 'Brawler paling sering dipilih di Worlds KALAH 😱',
                    'Der meistgespielte Brawler der Worlds hat VERLOREN 😱', "Dünya Finali'nin en çok seçilen savaşçısı KAYBETTİ 😱", 'Najczęściej wybierany brawler Worlds PRZEGRAŁ 😱',
                    f"{W_SRC}. Most picked: " + ', '.join(f"{nice(b['n'])} ({b['picks']})" for b in top) + f". {nice(r['n'])} won {r['wins']} of {r['picks']} sets.")
    elif EP == 'never':
        np_ = WF['noplay']
        tl.add(4, 'wf_intro', lines=['NOBODY PLAYED', 'YOUR MAIN', 'AT WORLDS?'], gold=1, chip=f"{WF['sets']} SETS, {len(WF['picked'])} OF {WF['roster']} BRAWLERS PLAYED", color='#e0264f', faces=[{'id': b['id'], 'n': b['n']} for b in np_[:10]])
        tl.add(10, 'wf_grid', title='0 PICKS', sub=f"{len(np_)} BRAWLERS NOBODY PLAYED AT WORLDS", items=[{'id': b['id'], 'n': b['n']} for b in np_], note='IS YOUR MAIN HERE?')
        bo = next(b for b in np_ if b['ladderTier'] == 'S') if any(b['ladderTier'] == 'S' for b in np_) else np_[0]
        tl.add(6, 'wf_hero', title='THE BIGGEST SURPRISE', b={'id': bo['id'], 'n': bo['n']}, color='#22b866', stamp=f"{bo['ladderTier']} TIER",
               lines=[{'t': f"{bo['ladderWr'] * 100:.1f}% WINS IN MYTHIC+", 'c': '#7dff9b'}, {'t': '0 PICKS AT WORLDS', 'c': '#ff9aa9'}])
        tl.add(6, 'wf_outro', big='YOUR MAIN?', line1='WAS YOUR MAIN', line2='PLAYED AT WORLDS?')
        META = meta(f'{len(np_)} brawlers NOBODY played at Worlds 💀 Is your main here?', f'{len(np_)} brawlers que NINGUÉM usou no Mundial 💀', f'{len(np_)} brawlers que NADIE usó en el Mundial 💀', f'{len(np_)} brawler yang TIDAK dimainkan di Worlds 💀',
                    f'{len(np_)} Brawler, die NIEMAND bei den Worlds spielte 💀', f"Dünya Finali'nde KİMSENİN oynamadığı {len(np_)} savaşçı 💀", f'{len(np_)} brawlerów, których NIKT nie grał na Worlds 💀',
                    f"{W_SRC}. Never played: " + ', '.join(nice(b['n']) for b in np_) + '.')
    elif EP == 'best':
        ok = [b for b in WF['picked'] if b['picks'] >= 9]
        good = sorted(ok, key=lambda b: (-b['wins'] / b['picks'], -b['picks']))[:5]; bad = sorted(ok, key=lambda b: (b['wins'] / b['picks'], -b['picks']))[:3]
        tl.add(4, 'wf_intro', lines=['THE BRAWLERS', 'THAT WON', 'WORLDS'], gold=1, chip='SETS WON, 9 PICKS OR MORE', color='#22b866')
        tl.add(9, 'wf_rows', title='BEST AT WORLDS', sub='SETS WON AND LOST', up=True, step=1.1, color='#169a58',
               rows=[{'rank': i + 1, 'b': wb(b['n']), 'name': nice(b['n']).upper(), 'sub': f"{b['ladderTier'] or '-'} TIER IN MYTHIC+", 'val': rec(b), 'valSub': pc0(b['wins'] / b['picks']), 'color': '#7dff9b', 'hot': i == 0} for i, b in enumerate(good)])
        tl.add(5, 'wf_hero', title='THE KING OF WORLDS', b=wb(good[0]['n']), color='#ffc72c', lines=[{'t': f"{good[0]['wins']} SETS WON, {good[0]['picks'] - good[0]['wins']} LOST", 'c': '#ffe45a'}])
        tl.add(6, 'wf_rows', title='THE WORST', sub='PICKED A LOT, LOST A LOT', step=1.0, color='#c8245a',
               rows=[{'b': wb(b['n']), 'name': nice(b['n']).upper(), 'sub': f"#{b['ladderRank']} MOST PICKED IN MYTHIC+", 'val': rec(b), 'valSub': pc0(b['wins'] / b['picks']), 'color': '#ff9aa9'} for b in bad])
        tl.add(6, 'wf_outro', big='AGREE?', line1='WHO SURPRISED YOU', line2='THE MOST?')
        META = meta('The brawlers that WON Worlds 🏆 (and the worst)', 'Os brawlers que GANHARAM o Mundial 🏆 (e os piores)', 'Los brawlers que GANARON el Mundial 🏆 (y los peores)', 'Brawler yang MENANG di Worlds 🏆',
                    'Die Brawler, die die Worlds GEWANNEN 🏆', "Dünya Finali'ni KAZANAN savaşçılar 🏆", 'Brawlerzy, którzy WYGRALI Worlds 🏆',
                    f"{W_SRC}. Best: " + ', '.join(f"{nice(b['n'])} {rec(b)}" for b in good) + '. Worst: ' + ', '.join(f"{nice(b['n'])} {rec(b)}" for b in bad) + '. Brawlers with 9 picks or more.')
    elif EP == 'bans':
        # The bans of each set's draft only: what is banned before a match starts
        # is not in the API, so this never says the pros do not ban someone.
        nb = WF['setsWithBans']; lad = {int(k): v for k, v in WF['ladderBans'].items()}
        rows_ = [{'b': {'id': b['id'], 'n': b['n']}, 'pro': b['bans'] / nb * 100, 'you': lad.get(b['id'], 0) * 100, 'bans': b['bans']} for b in WF['banned']]
        top = rows_[:4]; gap = sorted(rows_[:14], key=lambda r: r['you'] - r['pro'])[1:5]
        tl.add(4, 'wf_intro', lines=['MOST BANNED', 'AT WORLDS', 'SET BY SET'], gold=1, chip=f"{nb} OF {WF['sets']} SETS RECORDED", color='#c8245a')
        tl.add(8, 'wf_bans', title='MOST BANNED', rows=top, max=75, color='#c8245a')
        tl.add(6, 'wf_hero', title='MOST BANNED OF ALL', b=top[0]['b'], color='#ffc72c', lines=[{'t': f"BANNED IN {top[0]['bans']} OF {nb} SETS", 'c': '#ffe45a'}, {'t': f"AND IN {top[0]['you']:.0f}% OF YOUR GAMES"}])
        tl.add(8, 'wf_bans', title='YOU LET THESE THROUGH', rows=gap, max=40, color='#b06a00')
        tl.add(6, 'wf_outro', big='YOUR BAN?', line1='WHO DO YOU', line2='ALWAYS BAN?')
        META = meta('The most BANNED brawlers at Worlds 🚫', 'Os brawlers mais BANIDOS do Mundial 🚫', 'Los brawlers más BANEADOS del Mundial 🚫', 'Brawler paling sering di-BAN di Worlds 🚫', 'Die meistgebannten Brawler der Worlds 🚫', "Dünya Finali'nde en çok YASAKLANAN savaşçılar 🚫", 'Najczęściej BANOWANI brawlerzy Worlds 🚫',
                    f"{W_SRC}: the bans of each set's draft, recorded in {nb} of the sets, next to {WF['ladderBanGames']:,} Mythic to Pro Ranked games this week. Bans made before a match starts are not in these numbers.")
    elif EP == 'draft':
        q = [x for x in WF['quiz'] if len(x['score']) >= 1 and x['win']]
        want = [('GF', 'heist'), ('GF', 'brawlBall'), ('LF', 'bounty'), ('UF', 'knockout')]  # the final day, proven complete
        pickq = [next((x for x in q if x['series'] == s_ and x['mode'] == m_), None) for s_, m_ in want]; pickq = [x for x in pickq if x]
        tl.add(4, 'wf_intro', lines=['WHO WON', 'THIS DRAFT?', 'REAL WORLDS DRAFTS'], gold=1, chip=f'{len(pickq)} DRAFTS, HOW MANY CAN YOU GET?', color='#7a3cff')
        for i, x in enumerate(pickq):
            ts = list(x['teams']); rnd.shuffle(ts)
            def side(t): return {'name': t.upper(), 'trio': x['teams'][t], 'win': x['win'] == t, 'score': f"{x['score'].get(t, 0)}-{x['score'].get(ts[1 - ts.index(t)], 0)}"}
            tl.add(8, 'wf_draft', a=side(ts[0]), b=side(ts[1]), mode=MN[x['mode']], map=x['map'], modeKey=x['mode'], n=i + 1, of=len(pickq), color=['#7a3cff', '#e0264f', '#2a6ad8', '#169a58'][i % 4])
        tl.add(6, 'wf_outro', big='YOUR SCORE?', line1='HOW MANY DID', line2='YOU GET?')
        META = meta('Who won this WORLDS draft? 🏆 Can you get 4/4?', 'Quem ganhou este draft do MUNDIAL? 🏆 4/4?', '¿Quién ganó este draft del MUNDIAL? 🏆 ¿4/4?', 'Siapa menang draft WORLDS ini? 🏆 4/4?', 'Wer gewann diesen WORLDS-Draft? 🏆 4/4?', "Bu DÜNYA FİNALİ draft'ını kim kazandı? 🏆 4/4?", 'Kto wygrał ten draft WORLDS? 🏆 4/4?',
                    f"{W_SRC}. Real drafts, real results: how many did you get?")
    elif EP == 'players':
        ok = [p for p in WF['players'] if p['games'] >= 9]
        kd = sorted(ok, key=lambda p: -p['kd'])[:5]; dm = sorted(ok, key=lambda p: -p['dmgMin'])[:5]; st_ = sorted(ok, key=lambda p: (-p['star'], -p['star'] / p['games']))[:5]
        row = lambda i, p, val, sub, c: {'rank': i + 1, 'name': p['name'], 'sub': p['team'].upper(), 'val': val, 'valSub': sub, 'color': c, 'hot': i == 0}
        tl.add(4, 'wf_intro', lines=['BEST PLAYER', 'OF THE', 'FINAL DAY'], gold=2, chip=f"WORLDS, NOV 22: {WF['finalDaySeries']} MATCHES, {WF['finalDayGames']} GAMES", color='#2a6ad8')
        tl.add(8, 'wf_rows', title='KILLS PER DEATH', sub='FINAL DAY, EVERY GAME', up=True, step=1.0, color='#c8245a', rows=[row(i, p, f"{p['kd']:.2f}", f"{p['kills']} KILLS", '#ff9aa9') for i, p in enumerate(kd)])
        tl.add(8, 'wf_rows', title='DAMAGE', sub='PER MINUTE', up=True, step=1.0, color='#b06a00', rows=[row(i, p, f"{p['dmgMin'] / 1000:.1f}K", f"{p['games']} GAMES", '#ffe45a') for i, p in enumerate(dm)])
        tl.add(8, 'wf_rows', title='STAR PLAYER', sub='TIMES NAMED', up=True, step=1.0, color='#169a58', rows=[row(i, p, str(p['star']), f"IN {p['games']} GAMES", '#7dff9b') for i, p in enumerate(st_)])
        tl.add(5, 'wf_say', lines=[{'t': 'BEST NUMBERS'}, {'t': kd[0]['name'].upper(), 'big': True}, {'t': f"OF {kd[0]['team'].upper()}"}], note='OFFICIAL MVP OF THE FINAL: ENRAGED', step=.7)
        tl.add(6, 'wf_outro', big='YOUR MVP?', line1='WHO WAS YOUR', line2='PLAYER OF WORLDS?')
        META = meta('Best player of the Worlds final day? 📊 The numbers', 'Melhor jogador do dia final do Mundial? 📊', '¿El mejor jugador del día final del Mundial? 📊', 'Pemain terbaik hari final Worlds? 📊', 'Bester Spieler am Finaltag der Worlds? 📊', "Dünya Finali son gününün en iyi oyuncusu? 📊", 'Najlepszy gracz finałowego dnia Worlds? 📊',
                    f"The final day of the Brawl Stars World Finals 2026 (Tokyo, Nov 22): all {WF['finalDaySeries']} matches and {WF['finalDayGames']} games, from the official Brawl Stars API. Players with 9 games or more that day.")
    elif EP == 'duos':
        d = WF['duos']; best = [x for x in d if x['sets'] >= 3 and x['wins'] / x['sets'] >= .75][:4]; worst = [x for x in d if x['sets'] >= 3 and x['wins'] == 0][:3]
        rr = lambda x, c: {'b': x['a'], 'b2': x['b'], 'name': f"{nice(x['a']['n']).upper()}", 'sub': f"+ {nice(x['b']['n']).upper()}", 'val': f"{x['wins']}-{x['sets'] - x['wins']}", 'valSub': 'SETS', 'color': c}
        tl.add(4, 'wf_intro', lines=['BEST DUOS', 'OF WORLDS', 'AND THE CURSED ONE'], gold=1, chip=f"{WF['triosDifferent']} DIFFERENT TRIOS IN {WF['drafts']} DRAFTS", color='#169a58')
        tl.add(8, 'wf_rows', title='THEY JUST WIN', sub='SAME TEAM, SETS WON AND LOST', step=1.2, color='#169a58', rows=[rr(x, '#7dff9b') for x in best])
        tl.add(7, 'wf_rows', title='CURSED', sub='NEVER WON A SET TOGETHER', step=1.2, color='#c8245a', rows=[rr(x, '#ff9aa9') for x in worst])
        tl.add(5, 'wf_say', lines=[{'t': 'PROS ALMOST'}, {'t': 'NEVER', 'big': True}, {'t': 'REPEAT A TRIO'}], note=f"{WF['triosDifferent']} DIFFERENT ONES IN {WF['drafts']} DRAFTS", step=.6)
        tl.add(6, 'wf_outro', big='YOUR DUO?', line1='COMMENT YOUR', line2='BEST DUO')
        META = meta('The best DUOS of Worlds 🏆 (and a cursed one)', 'As melhores DUPLAS do Mundial 🏆', 'Los mejores DÚOS del Mundial 🏆', 'DUO terbaik Worlds 🏆', 'Die besten DUOS der Worlds 🏆', "Dünya Finali'nin en iyi İKİLİLERİ 🏆", 'Najlepsze DUETY Worlds 🏆',
                    f"{W_SRC}. Best: " + ', '.join(f"{nice(x['a']['n'])} + {nice(x['b']['n'])} {x['wins']}-{x['sets'] - x['wins']}" for x in best) + '. Never won: ' + ', '.join(f"{nice(x['a']['n'])} + {nice(x['b']['n'])} 0-{x['sets']}" for x in worst) + '.')
    elif EP == 'final':
        fp = {p['name']: p for p in WF['finalPlayers']}
        navi = [p for p in WF['finalPlayers'] if p['team'] == 'NAVI']; fut = [p for p in WF['finalPlayers'] if p['team'] == 'FUT']
        tl.add(4, 'wf_intro', lines=['THE WORLDS FINAL', 'NAVI VS FUT', 'SET BY SET'], gold=1, chip='EVERY SET, EVERY PICK', color='#b06a00')
        tl.add(3, 'wf_say', lines=[{'t': 'NAVI STARTS'}, {'t': '1-0', 'big': True}, {'t': 'UP'}], note='FROM THE UPPER BRACKET', step=.5)
        for i, x in enumerate(WF['final']):
            sd = lambda t: {'name': t, 'trio': x['teams'][t], 'win': x['win'] == t, 'score': x['score'].get(t, 0)}
            tl.add(5, 'wf_set', n=i + 1, a=sd('NAVI'), b=sd('FUT'), mode=MN[x['mode']], map=x['map'], modeKey=x['mode'], total=f"NAVI {x['after']['NAVI']} - {x['after']['FUT']} FUT", color=['#7a3cff', '#2a6ad8', '#169a58', '#c8245a', '#b06a00', '#7a3cff'][i % 6])
        kd = lambda ps: sum(p['kills'] for p in ps) / max(1, sum(p['deaths'] for p in ps))
        tl.add(5, 'wf_compare', title='KILLS IN THE FINAL', sub='FUT KILLED MORE AND LOST', color='#e0264f', you={'name': 'FUT', 'v': sum(p['kills'] for p in fut)}, pro={'name': 'NAVI, CHAMPIONS', 'v': sum(p['kills'] for p in navi)}, note="KILLS DON'T WIN")
        tl.add(6, 'wf_outro', big='NAVI!', line1='DID THE BEST', line2='TEAM WIN?')
        META = meta('The Worlds final, set by set 🏆 NAVI vs FUT', 'A final do Mundial, set por set 🏆 NAVI x FUT', 'La final del Mundial, set por set 🏆 NAVI vs FUT', 'Final Worlds, set demi set 🏆 NAVI vs FUT', 'Das Worlds-Finale, Satz für Satz 🏆 NAVI vs FUT', 'Dünya Finali, set set 🏆 NAVI - FUT', 'Finał Worlds, set po secie 🏆 NAVI vs FUT',
                    f"{W_SRC}. NAVI beat FUT 4-3, starting one set up from the upper bracket. FUT had {sum(p['kills'] for p in fut)} kills to NAVI's {sum(p['kills'] for p in navi)}.")


# ================================================================ numbers
# Bans, kills, deaths and damage in Ranked (2026-11-25, owner: "we need a page
# with all this info! and content!"): what /ranked/stats shows, as Shorts. data
# is {"names": {id: name}, "ranks": {rank key: what /api/ranked-numbers sends}}.
# Drawn with the World Finals' scenes; Mythic and up, tagged so.
if KIND == 'numbers':
    NR = data['ranks']; NM_ = {int(k): v for k, v in data['names'].items()}
    N_ORDER = ['bantier', 'killers', 'damage', 'survivors']
    EP = os.environ.get('NUMBERS') or N_ORDER[(episode(KIND) - 1) % len(N_ORDER)]
    MP_ = NR['mythic-plus']
    if EP not in N_ORDER or MP_['battles'] < 20000:
        print(f"numbers: {MP_['battles']} games so far"); sys.exit(3)
    nb_ = lambda i: {'id': i, 'n': NM_[i]}
    up_ = lambda i: nice(NM_[i]).upper()
    st_all = [r for r in MP_['stats']['all'] if r['games'] >= 1000 and r['id'] in NM_]
    N_GAMES = f"{MP_['battles']:,} GAMES THIS WEEK"
    N_TAGS = '#brawlstars #brawlstarsranked #brawlstarstips #brawlzone'
    def nmeta(title, pt, es, idn, de, tr, pl, desc):
        return {'title': title + ' #Shorts', 'titles': {'pt-BR': pt + ' #Shorts', 'es-419': es + ' #Shorts', **more_titles(id=idn + ' #Shorts', de=de + ' #Shorts', tr=tr + ' #Shorts', pl=pl + ' #Shorts')},
                'description': f"{desc}\n\nEvery rank, every map: https://brawlzone.net/ranked/stats{FOOTER}\n{N_TAGS}"}
    def nrows(rows, val, sub, c, hot=True):
        return [{'rank': i + 1, 'b': nb_(r['id']), 'name': up_(r['id']), 'sub': sub(r), 'val': val(r), 'color': c, 'hot': hot and i == 0} for i, r in enumerate(rows)]
    if EP == 'bantier':
        cuts = [('S', .4), ('A', .2), ('B', .1), ('C', .05)]
        top, board = 9, []
        for tier, lo in cuts:
            it = [x for x in MP_['bans'] if lo <= x[1] < top and x[0] in NM_][:14]; top = lo
            if it: board.append({'tier': tier, 'cut': f'{lo * 100:.0f}%+', 'items': [{'b': nb_(i), 'v': f'{r * 100:.0f}%'} for i, r in it]})
        RK = [('mythic', 'MYTHIC'), ('legendary', 'LEGENDARY'), ('masters', 'MASTERS TO PRO')]
        mapb = sorted(((m['bans'][0][1], m['bans'][0][0], m['map'], m['mode']) for m in MP_['maps'] if m['battles'] >= 400 and m['bans']), reverse=True)
        tl.add(4, 'wf_intro', lines=['THE BAN', 'TIER LIST', 'OF RANKED'], gold=1, chip=N_GAMES, color='#c8245a', faces=[nb_(i) for i, _ in MP_['bans'][:5]])
        tl.add(8, 'wf_bantiers', title='MOST BANNED', sub='SHARE OF GAMES, MYTHIC AND UP', rows=board)
        tl.add(7, 'wf_rows', title='#1 BAN BY RANK', sub='IT CHANGES WITH YOUR RANK', step=1.0, color='#2a56d8',
               rows=[{'b': nb_(NR[k]['bans'][0][0]), 'name': up_(NR[k]['bans'][0][0]), 'sub': w, 'val': f"{NR[k]['bans'][0][1] * 100:.0f}%", 'valSub': 'OF GAMES', 'color': '#ffe45a'} for k, w in RK if NR[k]['battles'] >= 3000 and NR[k]['bans']])
        if mapb:
            tl.add(6, 'wf_hero', title='BANNED THE MOST ON', b=nb_(mapb[0][1]), color='#ffc72c', lines=[{'t': mapb[0][2].upper(), 'c': '#ffe45a'}, {'t': f'IN {mapb[0][0] * 100:.0f}% OF THE GAMES'}])
        tl.add(6, 'wf_outro', big='YOUR BAN?', line1='WHO DO YOU', line2='ALWAYS BAN?', lead='BANS FOR YOUR RANK AND MAP')
        META = nmeta('The Ranked BAN tier list 🚫 Mythic+', 'Tier list de BANS do Ranqueado 🚫', 'Tier list de BANEOS de Competitivo 🚫', 'Tier list BAN Ranked 🚫', 'Die Ranked-BAN-Tierlist 🚫', 'Aşamalı YASAK tier listesi 🚫', 'Tier lista BANÓW w rankedach 🚫',
                     f"The most banned brawlers in {MP_['battles']:,} Mythic to Pro Ranked games this week: " + ', '.join(f"{nice(NM_[i])} {r * 100:.0f}%" for i, r in MP_['bans'][:6]) + '.')
    else:
        SPEC = {'killers': ('kills', True, ['WHO KILLS', 'THE MOST', 'IN RANKED?'], 'MOST KILLS', 'KILLS A GAME', 'FEWEST KILLS', lambda r: f"{r['kills']:.2f}", '#c8245a', '#ff9aa9', 'YOUR MAIN?', 'HOW MANY KILLS', 'DO YOU GET?'),
                'damage': ('damage', True, ['HIGHEST', 'DPS', 'IN RANKED'], 'MOST DAMAGE', 'DAMAGE A SECOND', 'LEAST DAMAGE', lambda r: f"{r['damage']:.0f}", '#b06a00', '#ffe45a', 'SURPRISED?', 'WHO DID YOU', 'EXPECT?'),
                'survivors': ('deaths', False, ['WHO DIES', 'THE LEAST', 'IN RANKED?'], 'DIE THE LEAST', 'DEATHS A GAME', 'DIE THE MOST', lambda r: f"{r['deaths']:.2f}", '#169a58', '#7dff9b', 'YOUR MAIN?', 'HOW OFTEN DO', 'YOU DIE?')}[EP]
        f_, high, intro, t1, unit, t2, val, col, c1, big, l1, l2 = SPEC
        rk_ = sorted(st_all, key=lambda r: -r[f_] if high else r[f_]); best, worst = rk_[:5], rk_[::-1][:3]
        if len(rk_) < 40:
            print('numbers: not enough brawlers with 1,000 games'); sys.exit(3)
        sub_ = lambda r: f"{r['games']:,} GAMES"
        tl.add(4, 'wf_intro', lines=intro, gold=1, chip=N_GAMES, color=col)
        tl.add(9, 'wf_rows', title=t1, sub=unit, up=True, step=1.1, color=col, rows=nrows(best, val, sub_, c1))
        b0 = best[0]
        tl.add(5, 'wf_hero', title=t1, b=nb_(b0['id']), color='#ffc72c', lines=[{'t': f"{val(b0)} {unit}", 'c': '#ffe45a'}, {'t': f"K/D {b0['kd']:.2f}"}])
        tl.add(6, 'wf_rows', title=t2, sub=unit, step=1.0, color='#3a3f70', rows=nrows(worst, val, sub_, '#cfd6ff', hot=False))
        tl.add(6, 'wf_outro', big=big, line1=l1, line2=l2, lead='EVERY BRAWLER, EVERY RANK')
        T = {'killers': ('Who KILLS the most in Ranked? ☠️', 'Quem MATA mais no Ranqueado? ☠️', '¿Quién MATA más en Competitivo? ☠️', 'Siapa paling banyak KILL di Ranked? ☠️', 'Wer KILLT am meisten in Ranked? ☠️', "Aşamalı'da en çok kim ÖLDÜRÜYOR? ☠️", 'Kto ZABIJA najwięcej w rankedach? ☠️'),
             'damage': ('The highest DPS in Ranked ⚡', 'O maior DPS do Ranqueado ⚡', 'El mayor DPS de Competitivo ⚡', 'DPS tertinggi di Ranked ⚡', 'Der höchste DPS in Ranked ⚡', "Aşamalı'nın en yüksek DPS'i ⚡", 'Najwyższe DPS w rankedach ⚡'),
             'survivors': ('Who DIES the least in Ranked? 🛡️', 'Quem MORRE menos no Ranqueado? 🛡️', '¿Quién MUERE menos en Competitivo? 🛡️', 'Siapa paling jarang MATI di Ranked? 🛡️', 'Wer STIRBT am seltensten in Ranked? 🛡️', "Aşamalı'da en az kim ÖLÜYOR? 🛡️", 'Kto UMIERA najrzadziej w rankedach? 🛡️')}[EP]
        META = nmeta(*T, f"{unit.capitalize()} in {MP_['battles']:,} Mythic to Pro Ranked games this week: " + ', '.join(f"{nice(NM_[r['id']])} {val(r)}" for r in best) + '. Brawlers with 1,000 games or more.')


# ================================================================ the draw, replayed
# The giveaway draw as a Short (2026-11-25, owner: "shouldnt you record the
# drafting?"). Remotion only (src/Draw.tsx). data is what giveaway-draw.ts
# prints on its VIDEO line: {"entrants", "tickets", "ticket" (1-based),
# "winner": {"name", "tag", "tickets"}, "line": [{"n": name, "k": tickets}, ...]}
# in the order the draw used, no emails. {"sample": true} marks a test with
# made-up names, which says so on screen and is never posted.
if KIND == 'gwdraw':
    import re
    def gw_name(n):  # the game's colour codes are not part of the name
        return re.sub(r'</?c[0-9a-fA-F]*>', '', n or '').strip() or '???'
    GD_NAMES = [gw_name(e['n']) for e in data['line']]
    # The second giveaway (2026-12-04) draws two a time: "picks", each over the
    # line without the winners before it. The first drew one, with its pick at
    # the top level.
    _picks = data.get('picks') or [{'ticket': data['ticket'], 'tickets': data['tickets'], 'winner': data['winner'],
                                    'idx': next((i for i, e in enumerate(data['line']) if e.get('winner')), -1)}]
    GD_ROUNDS, _out = [], set()
    for _p in _picks:
        _line = [i for i, e in enumerate(data['line']) if i not in _out for _ in range(e['k'])]
        _at = int(_p['ticket']) - 1
        if len(_line) != _p['tickets'] or not 0 <= _at < len(_line):
            sys.exit('gwdraw: the line does not add up to the draw')
        if _line[_at] != _p['idx']:
            sys.exit('gwdraw: the winning ticket is not the winner\'s')
        GD_ROUNDS.append({'line': _line, 'tickets': len(_line), 'ticket': _at + 1,
                          'winner': {'name': gw_name(_p['winner']['name']), 'tag': _p['winner'].get('tag') or None,
                                     'tickets': _p['winner']['tickets']}})
        _out.add(_p['idx'])
    if len(GD_NAMES) != data['entrants'] or not GD_ROUNDS:
        sys.exit('gwdraw: the line does not add up to the draw')
    # The skin this draw was for; None for the first giveaway's Brawl Pass.
    GD_SKIN = (data.get('prize') or 'Whale Watch Nita') if data.get('picks') else None
    GD_DROPS = GD_SKIN == GW_DROPS
    GD_N = len(GD_ROUNDS)
    tl.add(4, 'gd_intro')
    for _r in range(GD_N):
        tl.add(11 if GD_N == 1 else 8, 'gd_reel', pick=_r)
    tl.add(6, 'gd_win')
    tl.add(5, 'gd_outro')
    if GD_SKIN:
        _who = ', '.join(r['winner']['name'] for r in GD_ROUNDS)
        _next = data.get('next')
        META = {
            'title': f'Who won the {GD_SKIN} skins? 🎁 Giveaway draw #Shorts',
            'titles': {'pt-BR': f'Quem ganhou os visuais {GD_SKIN}? 🎁 Sorteio #Shorts',
                       'es-419': f'¿Quién ganó los aspectos {GD_SKIN}? 🎁 Sorteo #Shorts',
                       **more_titles(id=f'Siapa yang menang skin {GD_SKIN}? 🎁 Undian #Shorts',
                                     de=f'Wer hat die {GD_SKIN} Skins gewonnen? 🎁 Auslosung #Shorts',
                                     tr=f'{GD_SKIN} kostümlerini kim kazandı? 🎁 Çekiliş #Shorts',
                                     pl=f'Kto wygrał skiny {GD_SKIN}? 🎁 Losowanie #Shorts')},
            'description': f"Draw {data['draw']} of {data['draws']}: {data['entrants']} players, {GD_ROUNDS[0]['tickets']} tickets, "
                           f"{GD_N} winner{'s' if GD_N > 1 else ''} of the {GD_SKIN} skin: {_who}. This is a replay of the draw, "
                           'which used public randomness anyone can check.\n\n'
                           + (f"Next draw: {_next}, 20:00 UTC{' (' + data['nextPrize'] + ')' if data.get('nextPrize') else ''}. Enter free: https://brawlzone.net/giveaway{FOOTER}\n" if _next
                              else f'Free rewards every day: https://brawlzone.net/rewards{FOOTER}\n')
                           + f'#brawlstars #{"starrdrops" if GD_DROPS else GD_SKIN.split()[-1].lower()} #giveaway #brawlstarsgiveaway #brawlzone',
        }
        if GD_DROPS:
            META['title'] = 'Who won 5 Super Rare Starr Drops? 🎁 Giveaway draw #Shorts'
            META['titles'] = {'pt-BR': 'Quem ganhou 5 Sorteios Starr Super-raros? 🎁 Sorteio #Shorts',
                              'es-419': '¿Quién ganó 5 premios Starr superespeciales? 🎁 Sorteo #Shorts',
                              **more_titles(id='Siapa yang menang 5 Starr Drop Super Rare? 🎁 Undian #Shorts',
                                            de='Wer hat 5 superseltene Starr-Drops gewonnen? 🎁 Auslosung #Shorts',
                                            tr='5 Süper Ender Starr Hediyesini kim kazandı? 🎁 Çekiliş #Shorts',
                                            pl='Kto wygrał 5 superrzadkich Starr Dropów? 🎁 Losowanie #Shorts')}
            META['description'] = META['description'].replace(f'of the {GD_SKIN} skin:', f'of {GD_SKIN}:')
    else:
        META = {
            'title': 'Who won the FREE Brawl Pass? 🎁 Giveaway draw #Shorts',
            'titles': {'pt-BR': 'Quem ganhou o Brawl Pass GRÁTIS? 🎁 Sorteio #Shorts',
                       'es-419': '¿Quién ganó el Brawl Pass GRATIS? 🎁 Sorteo #Shorts',
                       **more_titles(id='Siapa yang menang Brawl Pass GRATIS? 🎁 Undian #Shorts',
                                     de='Wer hat den GRATIS Brawl Pass gewonnen? 🎁 Auslosung #Shorts',
                                     tr='ÜCRETSİZ Brawl Pass\'ı kim kazandı? 🎁 Çekiliş #Shorts',
                                     pl='Kto wygrał DARMOWY Brawl Pass? 🎁 Losowanie #Shorts')},
            'description': f"{data['entrants']} players, {data['tickets']} tickets, one winner. This is a replay of the draw, which used public "
                           'randomness anyone can check.\n\n'
                           f'Free rewards every day: https://brawlzone.net/rewards{FOOTER}\n'
                           '#brawlstars #brawlpass #giveaway #brawlstarsgiveaway #brawlzone',
        }


def gd_positions(frames, land, total, at):
    """Where the line stands on each frame: once past every ticket, then on to
    the winning one, easing to a stop a little off its centre at `land`."""
    end = total + at + 0.62
    return [round(end * (1 - (1 - min(1, f / land)) ** 3.4), 4) for f in range(frames)]


_prize = {}
def prize_art(w, skin=None):
    """The prize, fitted inside a w x w box: that skin, by default this video's
    (GW_ART, from the Fan Kit, fetched into the cache by brawlzone-viral),
    else the Brawl Pass ticket the owner supplied for the first giveaway, else
    a box. Never another skin's picture."""
    skin = skin or (GD_SKIN if KIND == 'gwdraw' else GW_SKINS[0] if KIND == 'giveaway' else None)
    if skin not in _prize:
        for name in ([GW_ART[skin]] if skin in GW_ART else ['brawl-pass.png']) + ['box-rainbow.png']:
            path = f"{os.environ.get('ASSETS', '.')}/{name}"
            if os.path.exists(path):
                _prize[skin] = Image.open(path).convert('RGBA'); break
    im = _prize.get(skin)
    if im is None: return None
    k = min(w / im.width, w / im.height)
    return im.resize((round(im.width * k), round(im.height * k)), Image.LANCZOS)


GW_PURPLE = (150, 90, 255)
def fit(txt, size, maxw, *a, **kw):
    """text_sprite, made smaller until it is at most maxw wide."""
    sp = text_sprite(txt, size, *a, **kw)
    # A loop, not one step: text_sprite caps a sprite at the frame's width, so
    # its width stops following the size for long text.
    while sp.width > maxw and size > 20:
        size = max(20, min(size - 2, int(size * maxw / sp.width)))
        sp = text_sprite(txt, size, *a, **kw)
    return sp


def giveaway_scene(s, t, bt, lt):
    k = s['kind']; shake = flash = 0.0; mark = True
    canvas = background(t, GW_PURPLE).convert('RGBA')
    if k == 'g_intro':
        put_rays(canvas, GOLD_TOP, t, W / 2, 1150, speed=14, alpha=0.7)
        slam(canvas, 'FREE', 260, None, W / 2, 420, bt, gold=True)
        slam(canvas, 'GIVEAWAY', 190, WHITE, W / 2, 640, bt - 1)
        a = prize_art(700)
        if a is not None and bt > 1.6:
            put(canvas, a, W / 2, 1150 + 14 * math.sin(t * 3), scale=out_back((bt - 1.6) / 0.5, 1.8), rot=-4)
        if bt > 2.6:
            put(canvas, pill(GW_TEXT['chip'], (255, 60, 100), size=74), W / 2, 1560, scale=out_back((bt - 2.6) / 0.4, 2.0), rot=-3)
        shake, flash = hits(bt, (0, 1, 1.6, 2.6), 1.2, 0.45)
    elif k == 'g_days':
        put_rays(canvas, (255, 60, 100), t, W / 2, 820, speed=30, alpha=0.8)
        n = text_sprite(str(GW_TEXT['big']), 520, gold=True, stroke=16)
        put(canvas, n, W / 2, 830, scale=1 + 0.9 * (1 - out_back(bt / 0.45, 1.4)) + 0.04 * math.sin(t * 8))
        slam(canvas, GW_TEXT['big_label'], 150, WHITE, W / 2, 1180, bt - 0.8)
        if bt > 1.6:
            put(canvas, pill(GW_TEXT['days_chip'], (40, 50, 110), size=70), W / 2, 1420, scale=out_back((bt - 1.6) / 0.4))
        if bt > 2.0:
            put(canvas, pill(GW_TEXT['days_chip2'], (255, 60, 100), size=64), W / 2, 1590, scale=out_back((bt - 2.0) / 0.4))
        shake, flash = hits(bt, (0, 0.8), 1.4, 0.5)
    elif k == 'g_how':
        slam(canvas, 'HOW TO ENTER', 150, None, W / 2, 380, bt, gold=True)
        steps = [('1', 'GO TO', 'BRAWLZONE.NET/GIVEAWAY'), ('2', 'TYPE YOUR', 'TAG + EMAIL'), ('3', "DONE! IT'S", 'FREE')]
        for i, (num, a, b) in enumerate(steps):
            u = bt - 0.8 - i * 1.6
            if u < 0: continue
            y = 700 + i * 360
            put(canvas, pill(num, (255, 60, 100), size=110), 150, y, scale=out_back(u / 0.35, 2.0))
            put(canvas, text_sprite(a, 64, (220, 210, 255), stroke=6), 610, y - 55, scale=out_back((u - 0.1) / 0.35))
            put(canvas, fit(b, 110, 740, WHITE, stroke=8), 610, y + 40, scale=out_back((u - 0.15) / 0.35))
            if u < 0.4: shake = max(shake, impact(u * tl.step, 0.8))
    elif k == 'g_more':
        slam(canvas, 'MORE POINTS', 170, WHITE, W / 2, 520, bt)
        slam(canvas, '= MORE CHANCES', 130, None, W / 2, 720, bt - 0.7, gold=True)
        for i, (txt, col) in enumerate((('+2 JOIN OUR DISCORD', (88, 101, 242)), ('+1 PER FRIEND', (60, 200, 120)))):
            u = bt - 1.4 - i * 0.5
            if u > 0: put(canvas, pill(txt, col, size=80), W / 2, 1060 + i * 200, scale=out_back(u / 0.4, 2.0), rot=(-3 if i else 3))
        shake, flash = hits(bt, (0, 0.7, 1.4, 1.9), 1.0, 0.35)
    else:  # g_outro
        mark = False
        confetti(canvas, lt)
        bounce = abs(math.sin(bt * math.pi)) * 26
        put(canvas, fit('ENTER NOW', 230, 960, gold=True), W / 2, 460 - bounce, scale=out_back(bt / 0.5))
        put(canvas, fit('BRAWLZONE.NET/GIVEAWAY', 92, 960, WHITE, stroke=8), W / 2, 680, scale=out_back((bt - 0.6) / 0.4))
        if bt > 1.1: arrow(canvas, W / 2, 880 + abs(math.sin(t * 6)) * 40)
        a = prize_art(420)
        if a is not None and bt > 1.4: put(canvas, a, W / 2, 1150, scale=out_back((bt - 1.4) / 0.4), rot=4 * math.sin(t * 2))
        follow_cta(canvas, bt - 2.4, 1500, GW_TEXT['outro_note'])
        shake, flash = hits(bt, (0, 0.6), 0.8, 0.3)
    return finish(canvas, shake, flash, mark)



# ================================================================ drops
# "1,000 Chaos Drops with the real drop rates" (2026-10-29): the drop opener on
# /starr-drops as a Short. Rolled from the wiki's tables (data['drops'], from
# viral-data.ts) with a seed from the date, so the two PARTs agree; the
# screen says it is a simulation the whole way through.
DROP_N = 1000
RAR_COL = {'Rare': (95, 212, 95), 'Super Rare': (62, 168, 255), 'Epic': (192, 91, 255), 'Mythic': (255, 77, 109),
           'Legendary': (255, 197, 61), 'Ultra': (255, 138, 61)}
RAR_NAME = {'Ultra': 'ULTRA LEGENDARY'}
BRAWLER_RAR = {'Epic Brawler': 'Epic', 'Mythic Brawler': 'Mythic', 'Legendary Brawler': 'Legendary', 'Ultra Brawler': 'Ultra Legendary'}

_dimg = {}
def dimg(name, size):
    """Art the job copies into ASSETS/drops: the grey Chaos Drop, reward icons."""
    key = (name, size)
    if key not in _dimg:
        path = f"{os.environ.get('ASSETS', '.')}/drops/{name}"
        if not os.path.exists(path):
            _dimg[key] = None
        else:
            im = Image.open(path).convert('RGBA'); sc = size / max(im.size)
            _dimg[key] = im.resize((max(1, int(im.width * sc)), max(1, int(im.height * sc))), Image.LANCZOS)
    return _dimg[key]

_tint = {}
def chaos_drop(rarity, size):
    """The wiki's grey Chaos Drop in a rarity's colour, as the game shows it upgrading."""
    key = (rarity, size)
    if key not in _tint:
        from PIL import ImageOps
        base = dimg('chaos-drop.png', size)
        col = RAR_COL.get(rarity, (200, 200, 220))
        im = ImageOps.colorize(base.convert('L'), black=tuple(int(c * 0.22) for c in col), mid=col,
                               white=tuple(min(255, int(c * 0.55 + 255 * 0.45)) for c in col)).convert('RGBA')
        im.putalpha(base.getchannel('A'))
        _tint[key] = im
    return _tint[key]

# Which drop or box, by episode (2026-11-02, owner approved "I opened 1,000
# X" every week after the Chaos Drops one became the channel's best Short,
# 2,451 views): the ones people know first, then whatever else the wiki has
# a complete table for. The Chaos Drop is the hand-cached grey one, tinted by
# rarity; every other one is its own art, cached by brawlzone-viral as
# drops/<slug>.png.
# Episode 1 was the Chaos Drops one (2026-10-29), so the list starts there.
# Only the drops that are always in the game (owner, 2026-11-13: "monster eggs
# are not even in the game anymore"). The event and brawler boxes come and
# go with events, and a video about one that is gone reads as stale; the
# site's own data marks these three as `core`.
DROP_ROTATION = ['chaos-drops', 'starr-drops', 'ranked-starr-drops']
if KIND == 'drops':
    _drops = data.get('drops', {})
    _ok = [k for k in DROP_ROTATION if k in _drops and dimg('chaos-drop.png' if k == 'chaos-drops' else f'{k}.png', 16) is not None]
    if not _ok:
        print('no drop table with art'); sys.exit(3)
    DROP_KEY = _ok[(episode('drops') - 1) % len(_ok)]
    DROP = _drops[DROP_KEY]
    NAME = DROP['name'].upper()
    ODDS = [o for o in DROP.get('odds') or [] if o['chance']]
    if ODDS:
        TABLES = {t['rarity']: [r for r in t['rewards'] if r['chance']] for t in DROP['tables'] if t['rarity']}
    else:  # a box: one roll of its one table per box
        TABLES = {None: [r for r in DROP['tables'][0]['rewards'] if r['chance']]}
        ODDS = [{'rarity': None, 'chance': 1}]
    sim = random.Random(f"{data.get('date', '')}/drops")
    def wpick(items, w):
        x = sim.random() * sum(w(i) for i in items)
        for i in items:
            x -= w(i)
            if x < 0: return i
        return items[-1]
    COUNT = {o['rarity']: 0 for o in ODDS}; TOTAL = {}; ITEMS = {}; LINES = {}
    for _ in range(DROP_N):
        o = wpick(ODDS, lambda o: o['chance']); COUNT[o['rarity']] += 1
        if not TABLES.get(o['rarity']): continue
        r = wpick(TABLES[o['rarity']], lambda r: r['chance'])
        # How many gave each kind of reward: amounts by currency, items by name.
        line = (r['label'] if r['amount'] else ('Skin' if 'skin' in r['reward'].lower() else r['reward'])).upper()
        LINES[line] = LINES.get(line, 0) + 1
        if r['amount']:
            TOTAL[r['label']] = TOTAL.get(r['label'], 0) + int(r['amount'].replace(',', ''))
        else:
            name = r['reward']
            key = ('Skin' if 'skin' in name.lower() else 'Pin' if name.lower().endswith('pin') else
                   'Spray' if 'spray' in name.lower() else name)
            ITEMS[key] = ITEMS.get(key, 0) + 1
    # The bars while opening: rarities for a drop, the five commonest rewards for a box.
    if ODDS[0]['rarity'] is not None:
        BARS = [(RAR_NAME.get(o['rarity'], o['rarity'].upper()), COUNT[o['rarity']], RAR_COL.get(o['rarity'], (200, 200, 220))) for o in ODDS]
    else:
        PALETTE = [(95, 212, 95), (62, 168, 255), (192, 91, 255), (255, 77, 109), (255, 197, 61)]
        common = sorted(LINES.items(), key=lambda kv: -kv[1])[:5]
        BARS = [(k, v, PALETTE[i % 5]) for i, (k, v) in enumerate(common)]
    # Which brawlers, for the art: a draw from that rarity, as the game does for a brawler you lack.
    def brawlers_of(item, n):
        pool = [b for b in data['all'] if b.get('rar') == BRAWLER_RAR[item] and has_model(b)]
        return sim.sample(pool, min(n, len(pool)))
    CAN_LEG = any(r['reward'] == 'Legendary Brawler' for t in TABLES.values() for r in t)
    LEGS = brawlers_of('Legendary Brawler', min(ITEMS.get('Legendary Brawler', 0), 3))
    ULTRAS = brawlers_of('Ultra Brawler', min(ITEMS.get('Ultra Brawler', 0), 1))
    ultra_odd = next((o['chance'] for o in ODDS if o['rarity'] == 'Ultra'), 0)
    ultra_row = next((r['chance'] for r in TABLES.get('Ultra', []) if r['reward'] == 'Ultra Brawler'), 0)
    ULTRA_IN = round(1 / (ultra_odd * ultra_row)) if ultra_odd and ultra_row else None
    GOOD = [(k, f) for k, f in (('Star Power', 'star-power.png'), ('Hypercharge', 'hypercharge.png'), ('Gadget', 'gadget.png'),
                                ('Skin', 'skin-legendary.png'), ('Buffie', 'buffie.png'), ('Mythic Brawler', 'brawlers.png'),
                                ('Epic Brawler', 'brawlers.png'))
            if ITEMS.get(k) and dimg(f, 16) is not None][:6]
    LOOT = [(k, f) for k, f in (('Coins', 'coins.png'), ('Power Points', 'power-points.png'), ('Credits', 'credits.png'),
                                ('Gems', 'gems.png'), ('Bling', 'bling.png'))
            if TOTAL.get(k) and dimg(f, 16) is not None][:4]
    if not LOOT and not GOOD:
        print(f'{DROP_KEY}: nothing to show'); sys.exit(3)

    tl.add(4, 'd_intro')
    tl.add(6, 'd_open')
    if LOOT: tl.add(2 + len(LOOT), 'd_loot')
    if GOOD: tl.add(2 + len(GOOD), 'd_good')
    if CAN_LEG: tl.add(5, 'd_leg')
    if ULTRA_IN: tl.add(7, 'd_ultra')
    tl.add(8, 'd_outro')

    legs = ITEMS.get('Legendary Brawler', 0); ultras = ITEMS.get('Ultra Brawler', 0)
    parts = [f"{TOTAL[k]:,} {k.lower()}" for k, _ in LOOT] + [f"{ITEMS[k]} {k}{'s' if ITEMS[k] != 1 else ''}" for k, _ in GOOD]
    if CAN_LEG: parts.append(f"{legs} Legendary Brawler{'s' if legs != 1 else ''}")
    if ULTRA_IN: parts.append(f'{ultras} Ultra Legendary')
    summary = ', '.join(parts) + '.'
    plain = DROP['name']
    META = {
        'title': f'1,000 {plain} with the REAL drop rates: what do you get? 😱',
        'titles': {'pt-BR': f'1.000 {plain} com as chances REAIS: o que você ganha? 😱',
                   'es-419': f'1.000 {plain} con las probabilidades REALES: ¿qué te toca? 😱',
                   **more_titles(id=f'1.000 {plain} dengan peluang ASLI: dapat apa? 😱',
                                 de=f'1.000 {plain} mit den ECHTEN Drop-Chancen: was bekommst du? 😱',
                                 tr=f'GERÇEK oranlarla 1.000 {plain}: ne çıkar? 😱',
                                 pl=f'1000 {plain} z PRAWDZIWYMI szansami: co wypadnie? 😱')},
        'description': f'What 1,000 {plain} give you, simulated with the real drop rates from the Brawl Stars Wiki: {summary} '
                       f'What would you hope for? Comment 👇\n\n'
                       f'Every drop and box with its odds: https://brawlzone.net/starr-drops{FOOTER}\n'
                       f"#brawlstars #{''.join(c for c in plain.lower() if c.isalnum())} #starrdrop #brawlstarsgame #brawlzone",
    }


def drop_art(rarity, size):
    """The drop or box: the Chaos Drop tinted by rarity, any other its own art."""
    return chaos_drop(rarity, size) if DROP_KEY == 'chaos-drops' else dimg(f'{DROP_KEY}.png', size)


def sim_note(canvas):
    put(canvas, text_sprite('SIMULATED WITH THE REAL DROP RATES', 36, (225, 220, 255), stroke=5, shadow=False), W / 2, 290)


def drops_scene(s, t, bt, lt):
    k = s['kind']; shake = flash = 0.0; mark = True
    order = [o['rarity'] for o in ODDS]
    cols = [c for _, _, c in BARS] or [RAR_COL['Legendary']]
    if k == 'd_intro':
        rar = order[int(bt * 2) % len(order)]
        col = cols[int(bt * 2) % len(cols)]
        canvas = background(t, col).convert('RGBA')
        put_rays(canvas, col, t, W / 2, 1180, speed=16, alpha=0.8)
        slam(canvas, '1,000', 300, None, W / 2, 540, bt, gold=True)
        slam(canvas, NAME, 150 if len(NAME) <= 12 else 120 if len(NAME) <= 16 else 96, WHITE, W / 2, 770, bt - 1)
        if bt > 1.5:
            put(canvas, drop_art(rar, 520), W / 2, 1180 + 16 * math.sin(t * 3), scale=out_back((bt - 1.5) / 0.5, 1.8), rot=4 * math.sin(t * 5))
        if bt > 2.6:
            put(canvas, pill('WHAT DO YOU GET?', (255, 60, 100), size=78), W / 2, 1560, scale=out_back((bt - 2.6) / 0.4, 2.0), rot=-3)
        shake, flash = hits(bt, (0, 1, 1.5, 2.6), 1.2, 0.4)
    elif k == 'd_open':
        prog = out_cubic(bt / 4.5)
        top = max((r for r in order if COUNT[r] * prog >= 1), key=order.index, default=order[0])
        rar = order[int(t * 9) % len(order)] if prog < 1 else top
        col = cols[int(t * 9) % len(cols)] if prog < 1 else cols[-1]
        canvas = background(t, col).convert('RGBA')
        put_rays(canvas, col, t, W / 2, 860, speed=40, alpha=0.7)
        put(canvas, text_sprite('OPENING...' if prog < 1 else 'OPENED!', 90, WHITE, stroke=8), W / 2, 400)
        put(canvas, text_sprite(f'{int(DROP_N * prog):,}', 220, gold=True, stroke=14), W / 2, 580)
        wob = 0 if prog >= 1 else 7 * math.sin(t * 45)
        put(canvas, drop_art(rar, 400), W / 2, 880, scale=1 + 0.05 * abs(math.sin(t * 20)) * (prog < 1), rot=wob)
        most = max((n for _, n, _ in BARS), default=1) or 1
        for i, (label, count, col) in enumerate(BARS):
            y = 1150 + i * 92; n = int(count * prog)
            put(canvas, fit(label, 44, 380, col, stroke=6, shadow=False), 250, y)
            bar = Image.new('RGBA', (440, 46), (0, 0, 0, 0)); d = ImageDraw.Draw(bar)
            d.rounded_rectangle((0, 0, 439, 45), 23, fill=(10, 12, 28, 220))
            wbar = int(434 * n / most)
            if wbar > 20: d.rounded_rectangle((3, 3, 3 + wbar, 42), 20, fill=col)
            canvas.alpha_composite(bar, (450, int(y - 23)))
            put(canvas, text_sprite(f'{n:,}', 54, WHITE, stroke=6, shadow=False), 980, y)
        if 4.5 <= bt < 5: shake, flash = hits(bt, (4.5,), 1.0, 0.5)
    elif k == 'd_loot':
        canvas = background(t, GOLD_TOP).convert('RGBA')
        slam(canvas, 'THE LOOT', 160, None, W / 2, 420, bt, gold=True)
        for i, (key, f) in enumerate(LOOT):
            u = bt - 1 - i; y = 720 + i * 320
            if u < 0: continue
            icon = dimg(f, 230)
            if icon is not None: put(canvas, icon, 250, y, scale=out_back(u / 0.4, 2.0))
            put(canvas, text_sprite(f'{TOTAL[key]:,}', 150, gold=True, stroke=12), 640, y - 30, scale=out_back((u - 0.1) / 0.4))
            put(canvas, text_sprite(key.upper(), 60, WHITE, stroke=6), 640, y + 85, scale=out_back((u - 0.2) / 0.4))
        shake, flash = hits(bt, [0] + [1 + i for i in range(len(LOOT))], 1.0, 0.3)
    elif k == 'd_good':
        canvas = background(t, (192, 91, 255)).convert('RGBA')
        slam(canvas, 'THE GOOD STUFF', 140, None, W / 2, 420, bt, gold=True)
        for i, (key, f) in enumerate(GOOD):
            u = bt - 1 - i; x = 290 if i % 2 == 0 else 790; y = 730 + (i // 2) * 330
            if u < 0: continue
            sc = out_back(u / 0.4, 2.0)
            tile = Image.new('RGBA', (440, 300), (0, 0, 0, 0))
            ImageDraw.Draw(tile).rounded_rectangle((0, 0, 439, 299), 40, fill=(10, 12, 28, 200), outline=(10, 12, 28), width=6)
            put(canvas, tile, x, y, scale=sc)
            icon = dimg(f, 150)
            if icon is not None: put(canvas, icon, x - 105, y - 20, scale=sc)
            put(canvas, text_sprite(f'x{ITEMS[key]}', 110, gold=True, stroke=10), x + 80, y - 30, scale=sc)
            label = {'Skin': 'SKINS', 'Mythic Brawler': 'MYTHIC BRAWLERS', 'Epic Brawler': 'EPIC BRAWLERS'}.get(key, key.upper() + 'S')
            put(canvas, fit(label, 46, 400, WHITE, stroke=5, shadow=False), x, y + 100, scale=sc)
        shake, flash = hits(bt, [0] + [1 + i for i in range(len(GOOD))], 0.9, 0.3)
    elif k == 'd_leg':
        legs = ITEMS.get('Legendary Brawler', 0)
        canvas = background(t, RAR_COL['Legendary']).convert('RGBA')
        put_rays(canvas, RAR_COL['Legendary'], t, W / 2, 1150, speed=14, alpha=0.8)
        slam(canvas, 'LEGENDARY', 150, None, W / 2, 400, bt, gold=True)
        slam(canvas, 'BRAWLERS', 130, WHITE, W / 2, 560, bt - 0.5)
        if bt > 1.2:
            put(canvas, text_sprite(f'x{legs}', 230, gold=True, stroke=14), W / 2, 760, scale=1 + 0.8 * (1 - out_back((bt - 1.2) / 0.45, 1.4)))
        xs = {1: [W / 2], 2: [330, 750], 3: [220, W / 2, 860]}.get(len(LEGS), [])
        for i, (b, x) in enumerate(zip(LEGS, xs)):
            u = bt - 2 - i * 0.6
            if u < 0: continue
            put(canvas, art(b, 560, 420), x, 1230, scale=out_back(u / 0.4, 1.8))
            put(canvas, fit(nice(b['n']).upper(), 60, 320, WHITE, stroke=6), x, 1560, scale=out_back((u - 0.2) / 0.4))
        if not LEGS and bt > 2:
            slam(canvas, 'NONE...', 150, (255, 90, 110), W / 2, 1200, bt - 2)
        shake, flash = hits(bt, [0, 0.5, 1.2] + [2 + i * 0.6 for i in range(len(LEGS))], 1.1, 0.4)
    elif k == 'd_ultra':
        got = bool(ULTRAS)
        canvas = background(t, RAR_COL['Ultra']).convert('RGBA')
        slam(canvas, 'ULTRA BRAWLER?', 130, None, W / 2, 420, bt, gold=True)
        if bt > 0.8:
            put(canvas, pill(f'1 IN {ULTRA_IN:,}', (255, 60, 100), size=80), W / 2, 600, scale=out_back((bt - 0.8) / 0.4, 2.0), rot=-3)
        if bt < 6:
            put_rays(canvas, RAR_COL['Ultra'], t, W / 2, 1100, speed=20 + bt * 25, alpha=min(1, 0.5 + bt * 0.09))
            put(canvas, drop_art('Ultra', 480), W / 2, 1100, scale=1 + 0.02 * bt * abs(math.sin(t * 30)), rot=(bt * 2) * math.sin(t * 40))
            if bt > 1.5: put(canvas, text_sprite('...', 160, WHITE), W / 2, 1480 + 10 * math.sin(t * 8))
        elif got:
            confetti(canvas, lt - 6 * tl.step)
            put_rays(canvas, GOLD_TOP, t, W / 2, 1100, speed=30)
            b = ULTRAS[0]
            put(canvas, art(b, 640, 640), W / 2, 1120, scale=out_back((bt - 6) / 0.45, 1.8))
            slam(canvas, f'WE GOT {nice(b["n"]).upper()}!', 110, None, W / 2, 1530, bt - 6.3, gold=True)
        else:
            put(canvas, grey(drop_art('Ultra', 480)), W / 2, 1060)
            slam(canvas, '0', 300, (255, 90, 110), W / 2, 1060, bt - 6)
            slam(canvas, 'NOT EVEN ONE', 120, WHITE, W / 2, 1450, bt - 6.6)
        shake, flash = hits(bt, (0, 0.8, 6, 6.6), 1.4, 0.6)
    else:  # d_outro
        mark = False
        canvas = background(t, RAR_COL['Legendary']).convert('RGBA')
        bounce = abs(math.sin(bt * math.pi)) * 22
        put(canvas, fit('OPEN YOUR OWN', 170, 960, gold=True), W / 2, 420 - bounce, scale=out_back(bt / 0.5))
        search_cta(canvas, bt - 0.6, 600, 'brawlzone.net/starr-drops', width=960, height=112)
        if bt > 1.1: arrow(canvas, W / 2, 790 + abs(math.sin(t * 6)) * 36)
        if bt > 1.4:
            rar = order[int(bt) % len(order)]
            put(canvas, drop_art(rar, 330), W / 2, 1090, scale=out_back((bt - 1.4) / 0.4), rot=5 * math.sin(t * 3))
        follow_cta(canvas, bt - 2.4, 1390, 'FOR THE NEXT 1,000')
        shake, flash = hits(bt, (0, 0.6), 0.8, 0.3)
    if k != 'd_outro': sim_note(canvas)
    return finish(canvas, shake, flash, mark)

# ================================================================ render
# ================================================================ whatsnew
# "What's new" (2026-11-02, owner: "one showcasing the new brawlers/new
# buffies would be awesome"): the five newest brawlers, each revealed in
# Supercell's Fan Kit render with its Ranked tier, then the five newest
# Buffies, each brawler with its gadget, star power and hypercharge Buffie.
# The Buffie icons and their newest-first order come from the Fan Kit
# (scripts/fankit-sync.py), cached by brawlzone-viral in $ASSETS/buffies.
BUFFIE_COL = {'gadget': (60, 200, 110), 'starPower': (255, 190, 40), 'hyperCharge': (255, 80, 200)}
BUFFIE_LABEL = {'gadget': 'GADGET', 'starPower': 'STAR POWER', 'hyperCharge': 'HYPERCHARGE'}
if KIND == 'whatsnew':
    scored = sorted((b for b in data['all'] if b.get('tier')), key=lambda b: -(b['score'] or 0))
    RANK = {b['id']: i + 1 for i, b in enumerate(scored)}
    # The newest brawlers whether or not they have a Ranked tier yet
    # (2026-11-03): a launch-week brawler has none, so Thunder Frogs, Rey and
    # Ruby were skipped in their own week. `newest` comes from the catalogue
    # (scripts/viral-data.ts); older data files only have the ranked roster.
    if data.get('newest'):
        NEWEST = [b for b in data['newest'] if has_model(b)][:5]
    else:
        NEWEST = [b for b in sorted(scored, key=lambda b: -b['id']) if has_model(b)][:5]
    # The latest update (2026-11-03): its own new brawlers and Buffies, read
    # from Supercell's release notes by viral-data (lib/release-notes
    # updateHeadliners), lead for two weeks after it ships.
    import datetime
    UPD = data.get('update') or {}
    try:
        FRESH = (datetime.date.fromisoformat(data['date']) - datetime.date.fromisoformat(UPD['date'])).days <= 14
    except (KeyError, TypeError, ValueError):
        FRESH = False
    _pool = {b['id']: b for b in data.get('newest') or []}
    if FRESH:
        _heads = [_pool.get(e['id']) or by_id.get(e['id']) or {'n': e['n'], 'id': e['id'], 'tier': None}
                  for e in UPD.get('brawlers', [])]
        _heads = [b for b in _heads if has_art(b)]  # an interim crop will do for the update's own
        _ids = {b['id'] for b in _heads}
        NEWEST = (_heads + [b for b in NEWEST if b['id'] not in _ids])[:5]
    try:
        _bi = json.load(open(f"{os.environ.get('ASSETS', '.')}/buffies/index.json"))
    except (OSError, ValueError):
        _bi = {}
    BUFFIES = []
    if FRESH and UPD.get('buffies'):
        try:
            _ab = json.load(open(f"{os.environ.get('ASSETS', '.')}/abilities/index.json"))
        except (OSError, ValueError):
            _ab = []
        for e in UPD['buffies']:
            b = by_id.get(e['id']) or _pool.get(e['id'])
            if not b or not has_model(b):
                continue
            icons = {k: optional(f"{os.environ.get('ASSETS', '.')}/buffies/{e['id']}-{k}.png") for k in BUFFIE_COL}
            if not all(icons.values()):
                # An update's Buffie icons reach the Fan Kit weeks late: the
                # brawler's own gadget, star power and hypercharge stand in
                # (Buffies upgrade exactly those). One missing, and it is skipped.
                files = {k: next((x['file'] for x in _ab if x.get('bid') == e['id'] and x.get('kind') == k), None)
                         for k in BUFFIE_COL}
                icons = {k: optional(f"{os.environ.get('ASSETS', '.')}/{f}") if f else None for k, f in files.items()}
            if all(icons.values()):
                BUFFIES.append((b, icons))
            if len(BUFFIES) == 5:
                break
    for bid, v in sorted(_bi.items(), key=lambda kv: kv[1].get('order', 1e9)):
        if len(BUFFIES) >= 3 and FRESH and UPD.get('buffies'):
            break  # the update's own are enough; older ones only make up numbers
        b = by_id.get(int(bid))
        icons = {k: optional(f"{os.environ.get('ASSETS', '.')}/buffies/{bid}-{k}.png") for k in BUFFIE_COL}
        if b and b.get('tier') and has_model(b) and all(icons.values()) and all(x[0]['id'] != b['id'] for x in BUFFIES):
            BUFFIES.append((b, icons))
        if len(BUFFIES) == 5:
            break
    if len(NEWEST) < 3 or len(BUFFIES) < 3:
        print('not enough new brawlers or buffies'); sys.exit(3)
    fresh_or_exit([b['id'] for b in NEWEST] + [f"buffie:{b['id']}" for b, _ in BUFFIES])
    tl.add(5, 'w_intro')
    tl.add(2, 'w_part', label='NEW BRAWLERS', col=(255, 60, 100))
    for b in reversed(NEWEST):  # oldest of the five first, the newest last
        tl.add(4, 'w_brawler', b=b)
    tl.add(2, 'w_part', label='NEW BUFFIES', col=(139, 107, 255))
    for b, icons in reversed(BUFFIES):
        tl.add(4, 'w_buffie', b=b, icons=icons)
    tl.add(7, 'w_outro')
    nb = ', '.join(f"{nice(b['n'])} (" + (f"{b['tier']} tier" if b.get('tier') else f"{b['trophyTier']} tier in trophy games"
                                          if b.get('trophyTier') else 'just released') + ')' for b in reversed(NEWEST))
    bf = ', '.join(nice(b['n']) for b, _ in reversed(BUFFIES))
    META = {
        'title': (f"{UPD['title'].split()[-2]} update: NEW brawlers & Buffies, are they good? 🔥"
                  if FRESH and len(UPD.get('title', '').split()) >= 2 else 'NEW brawlers & Buffies: are they actually good? 🔥'),
        'titles': {'pt-BR': 'Brawlers e Buffies NOVOS: são bons mesmo? 🔥',
                   'es-419': '¿Los NUEVOS brawlers y Buffies son buenos? 🔥',
                   **more_titles(id='Brawler & Buffie BARU: beneran bagus? 🔥',
                                 de='NEUE Brawler & Buffies: sind sie wirklich gut? 🔥',
                                 tr="YENİ brawlerlar ve Buffie'ler: gerçekten iyi mi? 🔥",
                                 pl='NOWI brawlerzy i Buffie: czy są naprawdę dobrzy? 🔥')},
        'description': f"The newest brawlers right now: {nb}. The newest Buffies: {bf}. "
                       f"Which one is your favourite? 👇\n\n"
                       f"Every brawler's tier, from real Ranked battles: https://brawlzone.net/tier-list/ranked{FOOTER}\n"
                       f"#brawlstars #brawlstarsnewbrawler #buffies #brawlstarsmeta #brawlzone",
    }


def wn_scene(s, t, bt, lt):
    k = s['kind']; shake = flash = 0.0; mark = True
    if k == 'w_intro':
        col = (255, 60, 100) if int(t * 3) % 2 == 0 else (139, 107, 255)
        canvas = background(t, col).convert('RGBA')
        put_rays(canvas, col, t, W / 2, 1100, speed=50, alpha=0.6)
        for j, b in enumerate([b for b in NEWEST if has_model(b)][:3]):  # a framed crop has no silhouette
            sil = silhouette(art(b, 520, 420), (255, 255, 255))
            x = W / 2 + (j - 1) * 330
            put(canvas, sil, x, 1180 + (j % 2) * 40, scale=0.85 + 0.04 * math.sin(t * 6 + j), alpha=clamp(bt - j * 0.3))
        slam(canvas, 'NEW', 230, None, W / 2, 330, bt, gold=True)
        slam(canvas, 'BRAWLERS', 170, WHITE, W / 2, 520, bt - 1)
        slam(canvas, '+ BUFFIES', 150, (190, 160, 255), W / 2, 690, bt - 2)
        slam(canvas, 'ARE THEY GOOD?', 110, WHITE, W / 2, 1660, bt - 3.2)
        shake, flash = hits(bt, (0, 1, 2, 3.2), 1.3, 0.5)
    elif k == 'w_part':
        canvas = background(t, s['col']).convert('RGBA')
        put_rays(canvas, s['col'], t, W / 2, 960, speed=70, alpha=0.8)
        a, b_ = s['label'].split(' ', 1)
        slam(canvas, a, 210, None, W / 2, 840, bt, gold=True)
        slam(canvas, b_, 190, WHITE, W / 2, 1060, bt - 0.5)
        shake, flash = hits(bt, (0, 0.5), 1.4, 0.6)
    elif k == 'w_brawler':
        # No Ranked tier (launch week, or kept out of Ranked): the trophy-game
        # tier stands in, and with neither it is just released.
        b = s['b']; tier = b.get('tier') or b.get('trophyTier'); tcol = TIER.get(tier, (255, 60, 100))
        canvas = background(t, tcol).convert('RGBA')
        put_rays(canvas, tcol, t, W / 2, 860, speed=40, alpha=0.9)
        put(canvas, art(b, 860, 900), W / 2, 820, scale=1 + 0.35 * (1 - out_back(bt / 0.45, 1.6)))
        nm = nice(b['n']).upper(); fs = 170 if len(nm) <= 8 else 130 if len(nm) <= 12 else 100
        if bt > 0.3:
            put(canvas, text_sprite(nm, fs, gold=True), W / 2, 1330, scale=1 + 1.2 * (1 - out_back((bt - 0.3) / 0.5, 1.2)))
        if bt > 1.3:
            u = bt - 1.3
            badge = tier_pill(tier) if tier else pill('JUST RELEASED', (255, 60, 100), size=72)
            put(canvas, badge, W / 2, 1520, scale=1.5 * (1 + 1.0 * (1 - out_back(u / 0.5, 1.2))) if u < 0.5 else 1.5)
        if bt > 2.2:
            line = (f"#{RANK[b['id']]} OF {len(RANK)} IN RANKED" if b.get('tier') and b['id'] in RANK
                    else 'IN TROPHY GAMES' if tier else 'TOO NEW FOR RANKED')
            put(canvas, text_sprite(line, 64, WHITE, stroke=6), W / 2, 1680, scale=out_back((bt - 2.2) / 0.4))
        if bt > 2.9:
            word, vcol = VERDICT[tier] if tier else ('BRAND NEW!', (255, 60, 100))
            put(canvas, text_sprite(word, 150, vcol), W / 2, 330, scale=1 + 1.6 * (1 - out_back((bt - 2.9) / 0.4, 1.0)), rot=-8)
            if not tier or tier in 'SA': confetti(canvas, (bt - 2.9) * P)
        shake = max(impact(lt, 1.2), hits(bt, (1.3, 2.9), 1.1, 0.4)[0])
        flash = max(impact(lt) * 0.8, hits(bt, (1.3, 2.9), 1.1, 0.4)[1])
    elif k == 'w_buffie':
        b = s['b']; tier = b.get('tier') or b.get('trophyTier')
        canvas = background(t, (139, 107, 255)).convert('RGBA')
        put_rays(canvas, (139, 107, 255), t, W / 2, 640, speed=40, alpha=0.8)
        put(canvas, art(b, 700, 760), W / 2, 640, scale=1 + 0.3 * (1 - out_back(bt / 0.45, 1.6)))
        nm = nice(b['n']).upper(); fs = 150 if len(nm) <= 8 else 115 if len(nm) <= 12 else 90
        if bt > 0.3:
            put(canvas, text_sprite(nm, fs, gold=True), W / 2, 1080, scale=1 + 1.2 * (1 - out_back((bt - 0.3) / 0.5, 1.2)))
        for j, kind in enumerate(('gadget', 'starPower', 'hyperCharge')):
            u = (bt - 1.0 - j * 0.5) / 0.35
            if u <= 0:
                continue
            x = W / 2 + (j - 1) * 330
            put(canvas, s['icons'][kind].resize((250, 250), Image.LANCZOS), x, 1340, scale=out_back(u, 1.9))
            put(canvas, text_sprite(BUFFIE_LABEL[kind], 44, BUFFIE_COL[kind], stroke=5), x, 1500, alpha=clamp(u - 0.4))
            if u < 0.5: shake = max(shake, impact(u * 0.4 * P, 0.8))
        if bt > 2.9 and tier:
            put(canvas, tier_pill(tier), W / 2, 1690, scale=1.3 * (1 + 1.0 * (1 - out_back((bt - 2.9) / 0.5, 1.2))) if bt < 3.4 else 1.3)
        shake = max(shake, impact(lt, 1.0)); flash = max(flash, impact(lt) * 0.7)
    else:  # w_outro
        canvas = background(t, (255, 170, 40)).convert('RGBA'); mark = False
        faces = [b for b in NEWEST] + [b for b, _ in BUFFIES]
        for j, b in enumerate(faces):
            u = (bt - j * 0.08) / 0.3
            if u <= 0: continue
            x = W / 2 + ((j % 5) - 2) * 190; y = 330 + (j // 5) * 200
            put(canvas, load_face(b).resize((170, 170), Image.LANCZOS), x, y, scale=out_back(u, 1.6))
        slam(canvas, 'WHICH ONE IS', 120, WHITE, W / 2, 790, bt - 0.8)
        slam(canvas, 'YOUR FAVOURITE?', 130, None, W / 2, 940, bt - 1.3, gold=True)
        slam(canvas, 'TELL US IN THE COMMENTS', 62, WHITE, W / 2, 1070, bt - 1.9)
        site_cta(canvas, bt - 2.8, 1320)
        shake, flash = hits(bt, (0.8, 1.3, 2.8), 0.9, 0.3)
    return finish(canvas, shake, flash, mark)


# ================================================================ rankedrefresh
# "Ranked just changed" (2026-11-03, owner: yes to a Ranked Refresh Short):
# the November update's Ranked rework, one change a card, before -> after.
# Written from Supercell's release notes, not from data, and posted once by
# hand (`brawlzone-viral rankedrefresh`), not part of the rotation.
RR = [
    dict(icon='trophy', big='5,000 TROPHIES', line='TO UNLOCK RANKED', was='WAS 1,000',
         note='ALREADY UNLOCKED? YOU KEEP IT', col=(255, 140, 40)),
    dict(icon='power-11', big='POWER 11', line='BRAWLERS AT EVERY RANK', was='WAS POWER 9 UP TO DIAMOND',
         note='DIAMOND NOW NEEDS 12 BRAWLERS', col=(255, 60, 100)),
    dict(icon='brawlers', big='6 FREE MAXED', line='BRAWLERS EVERY SEASON', was='WAS 3', note=None, col=(70, 215, 120)),
    dict(icon='league-mythic', big='ONLY -2 RANKS', line='AT THE SEASON RESET', was='WAS -6',
         note='LESS CLIMBING BACK UP', col=(139, 107, 255)),
    dict(icon='ranked', big='2-0 = MORE ELO', line='1-2 = YOU LOSE LESS', was=None,
         note='EPIC WIN AND CLOSE MATCH', col=(60, 170, 255)),
    dict(icon='league-masters', big='NO TEAMS', line='AT MASTERS I AND ABOVE', was=None,
         note='SOLO QUEUE AT THE TOP', col=(255, 205, 40)),
    dict(icon='draft', big='NEW DRAFT', line='BAN SUGGESTIONS + QUICK CHAT', was=None,
         note='AND YOU CAN SWAP PICK ORDER', col=(255, 90, 60)),
]
RR_LEAGUES = ['bronze', 'silver', 'gold', 'diamond', 'mythic', 'legendary', 'masters', 'pro']
if KIND == 'rankedrefresh':
    tl.add(4, 'r_intro')
    for i, c in enumerate(RR):
        tl.add(4, 'r_change', i=i, c=c)
    tl.add(5, 'r_outro')
    META = {
        'title': 'Ranked just CHANGED: 7 things you need to know 😱 #Shorts',
        'titles': {'pt-BR': 'O Ranked MUDOU: 7 coisas que você precisa saber 😱 #Shorts',
                   'es-419': 'El Ranked CAMBIÓ: 7 cosas que tienes que saber 😱 #Shorts'},
        'description': 'The November update\'s Ranked Refresh: Ranked now unlocks at 5,000 trophies (you keep it if '
                       'you already had it), needs Power 11 brawlers at every rank, gives 6 free maxed brawlers a '
                       'season, and the season reset drops you only 2 ranks. 2-0 wins give more Elo, 1-2 losses '
                       'cost less, no teams at Masters I and above, and a new draft screen. Good or bad? 👇\n\n'
                       'The best brawlers for the new season (Nov 19), from real Ranked battles: '
                       f'https://brawlzone.net/tier-list/ranked{FOOTER}\n'
                       '#brawlstars #brawlstarsranked #ranked #brawlstarsupdate #brawlzone',
    }

_rr_icons = {}
def rr_icon(name, w):
    """An icon from $ASSETS/ranked (brawlzone-viral copies them), w wide."""
    if (name, w) not in _rr_icons:
        path = f"{os.environ.get('ASSETS', '.')}/ranked/{name}.png"
        im = Image.open(path).convert('RGBA') if os.path.exists(path) else None
        _rr_icons[(name, w)] = im.resize((w, int(im.height * w / im.width)), Image.LANCZOS) if im else None
    return _rr_icons[(name, w)]


def rr_scene(s, t, bt, lt):
    k = s['kind']; shake = flash = 0.0; mark = True
    if k == 'r_intro':
        canvas = background(t, (255, 90, 60)).convert('RGBA')
        put_rays(canvas, (255, 190, 60), t, W / 2, 1250, speed=50, alpha=0.8)
        for j, name in enumerate(RR_LEAGUES):
            im = rr_icon(f'league-{name}', 165)
            u = (bt - 0.3 - j * 0.12) / 0.3
            if im is None or u <= 0:
                continue
            ang = (j - 3.5) * 0.36
            put(canvas, im, W / 2 + math.sin(ang) * 470, 1380 - math.cos(ang) * 300, scale=out_back(u, 1.8))
        slam(canvas, 'RANKED', 240, None, W / 2, 380, bt, gold=True)
        slam(canvas, 'JUST CHANGED', 140, WHITE, W / 2, 590, bt - 0.8)
        slam(canvas, '7 THINGS TO KNOW', 96, (255, 235, 170), W / 2, 1700, bt - 2.0)
        shake, flash = hits(bt, (0, 0.8, 2.0), 1.3, 0.5)
    elif k == 'r_change':
        c = s['c']; col = c['col']
        canvas = background(t, col).convert('RGBA')
        put_rays(canvas, col, t, W / 2, 720, speed=40, alpha=0.8)
        put(canvas, pill(f"{s['i'] + 1}/{len(RR)}", (12, 14, 30), size=64), W / 2, 400, scale=out_back(bt / 0.3, 1.8))
        icon = rr_icon(c['icon'], 300)
        if icon is not None:
            put(canvas, icon, W / 2, 720, scale=1 + 0.4 * (1 - out_back(bt / 0.45, 1.6)))
        slam(canvas, c['big'], 160, None, W / 2, 1060, bt - 0.4, gold=True)
        if bt > 0.9:
            put(canvas, fit(c['line'], 82, W - 120, WHITE, stroke=7), W / 2, 1220, scale=out_back((bt - 0.9) / 0.35))
        if c['was'] and bt > 1.6:
            put(canvas, pill(c['was'], (70, 74, 110), size=58), W / 2, 1390, scale=out_back((bt - 1.6) / 0.35, 1.8))
        if c['note'] and bt > 2.3:
            put(canvas, fit(c['note'], 58, W - 140, (255, 235, 170), stroke=5), W / 2, 1550 if c['was'] else 1400,
                alpha=clamp((bt - 2.3) * 3))
        shake, flash = hits(bt, (0.4, 1.6), 1.1, 0.4)
    else:  # r_outro
        canvas = background(t, (255, 170, 40)).convert('RGBA'); mark = False
        put_rays(canvas, (255, 220, 120), t, W / 2, 700, speed=60, alpha=0.7)
        slam(canvas, 'GOOD', 210, WHITE, W / 2, 520, bt)
        slam(canvas, 'OR BAD?', 210, None, W / 2, 730, bt - 0.5, gold=True)
        slam(canvas, 'TELL US IN THE COMMENTS', 62, WHITE, W / 2, 900, bt - 1.2)
        follow_cta(canvas, bt - 2.0, 1240, 'NEW SEASON: NOV 19')
        if bt > 2.6:
            put(canvas, text_sprite('BEST PICKS: BRAWLZONE.NET', 58, WHITE, stroke=5), W / 2, 1600, alpha=clamp(bt - 2.6))
        shake, flash = hits(bt, (0, 0.5, 1.2), 1.3, 0.5)
    return finish(canvas, shake, flash, mark)


# ================================================================ bubblepromo
# The Bubble app's features since launch (2026-11-19, owner: "the bubble app
# has a lot of new features that we never covered... do everything from
# footage to editing"): one-off, Remotion only (src/BubblePromo.tsx). The
# panel is the site's own page, captured headless as the Play app opens it
# into $ASSETS/bubble-promo/v3 (every state the video taps through, JPEG at
# 2.5x; the owner's name painted over as "YOU", club mates' names replaced;
# the settings demo on a made-up mid account); the native parts (bubble,
# settings, My season, friends, widgets, alerts, break card) are drawn from
# the app's own layouts and strings.
# appfilm (2026-11-25, owner: "new footage on the new app... a really nice
# video and professional"): the same voice and sounds under a new picture
# (src/AppFilm.tsx), one Ranked game from the draft to the recap. Its footage
# and numbers are the site's own answers, saved in $ASSETS/app-film by
# app-film-capture.js and film.json; a one-off too.
if KIND in ('bubblepromo', 'appfilm', 'appnew'):
    BP = f"{os.environ.get('ASSETS', '.')}/bubble-promo"
    if not all(os.path.exists(f'{BP}/{f}') for f in ('v3/meta.jpg', 'v3/review.jpg', 'nunito.woff2', 'map-15000026.png')):
        print('no panel captures in', BP); sys.exit(5)
    AFD = f"{os.environ.get('ASSETS', '.')}/app-film"
    if KIND == 'appfilm' and not os.path.exists(f'{AFD}/film.json'):
        print('no film data in', AFD); sys.exit(5)
    AND_ = f"{os.environ.get('ASSETS', '.')}/app-new"
    if KIND == 'appnew' and not os.path.exists(f'{AND_}/shots.json'):
        print('no app footage in', AND_); sys.exit(5)
    _top = sorted((b for b in data['all'] if b.get('tier')), key=lambda b: -(b['score'] or 0))
    BP_ME = by_id.get(16000000) or _top[8]  # Shelly: the brawler everyone has
    BP_TOP = [b for b in _top if b['id'] != BP_ME['id']]
    # v2 (owner: "make it real pro... lets make this go VIRAL"): a narrated
    # story; each line's voice sets its scene's length on the beat grid, and
    # `hits` (beats into the scene) time both the animation in
    # BubblePromo.tsx and the sound effects below.
    # v4 (owner: "make sure the voice is nice"): Kokoro instead of Piper
    # (tts.py, on the box; VOICE / VOICE_SPEED override), cached by voice and
    # text in ASSETS/vo, and the captions timed to the voice's own pauses.
    import hashlib, re, subprocess
    import numpy as np
    ASSETS = os.environ.get('ASSETS', '.')
    VO_LEAD = 0.12
    TTS_VOICE, TTS_SPEED = os.environ.get('VOICE') or 'af_heart', os.environ.get('VOICE_SPEED') or '1.1'

    def vo_path(text):
        return f"{ASSETS}/vo/{hashlib.sha1(f'kokoro/{TTS_VOICE}/{TTS_SPEED}/{text}'.encode()).hexdigest()[:16]}.wav"

    def synth(texts):
        """Voices every line not in the cache, in one run (the model loads once)."""
        todo = [(vo_path(t), t) for t in dict.fromkeys(texts) if not os.path.exists(vo_path(t))]
        if todo:
            os.makedirs(f'{ASSETS}/vo', exist_ok=True)
            subprocess.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), 'tts.py'), f'{ASSETS}/kokoro', TTS_VOICE, TTS_SPEED],
                           input=''.join(f'{p}\t{t}\n' for p, t in todo).encode(), check=True, capture_output=True,
                           env={**os.environ, 'PYTHONPATH': f'{ASSETS}/kokoro-py'})

    def voice(text):
        path = vo_path(text)
        with wave.open(path) as w:
            return path, w.getnframes() / w.getframerate()

    def spans(path, parts):
        """The voice cut into one stretch of speech per spoken phrase
        (seconds): each cut is the pause nearest where the phrase lengths put
        it, longer pauses preferred; None when a stretch comes out far from
        its phrase's share (then the caller times by length)."""
        with wave.open(path) as w:
            rate = w.getframerate()
            pcm = np.frombuffer(w.readframes(w.getnframes()), dtype='<i2').astype(np.float32) / 32768
        hop = rate // 100; fr = len(pcm) // hop
        rms = np.sqrt(np.mean(pcm[:fr * hop].reshape(fr, hop) ** 2, axis=1))
        on = rms > max(0.01, float(rms.max()) * 0.06)
        idx = np.nonzero(on)[0]
        if not len(idx): return None
        first, last = int(idx[0]), int(idx[-1]) + 1
        gaps, i = [], first
        while i < last:
            if on[i]: i += 1; continue
            j = i
            while j < last and not on[j]: j += 1
            if j - i >= 3: gaps.append((i, j))
            i = j
        size = [len(x) for x in parts]; total = sum(size); D = last - first
        cuts, prev, acc = [], first, 0
        for n in size[:-1]:
            acc += n; want = first + D * acc / total
            best = None
            for g in gaps:
                if g[0] <= prev: continue
                score = abs((g[0] + g[1]) / 2 - want) / D - 0.25 * min(g[1] - g[0], 25) / 25
                if best is None or score < best[0]: best = (score, g)
            if best is None: return None
            cuts.append(best[1]); prev = best[1][1]
        out, s0 = [], first
        for x, y in cuts: out.append((s0 / 100, x / 100)); s0 = y
        out.append((s0 / 100, last / 100))
        for (x, y), n in zip(out, size):
            share = (y - x) * 100 / D / (n / total)
            if not 0.45 < share < 2.2: return None
        return out

    PHRASE = re.compile(r'(?<=[?!,:.]) ')  # a space, not \s: "MR.\u00a0P" is one word

    def chunks(caption, said, path, dur, lead=''):
        """Caption words in chunks of up to three, each word with the moment
        it is said: phrases (split at punctuation) sit on the voice's own
        stretches of speech when the counts agree, words inside a phrase by
        length; otherwise everything by length across the line. `lead` is
        spoken first and not captioned (the feature's number, shown as its
        own big number): a chunk with no words."""
        for pair in ('MR. P', 'POWER 11', '21 LANGUAGES', 'TAKE 5'):  # one word each, never split across captions
            caption = caption.replace(pair, pair.replace(' ', '\u00a0'))
        phrases = [ph.split(' ') for ph in PHRASE.split(caption)]
        sp = spans(path, PHRASE.split(said))
        if sp and len(sp) == len(phrases) + (1 if lead else 0):
            lead_span, places = (sp[0] if lead else None), sp[1:] if lead else sp
        else:
            size = [len(' '.join(ph)) for ph in phrases]
            total = sum(size) + (len(lead) + 4 if lead else 0)
            t = 0.0; lead_span = None; places = []
            if lead:
                lead_span = (0.0, dur * (len(lead) + 4) / total); t = lead_span[1]
            for n in size:
                places.append((t, t + dur * n / total)); t += dur * n / total
        res, hi = [], False
        if lead:
            res.append({'t0': round(VO_LEAD + lead_span[0], 3), 't1': round(VO_LEAD + lead_span[1], 3), 'words': [], 'num': True})
        for ph, (a, b) in zip(phrases, places):
            total = sum(len(w) + 1 for w in ph); t = a; words = []
            for raw in ph:
                hi = hi or raw.startswith('*')
                words.append({'w': raw.replace('*', ''), 'hi': hi, 't': round(VO_LEAD + t, 3)})
                if raw.rstrip('?:,.!').endswith('*'): hi = False
                t += (b - a) * (len(raw) + 1) / total
            for k in range(0, len(words), 3):
                c = words[k:k + 3]
                res.append({'t0': c[0]['t'], 't1': round(words[k + 3]['t'] if k + 3 < len(words) else VO_LEAD + b, 3), 'words': c})
        return res

    # v3 (owner: "show everything we can do, and also the panel, with
    # different settings"): every feature, numbered, on the real panel. Each
    # line: scene, number (0 = none), what the voice says, the caption
    # (*highlighted*), minimum beats, and cues -- (beats into the scene,
    # sound) -- which also time the animation (BubblePromo.tsx reads
    # seg.hits by index, so the order of a scene's cues is its storyboard).
    NUMS = ['', 'One', 'Two', 'Three', 'Four', 'Five', 'Six', 'Seven', 'Eight', 'Nine', 'Ten', 'Eleven', 'Twelve']
    SCRIPT = [
        ('bp_hook', 0, "Here's everything this free app does, inside Brawl Stars.", 'EVERYTHING THIS *FREE* APP DOES, IN *BRAWL STARS*', 4,
         [(0, 'impact'), (0.9, 'whoosh'), (1.15, 'pop'), (1.4, 'pop'), (1.65, 'pop'), (1.9, 'pop'), (2.6, 'impact')]),
        ('bp_float', 1, 'It floats over your game. Tap it mid draft.', 'IT FLOATS OVER YOUR GAME: *TAP IT* MID-DRAFT', 4,
         [(0.5, 'whoosh'), (1.7, 'tap'), (1.9, 'whoosh'), (3.0, 'pop')]),
        ('bp_meta', 2, 'The best picks for every map, from real Ranked games.', 'THE *BEST PICKS* FOR EVERY MAP, FROM REAL *RANKED* GAMES', 4,
         [(0.5, 'tap'), (1.3, 'tap'), (2.2, 'pop')]),
        ('bp_bans', 3, 'Who to ban on that map.', 'WHO TO *BAN* ON THAT MAP', 3,
         [(0.6, 'tap'), (1.4, 'pop')]),
        ('bp_draft', 4, 'A live draft board. Add their picks, and it updates.', 'A LIVE *DRAFT BOARD*: ADD THEIR PICKS, IT *UPDATES*', 4,
         [(0.4, 'tap'), (1.0, 'tap'), (1.6, 'tap'), (2.3, 'pop'), (3.0, 'tap')]),
        ('bp_counters', 5, 'They picked Mister P? It shows who beats him.', 'THEY PICKED MR. P? IT SHOWS *WHO BEATS HIM*', 4,
         [(0.5, 'tap'), (1.2, 'tap'), (2.0, 'pop')]),
        ('bp_comps', 6, 'The best trios, and the build for any brawler.', 'THE BEST *TRIOS*, AND THE *BUILD* FOR ANY BRAWLER', 4,
         [(0.4, 'tap'), (1.0, 'pop'), (1.9, 'tap'), (2.3, 'tap'), (3.0, 'pop')]),
        ('bp_yours', 7, 'Add your tag, and it marks what you own. Or only Power eleven.', 'ADD YOUR TAG: IT MARKS *WHAT YOU OWN*, OR ONLY *POWER 11*', 5,
         [(0.3, 'whoosh'), (1.3, 'tap'), (2.3, 'tap'), (3.3, 'tap')]),
        ('bp_trophies', 8, 'Pushing trophies? Your best brawler for every live map.', 'PUSHING TROPHIES? YOUR *BEST BRAWLER* FOR EVERY LIVE MAP', 4,
         [(0.4, 'tap'), (1.3, 'pop'), (2.2, 'whoosh')]),
        ('bp_review', 9, 'After every game, it tells you why you won or lost.', 'AFTER EVERY GAME: *WHY* YOU WON OR LOST', 4,
         [(0.4, 'chime'), (1.2, 'tap'), (1.9, 'pop'), (2.7, 'pop')]),
        ('bp_season', 10, 'Your rank, a daily goal, and your friends.', 'YOUR *RANK*, A *DAILY GOAL*, AND YOUR *FRIENDS*', 4,
         [(0.3, 'whoosh'), (0.9, 'pop'), (1.5, 'pop'), (2.2, 'whoosh'), (3.0, 'ding')]),
        ('bp_home', 11, 'Widgets, free reward alerts, and nerf warnings.', '*WIDGETS*, FREE REWARD ALERTS, AND *NERF* WARNINGS', 4,
         [(0.35, 'pop'), (0.6, 'pop'), (0.85, 'pop'), (1.1, 'pop'), (1.9, 'ding'), (2.4, 'ding'), (2.9, 'ding')]),
        ('bp_style', 12, 'Make it yours. Any size, in twenty one languages.', 'MAKE IT YOURS: ANY SIZE, IN *21 LANGUAGES*', 5,
         [(0.5, 'tap'), (1.0, 'tap'), (1.5, 'tap'), (2.3, 'whoosh')] + [(2.5 + 0.22 * i, 'tap') for i in range(10)]),
        ('bp_take5', 0, "And if you're tilted, it tells you to take five.", "AND IF YOU'RE *TILTED*, IT TELLS YOU TO *TAKE 5*", 3,
         [(0.5, 'buzz')]),
        ('bp_outro', 0, "All free. Search Brawl Zone Bubble on Google Play.", "ALL *FREE*: SEARCH *BRAWLZONE BUBBLE*", 4,
         [(0, 'impact'), (1.2, 'pop'), (2.0, 'tap'), (3.2, 'pop')]),
    ]
    if KIND == 'appfilm':
        # Beats of 0.46 s; a scene's cues are its storyboard, read by index in AppFilm.tsx.
        SCRIPT = [
            ('a2_hook', 0, 'One bubble. Your whole Ranked game.', 'ONE *BUBBLE.* YOUR WHOLE *RANKED* GAME', 7,
             [(1.0, 'impact'), (4.6, 'whoosh'), (0, 'riser')]),
            ('a2_tap', 0, 'Tap it in the draft.', 'TAP IT IN THE *DRAFT*', 5,
             [(1.0, 'tap'), (1.4, 'whoosh')]),
            ('a2_bans', 0, 'See who gets banned on your map, at your rank.', 'SEE WHO GETS *BANNED* ON YOUR MAP, AT *YOUR RANK*', 8,
             [(0.5, 'pop'), (1.3, 'pop'), (2.1, 'pop'), (3.1, 'pop'), (4.2, 'impact')]),
            ('a2_picks', 0, 'And the best picks for your draft.', 'AND THE *BEST PICKS* FOR YOUR DRAFT', 8,
             [(1.0, 'pop'), (2.0, 'pop'), (3.4, 'impact')]),
            ('a2_counter', 0, "They lock Edgar? Here's who beats him.", "THEY LOCK *EDGAR?* HERE'S WHO *BEATS HIM*", 7,
             [(0.3, 'impact'), (2.4, 'pop'), (3.1, 'pop'), (3.8, 'pop')]),
            ('a2_more', 0, 'Trios. Trophies. Or just ask.', '*TRIOS.* *TROPHIES.* OR JUST *ASK*', 7,
             [(0.0, 'whoosh'), (1.3, 'whoosh'), (2.9, 'whoosh')]),
            ('a2_score', 0, 'After the game, everyone\'s kills, deaths and damage.', "AFTER THE GAME, EVERYONE'S *KILLS,* DEATHS AND *DAMAGE*", 9,
             [(0.4, 'chime'), (1.5, 'whoosh'), (6.0, 'ding')]),
            ('a2_season', 0, 'Your season, next to others at your rank.', 'YOUR *SEASON,* NEXT TO OTHERS AT *YOUR RANK*', 10,
             [(0.2, 'whoosh'), (3.2, 'impact'), (4.4, 'pop'), (5.6, 'pop')]),
            ('a2_brawlers', 0, 'Which brawlers carry you. And a card to share.', 'WHICH *BRAWLERS* CARRY YOU. AND A *CARD* TO SHARE', 9,
             [(0.2, 'whoosh'), (1.6, 'whoosh'), (5.0, 'impact')]),
            ('a2_squad', 0, 'Beat your friends, every week.', 'BEAT YOUR *FRIENDS,* EVERY WEEK', 7,
             [(0.2, 'whoosh'), (2.2, 'pop'), (4.0, 'chime')]),
            ('a2_pass', 0, 'Weekly quests unlock new rings.', 'WEEKLY *QUESTS* UNLOCK *NEW RINGS*', 7,
             [(0.4, 'pop'), (1.4, 'pop'), (2.4, 'pop'), (3.4, 'pop'), (4.6, 'impact')]),
            ('a2_alerts', 0, 'Widgets, and an alert when a free reward drops.', '*WIDGETS,* AND AN ALERT WHEN A *FREE REWARD* DROPS', 9,
             [(0.3, 'whoosh'), (3.5, 'ding'), (4.8, 'pop'), (5.7, 'pop')]),
            ('a2_bento', 0, 'All of it free. In twenty two languages.', 'ALL OF IT *FREE.* IN *22* *LANGUAGES*', 8,
             [(0.2, 'impact'), (2.6, 'whoosh')]),
            ('a2_outro', 0, 'Brawl Zone Bubble, on Google Play.', '*BRAWLZONE BUBBLE,* ON GOOGLE PLAY', 8,
             [(0.2, 'impact'), (1.4, 'pop'), (2.6, 'ding')]),
        ]
    if KIND == 'appnew':
        # appnew (2026-12-09, owner: "a video on the new features for the
        # bubble app, from this version and the previous ones... really nice
        # and pro"): 1.46 to 1.48, filmed on the emulator in film mode (made-up
        # players, deploy/app-footage/film.py), the bubble over a game scene.
        # v2 (owner: "no new in the bubble app!... show the bubble during a
        # game in the beginning, and champ select"): a title over the draft,
        # a tap that opens the panel, then the game with brawlers in it.
        SCRIPT = [
            ('n_intro', 0, 'New in Brawl Zone Bubble!', 'NEW IN *BRAWLZONE BUBBLE!*', 8,
             [(0, 'impact'), (1.3, 'pop'), (1.9, 'pop'), (2.5, 'pop'), (3.1, 'pop'), (4.4, 'tap'), (4.8, 'whoosh'), (7.2, 'whoosh')]),
            ('n_hook', 0, 'Win three in a row, and your bubble catches fire.', 'WIN *3 IN A ROW,* AND YOUR BUBBLE *CATCHES FIRE*', 9,
             [(0, 'riser'), (0.9, 'pop'), (1.5, 'pop'), (2.1, 'pop'), (2.8, 'impact'), (6.4, 'whoosh')]),
            ('n_frost', 0, 'Lose two, and it freezes.', 'LOSE TWO, AND IT *FREEZES*', 6,
             [(0.2, 'whoosh'), (1.6, 'impact')]),
            ('n_share', 0, 'Then show off your streak.', 'THEN *SHOW OFF* YOUR STREAK', 6,
             [(0.4, 'whoosh'), (1.4, 'pop'), (3.0, 'tap')]),
            ('n_squad', 0, 'See which friends are on fire, right now.', 'SEE WHICH *FRIENDS* ARE *ON FIRE,* RIGHT NOW', 7,
             [(0.3, 'whoosh'), (1.6, 'pop'), (2.2, 'pop'), (2.8, 'pop')]),
            ('n_friend', 0, 'Tap one to cheer them on.', 'TAP ONE TO *CHEER THEM ON*', 6,
             [(0.6, 'tap'), (1.2, 'whoosh'), (3.0, 'pop')]),
            ('n_feed', 0, "Your squad's games, in one feed.", "YOUR *SQUAD'S GAMES,* IN ONE *FEED*", 6,
             [(0.2, 'whoosh'), (2.4, 'pop')]),
            ('n_race', 0, 'Race a friend to five wins.', '*RACE* A FRIEND TO *5 WINS*', 6,
             [(0.3, 'impact'), (1.8, 'pop'), (3.0, 'ding')]),
            ('n_home', 0, 'Meet your nemesis, and solve a daily puzzle.', 'MEET YOUR *NEMESIS,* AND SOLVE A *DAILY PUZZLE*', 7,
             [(0.2, 'whoosh'), (1.0, 'impact'), (2.6, 'pop')]),
            ('n_gift', 0, 'A free gift every day. Seven in a row, a new ring.', 'A *FREE GIFT* EVERY DAY. *7 IN A ROW,* A NEW RING', 9,
             [(0.3, 'pop'), (1.0, 'ding'), (3.2, 'pop'), (3.5, 'pop'), (3.8, 'pop'), (4.1, 'pop'), (4.4, 'pop'), (4.7, 'pop'), (5.0, 'impact')]),
            ('n_rings', 0, 'Pick the ring it wears over your game.', 'PICK THE *RING* IT WEARS OVER YOUR GAME', 8,
             [(0.2, 'whoosh'), (2.2, 'whoosh'), (4.2, 'whoosh'), (6.2, 'pop')]),
            ('n_classic', 0, 'And in every draft: picks, bans and counters.', 'AND IN EVERY DRAFT: *PICKS,* *BANS* AND *COUNTERS*', 8,
             [(0.2, 'whoosh'), (2.2, 'whoosh'), (3.4, 'whoosh'), (4.6, 'whoosh')]),
            ('n_outro', 0, 'Brawl Zone Bubble. Free on Google Play.', '*BRAWLZONE BUBBLE.* FREE ON GOOGLE PLAY', 8,
             [(0.2, 'impact'), (1.4, 'pop'), (2.6, 'ding')]),
        ]
    spoken = [f"{NUMS[num] + '.' if num else ''} {said}".strip() for _, num, said, *_ in SCRIPT]
    synth(spoken)
    for (kind, num, said, caption, least, cues), line in zip(SCRIPT, spoken):
        lead = f'{NUMS[num]}.' if num else ''
        path, dur = voice(line)
        beats = max(least, math.ceil((VO_LEAD + dur + 0.3) / tl.step))
        tl.add(beats, kind, vo={'path': path, 'dur': round(dur, 3), 'chunks': chunks(caption, line, path, dur, lead)},
               hits=[h for h, _ in cues], sounds=[n for _, n in cues], num=num)
    META = {
        'title': 'This bubble helps your whole Ranked game 🤯 (free app) #Shorts',
        'titles': {'pt-BR': 'Esta bolha te ajuda na partida inteira do Ranqueado 🤯 (app grátis) #Shorts',
                   'es-419': 'Esta burbuja te ayuda en toda tu partida de Competitivo 🤯 (app gratis) #Shorts',
                   **more_titles(id='Gelembung ini membantumu di seluruh pertandingan Ranked 🤯 (gratis) #Shorts',
                                 de='Diese Bubble hilft dir im ganzen Ranked-Match 🤯 (kostenlos) #Shorts',
                                 tr='Bu balon tüm Aşamalı maçında sana yardım ediyor 🤯 (ücretsiz) #Shorts',
                                 pl='Ta bańka pomaga ci w całej grze rankingowej 🤯 (za darmo) #Shorts')},
        'description': 'BrawlZone Bubble floats over Brawl Stars: who gets banned on your map at your rank, the best picks for your '
                       'draft, who beats theirs, and after the game a scoreboard with kills, deaths and damage for all six players. '
                       'Your season next to others at your rank, cards to share, weekly quests, friends, widgets and free reward alerts. Free, no ads, in '
                       '22 languages. Search "BrawlZone Bubble" on Google Play \U0001f447\n\n'
                       f'https://play.google.com/store/apps/details?id=net.brawlzone.bubble{FOOTER}\n'
                       '#brawlstars #brawlstarsranked #brawlstarstips #brawlzone #app',
    } if KIND == 'appfilm' else {
        'title': 'This app coaches you INSIDE Brawl Stars 🤯 (free) #Shorts',
        'titles': {'pt-BR': 'Esse app te treina DENTRO do Brawl Stars 🤯 (grátis) #Shorts',
                   'es-419': 'Esta app te entrena DENTRO de Brawl Stars 🤯 (gratis) #Shorts',
                   **more_titles(id='Aplikasi ini melatihmu DI DALAM Brawl Stars 🤯 (gratis) #Shorts',
                                 de='Diese App coacht dich IN Brawl Stars 🤯 (kostenlos) #Shorts',
                                 tr="Bu uygulama sana Brawl Stars'ın İÇİNDE koçluk yapıyor 🤯 (ücretsiz) #Shorts",
                                 pl='Ta aplikacja trenuje cię W ŚRODKU Brawl Stars 🤯 (za darmo) #Shorts')},
        'description': 'Everything BrawlZone Bubble does, free: it floats over Brawl Stars, and one tap in the draft shows '
                       'the best picks for every map, who to ban, a live draft board, who beats their pick, the best trios and '
                       'the build for any brawler. Add your tag and it marks what you own (or only Power 11), finds your best '
                       'brawler for every trophy map, reviews every Ranked game, tracks your rank, daily goal and friends, puts '
                       'widgets on your home screen, warns you about free rewards and nerfs, and speaks 21 languages. '
                       'Search "BrawlZone Bubble" on Google Play 👇\n\n'
                       f'https://play.google.com/store/apps/details?id=net.brawlzone.bubble{FOOTER}\n'
                       '#brawlstars #brawlstarsranked #brawlstarstips #brawlzone #app',
    }
    if KIND == 'appnew':
        META = {
            'title': 'Your bubble catches fire when you win 🔥 (free app) #Shorts',
            'titles': {'pt-BR': 'Sua bolha pega fogo quando você ganha 🔥 (app grátis) #Shorts',
                       'es-419': 'Tu burbuja se prende fuego cuando ganas 🔥 (app gratis) #Shorts',
                       **more_titles(id='Gelembungmu terbakar saat kamu menang 🔥 (gratis) #Shorts',
                                     de='Deine Bubble fängt Feuer, wenn du gewinnst 🔥 (kostenlos) #Shorts',
                                     tr='Kazandığında balonun alev alıyor 🔥 (ücretsiz) #Shorts',
                                     pl='Twoja bańka płonie, gdy wygrywasz 🔥 (za darmo) #Shorts')},
            'description': "What's new in BrawlZone Bubble: win three Ranked games in a row and the bubble over your game catches "
                           'fire, lose two and it freezes. Share your streak, see which friends are on fire, cheer them on, follow '
                           "your squad's games in the feed, race a friend to five wins, meet your nemesis, solve the daily puzzle, "
                           'and open a free gift every day (seven days in a row unlocks a new ring). Picks, bans and counters in '
                           'every draft, as always. Free on Google Play \U0001f447\n\n'
                           f'https://play.google.com/store/apps/details?id=net.brawlzone.bubble{FOOTER}\n'
                           '#brawlstars #brawlstarsranked #brawlstarstips #brawlzone #app',
        }


# ================================================================ roastmains
# "What your MAIN says about you" (2026-11-17, the Roast My Account launch;
# owner: "go for it"): five of the most picked Ranked brawlers, each with one
# of Roast My Account's own lines for its mains (viral-data `roast`, from
# lib/roast-jokes MAINS), then "get YOUR roast" on brawlzone.net/roast. No
# player data at all. Each episode takes the next five by pick rate that the
# last one did not show, so it can run again. Remotion only (exit 5).
if KIND == 'roastmains':
    _lines = data.get('roast') or {}
    _last = set(state.get('last_shown', {}).get(KIND, []))
    _cands = [b for b in sorted(data['all'], key=lambda b: -b['use']) if _lines.get(b['n'])]
    RM = [b for b in _cands if str(b['id']) not in _last][:5]
    if len(RM) < 5:
        RM = _cands[:5]
    if len(RM) < 5:
        print('not enough brawlers with roast lines'); sys.exit(5)
    SHOWN = [str(b['id']) for b in RM]
    tl.add(4, 'rm_intro', faces=RM)
    for _i, _b in enumerate(RM):
        tl.add(7, 'rm_main', i=_i, b=_b, line=rnd.choice(_lines[_b['n']]))
    tl.add(6, 'rm_outro')
    META = {
        'title': 'What your MAIN says about you 🔥 #Shorts',
        'titles': {'pt-BR': 'O que o seu MAIN diz sobre você 🔥 #Shorts',
                   'es-419': 'Lo que tu MAIN dice de ti 🔥 #Shorts',
                   **more_titles(id='Apa kata MAIN kamu tentang dirimu 🔥 #Shorts',
                                 de='Was dein MAIN über dich verrät 🔥 #Shorts',
                                 tr="MAIN'in senin hakkında ne söylüyor 🔥 #Shorts",
                                 pl='Co twój MAIN mówi o tobie 🔥 #Shorts')},
        'description': 'We roasted five of the most picked brawlers in Ranked this week: '
                       + ', '.join(nice(b['n']) for b in RM) + '.\n\n'
                       'Want YOUR account roasted? Type your player tag on brawlzone.net/roast: it reads your real '
                       'stats (your main, your Ranked rank, your last games) and roasts you, with a score out of 10 '
                       'and a card to share. Free, no login.\n\nWhat is your main? 👇\n\n'
                       f'https://brawlzone.net/roast{FOOTER}\n'
                       '#brawlstars #brawlstarsmemes #roast #brawlzone',
    }


# ================================================================ wrapped
# "Season Wrapped" (2026-11-17, owner: yes to a Short before the Season 50
# reset): the season's picks from the week's Ranked data, then the site's real
# Season Wrapped card (brawlzone-viral fetches /player/<WRAPPED_TAG>/season-
# story/en to $ASSETS/wrapped-card.png; the name and tag are painted out in export_plan
# and taped over in the video), then how to get yours. Run by hand
# (`brawlzone-viral wrapped`). Remotion only: without it the run fails (exit
# 5) rather than posting something else. The card 404s once the new season
# starts (fewer than five Ranked games), so it only runs in a reset week.
if KIND == 'wrapped':
    import datetime
    _today = datetime.date.today()
    _days = [_today + datetime.timedelta(days=i) for i in range(1, 8)]
    _end = next((d for d in _days if d.weekday() == 3 and 15 <= d.day <= 21), None)  # the third Thursday
    if _end is None:
        print('no Ranked season ends this week'); sys.exit(5)
    W_CARD = f"{os.environ.get('ASSETS', '.')}/wrapped-card.png"
    if not os.path.exists(W_CARD):
        print('no wrapped-card.png'); sys.exit(5)
    W_DAYS = (_end - _today).days
    W_ENDS = 'TOMORROW' if W_DAYS == 1 else _end.strftime('%A').upper()
    W_SEASON = data.get('season') or 0
    _most = max(data['all'], key=lambda b: b['use'])
    _best = max([b for b in data['all'] if b.get('battles', 0) >= 10000], key=lambda b: b['wr'])
    _worst = min([b for b in sorted(data['all'], key=lambda b: -b['use'])[:10] if b['id'] not in (_most['id'], _best['id'])],
                 key=lambda b: b['wr'])
    tl.add(4, 'w_intro')
    tl.add(4, 'w_stat', b=_most, head='MOST PICKED', label='PICK RATE', num=round(_most['use'] * 100, 1),
           color='#ff9a28', tint='#ffe45a', stamp='#1')
    tl.add(4, 'w_stat', b=_best, head='BEST WIN RATE', label='WINS', num=round(_best['wr'] * 100, 1),
           color='#32c46e', tint='#7cff8a', stamp='BROKEN?')
    tl.add(4, 'w_stat', b=_worst, head='PICKED A LOT', head2='LOSES A LOT', label='WINS ONLY', num=round(_worst['wr'] * 100, 1),
           color='#ff3750', tint='#ff8a96', stamp='OVERRATED')
    tl.add(7, 'w_card')
    tl.add(6, 'w_how')
    tl.add(5, 'w_outro')
    _when = 'tomorrow' if W_DAYS == 1 else _end.strftime('%A (%b %-d)')
    META = {
        'title': f'Your Season {W_SEASON} WRAPPED 🏆 Get it before the Ranked reset #Shorts',
        'titles': {'pt-BR': f'Seu WRAPPED da Temporada {W_SEASON} 🏆 Pegue antes do reset do Ranked #Shorts',
                   'es-419': f'Tu WRAPPED de la Temporada {W_SEASON} 🏆 Consíguelo antes del reinicio del Ranked #Shorts',
                   **more_titles(id=f'WRAPPED Season {W_SEASON} kamu 🏆 Ambil sebelum Ranked direset #Shorts',
                                 de=f'Dein Season {W_SEASON} WRAPPED 🏆 Hol es dir vor dem Ranked-Reset #Shorts',
                                 tr=f'Sezon {W_SEASON} WRAPPED 🏆 Ranked sıfırlanmadan önce al #Shorts',
                                 pl=f'Twój WRAPPED Sezonu {W_SEASON} 🏆 Odbierz przed resetem Rankedu #Shorts')},
        'description': f'Ranked Season {W_SEASON} ends {_when}. Get your Season Wrapped on brawlzone.net: type your '
                       'player tag, open the Ranked tab and tap "Share my season". Rank, Ranked games, win rate, '
                       'longest win streak and your most played brawlers on one card. Free, any tag, no login.\n\n'
                       f"Ranked this week: most picked {nice(_most['n'])}, best win rate {nice(_best['n'])}, "
                       f"picked a lot but losing {nice(_worst['n'])}.\n\n"
                       f'Get yours: https://brawlzone.net{FOOTER}\n'
                       '#brawlstars #brawlstarsranked #ranked #seasonwrapped #brawlzone',
    }


# ================================================================ plan
# ================================================================ the 2026-11-23 formats
# Owner (2026-11-23): "make some cool new incredible and viral videos... do
# them all". Five formats on the week's real Ranked numbers, drawn only by
# Remotion (deploy/motion/src/Arena.tsx): a tier list for one rank, higher or
# lower on win rates, the most underrated brawler, a two-week win-rate race
# and "pick one from each row". Without Remotion they exit 3 and the job
# draws its fallback.
NEW_KINDS = ('ranktier', 'higherlower', 'hiddenop', 'wrrace', 'pickrow', 'maptier', 'stuck')
TIER_ORDER = 'SABCDEF'
# The rank tier list rotates by episode: (data key, title word, tag, league badges).
BRACKET_SHOW = [
    ('pro', 'MASTERS', 'MASTERS+', ['masters', 'pro']),
    ('legendary', 'LEGENDARY', 'LEGENDARY', ['legendary']),
    ('mythic', 'MYTHIC', 'MYTHIC', ['mythic']),
]  # (no Diamond-and-below episode: most viewers are Mythic+, owner 2026-11-23)
NEW_RANK = None  # the rank tag of a list that is not from every rank
CLASS_COL = {'Tank': (255, 140, 40), 'Damage Dealer': (255, 60, 100), 'Assassin': (150, 105, 255), 'Marksman': (60, 170, 255),
             'Controller': (70, 215, 120), 'Support': (255, 205, 40), 'Artillery': (255, 106, 213)}
TAGS = '#brawlstars #brawlstarsranked #brawlstarstips #brawlzone'


def popular(pool, q=0.5):
    """The brawlers people know: picked at least as often as the q-quantile."""
    uses = sorted(b['use'] for b in pool)
    floor = uses[int(len(uses) * q)] if uses else 0
    return [b for b in pool if b['use'] >= floor]


def wr1(b): return f"{b['wr'] * 100:.1f}%"


if KIND == 'ranktier':
    RT_KEY, RT_WORD, RT_TAG, RT_BADGES = BRACKET_SHOW[(episode(KIND) - 1) % len(BRACKET_SHOW)]
    BR = (data.get('brackets') or {}).get(RT_KEY) or {}
    RT_ROSTER = [b for b in BR.get('all', []) if b.get('tier') in TIER_ORDER and b.get('wr')]
    if len(RT_ROSTER) < 40:
        print(f'only {len(RT_ROSTER)} rated brawlers in {RT_KEY}'); sys.exit(3)
    RT_ROSTER.sort(key=lambda b: (TIER_ORDER.index(b['tier']), -(b.get('score') or b['wr'])))
    RT_ROWS = [(t, [b for b in RT_ROSTER if b['tier'] == t]) for t in TIER_ORDER]
    RT_ROWS = [(t, bs) for t, bs in RT_ROWS if bs]
    RT_GAMES = int((BR.get('battles') or 0) / 6)
    RT_TREND = BR.get('trend') or {}  # up or down against the week before (2026-11-25)
    _allt = {b['id']: b['tier'] for b in data['all'] if b.get('tier')}
    def _gap(b): return TIER_ORDER.index(_allt[b['id']]) - TIER_ORDER.index(b['tier']) if b['id'] in _allt else 0
    _known = popular(RT_ROSTER, 0.3)
    _up, _down = max(_known, key=_gap), min(_known, key=_gap)
    tl.add(5, 'rt_intro')
    for t, bs in RT_ROWS: tl.add({'S': 4, 'A': 4, 'B': 3, 'C': 3}.get(t, 2), 'rt_tier', tier=t)
    tl.add(5, 'rt_top', b=RT_ROSTER[0])
    if _gap(_up) >= 2 and _gap(_down) <= -2:
        tl.add(6, 'rt_diff', up=_up, upAll=_allt[_up['id']], down=_down, downAll=_allt[_down['id']])
    tl.add(7, 'rt_outro')
    NEW_RANK = (RT_TAG, RT_BADGES)
    _top3 = ', '.join(nice(b['n']) for b in RT_ROSTER[:3])
    _w = RT_WORD.capitalize()
    META = {
        'title': f'{RT_WORD} tier list: what wins at YOUR rank 🏆 Season {data.get("season")} #Shorts',
        'titles': {'pt-BR': f'Tier list do {_w}: o que ganha no SEU rank 🏆 #Shorts',
                   'es-419': f'Tier list de {_w}: lo que gana en TU rango 🏆 #Shorts',
                   **more_titles(id=f'Tier list {_w}: yang menang di rank KAMU 🏆 #Shorts',
                                 de=f'{_w} Tier List: was auf DEINEM Rang gewinnt 🏆 #Shorts',
                                 tr=f'{_w} tier list: SENİN rankında ne kazanıyor 🏆 #Shorts',
                                 pl=f'Tier lista {_w}: co wygrywa na TWOJEJ randze 🏆 #Shorts')},
        'description': f"Every brawler ranked from {RT_TAG.title()} Ranked games only ({RT_GAMES:,} games this week, Season "
                       f"{data.get('season')}). Top 3: {_top3}. The meta at your rank is not the meta at the top. What's your rank? 👇\n\n"
                       f'The tier list for every rank: https://brawlzone.net/tier-list/ranked{FOOTER}\n{TAGS} #tierlist',
    }

APP_END = '--plan' in sys.argv and os.environ.get('APP_END') == '1'
if KIND == 'maptier':
    # One Ranked map, its whole tier list at Masters, Legendary and Mythic
    # apart (2026-12-11, owner: "do tier list per map shorts and when u do
    # this, show masters, legendary and mythics, seperatly"). Numbers from
    # scripts/map-tiers.ts. MAPTIER=<map name> picks the map; otherwise the
    # one shown least, not the last episode's mode again.
    # Games of a brawler at that rank on that map before it gets a letter: an S
    # or an A needs more (on 72 games Doug topped Hot Potato in Masters).
    MT_MIN, MT_MIN_TOP = 50, 150
    _maps = [m for m in data.get('maps') or [] if mode_key(m['mode'])]
    _seen = state.get('maptier_maps', [])
    _want = os.environ.get('MAPTIER', '').strip().lower()
    if _want:
        _maps = [m for m in _maps if m['map'].lower() == _want]
        if not _maps:
            print(f'no Ranked map called {_want}'); sys.exit(5)
    if not _maps:
        print('no Ranked maps in the data'); sys.exit(3)
    rnd.shuffle(_maps)
    _last_mode = _seen[-1].split('|')[0] if _seen else None
    MT = min(_maps, key=lambda m: (_seen.count(f"{m['mode']}|{m['map']}"), m['mode'] == _last_mode))
    MT_MODE = mode_key(MT['mode'])
    MT_RANKS = []
    for _key, _word, _tag, _badges in BRACKET_SHOW:
        _r = MT['ranks'].get(_key) or {}
        _ro = [b for b in _r.get('all', []) if b['battles'] >= (MT_MIN_TOP if b['tier'] in 'SA' else MT_MIN)]
        if len(_ro) < 40:
            print(f"only {len(_ro)} rated brawlers on {MT['map']} in {_key}"); sys.exit(3)
        MT_RANKS.append({'key': _key, 'word': _word, 'tag': _tag, 'badges': _badges, 'games': _r['battles'], 'roster': _ro,
                         'rows': [(t, bs) for t, bs in ((t, [b for b in _ro if b['tier'] == t]) for t in TIER_ORDER) if bs]})
    by_id = {b['id']: b for r in MT_RANKS for b in r['roster']}
    _at = [{b['id']: b for b in r['roster']} for r in MT_RANKS]
    _all3 = [i for i in _at[0] if all(i in a for a in _at)]
    def _letters(i): return [a[i]['tier'] for a in _at]
    # The pick that holds at all three: the best of everyone's worst score.
    MT_SAFE = max(_all3, key=lambda i: min(a[i]['score'] for a in _at))
    # The five known brawlers whose letter moves most between Masters and
    # Mythic, the ones better in Masters first.
    _move = {i: TIER_ORDER.index(_at[2][i]['tier']) - TIER_ORDER.index(_at[0][i]['tier']) for i in _all3}
    _known = {b['id'] for a in _at for b in popular(list(a.values()), 0.4)}
    _cand = sorted((i for i in _all3 if i in _known and i != MT_SAFE and abs(_move[i]) >= 2),
                   key=lambda i: (-abs(_move[i]) - any(t in 'SAB' for t in _letters(i)), -max(a[i]['use'] for a in _at)))
    _ups, _downs = [i for i in _cand if _move[i] > 0], [i for i in _cand if _move[i] < 0]
    _n_up = min(len(_ups), max(3, 5 - len(_downs)))
    MT_DIFF = _ups[:_n_up] + _downs[:5 - _n_up]
    SHOWN = [f"{MT['mode']}|{MT['map']}"]
    MT_PLACE = MT['map'].upper()
    tl.add(4, 'mt_intro')
    for _i in range(3): tl.add(11, 'mt_board', r=_i)
    tl.add(5, 'mt_safe', b=by_id[MT_SAFE], tiers=_letters(MT_SAFE))
    if len(MT_DIFF) >= 3: tl.add(7, 'mt_diff')
    # The Bubble app with this map's picks in it, then where to get it
    # (2026-12-15, owner). brawlzone-viral photographs the panel after this
    # (app_shots) and puts the old ending back when it cannot.
    if APP_END:
        tl.add(7, 'app_draft')
        tl.add(5, 'app_get', ask=['WHICH MAP NEXT?', 'COMMENT IT'])
    else:
        tl.add(7, 'mt_outro')
    _loc = MT.get('names') or {}
    _mn = lambda lang: _loc.get(lang) or MT['map']
    _tops = '\n'.join(f"{r['tag'].title()}: {', '.join(nice(b['n']) for b in r['roster'][:5])}" for r in MT_RANKS)
    META = {
        'title': f"{MT['map']} TIER LIST: Masters vs Legendary vs Mythic 🏆 #Shorts",
        'titles': {'pt-BR': f"Tier list de {_mn('pt')}: Mestres vs Lendário vs Mítico 🏆 #Shorts",
                   'es-419': f"Tier list de {_mn('es')}: Maestros vs Legendario vs Mítico 🏆 #Shorts",
                   **more_titles(id=f"Tier list {MT['map']}: Masters vs Legendary vs Mythic 🏆 #Shorts",
                                 de=f"{_mn('de')} Tier List: Meister vs Legendär vs Mythisch 🏆 #Shorts",
                                 tr=f"{_mn('tr')} tier list: Ustalar, Efsanevi, Gizemli 🏆 #Shorts",
                                 pl=f"Tier lista {MT['map']}: Masters vs Legendary vs Mythic 🏆 #Shorts")},
        'description': f"Every brawler on {MT['map']} ({MODE_NAME[MT_MODE].title()}) in Ranked, one tier list per rank, from "
                       f"{sum(r['games'] for r in MT_RANKS):,} games in the last {data.get('days', 21)} days.\n\nBest picks\n{_tops}\n\n"
                       f"Which map next? 👇\n\nEvery map by rank: https://brawlzone.net/maps{FOOTER}\n{TAGS} #tierlist",
        'map': SHOWN[0],
    }

if KIND == 'stuck':
    # "Stuck in Ranked?" (2026-12-22). Owner: "do a video that will go viral! like
    # stuck in ranked?! You might be losing the game before it even starts!", and of
    # two or three app videos a week: "please programate that". The film posted by
    # hand that day (ops/stuck, Shade 40% vs Bo 57% on Undermine), made automatic:
    # one Ranked map at Mythic, a pick people make a lot that loses there (the trap)
    # against the panel's own best pick, then the Bubble over the owner's real draft
    # and the Draft reader filling it in (Stuck.tsx; footage in ASSETS/stuck).
    # Two stages, because the best pick is the panel's: STUCK_STAGE=pick chooses the
    # map and the trap into pick.json and stops; brawlzone-viral photographs the
    # panel on that map at Mythic (stuck-shots.mjs: app-mythic.png, panel.json);
    # then STUCK_STAGE=plan does the rest. Exit 6: this map does not work (thin top
    # picks, or lines too long to end before the drop), the job tries another.
    import hashlib, re, subprocess
    import numpy as np
    ST_DUR, ST_FPS = 26.6, 60
    ASSETS = os.environ.get('ASSETS', '.')
    STA = f'{ASSETS}/stuck'
    if not os.path.exists(f'{STA}/ring.json'):
        print(f'no {STA}: the draft footage is missing'); sys.exit(3)

    def st_key(s): return re.sub(r'[^a-z0-9]', '', s.lower())

    def st_trap(m):
        """The pick people make a lot that most surely loses: (50% - win rate) x sqrt(games)."""
        pool = [b for b in (m['ranks'].get('mythic') or {}).get('all', []) if b['battles'] >= 400 and b['wr'] <= 0.44]
        return max(pool, key=lambda b: (0.5 - b['wr']) * math.sqrt(b['battles'])) if pool else None

    if (os.environ.get('STUCK_STAGE') or 'plan') == 'pick':
        _skip = {s for s in os.environ.get('STUCK_SKIP', '').split('|') if s}
        _maps = [m for m in data.get('maps') or [] if mode_key(m['mode']) and m['map'] not in _skip
                 and (m['ranks'].get('mythic') or {}).get('battles', 0) >= 10000 and st_trap(m)]
        _want = os.environ.get('STUCK_MAP', '').strip().lower()
        if _want:
            _maps = [m for m in _maps if m['map'].lower() == _want]
            if not _maps:
                print(f'no Ranked map called {_want} with a clear trap at Mythic'); sys.exit(5)
        if not _maps:
            print('no Ranked map with a clear trap at Mythic'); sys.exit(3)
        _seen = state.get('stuck_maps', [])
        _mt = state.get('maptier_maps', [])[-2:]  # not a map the tier list just showed

        def _order(m):
            k, t = f"{m['mode']}|{m['map']}", st_trap(m)
            return (_seen.count(k), k in _mt, -(0.5 - t['wr']) * math.sqrt(t['battles']))
        _m = min(_maps, key=_order)
        _t = st_trap(_m)
        json.dump({'map': _m['map'], 'raw': _m['mode'], 'mode': MODE_NAME[mode_key(_m['mode'])], 'trap': _t},
                  open(f'{OUT}/pick.json', 'w'), ensure_ascii=False)
        print(f"stuck: {_m['map']}, trap {_t['n']} {_t['wr'] * 100:.1f}% of {_t['battles']}")
        sys.exit(0)

    try:
        ST_PICK, ST_PANEL = json.load(open(f'{OUT}/pick.json')), json.load(open(f'{OUT}/panel.json'))
    except (OSError, ValueError) as e:
        print(f'stuck: run the pick stage and stuck-shots.mjs first ({e})'); sys.exit(1)
    ST_MAP = next((m for m in data.get('maps') or [] if m['map'] == ST_PICK['map'] and m['mode'] == ST_PICK['raw']), None)
    if not ST_MAP:
        print(f"stuck: {ST_PICK['map']} is not in the data"); sys.exit(1)
    ST_MK = mode_key(ST_MAP['mode'])
    _roster = {st_key(b['n']): b for b in (ST_MAP['ranks'].get('mythic') or {}).get('all', [])}
    ST_TRAP = ST_PICK['trap']
    # The best pick is the panel's: its first with enough games behind it, in its top three.
    ST_BEST = ST_ROW = None
    for _i, _r in enumerate(ST_PANEL['rows'][:3]):
        _b = _roster.get(st_key(_r['name']))
        if _b and (_r.get('battles') or 0) >= 600:
            ST_BEST, ST_ROW = {**_b, 'wr': _r['wr'] / 100, 'battles': _r['battles']}, _i
            break
    if not ST_BEST:
        print("stuck: the panel's top picks have too few games on this map"); sys.exit(6)
    ST_TP, ST_BP = round(ST_TRAP['wr'] * 100), round(ST_BEST['wr'] * 100)
    if ST_BP - ST_TP < 10:
        print(f'stuck: only {ST_BP - ST_TP} points apart'); sys.exit(6)

    # The voice: Kokoro as in the Bubble films, a little quicker (the film's 1.2).
    # Every line but two is the same each time, so it comes from the cache.
    TTS_VOICE, TTS_SPEED = os.environ.get('VOICE') or 'af_heart', '1.2'

    def vo_path(text):
        return f"{ASSETS}/vo/{hashlib.sha1(f'kokoro/{TTS_VOICE}/{TTS_SPEED}/{text}'.encode()).hexdigest()[:16]}.wav"

    def synth(texts):
        todo = [(vo_path(t), t) for t in dict.fromkeys(texts) if not os.path.exists(vo_path(t))]
        if todo:
            os.makedirs(f'{ASSETS}/vo', exist_ok=True)
            subprocess.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), 'tts.py'), f'{ASSETS}/kokoro', TTS_VOICE, TTS_SPEED],
                           input=''.join(f'{p}\t{t}\n' for p, t in todo).encode(), check=True, capture_output=True,
                           env={**os.environ, 'PYTHONPATH': f'{ASSETS}/kokoro-py'})

    def voice(text):
        with wave.open(vo_path(text)) as w:
            return w.getnframes() / w.getframerate()

    def st_spans(text, parts):
        """Where each phrase of a line is said (seconds): the cuts at the pauses
        nearest where the phrase lengths put them; by length when that fails."""
        with wave.open(vo_path(text)) as w:
            rate = w.getframerate()
            pcm = np.frombuffer(w.readframes(w.getnframes()), dtype='<i2').astype(np.float32) / 32768
        hop = rate // 100; fr = len(pcm) // hop
        rms = np.sqrt(np.mean(pcm[:fr * hop].reshape(fr, hop) ** 2, axis=1))
        on = rms > max(0.01, float(rms.max()) * 0.06)
        idx = np.nonzero(on)[0]
        first, last = (int(idx[0]), int(idx[-1]) + 1) if len(idx) else (0, fr)
        size = [len(p) for p in parts]; total = sum(size); D = max(1, last - first)
        gaps, i = [], first
        while i < last:
            if on[i]: i += 1; continue
            j = i
            while j < last and not on[j]: j += 1
            if j - i >= 3: gaps.append((i, j))
            i = j
        cuts, prev, acc = [], first, 0
        for n in size[:-1]:
            acc += n; want = first + D * acc / total
            near = [g for g in gaps if g[0] > prev]
            if not near: cuts = None; break
            g = min(near, key=lambda g: abs((g[0] + g[1]) / 2 - want) / D - 0.25 * min(g[1] - g[0], 25) / 25)
            cuts.append(g); prev = g[1]
        if cuts is None or any(not 0.45 < ((b - a) / D) / (n / total) < 2.2
                               for (a, b), n in zip(zip([first] + [c[1] for c in cuts], [c[0] for c in cuts] + [last]), size)):
            out, acc = [], 0
            for n in size:
                out.append(((first + D * acc / total) / 100, (first + D * (acc + n) / total) / 100)); acc += n
            return out
        return [(a / 100, b / 100) for a, b in zip([first] + [c[1] for c in cuts], [c[0] for c in cuts] + [last])]

    _ONES = ('zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen '
             'sixteen seventeen eighteen nineteen').split()
    _TENS = 'twenty thirty forty fifty sixty seventy eighty ninety'.split()

    def st_words(n):
        return _ONES[n] if n < 20 else _TENS[n // 10 - 2] + ('' if n % 10 == 0 else '-' + _ONES[n % 10])

    _SAID = {'MR. P': 'Mister P', '8-BIT': 'Eight Bit', 'R-T': 'R T', 'LARRY & LAWRIE': 'Larry and Lawrie', 'JAE-YONG': 'Jae Yong'}
    _SHOWN_AS = {'MR. P': 'Mr. P', '8-BIT': '8-Bit', 'R-T': 'R-T', 'JAE-YONG': 'Jae-Yong'}

    def st_said(n): return _SAID.get(n.upper(), ' '.join(w.capitalize() for w in n.split(' ')))

    def st_name(n): return _SHOWN_AS.get(n.upper(), nice(n))

    ST_FIXED = ['Stuck in Ranked?', 'You might be losing the game, before it even starts.', 'Same map. Same rank. Just a different pick.',
                'Brawl Zone Bubble shows the best picks for your rank, right on top of your game.',
                "Supporters don't even tap. It reads your draft, and fills it in.", "Stop losing in the draft. It's free on Google Play."]
    _l3 = [f"On {ST_MAP['map']}, at Mythic,", f"{st_said(ST_TRAP['n'])} wins", f'{st_words(ST_TP)} percent', 'of games.']
    _l3s = _l3[:2] + [f'{st_words(ST_TP)} percent.']
    ST_L4P = [f"{st_said(ST_BEST['n'])} wins", f'{st_words(ST_BP)}.']
    synth(ST_FIXED + [' '.join(_l3), ' '.join(_l3s), ' '.join(ST_L4P)])
    # Fixed moments: the film's cuts and the drop (11.2 s) do not move. The two
    # lines in between start as early as the film had them and end before the drop.
    _d5 = voice(ST_FIXED[2])
    for ST_L3P in (_l3, _l3s):
        _d3, _d4 = voice(' '.join(ST_L3P)), voice(' '.join(ST_L4P))
        ST_A4 = round(max(7.0, 3.7 + _d3 + 0.12), 3)
        ST_A5 = round(max(8.55, ST_A4 + _d4 + 0.15), 3)
        if ST_A5 + _d5 <= 11.1: break
    else:
        print('stuck: the lines are too long to end before the drop'); sys.exit(6)
    ST_VO = [(0.10, ST_FIXED[0]), (1.00, ST_FIXED[1]), (3.70, ' '.join(ST_L3P)), (ST_A4, ' '.join(ST_L4P)),
             (ST_A5, ST_FIXED[2]), (11.45, ST_FIXED[3]), (16.40, ST_FIXED[4]), (22.45, ST_FIXED[5])]
    _s3, _s4 = st_spans(' '.join(ST_L3P), ST_L3P), st_spans(' '.join(ST_L4P), ST_L4P)
    _on = f"On {ST_MAP['map']}, "
    ST_T = {'l3': 3.7, 'mythic': round(3.7 + _s3[0][0] + (_s3[0][1] - _s3[0][0]) * len(_on) / len(ST_L3P[0]), 3),
            'trap': round(3.7 + _s3[1][0], 3), 'trapNum': round(3.7 + _s3[2][0], 3),
            'of': round(3.7 + _s3[3][0] - 0.05, 3) if len(ST_L3P) == 4 else None,
            'l4': ST_A4, 'best': round(ST_A4 + _s4[0][0] + 0.02, 3), 'bestNum': round(ST_A4 + _s4[1][0], 3), 'l5': ST_A5}
    SHOWN = [f"{ST_MAP['mode']}|{ST_MAP['map']}"]
    tl.add(1, 'st_film')
    _tn, _bn = st_name(ST_TRAP['n']), ST_PANEL['rows'][ST_ROW]['name']
    _loc = ST_MAP.get('names') or {}
    _mn = lambda lang: _loc.get(lang) or ST_MAP['map']
    META = {
        'title': f"Stuck in Ranked? {_tn} only wins {ST_TP}% on {ST_MAP['map']} 😳 #Shorts",
        'titles': {'pt-BR': f"Travado na ranqueada? {_tn} só vence {ST_TP}% em {_mn('pt')} 😳 #Shorts",
                   'es-419': f"¿Estancado en Competitivo? {_tn} solo gana el {ST_TP}% en {_mn('es')} 😳 #Shorts",
                   **more_titles(de=f"Steckst du in der Rangliste fest? {_tn} gewinnt nur {ST_TP}% auf {_mn('de')} 😳 #Shorts",
                                 tr=f"Dereceli'de takıldın mı? {_tn}, {_mn('tr')} haritasında sadece %{ST_TP} kazanıyor 😳 #Shorts",
                                 fr=f"Bloqué en Classé ? {_tn} ne gagne que {ST_TP} % sur {ST_MAP['map']} 😳 #Shorts")},
        'description': f"Same map, same rank, different pick. On {ST_MAP['map']} ({MODE_NAME[ST_MK].title()}) in Mythic, {_tn} wins "
                       f"{ST_TP}% of {ST_TRAP['battles']:,} games and {_bn} wins {ST_BP}% of {ST_BEST['battles']:,} (Ranked, last "
                       f"{data.get('days', 21)} days). The draft can lose the game before it starts.\n\n"
                       "BrawlZone Bubble shows the best picks for your map at your rank, right over the game. For Supporters, the "
                       "Draft reader (beta) reads the draft and fills in the bans and picks by itself. Free on Google Play, search "
                       "\"BrawlZone Bubble\".\n\nhttps://play.google.com/store/apps/details?id=net.brawlzone.bubble"
                       f"{FOOTER}\n{TAGS}",
        # brawlzone-viral keeps it in state.json (stuck_maps) once posted, and
        # takes the cover from the hook, the first frame people see.
        'stuck': SHOWN[0],
        'cover': 0.4,
    }

if KIND == 'higherlower':
    _pool = popular([b for b in data['all'] if b.get('wr') and b.get('use') and (b.get('battles') or 0) >= 5000], 0.35)
    _last = set(state.get('last_shown', {}).get(KIND, []))
    HL_LEVELS = ['EASY', 'EASY', 'MEDIUM', 'HARD', 'HARD', 'EXPERT']
    _gaps = [0.05, 0.035, 0.025, 0.017, 0.011, 0.006]
    _mid = sorted(_pool, key=lambda b: b['wr'])
    _start = [b for b in _mid[len(_mid) // 3: 2 * len(_mid) // 3] if str(b['id']) not in _last] or _mid
    HL = [rnd.choice(_start)]
    for g in _gaps:
        cur, up = HL[-1], rnd.random() < 0.5
        cands = [b for b in _pool if b not in HL and abs(b['wr'] - cur['wr']) >= 0.004]
        if not cands:
            print('not enough brawlers for higher or lower'); sys.exit(3)
        HL.append(min(cands, key=lambda b: abs(abs(b['wr'] - cur['wr']) - g) + (0.012 if (b['wr'] > cur['wr']) != up else 0)
                      + (0.006 if str(b['id']) in _last else 0)))
    SHOWN = [str(b['id']) for b in HL]
    tl.add(3, 'hl_intro')
    for i in range(6):
        tl.add(6, 'hl_round', i=i, a=HL[i], b=HL[i + 1], lvl=HL_LEVELS[i], up=HL[i + 1]['wr'] > HL[i]['wr'])
    tl.add(4, 'hl_score')
    tl.add(5, 'hl_outro')
    META = {
        'title': 'HIGHER or LOWER: Brawl Stars win rate edition 🤔 Only real fans get 6/6 #Shorts',
        'titles': {'pt-BR': 'MAIOR ou MENOR: taxa de vitória do Brawl Stars 🤔 Só fã de verdade acerta 6/6 #Shorts',
                   'es-419': 'MAYOR o MENOR: tasa de victoria de Brawl Stars 🤔 Solo los fans sacan 6/6 #Shorts',
                   **more_titles(id='LEBIH TINGGI atau LEBIH RENDAH: win rate Brawl Stars 🤔 #Shorts',
                                 de='HÖHER oder TIEFER: Brawl Stars Winrate 🤔 Nur echte Fans schaffen 6/6 #Shorts',
                                 tr='YÜKSEK mi DÜŞÜK mü: Brawl Stars kazanma oranı 🤔 #Shorts',
                                 pl='WYŻEJ czy NIŻEJ: win rate w Brawl Stars 🤔 #Shorts')},
        'description': "Higher or lower: does the next brawler win more or less in Ranked? Six rounds, harder each time, "
                       f"from this week's Ranked games {RANKS}. Comment your score 👇\n\n"
                       f'Every win rate: https://brawlzone.net/tier-list/ranked{FOOTER}\n{TAGS} #higherorlower #quiz',
    }

if KIND == 'hiddenop':
    _a = [b for b in data['all'] if b.get('wr') and b.get('use') and b.get('tier')]
    HO_TOTAL = len(_a)
    HO_USE = {b['id']: i + 1 for i, b in enumerate(sorted(_a, key=lambda b: -b['use']))}
    HO_WR = {b['id']: i + 1 for i, b in enumerate(sorted(_a, key=lambda b: -b['wr']))}
    _last = set(state.get('last_shown', {}).get(KIND, []))
    _hidden = [b for b in sorted(_a, key=lambda b: -b['wr'])
               if HO_USE[b['id']] > HO_TOTAL * 0.6 and b['wr'] > 0.515 and (b.get('battles') or 0) >= 3000 and str(b['id']) not in _last]
    if len(_hidden) < 3:
        print('no hidden pick this week'); sys.exit(3)
    HERO, HO_MORE = _hidden[0], _hidden[1:3]
    SHOWN = [str(HERO['id'])]
    tl.add(5, 'ho_intro')
    tl.add(3, 'ho_clue', n=1, label='PICK RATE', value=f"#{HO_USE[HERO['id']]} OF {HO_TOTAL}", sub='ALMOST NOBODY PICKS IT', col='#ff5a6e')
    tl.add(3, 'ho_clue', n=2, label='WIN RATE', value=wr1(HERO), sub=f"#{HO_WR[HERO['id']]} OF {HO_TOTAL} IN RANKED", col='#7cff8a')
    tl.add(3, 'ho_clue', n=3, label='CLASS', value=(HERO.get('cls') or 'BRAWLER').upper(), sub='GUESS WHO?', col='#ffd23f')
    tl.add(5, 'ho_reveal')
    tl.add(5, 'ho_more')
    tl.add(7, 'ho_outro')
    _n = nice(HERO['n'])
    META = {
        'title': 'The most UNDERRATED brawler in Ranked right now 🤫 #Shorts',
        'titles': {'pt-BR': 'O brawler mais SUBESTIMADO do Ranqueado agora 🤫 #Shorts',
                   'es-419': 'El brawler más INFRAVALORADO de Competitivo ahora 🤫 #Shorts',
                   **more_titles(id='Brawler paling DIREMEHKAN di Ranked sekarang 🤫 #Shorts',
                                 de='Der UNTERSCHÄTZTESTE Brawler in Ranked gerade 🤫 #Shorts',
                                 tr="Şu an Aşamalı'nın en HAFİFE ALINAN brawlerı 🤫 #Shorts",
                                 pl='Najbardziej NIEDOCENIANY brawler w Rankedzie 🤫 #Shorts')},
        'description': f"{_n} wins {wr1(HERO)} of its Ranked games (#{HO_WR[HERO['id']]} of {HO_TOTAL}) but is only "
                       f"#{HO_USE[HERO['id']]} of {HO_TOTAL} in picks, {RANKS} this week. Also hiding: "
                       f"{', '.join(nice(b['n']) + ' ' + wr1(b) for b in HO_MORE)}. Who's your hidden pick? 👇\n\n"
                       f'The hidden meta: https://brawlzone.net/hidden-meta{FOOTER}\n{TAGS} #underrated',
    }

if KIND == 'wrrace':
    _T = data.get('trends') or {}
    RC_DAYS = sorted({d for s in _T.values() for d, _ in s})[-14:]
    _names = {str(b['id']): b for b in data['all'] if (b.get('battles') or 0) >= 3000}
    RC_SERIES = {}
    for bid, s in _T.items():
        if bid not in _names: continue
        m, row, last = dict(s), [], None
        for d in RC_DAYS:
            last = m.get(d, last); row.append(last)
        if all(v is not None for v in row): RC_SERIES[bid] = row
    if len(RC_DAYS) < 7 or len(RC_SERIES) < 20:
        print('not enough daily win rates for a race'); sys.exit(3)
    _tops = [sorted(RC_SERIES, key=lambda k: -RC_SERIES[k][i])[:10] for i in range(len(RC_DAYS))]
    RC_IDS = sorted({k for t in _tops for k in t})
    _leaders = [t[0] for t in _tops]
    _streak = 1
    while _streak < len(_leaders) and _leaders[-1 - _streak] == _leaders[-1]: _streak += 1
    RC_NOW = _names[_leaders[-1]]
    RC_STREAK = _streak
    _ss = data.get('seasonStart') or {}
    RC_RESET = _ss.get('startedOn') if _ss.get('startedOn') in RC_DAYS[1:] else None
    tl.add(4, 'r_intro')
    tl.add(len(RC_DAYS) * 3, 'r_race')
    tl.add(6, 'r_final', b=RC_NOW)
    tl.add(7, 'r_outro')
    _n = nice(RC_NOW['n'])
    META = {
        'title': f'Who ruled Ranked the last 2 weeks? 🏁 Win rate race #Shorts',
        'titles': {'pt-BR': 'Quem dominou o Ranqueado nas últimas 2 semanas? 🏁 #Shorts',
                   'es-419': '¿Quién dominó Competitivo las últimas 2 semanas? 🏁 #Shorts',
                   **more_titles(id='Siapa yang menguasai Ranked 2 minggu terakhir? 🏁 #Shorts',
                                 de='Wer hat Ranked die letzten 2 Wochen dominiert? 🏁 #Shorts',
                                 tr="Son 2 haftada Aşamalı'ya kim hükmetti? 🏁 #Shorts",
                                 pl='Kto rządził w Rankedzie przez ostatnie 2 tygodnie? 🏁 #Shorts')},
        'description': f"The 10 best win rates in Ranked, day by day for two weeks, {RANKS}. {_n} is #1 "
                       f"{'for ' + str(RC_STREAK) + ' days straight' if RC_STREAK >= 4 else 'right now'}. Who catches up next? 👇\n\n"
                       f'Live tier list: https://brawlzone.net/tier-list/ranked{FOOTER}\n{TAGS} #barchartrace',
    }

if KIND == 'pickrow':
    _a = [b for b in data['all'] if b.get('wr') and b.get('use') and b.get('cls') and (b.get('battles') or 0) >= 4000]
    _sets = [('Tank', 'Damage Dealer', 'Support'), ('Assassin', 'Marksman', 'Controller'),
             ('Tank', 'Artillery', 'Assassin'), ('Damage Dealer', 'Controller', 'Support')]
    PR_ROWS = []
    for cls in _sets[(episode(KIND) - 1) % len(_sets)]:
        group = sorted(popular([b for b in _a if b['cls'] == cls], 0.4), key=lambda b: -b['wr'])
        if len(group) < 3:
            print(f'not enough {cls} brawlers'); sys.exit(3)
        trio = [group[0], group[len(group) // 2], group[-1]]
        show = trio[:]; rnd.shuffle(show)
        PR_ROWS.append({'cls': cls, 'items': show, 'best': trio[0], 'worst': trio[-1]})
    SHOWN = [str(b['id']) for r in PR_ROWS for b in r['items']]
    tl.add(3, 'pr_intro')
    tl.add(6, 'pr_board')
    for i in range(3): tl.add(3, 'pr_row', i=i)
    tl.add(4, 'pr_best')
    tl.add(3, 'pr_worst')
    tl.add(5, 'pr_outro')
    _best = [r['best'] for r in PR_ROWS]
    META = {
        'title': "Pick ONE from each row 👇 we'll rate your team #Shorts",
        'titles': {'pt-BR': 'Escolha UM de cada linha 👇 a gente avalia seu time #Shorts',
                   'es-419': 'Elige UNO de cada fila 👇 calificamos tu equipo #Shorts',
                   **more_titles(id='Pilih SATU dari tiap baris 👇 kami nilai tim kamu #Shorts',
                                 de='Wähle EINEN aus jeder Reihe 👇 wir bewerten dein Team #Shorts',
                                 tr='Her sıradan BİR tane seç 👇 takımını puanlayalım #Shorts',
                                 pl='Wybierz JEDNEGO z każdego rzędu 👇 ocenimy twoją drużynę #Shorts')},
        'description': f"Pick one brawler from each row, then see how each one really does in Ranked this week, {RANKS}. "
                       f"The best team: {', '.join(nice(b['n']) + ' ' + wr1(b) for b in _best)}. Comment your team 👇\n\n"
                       f'Every brawler, every rank: https://brawlzone.net/tier-list/ranked{FOOTER}\n{TAGS} #pickone',
    }


# --plan <dir> (2026-11-13): the same video as data for deploy/motion, the
# Remotion renderer that draws the formats it knows instead of the frames
# below (owner: "the design is still the same... make them way better").
# Everything that decides what a video says stays here: the picks, the
# levels, the clues, the timeline in beats. What gets written: <dir>/plan.json
# and the pictures it names under <dir>/public (brawler art and faces, each
# quiz clue already pixelated, shadowed or with its zoom window), so the two
# render paths can never disagree on content.
PLAN_KINDS = ('quiz', 'shadowquiz', 'zoomquiz', 'skinquiz', 'iconquiz', 'everyrank', 'classrank', 'seasonclimb',
              'modes', 'ranks', 'stop', 'giveaway', 'drops', 'wrapped', 'roastmains',
              'daily', 'broken', 'newbrawler', 'whatsnew', 'newseason', 'bubblepromo', 'appfilm', 'appnew',
              'ranktier', 'higherlower', 'hiddenop', 'wrrace', 'pickrow', 'gwdraw', 'worlds', 'numbers', 'maptier', 'stuck')


# The ending's reason to visit (2026-11-19, owner approved: ~30k Shorts views
# a week sent ~10 visits while every ending typed a bare "brawlzone.net").
# A different hook each day, each with its own page, so Umami shows which one
# brings people. Formats with a reason of their own keep theirs: the daily's
# answer, giveaway, drops, newbrawler, roastmains, wrapped.
# 2026-11-25, owner: the roast ending sent about three people a day to /roast,
# while /rewards gets 50 to 110 a day, so rewards took its place.
HOOKS = [{'lead': 'FREE REWARDS EVERY DAY', 'url': 'brawlzone.net/rewards'},
         {'lead': 'SEE WHAT YOUR ACCOUNT IS WORTH', 'url': 'brawlzone.net/account-value'}]
# 2026-12-02, owner ("add them all"): the Shorts made from Ranked lists also
# end on the Bubble app every third day, since it shows those lists mid-draft.
# /bubble is its page, so Umami counts it like the other two.
APP_HOOK = {'lead': 'FREE APP: TIER LIST MID-DRAFT', 'url': 'brawlzone.net/bubble'}
APP_HOOK_KINDS = ('everyrank', 'classrank', 'seasonclimb', 'ranktier', 'higherlower', 'hiddenop', 'wrrace', 'pickrow')
# The lists built from every rank's Ranked games, labelled so (2026-11-23).
ALL_RANK_KINDS = ('everyrank', 'classrank', 'seasonclimb', 'newseason', 'modes', 'stop', 'broken',
                  'higherlower', 'hiddenop', 'wrrace', 'pickrow')
HOOK_KINDS = ('quiz', 'shadowquiz', 'zoomquiz', 'skinquiz', 'iconquiz', 'everyrank', 'classrank', 'seasonclimb', 'newseason',
              'modes', 'ranks', 'stop', 'broken', 'whatsnew', 'ranktier', 'higherlower', 'hiddenop', 'wrrace', 'pickrow', 'worlds')


def export_plan(out):
    A = f'{out}/public'
    for d in ('b', 'c'):
        os.makedirs(f'{A}/{d}', exist_ok=True)

    def save(img, rel):
        if not os.path.exists(f'{A}/{rel}'):
            img.save(f'{A}/{rel}')
        return rel

    def bz(b, full=False, face=True):
        o = {'id': str(b['id']), 'name': nice(b['n']).upper(), 'tier': b.get('tier'), 'wr': b.get('wr'),
             'use': b.get('use'), 'cls': b.get('cls'), 'rar': b.get('rar')}
        if b.get('skin'): o['skin'] = b['skin']
        if b.get('ability'): o['ability'] = {'kind': b['ability']['kind'], 'label': ICON_LABEL[b['ability']['kind']],
                                             'name': (b['ability'].get('name') or '').upper()}
        if face and not str(b['id']).startswith('skin_'):
            o['face'] = save(load_face(b).resize((256, 256), Image.LANCZOS), f"b/{b['id']}-face.png")
        if full:
            o['art'] = save(art(b, 1000, 1000), f"b/{b['id']}-art.png")
        return o

    def conv(v):  # anything else a segment carries: brawlers with their art
        if isinstance(v, dict) and 'n' in v and 'id' in v: return bz(v, full=True)
        if isinstance(v, (list, tuple)): return [conv(x) for x in v]
        return v if isinstance(v, (str, int, float, bool)) or v is None else str(v)

    def hexc(c): return '#%02x%02x%02x' % tuple(c[:3])

    segs = []
    for s in tl.segments:
        k = s['kind']; o = {'kind': k, 'start': s['start'], 'len': s['len']}
        if k == 'q_intro':
            o.update(n=s['n'], style=s.get('style'),
                     faces=[save(shadow_face(b), f"c/decoy-{b['id']}.png") for b in s['faces']])
        elif k == 'q':
            b, i, clue, lvl = s['b'], s['i'], s['clue'], s['lvl']
            a = art(b, 820)
            o.update(i=i, lvl=lvl, clue=clue, style=s.get('style'), b=bz(b, full=True, face=False))
            label = CLUES.get(clue, 'WHO IS THIS?')
            if s.get('style') == 'skin': label = CLUES['skin']
            if clue == 'skin':
                o['img'] = [save(fit_in(a, 780), f'c/{i}-skin.png')]
            elif clue == 'pixel':
                o['img'] = [save(pixelated(fit_in(a, 790), PIXEL_STEPS[lvl][st]), f'c/{i}-px{st}.png') for st in range(4)]
            elif clue == 'shadow':
                o['img'] = [save(fit_in(partial_shadow(b, a, lvl), 800), f'c/{i}-shadow.png')]
            elif clue == 'icon':
                ab = b['ability']; icon = ability_icon(ab)
                o['img'] = ([save(pixelated(icon, ICON_PIXELS[st]), f'c/{i}-icon{st}.png') for st in range(4)]
                            if b.get('pixelate') else [save(icon, f'c/{i}-icon.png')])
                label = f"WHOSE {ICON_LABEL[ab['kind']]}?"
                o['tab'] = {'label': ICON_LABEL[ab['kind']], 'color': '#%02x%02x%02x' % ICON_COL[ab['kind']]}
            else:  # zoom: the big render and where to look; the pull-back is animated there
                m = art(b, 900); cx, cy = zoom_center(b, m, lvl)
                hi = art(b, 900 * HI_ZOOM, 900 * HI_ZOOM); kk = hi.width / m.width
                o['zoom'] = {'img': save(hi, f'c/{i}-zoom.png'), 'w': hi.width, 'h': hi.height, 'cx': cx * kk, 'cy': cy * kk,
                             's0': 760 * kk, 'from': ZOOM_FROM[lvl], 'pull': ZOOM_PULL}
            o['label'] = label
        elif k == 'q_outro':
            o.update(n=s['n'], picks=[bz(b) for b in s['picks']])
        elif k in ('c_slam',):
            o.update(tier=s['tier'], label=s.get('label'))
        elif k in ('c_page', 'c_rows'):
            o.update(tier=s.get('tier'), label=s.get('label'), items=[{'rank': r, **bz(b)} for r, b in s['items']])
        elif k in ('c_big', 'c_one', 'c_tease'):
            b = s['b']; o.update(rank=s.get('rank', 1), heavy=bool(s.get('heavy')), b=bz(b, full=True))
            if s.get('was'): o['was'] = s['was']  # newseason: the old season's rank
            if k == 'c_tease':
                o['sil'] = save(silhouette(art(b, 900, 1000), (255, 200, 60)), f"c/tease-{b['id']}.png")
        elif k == 'd_intro' and KIND == 'daily':  # (drops has a d_intro of its own)
            o.update(n=N)
        elif k in ('b_up', 'b_down') and KIND == 'broken':  # a brawler, its win-rate change and last week's tier
            r = s['r']
            o.update(rank=s.get('rank'), r={**bz(r, full=True), 'was': r['was'], 'd': r['d']})
            if k == 'b_down':
                o['r']['grey'] = save(grey(art(r, 1000, 1000)), f"b/{r['id']}-grey.png")
        elif k == 'n_maps' and KIND == 'newbrawler':
            o['maps'] = [{'map': m['map'].upper(), 'mode': mode_label(m['mode']), 'wr': m['wr'], 'base': m['base'],
                          'icon': mode_icon(m['mode'], A) if m['mode'] in MODE_COL else None} for m in s['maps']]
        elif k == 'n_build' and KIND == 'newbrawler':
            o['build'] = [{'kind': kk, 'name': b['name'].upper(), 'share': b['share'],
                           'icon': save(ICONS[kk], f'c/{kk}.png') if ICONS.get(kk) is not None else None} for kk, b in s['build']]
        elif k == 'w_intro' and KIND == 'whatsnew':  # (wrapped's scenes are w_ too)
            o['sils'] = [save(silhouette(art(b, 520, 420), (255, 255, 255)), f"c/sil-{b['id']}.png")
                         for b in [b for b in NEWEST if has_model(b)][:3]]
        elif k == 'w_part' and KIND == 'whatsnew':
            o.update(label=s['label'], col=hexc(s['col']))
        elif k == 'w_brawler' and KIND == 'whatsnew':
            b = s['b']; tier = b.get('tier') or b.get('trophyTier')
            word, vcol = VERDICT[tier] if tier else ('BRAND NEW!', (255, 60, 100))
            line = (f"#{RANK[b['id']]} OF {len(RANK)} IN RANKED" if b.get('tier') and b['id'] in RANK
                    else 'IN TROPHY GAMES' if tier else 'TOO NEW FOR RANKED')
            o.update(b={**bz(b, full=True), 'tier': tier}, line=line, verdict=word, vcol=hexc(vcol), party=not tier or tier in 'SA')
        elif k == 'w_buffie' and KIND == 'whatsnew':
            b = s['b']
            o.update(b={**bz(b, full=True), 'tier': b.get('tier') or b.get('trophyTier')},
                     icons={kk: save(im.resize((250, 250), Image.LANCZOS), f"c/buffie-{b['id']}-{kk}.png") for kk, im in s['icons'].items()},
                     labels=BUFFIE_LABEL, colors={kk: hexc(c) for kk, c in BUFFIE_COL.items()})
        elif k == 'w_outro' and KIND == 'whatsnew':
            o['faces'] = [save(load_face(b).resize((256, 256), Image.LANCZOS), f"b/{b['id']}-face.png")
                          for b in list(NEWEST) + [b for b, _ in BUFFIES]]
        elif KIND in ('worlds', 'numbers'):
            def wconv(v, big=False):
                if isinstance(v, dict) and 'n' in v and 'id' in v: return bz({'n': v['n'], 'id': v['id']}, full=big)
                if isinstance(v, dict): return {kk: wconv(x, big) for kk, x in v.items()}
                if isinstance(v, (list, tuple)): return [wconv(x, big) for x in v]
                return v
            o.update({kk: wconv(v, k == 'wf_hero') for kk, v in s.items() if kk not in ('kind', 'start', 'len', 'modeKey')})
            if s.get('modeKey'): o['icon'] = mode_icon(s['modeKey'], A)
        elif KIND in ('bubblepromo', 'appfilm', 'appnew'):
            o.update(vo={kk: v for kk, v in s['vo'].items() if kk != 'path'}, hits=s.get('hits', []), num=s.get('num', 0))
        elif k not in ('q_intro', 'q', 'q_outro', 'c_intro', 'c_outro'):
            o.update({kk: conv(v) for kk, v in s.items() if kk not in ('kind', 'start', 'len')})
        segs.append(o)
    plan = {'kind': KIND, 'fps': FPS, 'step': tl.step, 'beats': tl.beats, 'duration': round(tl.dur, 3), 'period': P,
            'track': os.environ.get('TRACK') or 'fontana', 'episode': episode(KIND), 'segments': segs,
            'title': META.get('title')}
    if KIND == 'newseason':
        plan.update(games=SS.get('games'), day=SS.get('day'))
    if KIND in ('everyrank', 'classrank', 'seasonclimb', 'newseason'):
        plan.update(word=WORD, bestLine=BEST_LINE, season=data.get('season'), count=NB,
                    wall=[save(load_face(b).resize((200, 200), Image.LANCZOS), f"b/{b['id']}-face.png") for b in ranked])
    if KIND == 'modes':
        plan['modes'] = {mk: {'name': MODE_NAME[mk], 'color': hexc(MODE_COL[mk]), 'icon': mode_icon(mk, A)} for mk in MODE_COL}
    if KIND == 'ranks':
        plan.update(low=hexc(LOWC), leg=hexc(LEGC))
    if KIND == 'higherlower':
        plan['leagues'] = [save(Image.open(f"{os.environ.get('ASSETS', '.')}/ranked/league-{n}.png").convert('RGBA'), f'c/league-{n}.png')
                           for n in RR_LEAGUES if os.path.exists(f"{os.environ.get('ASSETS', '.')}/ranked/league-{n}.png")]
    if KIND == 'ranktier':
        plan.update(word=RT_WORD, tag=RT_TAG, games=RT_GAMES, season=data.get('season'), total=len(RT_ROSTER),
                    rows=[{'tier': t, 'items': [dict(bz(b), **({'dir': RT_TREND[str(b['id'])]} if str(b['id']) in RT_TREND else {})) for b in bs]}
                          for t, bs in RT_ROWS],
                    big=[save(Image.open(f"{os.environ.get('ASSETS', '.')}/ranked/league-{n}.png").convert('RGBA'), f'c/league-{n}.png')
                         for n in RT_BADGES if os.path.exists(f"{os.environ.get('ASSETS', '.')}/ranked/league-{n}.png")])
    if KIND == 'maptier':
        import sfx
        ranked_dir = f"{os.environ.get('ASSETS', '.')}/ranked"
        plan.update(
            map={'name': MT_PLACE, 'mode': MODE_NAME[MT_MODE], 'color': hexc(MODE_COL[MT_MODE]), 'icon': mode_icon(MT_MODE, A),
                 'img': map_picture(MT.get('eventId'), A)},
            ranks=[{'word': r['word'], 'tag': r['tag'], 'games': r['games'],
                    'badges': [save(Image.open(f'{ranked_dir}/league-{n}.png').convert('RGBA'), f'c/league-{n}.png')
                               for n in r['badges'] if os.path.exists(f'{ranked_dir}/league-{n}.png')],
                    'rows': [{'tier': t, 'items': [bz(b) for b in bs]} for t, bs in r['rows']]} for r in MT_RANKS],
            diff=[{**bz(by_id[i]), 'tiers': _letters(i), 'up': _move[i] > 0} for i in MT_DIFF],
            hook={'lead': 'EVERY MAP, EVERY RANK', 'url': 'brawlzone.net/maps'})
        cues = []
        for g in tl.segments:
            t0, k = g['start'] * tl.step, g['kind']
            if t0: cues.append((max(0, t0 - .16), 'whoosh', .6))
            if k == 'mt_intro': cues += [(t0 + (1.6 + i * .5) * tl.step, 'pop', .7) for i in range(3)]
            elif k == 'mt_board':
                n = len(MT_RANKS[g['r']]['rows'])
                cues += [(t0 + .25 * tl.step, 'impact', .9)] + [(t0 + at * tl.step, 'pop', .6) for at in MT_ROWS_AT[:n]]
            elif k == 'mt_safe': cues += [(t0 + .5 * tl.step, 'impact', .8)] + [(t0 + (2 + i * .7) * tl.step, 'ding', .6) for i in range(3)]
            elif k == 'mt_diff': cues += [(t0 + (1.6 + i * .8) * tl.step, 'pop', .6) for i in range(len(MT_DIFF))]
            # The same moments as BubbleEnd.tsx, as shares of the scene.
            elif k == 'app_draft':
                ln = g['len'] * tl.step
                cues += [(t0 + .2 * ln, 'tap', .9), (t0 + .22 * ln, 'impact', .8), (t0 + .25 * ln, 'whoosh', .7)] + [(t0 + b * ln, 'pop', .8) for b in (.55, .78)]
            elif k == 'app_get':
                ln = g['len'] * tl.step
                cues += [(t0 + .01 * ln, 'impact', .9), (t0 + .2 * ln, 'ding', .8), (t0 + .38 * ln, 'pop', .6), (t0 + .45 * ln, 'pop', .6)]
        if APP_END:
            plan['app'] = {'map': MT['map'], 'mode': MODE_NAME[MT_MODE], 'shots': [
                {'img': f"app/{r['key']}.png", 'rank': r['key'], 'word': r['word'], 'badge': plan['ranks'][i]['badges'][0], 'color': c}
                for (i, r), c in zip(enumerate(MT_RANKS), ('#ff8a2a', '#ff4a62', '#b45cff'))]}
        plan['rowsAt'] = MT_ROWS_AT
        sfx.track(cues, tl.dur, f'{out}/sfx.wav')
    if KIND == 'stuck':
        # The film's footage and art as they are (ASSETS/stuck), the panel as
        # photographed, the two brawlers, then the voice and the sounds.
        import shutil, numpy as np, sfx
        for d in ('g', 'p', 'game', 'grain', 'amb', 'art', 'ui'):
            shutil.copytree(f'{STA}/{d}', f'{A}/{d}', dirs_exist_ok=True)
        shot = Image.open(f'{out}/app-mythic.png').convert('RGB')
        shot.save(f'{A}/c/app-mythic.jpg', quality=92)
        sc = shot.width / ST_PANEL['w']  # stuck-shots.mjs gives the boxes at the page's width
        league = f'{ASSETS}/ranked/league-mythic.png'
        plan.update(duration=ST_DUR, fps=ST_FPS, ring=json.load(open(f'{STA}/ring.json')), st={
            'map': ST_MAP['map'].upper(), 'mapName': ST_MAP['map'], 'days': data.get('days', 21), 'mode': MODE_NAME[ST_MK], 'color': hexc(MODE_COL[ST_MK]),
            'mapImg': map_picture(ST_MAP.get('eventId'), A), 'modeIcon': mode_icon(ST_MK, A),
            'league': save(Image.open(league).convert('RGBA'), 'c/league-mythic.png') if os.path.exists(league) else None,
            'trap': {**bz(ST_TRAP), 'pct': f'{ST_TP}%', 'games': f"{ST_TRAP['battles']:,} games"},
            'best': {**bz(ST_BEST), 'pct': f'{ST_BP}%', 'games': f"{ST_BEST['battles']:,} games"},
            'panel': {'img': 'c/app-mythic.jpg', 'w': shot.width, 'h': shot.height, 'tag': 'BEST PICK' if ST_ROW == 0 else 'TOP PICK',
                      'box': {k: round(v * sc, 1) for k, v in ST_PANEL['rows'][ST_ROW]['box'].items()}},
            't': ST_T})
        with wave.open(vo_path(ST_VO[0][1])) as w:
            VR = w.getframerate()
        vo = np.zeros(int(ST_DUR * VR), dtype=np.int16)
        for at, text in ST_VO:
            with wave.open(vo_path(text)) as w:
                pcm = np.frombuffer(w.readframes(w.getnframes()), dtype='<i2')
            i = int(at * VR); vo[i:i + len(pcm)] = pcm[:max(0, len(vo) - i)]
        with wave.open(f'{out}/voice.wav', 'wb') as w:
            w.setnchannels(1); w.setsampwidth(2); w.setframerate(VR); w.writeframes(vo.tobytes())
        T, DROP = ST_T, 11.2
        beat = lambda k: DROP + k * 60 / 174  # Drum Or Bass, 174 bpm, its drop on the tap
        cues = [(0.0, 'impact', 1.0), (0.12, 'whoosh', .35), (1.06, 'tap', .3), (2.355, 'impact', .6),
                (3.6, 'whoosh', .5), (3.8, 'pop', .45), (T['mythic'] + .05, 'pop', .4),
                (T['trapNum'] - .3, 'whoosh', .5), (T['trapNum'], 'impact', .8), (T['trapNum'], 'buzz', .45),
                (T['l4'] - .02, 'whoosh', .45), (T['bestNum'], 'ding', .7), (T['bestNum'], 'pop', .4),
                (T['l5'] + .055, 'tap', .45), (T['l5'] + .715, 'tap', .45), (T['l5'] + 1.54, 'impact', .5),
                (9.55, 'riser', .7), (DROP, 'impact', 1.0), (DROP, 'tap', .7), (DROP + .06, 'whoosh', .55),
                (12.85, 'whoosh', .35), (13.15, 'pop', .55), (14.05, 'whoosh', .5), (14.3, 'chime', .4),
                (16.3, 'impact', .55), (16.43, 'chime', .55)]
        for i, k in enumerate((19, 21, 23, 25, 27, 29, 31)):  # the reader's reads, on the beat
            cues += [(beat(k) - .22, 'whoosh', .25), (beat(k), 'ding', .45 if i % 2 else .55), (beat(k), 'pop', .3)]
        cues += [(22.3, 'whoosh', .5), (22.45, 'impact', .9), (22.45, 'chime', .6), (23.85, 'pop', .6)]
        # Half: the job lays them at 0.9 over the music at 0.55, the film had them lower.
        sfx.track(sorted((t, n, v * 0.5) for t, n, v in cues), ST_DUR, f'{out}/sfx.wav')
    if KIND == 'hiddenop':
        plan.update(total=HO_TOTAL, hero={**bz(HERO, full=True), 'useRank': HO_USE[HERO['id']], 'wrRank': HO_WR[HERO['id']],
                                          'cls': (HERO.get('cls') or '').upper(),
                                          'sil': save(silhouette(art(HERO, 900, 1000), (255, 200, 60)), f"c/sil-{HERO['id']}.png")},
                    more=[{**bz(b, full=True), 'useRank': HO_USE[b['id']], 'wrRank': HO_WR[b['id']]} for b in HO_MORE])
    if KIND == 'wrrace':
        import datetime as _dt
        plan.update(days=[_dt.date.fromisoformat(d).strftime('%b %-d').upper() for d in RC_DAYS],
                    reset=RC_DAYS.index(RC_RESET) if RC_RESET else None, season=data.get('season'), streak=RC_STREAK,
                    racers={k: {**bz(by_id[int(k)]), 'color': hexc(CLASS_COL.get(by_id[int(k)].get('cls'), (150, 160, 255))),
                                'v': [round(v, 4) for v in RC_SERIES[k]]} for k in RC_IDS})
    if KIND == 'pickrow':
        plan.update(rows=[{'cls': r['cls'].upper(), 'color': hexc(CLASS_COL.get(r['cls'], (150, 160, 255))),
                           'items': [bz(b, full=True) for b in r['items']], 'best': str(r['best']['id']), 'worst': str(r['worst']['id'])}
                          for r in PR_ROWS])
    if KIND == 'stop':
        for o in segs:
            if o.get('b'): o['useRank'] = use_rank[int(o['b']['id'])]
        plan.update(total=TOTAL, over=[{**bz(b), 'useRank': use_rank[b['id']]} for b in over[::-1]])
    if KIND in ('worlds', 'numbers'):
        import sfx
        if KIND == 'worlds': plan['rank'] = {'label': 'WORLD FINALS 2026', 'badges': []}
        cues = []
        for g in tl.segments:
            t0, k, ln = g['start'] * tl.step, g['kind'], g['len'] * tl.step
            if t0: cues.append((max(0, t0 - .16), 'whoosh', .6))
            if k == 'wf_intro': cues += [(t0 + i * .55 * tl.step, 'impact', .6) for i in range(3)]
            elif k == 'wf_compare': cues += [(t0 + .5 * tl.step, 'pop', .6), (t0 + 1.5 * tl.step, 'pop', .7), (t0 + 2.5 * tl.step, 'impact', .9)]
            elif k == 'wf_rows': cues += [(t0 + (.7 + i * g.get('step', .8)) * tl.step, 'ding' if i == len(g['rows']) - 1 else 'pop', .6) for i in range(len(g['rows']))]
            elif k == 'wf_hero': cues += [(t0 + .5 * tl.step, 'impact', .8), (t0 + (1.4 + len(g['lines']) * .9) * tl.step, 'impact', .8 if g.get('stamp') else 0)]
            elif k == 'wf_grid': cues += [(t0 + .6 * tl.step + i * max(1.6 / FPS, ln * .75 / len(g['items'])), 'tap', .5) for i in range(len(g['items']))] + [(t0 + ln - 1.7 * tl.step, 'buzz', .8)]
            elif k == 'wf_bantiers': cues += [(t0 + (.5 + i) * tl.step, 'impact', .6) for i in range(len(g['rows']))]
            elif k == 'wf_bans': cues += [(t0 + (.6 + i * .95) * tl.step, 'pop', .6) for i in range(len(g['rows']))]
            elif k == 'wf_draft':
                rv = t0 + ln - 2.6 * tl.step
                cues += [(rv - 3, 'tap', .7), (rv - 2, 'tap', .8), (rv - 1, 'tap', .9), (rv - 1, 'riser', .7), (rv, 'impact', 1), (rv + .1, 'chime', .7)]
            elif k == 'wf_set': cues += [(t0 + 2.2 * tl.step, 'impact', .9), (t0 + 2.8 * tl.step, 'pop', .7)]
            elif k == 'wf_say': cues += [(t0 + i * g.get('step', .8) * tl.step, 'impact', .7) for i in range(len(g['lines']))]
        sfx.track([c for c in cues if len(c) < 3 or c[2]], tl.dur, f'{out}/sfx.wav')
    if KIND == 'gwdraw':
        import sfx
        pa = prize_art(700)
        segs = {g['kind']: g for g in tl.segments}
        rounds, cues = [], []
        for g in tl.segments:
            if g['kind'] != 'gd_reel': continue
            r = GD_ROUNDS[g['pick']]
            t0 = g['start'] * tl.step
            n = round(g['len'] * tl.step * FPS)
            land = n - round(1.5 * FPS)  # then a second and a half on the winning ticket
            pos = gd_positions(n, land, r['tickets'], r['ticket'] - 1)
            rounds.append({**r, 'pos': pos, 'land': land})
            cues += [(t0 - 0.16, 'whoosh', 0.8), (t0 + land / FPS - 1.0, 'riser', 0.8),
                     (t0 + land / FPS, 'impact', 0.9), (t0 + land / FPS + 0.08, 'chime', 0.7)]
            # A tick as each ticket passes, once they are slow enough to hear apart.
            last = -9.0
            for f in range(1, n):
                if int(pos[f]) != int(pos[f - 1]) and f / FPS - last >= 0.05:
                    last = f / FPS
                    cues.append((t0 + last, 'tap', 0.35 + 0.45 * min(1, f / land) ** 3))
        r0 = rounds[0]
        plan.update(prize=save(pa, 'c/prize.png') if pa is not None else None, sample=bool(data.get('sample')),
                    entrants=data['entrants'], tickets=r0['tickets'], ticket=r0['ticket'], winner=r0['winner'],
                    names=GD_NAMES, line=r0['line'], pos=r0['pos'], land=r0['land'], rounds=rounds,
                    skin=GD_SKIN.upper() if GD_SKIN else None, drops=GD_DROPS, draw=data.get('draw'), draws=data.get('draws'), next=data.get('next'))
        at = {k: g['start'] * tl.step for k, g in segs.items()}
        cues += [(at['gd_intro'] + 2.4 * tl.step, 'pop', 0.7), (at['gd_intro'] + 2.9 * tl.step, 'pop', 0.7),
                 (at['gd_win'] - 0.16, 'whoosh', 0.6), (at['gd_win'] + 0.7 * tl.step, 'impact', 0.9),
                 (at['gd_win'] + 1.1 * tl.step, 'ding', 0.6), (at['gd_win'] + 2.6 * tl.step, 'pop', 0.7),
                 (at['gd_outro'] - 0.16, 'whoosh', 0.6), (at['gd_outro'] + 2.6 * tl.step, 'pop', 0.7)]
        sfx.track(cues, tl.dur, f'{out}/sfx.wav')
    if KIND == 'giveaway':
        pa = prize_art(700)
        arts = [(s, prize_art(700, s)) for s in GW_SKINS]
        plan.update(days=DAYS, prize=save(pa, 'c/prize.png') if pa is not None else None,
                    prizes=[{'name': 'STARR DROPS' if s == GW_DROPS else s.upper(), 'art': save(a, f"c/{GW_ART[s]}")} for s, a in arts if a is not None], **GW_TEXT)
    if KIND == 'drops':
        rars = [o['rarity'] for o in ODDS]
        plan.update(name=NAME, n=DROP_N, chaos=DROP_KEY == 'chaos-drops',
                    art={str(r): save(drop_art(r, 520), f"c/drop-{str(r).replace(' ', '-').lower()}.png") for r in rars},
                    bars=[{'label': l, 'count': c, 'color': hexc(col)} for l, c, col in BARS],
                    loot=[{'key': kk.upper(), 'total': TOTAL[kk], 'icon': save(dimg(f, 230), f'c/loot-{f}')} for kk, f in LOOT],
                    good=[{'key': kk, 'count': ITEMS[kk], 'icon': save(dimg(f, 150), f'c/good-{f}'),
                           'label': {'Skin': 'SKINS', 'Mythic Brawler': 'MYTHIC BRAWLERS', 'Epic Brawler': 'EPIC BRAWLERS'}.get(kk, kk.upper() + 'S')}
                          for kk, f in GOOD],
                    canLeg=CAN_LEG, legs=ITEMS.get('Legendary Brawler', 0), legBrawlers=[bz(b, full=True) for b in LEGS],
                    ultraIn=ULTRA_IN, ultras=[bz(b, full=True) for b in ULTRAS])
        if ULTRA_IN:
            plan['art']['UltraGrey'] = save(grey(drop_art('Ultra', 480)), 'c/drop-ultra-grey.png')
    if KIND == 'daily':
        plan.update(number=N, zooms=[save(z, f'c/zoom-{i}.png') for i, z in enumerate(ZOOMS)],
                    blur=save(ZOOMS[-1].filter(ImageFilter.GaussianBlur(16)), 'c/zoom-blur.png'), shadow=save(SHADOW, 'c/shadow.png'))
    if KIND == 'broken':
        plan.update(battles=battles)
    if KIND == 'newbrawler':
        word, vcol = VERDICT[R['tier']]
        plan.update(nb={'name': NAME, 'plain': R['name'], 'tier': R['tier'], 'rank': R['rank'], 'of': R['of'], 'battles': R['battles'],
                        'tags': [x.upper() for x in (R.get('rarity'), R.get('class')) if x], 'verdict': word, 'vcol': hexc(vcol)},
                    hero=save(HERO, 'c/hero.png'), mystery=save(MYSTERY, 'c/mystery.png'))
    if KIND in ('bubblepromo', 'appfilm', 'appnew'):
        # The voice and the sound effects as two WAVs next to the plan; the
        # job lays them with the music (the music ducks under the voice).
        import numpy as np, sfx
        with wave.open(tl.segments[0]['vo']['path']) as w:
            VR = w.getframerate()
        vo = np.zeros(int(tl.dur * VR) + VR, dtype=np.int16)
        cues = []
        for sg in tl.segments:
            t0 = sg['start'] * tl.step
            with wave.open(sg['vo']['path']) as w:
                pcm = np.frombuffer(w.readframes(w.getnframes()), dtype='<i2')
            i = int((t0 + VO_LEAD) * VR); vo[i:i + len(pcm)] = pcm[:max(0, len(vo) - i)]
            if sg['start'] > 0: cues.append((max(0, t0 - 0.16), 'whoosh', 0.6))
            for h, name in zip(sg['hits'], sg['sounds']):
                cues.append((t0 + h * tl.step, name, 0.55 if name in ('tap', 'whoosh') else 0.85))
            if sg['kind'] in ('bp_outro', 'a2_outro', 'n_outro'): cues.append((max(0, t0 - 1.0), 'riser', 0.7))
        with wave.open(f'{out}/voice.wav', 'wb') as w:
            w.setnchannels(1); w.setsampwidth(2); w.setframerate(VR); w.writeframes(vo[:int(tl.dur * VR)].tobytes())
        sfx.track(cues, tl.dur, f'{out}/sfx.wav')
    if KIND == 'appfilm':
        import shutil
        AF = json.load(open(f'{AFD}/film.json'))
        os.makedirs(f'{A}/c/s', exist_ok=True)
        shots = {}
        for f in sorted(os.listdir(AFD)):
            if f.endswith('.jpg'):
                shutil.copy(f'{AFD}/{f}', f'{A}/c/s/{f}'); shots[f[:-4]] = f'c/s/{f}'
        RKA = f"{os.environ.get('ASSETS', '.')}/ranked"
        cp = lambda src, rel: save(Image.open(src).convert('RGBA'), rel)
        one = lambda i, full=False: bz(by_id[int(i)], full=full)
        rv = AF['review']
        rows = [{**one(p['id']), 'side': side, 'you': bool(p.get('you')), 'star': bool(p.get('star')),
                 'k': p['s']['k'], 'd': p['s']['d'], 'dmg': p['s']['dmg']} for side in ('mine', 'theirs') for p in rv[side]]
        plan.update(
            map=cp(f'{BP}/map-15000026.png', 'c/map.png'),
            leagues={k: cp(f'{RKA}/league-{k}.png', f'c/league-{k}.png') for k in ('mythic', 'legendary', 'masters') if os.path.exists(f'{RKA}/league-{k}.png')},
            me=one(AF['me'], True), blue=[one(i, True) for i in AF['blue']], red=[one(i, True) for i in AF['red']],
            film={
                'rank': AF['rank'], 'map': AF['map'], 'modeIcon': mode_icon(AF['modeKey'], A), 'shots': shots, 'card': 'c/s/season.jpg',
                'bans': [{**one(i), 'rate': r} for i, r in AF['bans']],
                'draft': {'allies': [one(i) for i in AF['draft']['allies']], 'enemies': [one(i) for i in AF['draft']['enemies']],
                          'picks': [{**one(i, True), 'pct': p} for i, p in AF['draft']['picks']]},
                'trio': {'faces': [one(i)['face'] for i in AF['trio']['ids']], 'pct': AF['trio']['pct']}, 'cuts': AF.get('cuts', {}), 'burst': AF.get('burst', []), 'ask': AF.get('ask'), 'app': AF.get('app', {}),
                'counter': {'target': one(AF['counter']['target'], True), 'list': [{**one(i), 'edge': e} for i, e in AF['counter']['list']]},
                'score': {'win': rv['result'] == 'victory', 'map': rv['mapName'], 'modeIcon': mode_icon(rv['mode'], A), 'rows': rows,
                          'bans': {side: [one(i)['face'] for i in rv['bans'][side]] for side in ('mine', 'theirs')}},
                'season': AF['season'], 'reward': AF['reward'], 'rival': one(AF['rival']), 'top': one(AF['top']),
                'orbit': [one(i)['face'] for i in AF['orbit']],
            })
    if KIND == 'appnew':
        # The footage as it came off the emulator (made-up players), cut and
        # listed by hand in $ASSETS/app-new/shots.json: stills, clips and the
        # boxes of the cards the film lifts off the screen. Copied as they are.
        import shutil
        os.makedirs(f'{A}/c/n', exist_ok=True)
        SH = json.load(open(f'{AND_}/shots.json'))
        for f in sorted(os.listdir(AND_)):
            if f.endswith(('.jpg', '.png', '.mp4', '.webp')):
                shutil.copy(f'{AND_}/{f}', f'{A}/c/n/{f}')
        RKA = f"{os.environ.get('ASSETS', '.')}/ranked"
        plan.update(film={**SH, 'dir': 'c/n/'},
                    leagues={k: save(Image.open(f'{RKA}/league-{k}.png').convert('RGBA'), f'c/league-{k}.png')
                             for k in ('mythic', 'legendary', 'masters') if os.path.exists(f'{RKA}/league-{k}.png')},
                    top=[bz(b, full=True) for b in BP_TOP[:6]],
                    # the drawn draft and match (Fan Kit art only): three a side, and the pool to pick from
                    blue=[bz(b, full=True) for b in (BP_ME, BP_TOP[1], BP_TOP[2])], red=[bz(b, full=True) for b in (BP_TOP[0], BP_TOP[3], BP_TOP[4])],
                    pool=[bz(b) for b in BP_TOP[5:13]],
                    map=save(Image.open(f'{BP}/map-15000026.png').convert('RGBA'), 'c/map.png'))
    if KIND == 'bubblepromo':
        BPA = f"{os.environ.get('ASSETS', '.')}/bubble-promo"
        # The panel as the app shows it, captured headless (v3/: every state
        # the video taps through, JPEG at 2.5x), copied as they are.
        import shutil
        os.makedirs(f'{A}/c/s', exist_ok=True); os.makedirs(f'{A}/fonts', exist_ok=True)
        BP_SHOTS = {}
        for f in sorted(os.listdir(f'{BPA}/v3')):
            if f.endswith('.jpg'):
                shutil.copy(f'{BPA}/v3/{f}', f'{A}/c/s/{f}'); BP_SHOTS[f[:-4]] = f'c/s/{f}'
        shutil.copy(f'{BPA}/nunito.woff2', f'{A}/fonts/nunito.woff2')
        RKA = f"{os.environ.get('ASSETS', '.')}/ranked"
        cp = lambda src, rel: save(Image.open(src).convert('RGBA'), rel)
        T = BP_TOP
        plan.update(
            map=cp(f'{BPA}/map-15000026.png', 'c/map.png'),
            shots=BP_SHOTS,
            leagues={k: cp(f'{RKA}/league-{k}.png', f'c/league-{k}.png') for k in ('gold', 'diamond', 'mythic', 'legendary', 'masters')
                     if os.path.exists(f'{RKA}/league-{k}.png')},
            trophy=cp(f'{RKA}/trophy.png', 'c/trophy.png') if os.path.exists(f'{RKA}/trophy.png') else None,
            power11=cp(f'{RKA}/power-11.png', 'c/power-11.png') if os.path.exists(f'{RKA}/power-11.png') else None,
            me=bz(BP_ME, full=True),
            blue=[bz(b, full=True) for b in (BP_ME, T[1], T[2])], red=[bz(b, full=True) for b in (T[0], T[3], T[4])],
            counter=bz(T[0]), better=bz(T[1]), top5=[bz(b) for b in T[:5]], push=[bz(T[5]), bz(T[6])],
        )
    if KIND == 'wrapped':
        # The story without its empty foot, and the player's name and tag
        # painted over with the background beside them, under the video's tape.
        card = Image.open(W_CARD).convert('RGB').crop((0, 0, 1080, 1700))
        px = card.load()
        for y in range(88, 242):
            c = px[1072, y]
            for x in range(222, 1078):
                px[x, y] = c
        card.save(f'{A}/c/card.jpg', quality=92)
        leagues = []
        for n in RR_LEAGUES:
            p = f"{os.environ.get('ASSETS', '.')}/ranked/league-{n}.png"
            if os.path.exists(p):
                leagues.append(save(Image.open(p).convert('RGBA'), f'c/league-{n}.png'))
        plan.update(season=W_SEASON, ends=W_ENDS, days=W_DAYS, card='c/card.jpg', leagues=leagues)
    # Every frame says which ranks the list is from (RankTag): most read the
    # whole Ranked sample, Bronze to Pro; the rank tier list one bracket.
    spec = ((('MYTHIC+', ['mythic', 'legendary', 'masters', 'pro']) if MYTHIC_PLUS else ('ALL RANKS', RR_LEAGUES))
            if KIND in ALL_RANK_KINDS else ('MYTHIC+', ['mythic', 'legendary', 'masters', 'pro']) if KIND == 'numbers' else NEW_RANK)
    if spec:
        badges = []
        for n in spec[1]:
            src = f"{os.environ.get('ASSETS', '.')}/ranked/league-{n}.png"
            if os.path.exists(src):
                badges.append(save(Image.open(src).convert('RGBA'), f'c/league-{n}.png'))
        plan['rank'] = {'label': spec[0], 'badges': badges}
    if KIND in HOOK_KINDS:
        import datetime
        try:
            day = datetime.date.fromisoformat(str(data.get('date'))[:10])
        except ValueError:
            day = datetime.date.today()
        hooks = HOOKS + [APP_HOOK] if KIND in APP_HOOK_KINDS else HOOKS
        plan['hook'] = hooks[day.toordinal() % len(hooks)]
    json.dump(plan, open(f'{out}/plan.json', 'w'), ensure_ascii=False)
    print(KIND, 'plan', len(segs), 'segments', round(tl.dur, 2), 's')


# When each tier's row lands on a map board, in beats from the cut (maptier).
MT_ROWS_AT = [2.6, 3.8, 5.0, 6.0, 6.8, 7.4, 8.0]


def map_picture(event_id, A):
    """A map's layout from Brawlify, fetched once into ASSETS/maps (2026-12-11)."""
    if not event_id: return None
    cache = f"{os.environ.get('ASSETS', '.')}/maps/{event_id}.png"
    if not os.path.exists(cache):
        try:
            import io, urllib.request
            body = urllib.request.urlopen(urllib.request.Request(f'https://cdn.brawlify.com/maps/regular/{event_id}.png',
                                                                 headers={'User-Agent': 'BrawlZone (https://brawlzone.net)'}), timeout=30).read()
            img = Image.open(io.BytesIO(body)).convert('RGB')
            os.makedirs(os.path.dirname(cache), exist_ok=True)
            img.save(cache)
        except Exception as e:
            print(f'no picture of map {event_id}: {e}'); return None
    Image.open(cache).save(f'{A}/c/map.png')
    return 'c/map.png'


def mode_icon(mk, A):
    """The mode's Fan Kit icon, fetched once into ASSETS/modes (2026-11-13)."""
    rel = f'c/mode-{mk}.png'
    if os.path.exists(f'{A}/{rel}'): return rel
    cache = f"{os.environ.get('ASSETS', '.')}/modes/{mk}.png"
    if not os.path.exists(cache):
        try:
            import io, urllib.request
            urls = json.load(open(f"{os.environ.get('ASSETS', '.')}/modes/index.json"))
            url = urls.get(mk.lower())
            if not url: return None
            body = urllib.request.urlopen(urllib.request.Request(url + '?width=400', headers={'User-Agent': 'BrawlZone (https://brawlzone.net)'}), timeout=30).read()
            os.makedirs(os.path.dirname(cache), exist_ok=True)
            Image.open(io.BytesIO(body)).convert('RGBA').save(cache)
        except Exception as e:
            print(f'no icon for {mk}: {e}'); return None
    Image.open(cache).save(f'{A}/{rel}')
    return rel


SCENE = {'quiz': quiz_scene, 'shadowquiz': quiz_scene, 'zoomquiz': quiz_scene, 'skinquiz': quiz_scene, 'iconquiz': quiz_scene,
         'broken': broken_scene, 'ranks': ranks_scene, 'modes': modes_scene,
         'newbrawler': nb_scene, 'daily': daily_scene, 'everyrank': count_scene, 'classrank': count_scene, 'seasonclimb': count_scene,
         'stop': stop_scene, 'giveaway': giveaway_scene, 'drops': drops_scene, 'whatsnew': wn_scene,
         'rankedrefresh': rr_scene, 'gwdraw': None, 'worlds': None, 'numbers': None, 'wrapped': None, 'roastmains': None, 'newseason': None, 'bubblepromo': None, 'appfilm': None, 'appnew': None,
         **{k: None for k in NEW_KINDS}}[KIND]


def frame(t):
    s, bt, lt = tl.at(t)
    return SCENE(s, t, bt, lt)


if __name__ == '__main__':
    os.makedirs(f'{OUT}/frames', exist_ok=True)
    META['duration'] = round(ST_DUR if KIND == 'stuck' else tl.dur, 3)  # (stuck: a film of its own length, not beats)
    META['kind'] = KIND
    META['episode'] = episode(KIND)
    if SHOWN: META['shown'] = SHOWN
    json.dump(META, open(f'{OUT}/meta.json', 'w'), ensure_ascii=False)
    if '--plan' in sys.argv[6:7]:
        if KIND not in PLAN_KINDS:
            print(f'{KIND} has no Remotion design yet'); sys.exit(4)
        export_plan(OUT); sys.exit()
    if KIND in NEW_KINDS:  # Remotion only: the job draws its fallback
        print(f'{KIND} has no Pillow design'); sys.exit(3)
    if SCENE is None:
        print(f'{KIND} has only the Remotion design'); sys.exit(5)
    if ONLY is not None:
        for sec in ONLY:
            frame(sec).save(f'{OUT}/{KIND}-{sec}.jpg', quality=85)
        print(KIND, 'duration', round(tl.dur, 2)); sys.exit()
    n = int(tl.dur * FPS); part, parts = int(os.environ.get('PART', 0)), int(os.environ.get('PARTS', 1))
    for i in range(n):
        if i % parts != part or os.path.exists(f'{OUT}/frames/{i:04d}.jpg'): continue
        frame(i / FPS).save(f'{OUT}/frames/{i:04d}.jpg', quality=92)
    print(KIND, 'frames', n, 'duration', round(tl.dur, 2))
