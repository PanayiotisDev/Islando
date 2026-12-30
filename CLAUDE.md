# Islando

Kotlin and Compose overlay app that shows music, calls and timers around the camera. Package `dev.islando.app`. Read `docs/ARCHITECTURE.md` before larger changes and `DESIGN.md` before UI work.

This repository is **public**. Never write personal information into code, documents, commits, issues or releases: no private mail addresses, phone serials, names of contacts or apps from someone's phone, no screenshots with real content, no links to private chats or repositories. Commit with GitHub's noreply address.

## Rules

- No ads, analytics, root, themes, weather or clocks, and no internet permission. Little battery use, smooth 120 Hz motion.
- The size sliders change the visible island only, never the idle dot behind the camera.
- Swipes: left from the circle shows the next app, endlessly; left from the pill removes what it shows; right brings back what was removed and still has a notification, never by opening an app. A quick swipe acts at once.
- Vibrate, silent, ring and the volume slider keep one size.
- Do not use names of other companies' products for features of the app.
- Match the existing style: small files, few comments, only claims that were checked.

## Getting a change out

1. Work on a branch, run the tests, push. `.github/workflows/build.yml` tests, signs and publishes a pre-release `v1.0.N`.
2. Try it on a phone. There is no emulator in a cloud session; say plainly what was not seen running.
3. Merge to `main` only when the owner says that it works. That publishes a normal release, which everyone sees.

The secrets `RELEASE_KEY` (base64 of the keystore) and `RELEASE_PASSWORD` sign the app. Never replace the key: an APK signed with another one cannot update the app. Never commit a keystore. `versionCode` stays 1 so that an older build can be installed again; `versionName` ends with the build number.

## Commands

- Cloud session without an Android SDK: `bash scripts/cloud-setup.sh` once (needs `dl.google.com`).
- `./gradlew testDebugUnitTest lintDebug assembleRelease`

## Code

- New behaviour starts in `core/`, with a test. `IslandHarness` drives the reducer; `IslandReducerRandomTest` must know every new event and action.
- New colours, text or icons on the island go through `IslandTheme.look`, never `Color.Black` or `Color.White`, because the island can have any colour (`fill`); on a coloured button use `onFill`.
- `core/ProblemReport.kt` ends up in public: nothing in it may name an app, a message or a person.
- Notifications: the types a listener gets are chosen in the manifest for a first grant only. Later only the user can change them.
- Mimic takes a yes from the island only if it comes from this app with its key; a new package name or key needs a change there too.
