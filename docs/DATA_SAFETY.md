# Google Play Data Safety checklist (v0.11.0)

Answers for Play Console → App content → Data safety, based on what the v0.11.0 code does.
Re-check them against the current SDK disclosures before submitting (marked **verify**).

## Overview questions

| Question | Answer | Why |
|---|---|---|
| Does your app collect or share any required user data types? | **Yes** (because of SDKs, see below) | KotoKey's own code sends no user data to the developer. Google ML Kit and Play Billing do send some data to Google. |
| Is all user data collected by your app encrypted in transit? | **Yes** | All network traffic is HTTPS (`usesCleartextTraffic="false"`). |
| Do you provide a way for users to request that their data is deleted? | **Yes** | All data is on the phone: Settings → About → Forget my typing history, clear clipboard, uninstall. Nothing is held on a developer server. |

## Data types

Data that is processed only on the phone and never sent off it is **not "collected"** under
Play's definition, so typed text, learned words, clipboard history and flashcards are *not*
declared as collected.

| Data type | Collected? | Shared? | Purpose | Notes |
|---|---|---|---|---|
| Purchase history | **Yes** (Google Play Billing) | No | App functionality (unlocking Premium) | Purchase record and token, handled by Google Play. **verify** against Play Billing's data disclosure. |
| App interactions / diagnostics (ML Kit) | **Yes**, by Google ML Kit | No | Analytics / diagnostics by the SDK provider | ML Kit may log device model, OS and app version, and API performance metrics. **verify** on Google's "ML Kit data disclosure" page. |
| Device or other IDs | **verify** | No | | Declare if ML Kit's current disclosure lists an identifier. |
| Audio (voice typing) | No | No | | Audio goes to the phone's speech recognition service (a system service), not to KotoKey or its SDKs. |
| Messages, text typed, contacts, location, photos, files, financial info, health | No | No | | Never leave the phone. |
| Crash logs | No | No | | Kept on the phone; only shared if the user copies them out themselves. |

Data is not used for advertising, is not sold, and is not shared with third parties beyond
the SDK providers acting for the app.

## Other Play Console declarations

- **Accessibility API:** the floating translator is an AccessibilityService that is *not* an
  accessibility tool (`isAccessibilityTool` not set). Fill in the Accessibility declaration:
  purpose (translate on-screen text when the user taps the bubble), a description of the
  in-app prominent disclosure and consent (Settings → Translation → Floating translation
  bubble → "Agree and open settings"), and a short video of the flow. Play reviews these
  strictly. If it's rejected, publish without the floating translator (see blockers).
- **Permissions:** RECORD_AUDIO (voice typing, on first use), POST_NOTIFICATIONS (optional
  reminder), RECEIVE_BOOT_COMPLETED (reschedule the reminder), INTERNET. No SMS, call log,
  location, contacts, storage or install-packages permissions.
- **Ads:** No ads.
- **Target audience:** 13+ (not designed for children).
- **App access:** everything works without an account. For review, explain that Premium
  features can be tested with a licence-tester account.
- **Financial features / Health / News:** none.
