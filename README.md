# Streakly

- `web/` — the website (Netlify publishes this folder). The Android app shows this same website, so **any change here updates both the website and the app** — no new APK needed.
- `web/firebase-config.js` — paste your Firebase settings here (one time).
- `android/` — the Android app. GitHub builds the APK automatically (see the **Actions** and **Releases** tabs) only when something in this folder changes.
- `firestore.rules` — security rules to paste into Firebase → Firestore → Rules.

## Home-screen widgets (Android app)

Long-press the home screen → Widgets → **Streakly**:

- **Streakly · Habits** — today's habits in a scrollable list with a **Done** button (habits with a daily goal show **+1** and a `2/5` counter). Long names are shortened automatically (`WidgetLogic.shortName`).
- **Streakly · Streak** — your daily streak (days in a row with every habit done), today's progress and this week (Sunday to Saturday).

How it works: the website (`syncNativeWidgets()` in `web/index.html`) sends a snapshot of your habits to the app; the widgets draw from it. A tap on a widget updates the widget instantly and is queued; the website saves it to Firebase the next time the app is opened. Open the app once after updating so the widgets get their first snapshot.

## Signing key

The APK signing key is not stored in this repo. The build reads it from two repository secrets: `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD`. Never upload a keystore file or password here.
