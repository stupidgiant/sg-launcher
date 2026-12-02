# sg-launcher

A launcher for the Galaxy S23+ built from the Marathon-style mosaic mockup: loud tiles, quiet function.

- **Home** – clock, Signal (with a people-waiting count, never message text), your latest Everyday render and day counter, Camera, EZ GO, Obsidian, Index, Focus, battery.
- **Index** – every app as a spec-sheet row with today's screen time. Rows turn red when over the limit set in `Config.kt`.
- **Focus** – Do Not Disturb plus a big countdown.
- **Setup** – long-press the lime clock tile. One-time permissions.

## Get it on the phone

1. Push to GitHub. The `build-apk` workflow builds a debug APK and attaches it to the `latest` release.
2. On the phone, download `app-debug.apk` from the release and install it (allow "install unknown apps" for your browser).
3. Open the app once, long-press the clock tile, and go through Setup: Home app, Usage access, Notification access, Do Not Disturb, Photos.
4. Settings → Apps → Choose default apps → Home app → SG.

## Night mode (AMOLED)

At night every tile loses its fill and keeps a thin coloured outline on pure black, so almost no pixels are lit.
By default it switches on between 20:00 and 07:00 (`Config.NIGHT`, `NIGHT_START`, `NIGHT_END`).
Set `NIGHT = NightMode.SYSTEM` to follow Samsung's dark mode instead (Settings > Display > Dark mode > Turn on as scheduled > Sunset to sunrise).
Tap the battery tile on Home to cycle AUTO / NIGHT / DAY by hand.

## Tweak

Everything personal is in `app/src/main/java/app/stupidgiant/launcher/Data.kt` (`Config`):
Everyday start date (day 1 = 2020-01-15, which gives 2514 on 2 Dec 2026), the renders folder (`Pictures/Everydays`), focus length, the four home apps, and the per-app daily limits.

## Known limits

- The lock screen can't be replaced by an app on Android; see the notes in the design canvas.
- Focus mode releases Do Not Disturb when you open the app after the timer ends (no background alarm yet).
- Samsung's swipe-up gesture sometimes needs "Home app" to be set explicitly; test early.
- Not built or run yet: the first CI run is the first compile.

Fonts (Anton, Archivo, JetBrains Mono, DotGothic16) are SIL OFL, from Google Fonts.

## Pinned page, drawer and swipes

- Swipe left on Home: the pinned page (Spotify, Bank, Maps, Balatro, Chess). Swipe right to return.
- Swipe up on either page: the drawer, A to Z with search, listing only apps that are not pinned.
- Apps are found by package name, then by label. Edit `Config.PINNED`, `Config.BANK` etc. in `Data.kt`.
  If a pinned app isn't found, tapping it opens the drawer instead.
