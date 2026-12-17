# KotoKey v0.9.3 — one-piece translation, clearer AI status

versionCode 19 · installs over v0.9.2.

- **Messages are never split.** The whole message (up to 1,500 characters) goes to the translator in one piece, so there are no boundaries and the full context is kept.
- **The ✨ AI status is honest:** the translation bar shows "✨ AI thinking…" while the on-device AI works. If the AI fails, the bar shows "✨ AI failed: <reason>" and keeps the basic translation, instead of "AI coming…" forever. After 30 seconds without an answer it says "no answer".
- The last AI error is shown in Settings → Smart mode and included in **Report a problem**.
- Requests made out of date by more typing are skipped, so the AI answers the latest text sooner.
