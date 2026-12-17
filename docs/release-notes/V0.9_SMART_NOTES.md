# KotoKey v0.9.0 — Smart mode, flick keyboard, learning from your conversations

versionCode 16 · installs over v0.8 without uninstalling.

## Smart mode ✨ (optional, free, on-device)
- Uses Gemini Nano through Android AICore and ML Kit's Prompt API. Nothing is sent to a server and there is no account or API key.
- **Translations:** after typing pauses, the translation bar's Japanese is rewritten naturally in your chosen style (✨ marks it). The offline translation stays until the AI answers, and stays if it can't.
- **Learning mode:** ✨ Explain (teacher-style grammar notes for the current translation) and ✨ Check (corrects the sentence you just typed; ✎ Use it replaces it).
- **Practice chat:** Learn → Practice chat ✨. Chat with "Koto" at your JLPT level on a topic you pick; it adds English and tips.
- **Availability:** Settings → Smart mode shows the status (ready, downloadable, or not available) and has an on/off switch. On phones without Gemini Nano everything falls back to the offline features. Smart mode needs Android 12+.

## Japanese typing
- **Flick keyboard (12-key かな):** Settings → Japanese. Tap for あ, flick ← い ↑ う → え ↓ お. ゛小 cycles か→が, は→ば→ぱ, つ→っ→づ, や→ゃ. ◂ moves the cursor; ▸ confirms the composition or moves right.
- **Segment editing:** in the ▾ panel, long conversions show their parts (文節). Tap a part to pick another word for just that part; ◂ ▸ give or take one kana at its boundary.
- **Next-word suggestions:** after a conversion the bar offers what usually follows (私 → は, 行きます → か, です → ね…). It learns pairs you type (shown after the second time). Switch off in Settings → Japanese.

## Learning from your conversations
- **Daily review** (Learn screen): a quick quiz on words you typed this week. Missed words become flashcards.
- **＋ Save words** in the translation explanation panel saves every dictionary word in that message as flashcards.
- **Daily reminder** (Settings → Learn Japanese): optional, skipped on days you already studied. Android 13+ asks for notification permission.
- **Home-screen widget:** word of the day, cards due and streak. Tap to study.

## Reliability
- **Crash log** kept on the phone; **Report a problem** copies the app version, phone model and crash log (no typed text) and opens a GitHub issue.
- **Backup & restore** to a file: flashcards, stats, learned words and conversions, personal dictionary, settings. Translation models, dictionary packs and clipboard history aren't included.
- **Update check** against GitHub Releases (daily while using Settings, can be turned off), and every build is now published to **Releases** with a stable link: https://github.com/jakerja24-bit/Kotokey/releases/latest

## Build changes
- Android Gradle Plugin 8.9.1, Gradle 8.11.1, compile SDK 36 (target stays 35), Kotlin 2.3 for the one Smart mode file.
- New dependencies: `com.google.mlkit:genai-prompt:1.0.0`, `kotlinx-coroutines-android`.

## Not yet tested
- None of this has been tested on a real phone yet. Smart mode in particular can only be checked on a phone with Gemini Nano.
