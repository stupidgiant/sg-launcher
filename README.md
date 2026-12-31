# sg-launcher

A launcher (now on the Xiaomi 15T Pro, first built for the Galaxy S23+) built from the Marathon-style mosaic mockup: loud tiles, quiet function.

- **Home** – clock, Signal (with a people-waiting count, never message text), your latest Everyday render and day counter, Camera, EZ GO, Obsidian, Index, Focus, battery.
- **Index** – every app as a spec-sheet row with today's screen time. Rows turn red when over the limit set in `Config.kt`.
- **Weather** – the temperature now, the day's high/low and hourly curve sit on the clock tile's bottom rail (Open-Meteo; uses the location in today's daily note; the last forecast is kept for offline).
- **Idea bucket** – the IDEA card on Today turns a typed idea into a note in `07 - Content` from the vault's content template (Status: Idea).
- **BAC card feed** – every approved BAC Honduras card movement lands in SPEND by itself (see below).
- **Focus** – Do Not Disturb plus a big countdown.
- **Setup** – long-press the lime clock tile. One-time permissions.

## Get it on the phone

1. Push to GitHub. The `build-apk` workflow builds a debug APK and attaches it to the `latest` release.
2. On the phone, download `app-debug.apk` from the release and install it (allow "install unknown apps" for your browser).
3. Open the app once and go to Settings (search "settings", or hold the battery tile and tap SETTINGS). Turn on everything marked OFF: Home app, Usage access, Notification access, Do Not Disturb, Photos.
4. Settings → Apps → Choose default apps → Home app → SG.

## Xiaomi 15 / 15T Pro (HyperOS)

- **Screen**: the 15T Pro (1280 x 2772) is the same shape as the 390 x 844 design. The Xiaomi 15 (1200 x 2670) is a little taller: the mosaic fills the width, stays pinned under the status bar, and the spare sliver sits at the bottom.
- **Navigation**: HyperOS only allows full-screen gestures with its own launcher. With SG as Home you get the three-button bar; the layout detects it and sits above it instead of under it. SG's own swipes (left/right pages, up for drawer, down for shade) all still work.
- **144 Hz**: SG asks for the panel's top refresh rate so tile animations are smooth.
- **Keep it alive**: in Settings, the XIAOMI rows open Autostart, Battery saver (set *No restrictions*) and Other permissions. Without them HyperOS kills the WhatsApp count and the band buzz.
- Camera and Gallery tiles open Xiaomi's apps (Samsung and Pixel ones are still tried as fallbacks).

## Night mode (AMOLED)

At night every tile loses its fill and keeps a thin coloured outline on pure black, so almost no pixels are lit.
By default it switches on between 20:00 and 07:00 (`Config.NIGHT`, `NIGHT_START`, `NIGHT_END`).
Set `NIGHT = NightMode.SYSTEM` to follow the phone's dark mode instead (Xiaomi: Settings > Display > Dark mode > Schedule).
Tap the battery tile on Home to cycle AUTO / NIGHT / DAY by hand.

## Tweak

Everything personal is in `app/src/main/java/app/stupidgiant/launcher/Data.kt` (`Config`):
Everyday start date (day 1 = 2020-01-15, which gives 2514 on 2 Dec 2026), the renders folder (`Pictures/Everydays`), focus length, the four home apps, and the per-app daily limits.

## Known limits

- The lock screen can't be replaced by an app on Android; see the notes in the design canvas.
- Focus mode releases Do Not Disturb when you open the app after the timer ends (no background alarm yet).
- Samsung's swipe-up gesture sometimes needs "Home app" to be set explicitly; on Xiaomi there are no system gestures with any third-party launcher (see above).
- First CI builds failed on the Android SDK setup step; fixed by using the SDK already on the GitHub runner.

Fonts (Anton, Archivo, JetBrains Mono, DotGothic16) are SIL OFL, from Google Fonts.

## Pinned page, drawer and swipes

- Swipe left on Home: the pinned page (Spotify, Mail, Bank (swipe up = PayPal), Maps (tap = Google Maps, hold = directions to the home of the country you're in (`Config.HOMES`), hold + drag left = Google Maps, right = Organic Maps), Balatro, Chess). Swipe right to return.
- Swipe up on either page: the drawer, A to Z with search, listing only apps that are not pinned.
- Apps are found by package name, then by label. Edit `Config.PINNED`, `Config.BANK` etc. in `Data.kt`.
  If a pinned app isn't found, tapping it opens the drawer instead.

## Over other apps

- **Recent apps** (`Recents.kt`): cards of the last apps, opened by the left bar of HyperGesture SG through the `app.stupidgiant.launcher.RECENTS` action. Asked for twice it jumps to the last app. CLOSE ALL (`Clean.kt`) has the accessibility helper press the button on the phone's own recents, behind our curtain; hold it to open that screen by hand.
- **Message pop-ups** (`MsgPop.kt`): new chat messages (and ringing calls) over any app, glitching in from the right, with REPLY and READ. Settings > Over other apps > *Hide Xiaomi's pop-ups* turns off each chat app's own so only ours shows.
- **Settings by proxy** (`Robot.kt`): joins a Wi-Fi network, flips Wi-Fi and hides those pop-ups by pressing the phone's own settings behind a curtain.
- **Panels** (`PanelWindow.kt`): messages and settings are a layer of the accessibility helper that follows your finger, a side column when the phone lies down. Typing a reply still opens a small screen (`ShadeActivity`), which HyperOS only allows with *Open new windows while running in the background* on; with it off, you type in the layer itself.
- **Year in review** (`Year.kt`): comes up once on December 31 from 18:00; always in Settings > Log.

## CD wall (Spotify)

Tap the Spotify tile (Home or the pinned page) to open the CD wall: your albums playlist as jewel cases.
Hold the tile to open Spotify itself.

- **Artist stacks**: any artist with two or more albums gets a stack, one CD case per album, with the favourite in front. Tap it to play the favourite; swipe or hold it to fan out all their albums.
- **Hold any CD** for a menu: play, open in Spotify, make favourite, mark offline. Until you pick one, the favourite is the artist's first album in the playlist.
- **Offline**: Spotify's API can't see what's downloaded on the phone, so you mark albums yourself (hold → MARK OFFLINE). They get the NO SIGNAL REQUIRED sticker and show under the ⬇ OFFLINE chip.
- **In the bag**: a second, small playlist (the few albums in rotation right now) sits on top as a zip-up CD wallet. It defaults to your rotation playlist; change or clear it in setup (hold `SG—CD · ↻`). Turn on download for that playlist in Spotify: everything in the bag gets the NO SIGNAL REQUIRED sticker automatically, and its covers show on the Spotify tiles on Home and the pinned page.
- **All albums**: every album A–Z; the chips filter to one artist, in release order. Tap = play.
- **Bottom bar**: what's playing on your account, with play/pause. Tap it to open Spotify.
- Tap `SG—CD · ↻` in the header to sync again. Covers are saved on the phone, so the wall works offline (playing still needs Spotify to reach the internet, or the album downloaded in Spotify).

### One-time setup

1. Go to <https://developer.spotify.com/dashboard>, log in, **Create app**. Any name. Redirect URI: `sglauncher://spotify/callback`. Tick **Web API**. (Development mode needs Spotify Premium on the account that owns the app.)
2. Copy the app's **Client ID**.
3. In Spotify, share your albums playlist → copy link. It has to be a playlist you own.
4. Open the CD wall, paste both, **Save**, then **Connect**. Spotify asks you to agree once in the browser and sends you back.

You can also put both in `Config.SPOTIFY_CLIENT_ID` and `Config.ALBUMS_PLAYLIST` instead of pasting.

Playback goes through Spotify's Web API to this phone. If Spotify isn't running yet, the first tap opens the album in Spotify and starts it a couple of seconds later.

## Builds

CI builds on every push to `main` and on pull requests. Builds are signed with `app/debug.keystore` (in the repo on purpose: a debug key, not a secret), so each new APK installs over the last one.

## Doomscroll

The black-and-white tile on the pinned page. Instagram (30 min), Reddit (45), Pinterest (45), ArtStation (60) and
Google Arts & Culture (no limit). Each fills up as you use it today; when full it greys out and won't open.
Hold a row to change its limit (only before it's full). Double-tap a row for the website instead of the app; time on the website counts toward the same limit.
Limits reset at midnight. Needs Usage access; with the
accessibility helper on, it also sends you Home if you open a capped app some other way or run out inside it.

**Emergency unlock:** tap a full row; the phone shows 6 letters. On your PC open `tools/unlock.html`
(paste the PC key once: Doomscroll > hold the title), type the letters, enter the 6 digits on the phone.
It opens that app once and locks again as soon as you're back on the launcher.

## Today (THE VAULT)

Swipe right from Home (the page on the left) — it replaced the widgets page, which is still in Settings > WIDGETS. The orange tile opens Obsidian and shows the open count. It reads THE VAULT that Resilio syncs to the phone;
the launcher finds the folder by name, so it needs **All files access**.

- Tasks are the `- [ ]` lines in today's daily note (`01 - Daily Log/YYYY/MM/YYYY-MM-DD.md`), plus open ones from the last 7 days.
- Blocks: **#scan** → Scanning, **#content** → Content, **#personal** → Personal. Without a tag it guesses from the words ("scan", "record", "post"…), Personal by default.
- Morning sort: **Today** keeps it, **Later** moves it to tomorrow's note with `[moved:: n]`, **Save** parks it in `Parked.md`.
  At 3 moves the pink BRO, PLEASE card shows up: Do it, Shrink (rewrite as a smaller step) or Drop (`- [-]`).
- Tap a task to tick it (adds the Tasks plugin's `✅ date`). Hold it for **doing now** (only that task stays on screen). Swipe it sideways until it buzzes and let go to send it to tomorrow.
- Written on the PC, seen on the phone: while the launcher is open it notices changes in the vault (`VaultWatch.kt`) and re-reads; if both sides wrote in the journal, both keep their lines.
- CAL uses the zbar colours and journey milestones; a dot marks days with a render in `Pictures/Everydays`; work-time purple needs `99 - System/work-stats.json` (output of zebar's work-stats.ps1) in the vault.
- Tabs at the bottom: **CAL** (month, plus notes in the `Travel` folder with `date:` frontmatter), **BODY** (`SleepHours:` frontmatter, `#exercise` tasks), **WEEK** (phone time, task counts).
- Content also lists notes in `07 - Content` with `Status: Idea` or `Draft`. Save sets `Status: Parked`, **Posted** sets `Status: Published` and `Posted: <date>`.
  A content task that links a note (`[[Name]]`) has a POSTED button too: it ticks the task and marks the note.
- Habits write the daily note's frontmatter (WaterIntake, brushAM/PM, skinAM/PM). Tap water +1, hold −1.
- 09:00 every day: a notification with how many tasks wait (Gadgetbridge sends it to the band). Time in `Config.BUZZ_AT`.

## LOG (5th hub tab)

Swipe left of Home to the hub and tap **LOG**. Everything here stays in the launcher's private storage: clearing app data or uninstalling deletes it.

- **JOURNAL**: one entry a day, saves as you type. ◀ ▶ walks the days, tap the date for a calendar. The week squares fill as you write.
- **SPEND**: + EXPENSE / + RIDE in EUR, typed by hand. Rows are grouped by week; tap one to fix it or remove it (tap REMOVE twice).
- **EVERYDAYS**: pick your renders folder (OneDrive if Android lists it, or a synced copy) and the day counter follows the newest image named `MM.DD.YY…` or `YYYY-MM-DD…`, subfolders included. Without a folder it counts from 15.01.2020. A `*` means the last refresh failed and the number is cached.
- **TO-DOS**: hide Today's tasks and the Obsidian tile's open count for a quiet day. Holding the TODAY header does the same.

## Rides

**RIDES** on page two (or Settings > LOG > RIDES). Set a weekly cap and tapping Uber or Cabify from SG asks for an estimate first, LOG + GO opens it. SOS opens without logging. Over the cap it says CAP HIT; EMERGENCY still opens once. Resets Monday. A cap of 0 turns it off.

## Find

The lock screen is ours too (`LockCover.kt`): the helper draws it over the phone's when the screen wakes, and takes it away at the first touch, on a call, an alarm or the camera. Unlocking itself stays the phone's.

Nothing of the phone's shows for Wi-Fi, Bluetooth, data, hotspot, plane, GPS, NFC or the sound output: Android lets no app flip those, so the accessibility helper presses the phone's page behind a curtain (`Robot.kt`). Sound can be moved directly once SG is allowed "Change media output" (`Route.kt`). New devices pair in our own panel.

Typed commands happen right there, nothing opens and nothing asks: `timer 10 pasta` (our own timer: on Home, in the top bar, in search and as a notification; a volume key silences it), `todo buy milk`, `log rendered a pole`, `water`, `wifi`, `dnd`, `rotate`, `silent`, `vibrate`, `ring`, `brightness 40`, `volume 30`, `lock`. Units convert like money does: `40 oz`, `40 oz a libras`, `5'11`, `180 c`, `2 tazas en ml`.

Search also does things: `alarm`, `alarm 7:30`, `timer 10`, `1h 30m timer`, `torch`, `camera`, `gallery`, `calculator`, `calendar`, or a phone number (Spanish words work too). Press Go to run the top result. App names forgive one typo and match initials (`gm` = Google Maps).

Tap the FIND header (or Settings > LOG > SEARCH ORDER) to rank where results come from and clear recent searches. With nothing typed, FIND shows your recent searches. INDEX ranks apps by time used today (needs Usage Access).

## REF capture

On Today, **PHOTO** opens the camera and **NOTE** is words only. From any app, Share → **SG REF** saves text, links or images.
Photos and shares are saved straight away; typing a line or #tags afterwards is optional.

- Each capture is its own note in `REF/YYYY/MM/` in the vault, linked from today's daily note.
- The vault gets a 2048 px copy of each image. Camera originals stay in `Pictures/REF`.
- Camera and note captures store the phone's location (asks once). Shared photos only use what the file itself says.

## Post-it (top of Today)

Tap to write, saves as you type. Pull it off sideways when the errand's done: it goes to **TORN OFF** (kept a week) where BACK puts it on top again and VAULT files it in today's daily note under `#### Post-it`. Hold the note to file it in the vault without tearing it.

## Receipts

SPEND > **RECEIPT** (or LOG > RECEIPT): take a photo, the total, shop and currency are read on the phone (ML Kit, offline), converted to euros and added. The photo is deleted straight away and the new row opens so you can fix it.

## Currencies

Any currency works: `100 pln`, `50 zł to eur`, `20 £`, `3000 huf`, or any ISO code. With no target you get where you are (the network's country), euros, dollars and lempiras.

## Night status bar

At night SG hides the system status bar while it's on screen and draws its own in orange (time, chats waiting, battery). Swipe down from the top for notifications as usual.

## SG Standby

Settings > STANDBY WHILE CHARGING, pick **SG Standby** and "while charging". Charging (wireless pad included) shows the time, time till midnight as 24 hour cells, and the Focus timer, in orange on black.

## Where your things live in THE VAULT

- **Journal**: in that day's daily note, under `# Journal` (after the date line, before `#### To-do`).
- **Spending**: `Spending/2026-12.md`, one note per month: a table of date, time, what, €, expense/ride, with the month's totals in the frontmatter. Edit it in Obsidian and the launcher follows.
- **Post-its**: `Post-its/2026-12-09 12.31.md`, one note each, with `created`, `status` (on-top / torn) and `torn` times. Tearing one off never deletes it.
- **Launcher settings** (tiles, hidden apps, limits, orders, Spotify setup): `SG/backup/sg-backup.json`, restored after a reinstall.

## BAC card feed

BAC Honduras emails every card movement. `tools/bac-feed.gs` is a tiny Google Apps Script that runs in the Gmail account
that gets them (alejo.caste) and hands those emails to SG; SG reads them and adds the approved ones to SPEND.

1. script.google.com → New project → paste `tools/bac-feed.gs` → Save.
2. Deploy → New deployment → **Web app**, Execute as **Me**, access **Anyone** → Deploy → allow Gmail (read only).
3. Run the function `link`; copy the link from the log onto the phone's clipboard.
4. SG: Settings → LOG → **BAC CARD FEED** → tap. It links and reads this month's emails.

After that it checks every 10 minutes while Home or SPEND is open (nothing happens offline; it catches up later).

- Euros go in as they are; lempiras or dollars are converted to euros with the last rates, and the label keeps the original (`STORE · 500.00 HNL`).
- Declined movements are skipped. Uber / Cabify / Bolt charges become rides.
- If you already logged it by hand (a ride estimate from the gate, or an expense of the same amount that day), that row takes the card amount and keeps your words.
- In the vault the Type column says `expense · card` / `ride · card`. Removing a card row on the phone keeps it removed.
