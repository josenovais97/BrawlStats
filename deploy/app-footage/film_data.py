"""Made-up players for filming the Bubble test build (film mode, Film.kt).

Writes film.json: the site's answers for one player (Nova) and four friends,
every name, tag and number invented here, with game times relative to now so
the streaks are live while the run films. Only public game data is read
(film_meta.json: brawler, mode and map names and their pictures).

  python3 film_data.py film_meta.json film.json
"""
import datetime as dt
import json
import random
import sys
import time

META = json.load(open(sys.argv[1]))
OUT = sys.argv[2]
NOW = time.time()
SITE = 'https://brawlzone.net'
random.seed(1148)

BN = META['bnames']
BID = {v: int(k) for k, v in BN.items()}
ICON = META['icons']
MODES = META['modes']
MODE_ICON = META['modeIcons']
MAPS = META['maps']

RANKS = [f'{t} {n}' for t in ('Bronze', 'Silver', 'Gold', 'Diamond', 'Mythic', 'Legendary', 'Masters') for n in ('I', 'II', 'III')] + ['Pro']
RANK_FILE = ['1-6d046048', '2-3f05f471', '3-d923eb70', '4-a6f5a697', '5-cce1de7b', '6-d4e03c54', '7-27238847', '8-8850061e',
             '9-0975762f', '10-2de45e9e', '11-f3b329cb', '12-55deb6e1', '13-25fcfcc3', '14-44f03d3a', '15-388daa20',
             '16-41eaf444', '17-241c3db5', '18-f0b65973', '19-bc38fff4', '20-1b97042e', '21-7fc25f72', '22-a4ecaeca']
COLOR = {'Colt': '#68fd58', 'Spike': '#9cf84a', 'Piper': '#ff8ad8', 'Bo': '#ffb43c', 'Shelly': '#b07cff', 'Rico': '#5ad1ff',
         'Mortis': '#fe5e72', 'Crow': '#7bd3ff', 'Leon': '#7dff8a', 'Max': '#ffe14a', 'Byron': '#ff9c4a', 'Gene': '#c38bff'}


def rank_icon(i):
    return f'{SITE}/fankit/rank/{RANK_FILE[i]}.webp'


def t(sec_ago):
    return dt.datetime.fromtimestamp(NOW - sec_ago, dt.timezone.utc).strftime('%Y%m%dT%H%M%S.000Z')


def iso(sec_from_now):
    return dt.datetime.fromtimestamp(NOW + sec_from_now, dt.timezone.utc).strftime('%Y-%m-%dT%H:%M:%S.000Z')


def known(names):
    return [n for n in names if n in BID and str(BID[n]) in ICON]


def game(sec_ago, win, brawler, mode=None):
    mode = mode or random.choice(sorted(MAPS))
    k = random.randint(5, 13) if win else random.randint(1, 7)
    d = random.randint(1, 5) if win else random.randint(3, 8)
    foes = random.sample([int(x) for x in ICON if int(x) != BID[brawler]], 3)
    m = random.choice(MAPS[mode])
    return {'t': t(sec_ago), 'win': win, 'star': win and random.random() < 0.3, 'brawler': brawler, 'mode': mode,
            'bid': BID[brawler], 'map': m, 'mk': m, 'foes': foes, 'k': k, 'd': d, 'dmg': random.randint(28000, 92000)}


def history(streak_win, streak_len, first_ago, mains, more=18, step=(240, 420), base=0.62):
    """Newest first: a run of `streak_len` games won (or lost) ending `first_ago`
    seconds ago, then `more` older games, broken by the opposite result first."""
    out, ago = [], first_ago
    for _ in range(streak_len):
        out.append(game(ago, streak_win, random.choice(mains)))
        ago += random.randint(*step)
    out.append(game(ago, not streak_win, random.choice(mains)))
    for i in range(more):
        ago += random.randint(*step) + (5 * 3600 if i in (6, 12) else 0)
        out.append(game(ago, random.random() < base, random.choice(mains)))
    return out


def me(tag, name, icon, rank_i, elo, to_next, games, supporter=False, kudos=(0, 0), views=(0, 0)):
    wins = sum(1 for g in games if g['win'])
    return {'tag': tag, 'name': name, 'iconUrl': f'{SITE}/fankit/player/{icon}.webp', 'elo': elo,
            'rank': RANKS[rank_i], 'rankIndex': rank_i, 'rankIcon': rank_icon(rank_i),
            'next': RANKS[min(rank_i + 1, len(RANKS) - 1)], 'toNext': to_next, 'winsToNext': max(1, round(to_next / 40)),
            'recent': {'games': len(games), 'wins': wins, 'losses': len(games) - wins, 'stars': sum(1 for g in games if g['star'])},
            'share': round(wins / max(1, len(games)), 3), 'games': games,
            'supporter': supporter, 'link': None, 'kudos': {'week': kudos[0], 'total': kudos[1]},
            'views': {'week': views[0], 'previous': views[1]},
            'bnames': BN, 'icons': ICON, 'modes': MODES, 'modeIcons': MODE_ICON}


OWN, KIRO, LUNA, ZED, MIKA = '9LQ2VPYC8', '2GPR8YQLU', 'YQ80CJLG2', 'PL9VG2RQ0', '8CY2QPLRJ'
MATES = [('QJ2LP8GV9', 'Rexy', 'Leon'), ('G0YQ28PLC', 'Pixel', 'Max'), ('V2PLQ9YG8', 'Bolt', 'Byron')]

mains = known(['Colt', 'Spike', 'Piper', 'Bo', 'Shelly', 'Rico']) or list(BID)[:6]
nova_games = history(True, 5, 300, mains, more=19, base=0.66)
players = {
    OWN: me(OWN, 'Nova', 28000156, 13, 4820, 180, nova_games, supporter=True, kudos=(12, 48), views=(37, 21)),
    KIRO: me(KIRO, 'Kiro', 28000067, 15, 5310, 140, history(True, 4, 900, known(['Mortis', 'Crow', 'Leon', 'Max']) or mains), kudos=(3, 9)),
    LUNA: me(LUNA, 'Luna', 28000143, 14, 5020, 60, history(False, 3, 1500, known(['Piper', 'Byron', 'Gene', 'Max']) or mains, base=0.55)),
    ZED: me(ZED, 'Zed', 28000362, 10, 3880, 120, history(True, 1, 9000, known(['Bo', 'Rico', 'Spike', 'Shelly']) or mains, base=0.5)),
    MIKA: me(MIKA, 'Mika', 28000511, 18, 6150, 210, history(True, 6, 600, known(['Leon', 'Crow', 'Gene', 'Colt']) or mains, base=0.7),
             supporter=True, kudos=(21, 160)),
}

# The season tab, this season and the last, for Nova.
season_start = dt.date(2026, 11, 19)
season_end = dt.date(2026, 12, 17)
days_left = max(0, (season_end - dt.datetime.fromtimestamp(NOW, dt.timezone.utc).date()).days)


def stats(kd, k, d, dmg, heal, star, dl):
    return {'kd': kd, 'kills': k, 'deaths': d, 'damage': dmg, 'healing': heal, 'star': star, 'deathless': dl}


mode_rows = []
for key, games, wins in (('brawlBall', 21, 15), ('gemGrab', 18, 12), ('knockout', 16, 11), ('hotZone', 12, 8), ('heist', 10, 6), ('bounty', 9, 7)):
    if key in MODES:
        mode_rows.append({'key': key, 'label': MODES[key], 'icon': MODE_ICON[key], 'games': games, 'wins': wins, 'fought': games - 2,
                          'mine': stats(round(random.uniform(1.2, 2.1), 2), round(random.uniform(3, 4.6), 2), round(random.uniform(1.8, 2.6), 2),
                                        random.randint(330, 470), random.randint(40, 110), round(random.uniform(0.18, 0.31), 4), round(random.uniform(0.08, 0.16), 4)),
                          'others': None})
top = [(n, g, w) for n, g, w in (('Colt', 24, 17), ('Spike', 19, 14), ('Piper', 14, 9), ('Bo', 12, 8), ('Shelly', 9, 6), ('Rico', 8, 5)) if n in BID]
brawlers = [{'id': BID[n], 'name': n, 'icon': ICON[str(BID[n])], 'color': COLOR.get(n, '#ffc53d'), 'games': g, 'wins': w,
             'kd': round(random.uniform(1.3, 2.2), 2), 'ban': round(random.uniform(0.01, 0.12), 4)} for n, g, w in top]
hero = f'{SITE}/fankit/skin/16000001-jadeagent-c9a9c555.webp'
season_now = {'tag': OWN, 'which': 'now', 'season': {'number': 51, 'from': '2026-11-19', 'to': '2026-12-17', 'daysLeft': days_left},
              'last': {'number': 50, 'games': 140, 'wins': 88}, 'games': 86, 'wins': 59, 'streak': 5, 'fought': 74,
              'mine': stats(1.71, 3.84, 2.25, 402, 74, 0.2612, 0.1221), 'others': stats(1.02, 2.95, 2.89, 331, 66, 0.1704, 0.0844),
              'othersAt': 'mythic', 'modes': mode_rows,
              'coach': [{'kind': 'kd', 'mode': 'gemGrab', 'label': MODES.get('gemGrab', 'Gem Grab'), 'icon': MODE_ICON.get('gemGrab'),
                         'mine': 2.1, 'others': 0.94, 'gap': 1.16, 'games': 18}],
              'brawlers': brawlers, 'hero': hero}
season_last = {'tag': OWN, 'which': 'last', 'season': {'number': 50, 'from': '2026-10-15', 'to': '2026-11-19', 'daysLeft': None},
               'last': {'number': 50, 'games': None, 'wins': None}, 'games': 140, 'wins': 88, 'streak': None, 'fought': 120,
               'mine': stats(1.52, 3.4, 2.24, 371, 70, 0.22, 0.1), 'others': stats(1.0, 2.9, 2.9, 325, 64, 0.17, 0.08),
               'othersAt': 'mythic', 'modes': mode_rows[:4], 'coach': [], 'brawlers': brawlers[:4], 'hero': hero}


def best(n):
    return {'id': BID[n], 'name': n, 'icon': ICON[str(BID[n])]}


seasons = {'tag': OWN,
           'now': {'number': 51, 'from': '2026-11-19', 'to': '2026-12-17', 'games': 86, 'wins': 59, 'best': best(top[0][0]),
                   'peakIndex': 13, 'peakRank': RANKS[13], 'peakIcon': rank_icon(13), 'series': []},
           'last': {'number': 50, 'from': '2026-10-15', 'to': '2026-11-19', 'games': 140, 'wins': 88, 'best': best(top[1][0]),
                    'peakIndex': 12, 'peakRank': RANKS[12], 'peakIcon': rank_icon(12)}}

# 2026-12-10 (1.50): Battle History. Full games for everybody, best of three from Mythic up, plus some trophy games.
import os
NAMES = json.load(open(os.path.join(os.path.dirname(sys.argv[1]), 'film_names.json')))
ALL_B = [int(b) for b in NAMES['brawlers']]
RANKED_MAPS = {'gemGrab': [], 'brawlBall': [], 'knockout': [], 'bounty': [], 'heist': [], 'hotZone': []}
KNOWN_MAPS = {'bounty': ['Hideout'], 'knockout': ["Belle's Rock", 'Out in the Open'], 'hotZone': ['Ring of Fire', 'Parallel Plays'],
              'gemGrab': ['Hard Rock Mine', 'Double Swoosh'], 'heist': ['Safe Zone', 'Kaboom Canyon'], 'brawlBall': ['Center Stage', 'Pinball Dreams']}
for m, l in KNOWN_MAPS.items():
    RANKED_MAPS[m] = [k for k in l if k in NAMES['maps']] or [next(iter(NAMES['maps']))]
COUNTS = {'gemGrab': 'gemsHeld', 'brawlBall': 'goals', 'bounty': 'bountyStars', 'hotZone': 'hotZoneTime', 'heist': 'safeDamage'}
PEOPLE = ['Rexy', 'Pixel', 'Bolt', 'Juno', 'Taz', 'Ivy', 'Orbit', 'Frost', 'Comet', 'Echo', 'Sage', 'Blaze', 'Ryder', 'Misty', 'Jett', 'Koda']
LETTERS = '0289PYLQGRJCUV'


def fake_tag(name):
    r = random.Random(name)
    return 'Q' + ''.join(r.choice(LETTERS) for _ in range(8))


def side(win, brawlers, mode, names, tier, you=None, ranked=True):
    out = []
    for b, n in zip(brawlers, names):
        k = random.randint(2, 11) if win else random.randint(0, 6)
        d = random.randint(0, 4) if win else random.randint(2, 7)
        q = {'b': b, 'n': n, 't': TAG_OF.get(n) or fake_tag(n), 'r': tier if ranked else random.randint(700, 1400), 'k': k, 'd': d,
             'dm': random.randint(16000, 78000), 'h': random.randint(0, 24000), 'tk': random.randint(12000, 60000)}
        if mode in COUNTS:
            q['v'] = {'gemGrab': random.randint(0, 9), 'brawlBall': random.choice([0, 0, 1, 1, 2]), 'bounty': random.randint(0, 11),
                      'hotZone': random.randint(4, 48), 'heist': random.randint(4000, 42000)}[mode]
        if n == you:
            q['you'] = 1
        out.append(q)
    return out


TAG_OF = {p['name']: t_ for t_, p in players.items()}


def full(ago, win, mode, mk, who, mains_, tier, mates, foes, ranked=True, picks=None, bans=None):
    mine_b, foes_b = picks
    a = side(win, mine_b, mode, [who] + mates, tier, who, ranked)
    b = side(not win, foes_b, mode, foes, tier, None, ranked)
    best_ = max(a if win else b, key=lambda q: q['k'] * 9000 + q['dm'])
    best_['star'] = 1
    g = {'t': t(ago), 'kind': 'R' if ranked else 'T', 'win': win, 'm': mode, 'mk': mk, 's': random.randint(75, 190), 'mine': a, 'foes': b}
    if mode in COUNTS:
        g['vt'] = COUNTS[mode]
    if ranked:
        for q, x in zip(a + b, bans):
            q['x'] = x
        g['bans'] = {'mine': bans[:3], 'foes': bans[3:]}
    else:
        g['tr'] = random.choice([8, 9, 7]) if win else random.choice([-6, -7, -5])
    return g


def battles(tag, streak_win, streak_len, first_ago, mains_, tier, matches=22, base=0.62):
    """Newest first. From Mythic I (tier 13) a match is a best of three on one map."""
    who = players[tag]['name']
    squad_ = [n for n in ('Kiro', 'Luna', 'Mika', 'Nova') if n != who]
    out, ago, left = [], first_ago, streak_len
    for i in range(matches):
        if i in (5, 9, 14, 18):
            ago += random.choice([6, 9, 20]) * 3600
        ranked = i % 6 != 4
        mode = random.choice(sorted(RANKED_MAPS))
        mk = random.choice(RANKED_MAPS[mode])
        mates = random.sample(squad_, 1) + random.sample(PEOPLE[:5], 1) if i % 2 == 0 else random.sample(PEOPLE, 2)
        foes = random.sample([n for n in PEOPLE if n not in mates], 3)
        pool = random.sample(ALL_B, 11)
        mine_b = [BID[random.choice(mains_)]] + [b for b in pool[:5]][:2]
        foes_b = [b for b in pool[5:] if b not in mine_b][:3]
        bans = [b for b in random.sample(ALL_B, 12) if b not in mine_b + foes_b][:6]
        # The player's own ban is one of a few, as a real one is, so "When you ban them" has something to say.
        fav = [BID[n] for n in ('Edgar', 'Crow', 'Chuck') if n in BID and BID[n] not in mine_b + foes_b + bans]
        if fav and bans:
            bans[0] = fav[i % len(fav)]
        if ranked and tier >= 13:
            win = streak_win if left > 0 else random.random() < base
            score = [win, win] if (random.random() < 0.55 or left > 0) else random.choice([[win, not win, win], [not win, win, win]])
            left -= len(score) if left > 0 else 0
            run = []
            for w in reversed(score):
                run.append(full(ago, w, mode, mk, who, mains_, tier, mates, foes, True, (mine_b, foes_b), bans))
                ago += random.randint(130, 230)
            out += run
        else:
            win = streak_win if left > 0 else random.random() < base
            left -= 1
            out.append(full(ago, win, mode, mk, who, mains_, tier, mates, foes, ranked, (mine_b, foes_b), bans))
            ago += random.randint(130, 230)
        ago += random.randint(60, 260)
    return out


BATTLES = {
    OWN: battles(OWN, True, 5, 300, mains, 14, 30, 0.66),
    KIRO: battles(KIRO, True, 4, 900, known(['Mortis', 'Crow', 'Leon', 'Max']) or mains, 16),
    LUNA: battles(LUNA, False, 4, 1500, known(['Piper', 'Byron', 'Gene', 'Max']) or mains, 15, base=0.5),
    ZED: battles(ZED, True, 1, 9000, known(['Bo', 'Rico', 'Spike', 'Shelly']) or mains, 11, base=0.5),
    MIKA: battles(MIKA, True, 6, 600, known(['Leon', 'Crow', 'Gene', 'Colt']) or mains, 19, base=0.7),
}
battle_answer = {'players': BATTLES, **NAMES}


def light(g):
    """A full game as /api/bubble/me lists it, so every page tells the same story."""
    y = next(q for q in g['mine'] if q.get('you'))
    return {'t': g['t'], 'win': g['win'], 'star': bool(y.get('star')), 'brawler': next((n for n, i in BID.items() if i == y['b']), '?'), 'mode': g['m'],
            'bid': y['b'], 'map': g['mk'], 'mk': g['mk'], 'foes': [q['b'] for q in g['foes']], 'k': y['k'], 'd': y['d'], 'dmg': y['dm'], 'rk': y['r']}


for tag_, p in players.items():
    p['games'] = [light(g) for g in BATTLES[tag_] if g['kind'] == 'R'][:25]
nova_games = players[OWN]['games']

rnd = random.Random(7)
squad_season = {}
for tag_, (gm, rate, kd) in {OWN: (86, .686, 1.71), KIRO: (112, .61, 1.38), LUNA: (74, .54, 1.12), ZED: (58, .5, .97), MIKA: (140, .71, 2.04)}.items():
    fo = gm - 8
    deaths = int(fo * rnd.uniform(2.0, 2.9))
    squad_season[tag_] = {'games': gm, 'wins': int(gm * rate), 'fought': fo, 'kills': int(deaths * kd), 'deaths': deaths, 'stars': int(fo * rnd.uniform(.16, .31)),
                          'deathless': int(fo * rnd.uniform(.06, .15)), 'damage': int(fo * rnd.uniform(34000, 52000)), 'healing': int(fo * rnd.uniform(3000, 14000)), 'seconds': fo * 125}

# The elo line of the season, one reading a day, ending at today's elo.
days_in = (dt.datetime.fromtimestamp(NOW, dt.timezone.utc).date() - season_start).days
line, e = [], 4820
for i in range(days_in + 1):
    line.append([(dt.datetime.fromtimestamp(NOW, dt.timezone.utc).date() - dt.timedelta(days=i)).isoformat(), max(2900, int(e))])
    e -= rnd.choice([130, 160, 95, -60, 120, -45, 70])
seasons['now']['series'] = list(reversed(line))


def draft_of(g):
    y = next(q for q in g['mine'] if q.get('you'))
    return {'battleTime': g['t'], 'mapName': g['mk'], 'mode': g['m'], 'result': 'victory' if g['win'] else 'defeat', 'eloChange': 24 if g['win'] else -21,
            'winChance': 0.57 if g['win'] else 0.44, 'verdict': 'draftWon' if g['win'] else 'draftLost', 'mine': [], 'theirs': [],
            'worst': {'brawlerId': y['b'], 'againstId': g['foes'][0]['b'], 'edge': -6.2, 'battles': 412},
            'keyEnemy': {'brawlerId': g['foes'][1]['b'], 'edge': 4.1}, 'better': {'outId': y['b'], 'inId': ALL_B[3], 'gain': 5.4}}


review = {'latest': nova_games[0]['t'], 'newGames': 0, 'elo': 4820, 'game': None, 'games': nova_games[:3]}

plan_names = known(['Piper', 'Gene', 'Byron']) or mains[:3]
plan = {'headline': '12,400 coins covers 2 more modes', 'note': 'Right now you can field a top-three pick in 4 of 6.',
        'steps': [{'brawlerId': BID[n], 'name': n, 'icon': ICON[str(BID[n])].replace(SITE, ''), 'detail': d, 'gain': g}
                  for n, d, g in zip(plan_names, ('Power 8 → 11 · 5,925 coins', 'Power 9 → 11 · 3,550 coins', 'Power 9 → 11 · 2,925 coins'),
                                     ('Covers Bounty', 'Covers Hot Zone', 'Survives a ban in Knockout'))]}

teammates = {'players': [{'tag': tg, 'name': nm, 'games': g, 'wins': w, 'icon': ICON[str(BID[b])] if b in BID else ICON[next(iter(ICON))]}
                         for (tg, nm, b), (g, w) in zip(MATES, ((18, 13), (15, 11), (7, 5)))]}

activity = {'tags': {tag: {'last': players[tag]['games'][0]['t'], 'ranked': players[tag]['games'][0]['t']} for tag in (KIRO, LUNA, ZED, MIKA)}}

supporters = {'count': 5, 'supporters': [
    {'tag': OWN, 'name': 'Nova', 'icon': f'{SITE}/fankit/player/28000156.webp', 'since': iso(-2 * 86400)},
    {'tag': MIKA, 'name': 'Mika', 'icon': f'{SITE}/fankit/player/28000511.webp', 'since': iso(-4 * 86400)},
    {'tag': 'C2LQ0PY8G', 'name': 'Juno', 'icon': f'{SITE}/fankit/player/28000034.webp', 'since': iso(-5 * 86400)},
    {'tag': 'RQ2G8PLY0', 'name': 'Taz', 'icon': f'{SITE}/fankit/player/28000046.webp', 'since': iso(-5.5 * 86400)},
    {'tag': 'L8QY2GP0V', 'name': 'Ivy', 'icon': f'{SITE}/fankit/player/28000112.webp', 'since': iso(-6 * 86400)}]}

challenge = {'challenges': [{'id': 'film-1', 'from': KIRO, 'to': OWN, 'fromName': 'Kiro', 'toName': 'Nova', 'target': 5,
                             'startsAt': iso(-3 * 3600), 'endsAt': iso(21 * 3600), 'declined': False}]}


def run_start(games):
    """The oldest game of the newest run, as the feed's post id reads it."""
    first = games[0]['win']
    run = []
    for g in games:
        if g['win'] != first:
            break
        run.append(g)
    oldest = run[-1]['t']
    return int(dt.datetime.strptime(oldest, '%Y%m%dT%H%M%S.000Z').replace(tzinfo=dt.timezone.utc).timestamp())


cheers = {f'streak.{MIKA}.{run_start(players[MIKA]["games"])}': [
              {'tag': KIRO, 'name': 'Kiro', 'r': 'fire'}, {'tag': ZED, 'name': 'Zed', 'r': 'crown'}, {'tag': LUNA, 'name': 'Luna', 'r': 'wow'}],
          f'streak.{OWN}.{run_start(nova_games)}': [
              {'tag': MIKA, 'name': 'Mika', 'r': 'goat', 's': True}, {'tag': KIRO, 'name': 'Kiro', 'r': 'fire'}]}

# 1.51: the rings friends see, and what the coach said about each Ranked match (kept by the app per match).
players[OWN]['ring'] = 'phoenix'
players[MIKA]['ring'] = 'diamond'
players[ZED].update(supporter=True, ring='eclipse')
cr = random.Random(51)


def advice(g):
    y = next(q for q in g['mine'] if q.get('you'))['b']
    foes_ = [q['b'] for q in g['foes']]
    mates_ = [q['b'] for q in g['mine'] if not q.get('you')]
    rest = [b for b in ALL_B if b not in foes_ + mates_ + [y]]
    chance = round(cr.uniform(47, 64) if g['win'] else cr.uniform(36, 57), 1)
    n = cr.choice([0, 0, 1]) if g['win'] else cr.choice([0, 1, 2, 3, 3])
    better = []
    for i, b in enumerate(cr.sample([BID[m] for m in ('Byron', 'Gene', 'Crow', 'Max', 'Leon') if BID.get(m) in rest] or rest, min(n, 3))):
        better.append({'id': b, 'chance': round(chance + 11 - 3 * i, 1), 'map': round(cr.uniform(51, 60), 1),
                       'beats': [{'id': f, 'edge': round(cr.uniform(2, 7), 1)} for f in foes_[:cr.choice([1, 2, 3])]],
                       'with': {'id': mates_[0], 'edge': 2.4} if cr.random() < .5 else None})
    return {'chance': chance, 'pick': {'id': y, 'chance': chance, 'map': round(cr.uniform(44, 55), 1), 'beats': [], 'with': None},
            'hard': {'id': foes_[0], 'edge': round(cr.uniform(-8, -3), 1)}, 'better': better,
            'ban': {'id': cr.choice(foes_[:2]), 'edge': 5.2} if cr.random() < .8 else None}


for tag_ in (OWN, KIRO):
    json.dump({g['t']: advice(g) for g in BATTLES[tag_]}, open(f'coach-{tag_}.json', 'w'))

routes = []
for tag, body in players.items():
    routes.append({'path': '/api/bubble/me', 'q': {'tag': tag}, 'body': body})
    routes.append({'path': '/api/bubble/roster', 'q': {'tag': tag}, 'body': {'tag': tag, 'name': body['name']}})
routes += [
    {'path': '/api/bubble/season', 'q': {'which': 'last'}, 'body': season_last},
    {'path': '/api/bubble/season', 'body': season_now},
    {'path': '/api/bubble/seasons', 'body': seasons},
    *[{'path': '/api/bubble/review', 'q': {'game': g['t']}, 'body': {**review, 'game': draft_of(g)}} for g in BATTLES[OWN][:40] if g['kind'] == 'R'],
    {'path': '/api/bubble/review', 'body': review},
    {'path': '/api/bubble/battles', 'body': battle_answer},
    {'path': '/api/bubble/squad', 'body': {'season': {'number': 51, 'from': '2026-11-19', 'to': '2026-12-17'}, 'players': squad_season}},
    {'path': '/api/bubble/plan', 'body': plan},
    {'path': '/api/bubble/teammates', 'body': teammates},
    {'path': '/api/bubble/activity', 'body': activity},
    {'path': '/api/bubble/supporters', 'body': supporters},
    {'path': '/api/bubble/supporter', 'body': {'ok': True}},
    {'path': '/api/bubble/challenge', 'body': challenge},
    {'path': '/api/bubble/react', 'q': {'about': OWN}, 'body': {'about': []}},
    {'path': '/api/bubble/react', 'body': {'reactions': cheers}},
]
json.dump({'routes': routes}, open(OUT, 'w'), ensure_ascii=False)
print('film.json:', len(routes), 'routes;', 'Nova', len(nova_games), 'games, streak 5; friends', ', '.join(p['name'] for p in list(players.values())[1:]))
print('TAGS', OWN, KIRO, LUNA, ZED, MIKA)
