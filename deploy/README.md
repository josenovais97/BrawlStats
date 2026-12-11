# deploy/

Everything the box is, as files. Previously this lived only *on* the box, which
made an idle-reclaimed instance an unrecoverable one.

| | |
| --- | --- |
| `bootstrap.sh` | fresh Ubuntu 24.04 aarch64 -> serving. Idempotent. |
| `bin/` | scripts installed to `/usr/local/bin` and `~` |
| `systemd/` | the four timers and the alert template unit |
| `etc/` | logrotate, fail2ban, sshd drop-in |
| `TIKTOK-DIRECT-POST.md` | what to change if the TikTok audit passes. Not yet done. |

## Changing any of this

`bootstrap.sh` installs these files; it does **not** run on every deploy, and
`auto-deploy.sh` deliberately does not update itself (a script rewriting itself
mid-run is a bad time). So after changing anything here:

```bash
ssh brawlzone 'cd ~/brawlstats && ./deploy/bootstrap.sh'
```

## What is NOT here, on purpose

- `.env.production` — secrets. Lives on the box and in the off-box backup only.
- Database dumps — `~/backups` on the box, pulled to the dev machine daily.

Both are what you need to restore; neither belongs in a public repo.

## The private status page (2026-12-11)

`brawlzone-dashboard` runs every minute and writes totals (the box, jobs,
visitors, the Bubble app, social, ad money) as JSON to
`/var/lib/brawlzone/ops/www/data`; `deploy/dashboard/index.html` draws them at
brawlzone.net/ops. The routes, the password hash and the cookie live on the box
in `/var/lib/brawlzone/ops/caddy/dashboard.caddy` (the Caddyfile imports that
folder), the password in `~/.brawlzone-dashboard`. It sits under `/api/`
because Cloudflare's cache rule skips that path. New numbers go into the script
as totals only: no tags, names, emails or addresses.

The page's pictures: `deploy/dashboard/logos` (gilbarbara/logos and simple-icons,
CC0; skill-icons, MIT), `flags.svg` (circle-flags, MIT), icons inside the page
(Lucide, ISC), the Rubik font (OFL). Game art comes from `public/`, and small
copies of our video covers are kept in `/var/lib/brawlzone/ops/www/thumbs`.
`world.json` is Natural Earth's 110m map (public domain) drawn flat, one path a
country. The posting plan on the page comes from `brawlzone-viral --plan DAY`.
