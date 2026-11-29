# Streakly

- `web/` — the website (Netlify publishes this folder). The Android app shows this same website, so **any change here updates both the website and the app** — no new APK needed.
- `web/firebase-config.js` — paste your Firebase settings here (one time).
- `android/` — the Android app. GitHub builds the APK automatically (see the **Actions** and **Releases** tabs) only when something in this folder changes.
- `firestore.rules` — security rules to paste into Firebase → Firestore → Rules.
