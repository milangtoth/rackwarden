# Changelog

## 2.1.0 (unreleased)

### New

- **Open bookmarks in the app:** choose in Settings whether bookmarks open in an in-app
  browser or your default browser.
- **More detail for Docker stacks:** each stack shows how many of its containers run and lists
  them, with their state and port or image.
- **Jellyfin:** see what's playing, your libraries and what was added lately, run scheduled
  tasks and scan the libraries.
- **Immich:** version and available updates, photo, video and storage counts per user, and the
  background jobs, which you can pause, resume or run.
- **Is it up?** Switch on a status check for a bookmark to get a green or red dot. Checks run
  every minute, only while the Bookmarks tab is open.
- **Lidarr, Sonarr and Radarr, rebuilt for the phone:** tabs for Library, Activity, Wanted and
  Upcoming. Open an artist to see albums, EPs and singles apart, or a series by season and
  episode. Monitor, search or pick a release yourself from what the indexers offer. In Lidarr,
  add just one album, EP or single without monitoring the rest of the artist. New artists,
  series and movies start unmonitored, so nothing downloads unless you ask for it.
- **Send feedback** in Settings: report a problem or suggest an idea as a GitHub issue,
  with the app version and device already filled in, or copy those details to send
  them some other way.
- **Widgets on Home and Servarr:** new installs start empty. Tap the pencil, or press and
  hold a card, to add services, remove them or drag them into place. While editing, tap a
  card to change that service's settings. Each instance of a service is its own widget.
- **Scrutiny attribute history:** each S.M.A.R.T. attribute shows a small line of its recent
  values. Tap it for a chart over a week, month, year or all reports, with failed reports
  marked, like on Scrutiny's own dashboard.
- **One Docker experience:** Portainer, Dockhand, Komodo, DockMon and Dockge share the same
  screens. Each shows its stacks and containers, starts, stops and restarts them, updates
  stacks, shows logs and edits compose files, wherever the tool allows it. Tool-specific
  extras, such as Portainer's pause and rename or Dockhand's schedules, stay available.

### Changed

- iOS: the Tailscale card shows whether the VPN is on instead of trying to open the Tailscale
  app, which Tailscale took as a device-signing request. It links to the App Store only when
  Tailscale isn't installed.
- New backups are `.rackwarden` files. Backups from earlier versions (`.homelab`)
  can still be imported.
- The project folders are now `ios/` and `android/`, and the code uses the
  Rackwarden name throughout. Saved data keeps its place, so updating loses nothing.

## 2.0.1

A repair release. Please check two things if you used these screens in 2.0.0:

- **Nginx Proxy Manager, iOS:** saving a proxy host erased its Advanced config and switched
  off Force SSL, HSTS, websockets, caching and exploit blocking. Check the hosts you edited.
- **Portainer, iOS and Android:** saving a compose file removed the stack's environment
  variables. Check the stacks you edited.

### Fixed

- Nginx Proxy Manager on iOS shows each host's real switches and keeps its Advanced config.
- Nginx Proxy Manager on Android saves options you switch off.
- Redirects, streams and 404 hosts can be saved again. Their forms no longer offer an access
  list or an enabled switch, which Nginx Proxy Manager doesn't accept there.
- Portainer keeps a stack's environment variables, and saves nothing if it can't read them.
  Tested only against simulated replies.
- qBittorrent 5: pausing and resuming work, and so does signing in to 5.2 and later.
- qBittorrent on iOS accepts passwords with characters such as `&`, `%` and `+`.

## 2.0.0

The first release under the Rackwarden name, for iOS and Android.

### New

- **Forward auth:** use services behind a login proxy such as Authentik. Sign in to
  the proxy in the app or send custom headers, set per service. One sign-in can be
  shared by all services, which is on by default and can be turned off in Settings.
- **Two-factor codes:** Nginx Proxy Manager (authenticator), Beszel (emailed code)
  and Dockge (authenticator) ask for a code when they need one.
- **OAuth:** sign in to Beszel with its OAuth provider. Add `rackwarden://oauth` to
  the provider's redirect URIs.
- **Scrutiny:** drive health, temperatures and S.M.A.R.T. attributes, archiving and
  test notifications.
- **Dockge:** stacks and services, including agents, with start, stop, restart and
  update. Built for Dockge 1.5.0.
- **Sign in again from the card** when a session expires, on Home and Servarr.

### Changed

- New name, icon and welcome screen.
- Home and Servarr share the same layout.
- TrueNAS alerts are readable text with their date.
- The Telegram and Reddit contacts are gone.

### Fixed

- TrueNAS dashboards could stay empty because the app signed in too often.
- Expired one-time codes for Proxmox are no longer stored or sent again.
- The GitHub and Tailscale logos are visible in dark mode.

### Updating from 1.6.2

- On iOS, saved services stay when you update an app with the same bundle ID.
  Otherwise, move them with a backup.
- On Android, Rackwarden is a new app (`com.milangtoth.rackwarden`) and does not
  update Homelab 1.6.2. Move your services with a backup.
- Backups from 1.6.2 can be imported. Backups from 2.0.0 also open in 1.6.2, which
  skips Scrutiny, Dockge and forward auth settings.
- Backups keep custom proxy headers but never proxy sessions, so you sign in to the
  proxy again after importing.
