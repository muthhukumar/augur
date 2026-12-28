# Augur

A context-aware Android home screen that predicts the apps, shortcuts and widgets you are about to
need. Everything runs on the device; the app makes no network calls at all.

<table>
  <tr>
    <td align="center" valign="top" width="25%">
      <picture>
        <source media="(prefers-color-scheme: light)" srcset="design/screenshots/home-light.webp">
        <source media="(prefers-color-scheme: dark)" srcset="design/screenshots/home.webp">
        <img src="design/screenshots/home.webp" width="220" alt="Augur home screen showing a missed call card for Maya Chen, two rows of suggested apps with a partially filled limit disc on Photos, a five-icon dock, and the search bar with timer, Do Not Disturb, and flashlight buttons">
      </picture>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/search-apps.webp" width="220" alt="Search screen showing installed apps over the dimmed wallpaper, six quick-action buttons above the Search or do field, and the keyboard">
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/limit.webp" width="220" alt="Hold card for Photos showing today's opens, a daily limit bar chart over the last 14 days with a draggable line, and actions for Not now, Keep in dock, App info, and This row">
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/learned.webp" width="220" alt="What Augur learned screen showing a 7-day bar chart of how often opened apps were already in front of you and an hour-by-hour grid of the busiest apps across the week">
    </td>
  </tr>
  <tr>
    <td align="center" valign="top"><sub><b>Home:</b> people you call, the apps you probably want now, a dock that never changes, and search on one sheet of glass</sub></td>
    <td align="center" valign="top"><sub><b>Search:</b> every app A–Z over your wallpaper, quick-action buttons, and a field to type what you want</sub></td>
    <td align="center" valign="top"><sub><b>Hold an app:</b> today's opens, a line you can drag over the last 14 days to set a daily limit, and quick actions</sub></td>
    <td align="center" valign="top"><sub><b>What Augur learned:</b> how often the app you wanted was already on home, and your week hour by hour</sub></td>
  </tr>
</table>
<p align="center"><sub>Screenshots come from the Android emulator and show made-up data.</sub></p>

> [!IMPORTANT]
> **This is a self-hosted template, not a hosted service.**
>
> I built Augur for my own use and publish the source so you can run your own copy.
>
> - There is **no public instance**, no sign-up, and no account you can use.
> - I **do not provide** credentials, API keys, or access to anything of mine.
> - Prebuilt APKs may be published under [Releases](https://github.com/muthhukumar/augur/releases), signed with my key and provided as-is. You can also build the app yourself.
> - It is provided **as-is**: no uptime, support, or update guarantee.
>
> Augur is fully offline, so there is nothing to connect. Build it, install it, set it as your home
> app.

**Status:** personal project. Android only, portrait phones. No accounts, no analytics, no network
permissions.

## What's inside

- **Home screen** — widgets, and on one sheet of clear glass the people you call, suggested apps, a dock
  that never changes and search. Every app is a small sign; only the few you probably want now stand on a
  disc of their colour. No app grid there; every app A–Z sits behind search, where apps you haven't opened for
  weeks fade.
- **No edit mode** — hold any part of home for its own small menu; hold and drag an app or a widget to
  move it.
- **What is going on now** — above the suggested apps, at most three things, the first one open: calls,
  directions, installs with their real progress, an app you open about now on most days (it stays for as long as you
  usually take to come back to it, for a second payment say), the app you were in before a long detour, how long until
  your alarm at night, when the battery runs out, new apps, and anything Augur needs.
- **Your day** — with Northstar and Atlas on the phone, home shows the
  task for now (done, or given back in an hour, this evening, when you're home), asks in the morning which one matters
  most, and offers what you saved to read at night. "Close the day" moves what's left to tomorrow, checks the alarm and
  turns the phone quiet and grey until it rings. The hours are yours, learned from when you put the phone away.
- **Small things from your own apps** — a word from Fluency in the morning, answered on home; Braine's next game in the
  evening until you have played one; and one line when Parcel has updated an app, with what is new in it.
- **How much head you have left** — with Ascend on the phone, the glass your apps stand on is a tank: the water behind
  them sinks through the day, with the number at its surface. In the red zone it turns red, and a card says which app
  went past its limit, and by how much. A tap on the number opens Ascend.
- **People you call** — you choose who, Augur learns when from the phone's call log. At the time you usually
  talk, or after a missed call, that person opens up with a call button. A tap on a face calls.
- **People, not numbers** — who is waiting for an answer, by face.
- **Your own limits** — a daily number of opens per app, set by dragging a line over your last 14 days. The
  disc fills up through the day and turns red past it. Nothing is ever blocked.
- **Out of the way** — pinch home and all of it goes into a corner, so the wallpaper is free: into a glass bubble,
  a black hole that sucks it in, or a black cat in its pool. Each has its own way in and out, and lights up when someone
  writes or it is time to call. A tap opens home again; holding it chooses another, or a different one every day. Home can
  also always start put away: it opens on a tap and stays open until the phone was locked for a while
  (how long, it learns from your own breaks).
- **Wallpapers** — seventeen of its own, some of them in black and in white, set on home, the lock screen or both; or your
  week, drawn as a wallpaper.
- **Music** — what plays, with its cover, a bar to seek and the controls. It goes ten minutes after the
  music stops, and offers itself when and where you usually listen, saying how often that was.
- **Search that does things** — "alarm 7:30", "timer 10", "call Amma", "12*7", switches like Wi-Fi, and
  every app. All your apps are there at once over your wallpaper; as you type, the ones that match come down to the
  field and grow, the best one right above it.
  It asks your own apps too: what Northstar and Atlas find stands among the results, and what sounds like it is in
  Seal opens Seal, which looks for it behind your finger and tells Augur nothing.
- **Hold an app** — it grows into a card: how often you opened it, your limit, its notifications, its
  shortcuts, and "Not now".
- **On-device context** — event logging and context sampling into an encrypted Room database.
- **One learned ranker** — a small model over eleven signals (how often and how recently you use an
  app, the time, the place, the app you were just in, …). It ships with sensible weights and refits
  them to your own launches every week, on the phone. Each week it is checked against plain habit
  on days it hasn't seen; if habit does better, habit ranks the row.
- **What Augur learned** — how often the app you wanted was already in front of you, your week hour by
  hour, what the ranking goes by, and a button to learn now.
- **Measurement** — a replay harness that ranks your real history week by week, and data export.

**Non-goals:** icon packs, theming engines, folders, desktop grids, gesture-customisation menus,
cloud sync, accounts, ads, tablets and foldables, Play Store distribution.

## Screens

### Put away

Pinch home and it tucks into a corner so the wallpaper stays clear. A tap opens it again; holding it picks another shape.

<table>
  <tr>
    <td align="center" valign="top" width="33%">
      <img src="design/screenshots/put-away-bubble.webp" width="240" alt="Home pinched into a glass bubble in the bottom-right corner over the heron wallpaper">
    </td>
    <td align="center" valign="top" width="33%">
      <img src="design/screenshots/put-away-black-hole.webp" width="240" alt="Home pinched into a black hole with a glowing ring in the bottom-right corner over the heron wallpaper">
    </td>
    <td align="center" valign="top" width="33%">
      <img src="design/screenshots/put-away-cat.webp" width="240" alt="Home pinched into a black cat in a glowing pool in the bottom-right corner over the heron wallpaper">
    </td>
  </tr>
  <tr>
    <td align="center" valign="top"><sub><b>Glass bubble:</b> home tucked into the corner as a bubble</sub></td>
    <td align="center" valign="top"><sub><b>Black hole:</b> home tucked into the corner as a black hole</sub></td>
    <td align="center" valign="top"><sub><b>Black cat in its pool:</b> home tucked into the corner as a cat</sub></td>
  </tr>
</table>

### Cards, people, search and wallpapers

<table>
  <tr>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/home-with-word.webp" width="220" alt="Home screen with a Fluency card above the glass sheet showing the word organization, its pronunciation, and a Show button">
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/people.webp" width="220" alt="People you call screen with a Find someone field and a checklist of contacts showing when you usually talk">
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/search-alarm.webp" width="220" alt="Search screen after typing alarm 7:30, showing the alarm time preview and an alarm button above the search field">
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/wallpapers.webp" width="220" alt="Wallpaper settings screen showing the current wallpaper tone, Auto, Light, and Dark text options, a row of Augur wallpapers, and the start of Your week as a wallpaper">
    </td>
  </tr>
  <tr>
    <td align="center" valign="top"><sub><b>Morning word:</b> a Fluency card sits above the glass so you can check and answer it on home</sub></td>
    <td align="center" valign="top"><sub><b>People you call:</b> choose who shows on home; Augur learns when you usually talk</sub></td>
    <td align="center" valign="top"><sub><b>Search actions:</b> type "alarm 7:30" to set an alarm right above the search bar</sub></td>
    <td align="center" valign="top"><sub><b>Wallpapers:</b> pick one of Augur's wallpapers, choose light or dark text, or draw your week</sub></td>
  </tr>
</table>

## Architecture

```
Android app ──► encrypted Room database (events, context, predictions)
                 └─ on-device prediction engine
```

- Kotlin, Jetpack Compose, multi-module (`core/*`, `engine`, `feature`, `eval`, `benchmark`).
- The UI is [Tint](https://github.com/muthhukumar/tint) (`dev.tint:tint`), without Material.
- No backend, no Firebase, no HTTP client, no analytics SDK.
- The app needs to be selected as the **default home app** to work as a launcher.

## Requirements

| | Required | Notes |
|---|---|---|
| JDK | 25 | Bundled with Android Studio (JBR 25) |
| Android Studio | Latest stable | Or the command-line SDK |
| Android device | API 37+ (`minSdk` 37) | `targetSdk` 37 — a recent Android release is required |
| Gradle | 9.9.1 | Wrapper included |

## Build and install

```bash
git clone https://github.com/muthhukumar/augur.git
git clone https://github.com/muthhukumar/tint.git
cd augur

# Recommended: change app/build.gradle.kts
#   applicationId = "com.muthukumar.augur"
# to something you own.

./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Tint is an MIT-licensed design system at [muthhukumar/tint](https://github.com/muthhukumar/tint).
Gradle builds against the Tint checkout in `../tint` when it is present (`-PtintLocal` also forces
it). Without that checkout it falls back to the published `dev.tint:tint` package on GitHub
Packages, which needs a token with `read:packages`.

To look at home without a phone, `tools/sim.py --help` describes the local simulator helper (it uses the apksim tool and is not needed to build or use Augur).

Release build, signed with **your** key — create a git-ignored `keystore.properties`:

```properties
storeFile=your-release.keystore
storePassword=…
keyAlias=…
keyPassword=…
```

then `./gradlew assembleRelease`.

After installing, open **Settings → Apps → Default apps → Home app** and choose Augur. Without that
it cannot act as a launcher.

## First run

1. Set Augur as the default home app.
2. Grant the permissions onboarding asks for. These are what make predictions possible — usage
   access is the important one.
3. Use the phone normally. The row works from the first day and learns your habits weekly.
4. Open **Settings → What Augur learned** to see what ranks the row and how well it did last week.

## Configuration

There are no keys or server settings. All tuning is in the app's own settings.

To see how a change to the ranking would have done on your own history, export the database
(**Settings → Data**) and run `make replay DB=augur.db`.

App name and icon live in `app/src/main/res/values/strings.xml` and `app/src/main/res/mipmap-*`.
Change them if you distribute your build, so people do not confuse it with mine.

## Data ownership

- **You own your data.** Events, context samples and predictions stay in the app's encrypted
  database on the device.
- It never keeps the words of a notification, the name of a song or the title of a meeting. Of your contacts it
  keeps only which ones you chose to have on home. The call log is read when needed and never copied.
- Nothing leaves the phone. There is no sync, no backup and no upload.
- Uninstalling the app deletes the database. Use the built-in export first if you want to keep it.
- Because this is a launcher, it can see which apps you open. That is the point of the app, and the
  reason to build it yourself rather than install someone else's build.

## Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| Home button opens the old launcher | Augur is not the default home app | Settings → Apps → Default apps → Home app |
| Predictions stay empty | Usage access not granted | Settings → Apps → Augur → Permissions |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Same app ID, different signing key | Uninstall the old app or change `applicationId` |
| `minSdk` error at install | Device below API 37 | Use a newer device or lower `minSdk` at your own risk |
| Gradle sync fails | Wrong JDK selected | Android Studio → Settings → Build Tools → Gradle → Gradle JDK → 25 |

## License

MIT. See [LICENSE](LICENSE). Bundled third-party assets and their licenses are listed in
[NOTICE](NOTICE).

The license covers the code. If you publish your own build, please use a different app name and
icon so users do not confuse it with mine.

## Security

This is a personal project published as open source. There is no server and no secret to protect.
If you find a security problem in the code, please report it privately with GitHub's
[private vulnerability reporting](../../security/advisories/new) rather than in a public issue.

## Contributing

This is a personal project published as open source. **I am not accepting pull requests or feature
requests**, and issues are not monitored. Fork it and make it your own. That is what it is for.
