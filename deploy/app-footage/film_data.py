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

routes = []
for tag, body in players.items():
    routes.append({'path': '/api/bubble/me', 'q': {'tag': tag}, 'body': body})
    routes.append({'path': '/api/bubble/roster', 'q': {'tag': tag}, 'body': {'tag': tag, 'name': body['name']}})
routes += [
    {'path': '/api/bubble/season', 'q': {'which': 'last'}, 'body': season_last},
    {'path': '/api/bubble/season', 'body': season_now},
    {'path': '/api/bubble/seasons', 'body': seasons},
    {'path': '/api/bubble/review', 'body': review},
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
