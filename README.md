# KotoKey — English ↔ Japanese Android keyboard

**Status:** v0.9.0 beta. Builds on GitHub Actions; not yet tested on a device by the developer tooling.

KotoKey is a native Android `InputMethodService` you can set as your **default keyboard**: English with Gboard-style typing, Japanese with offline kana–kanji conversion, live on-device translation in both directions, and a Japanese learning mode with flashcards.

**Download:** the latest APK is always at https://github.com/jakerja24-bit/Kotokey/releases/latest (KotoKey.apk). The app can also check for updates itself (Settings → About, updates & help).

**v0.9** adds (see `docs/release-notes/V0.9_SMART_NOTES.md`):
- **Smart mode ✨ (optional, free, on-device AI):** on phones with Gemini Nano (for example recent Galaxy S and Pixel models) translations are rewritten naturally in your chosen style, learning mode gets ✨ Explain and ✨ Check, and the Learn screen gets a practice chat. Other phones keep the offline features; nothing is sent to a server.
- **Japanese typing:** a 12-key **flick** layout (Settings → Japanese), **segment-by-segment** editing of conversions (▾, then tap a part; ◂ ▸ move its boundary), and **next-word suggestions** after a conversion that learn from your sentences.
- **Learning from your conversations:** a daily review of words you typed this week, **＋ Save words** from any translated message, an optional daily **streak reminder**, and a **home-screen widget** (word of the day, cards due, streak).
- **Reliability:** a crash log and **Report a problem** (copies phone, version and crash details, no typed text), **backup & restore** to a file, **update checks**, and builds published to **GitHub Releases**.

**v0.8** added (see `docs/release-notes/V0.8_JAPANESE_LEARNING_NOTES.md`):
- **Japanese conversion:** romaji → かな → 漢字/カタカナ with a candidate bar, whole-phrase conversion (conjugated verbs included), predictions, and learning of your choices. Uses a bundled 15,000-word dictionary.
- **Dictionary packs** you can install and remove: complete JMdict (~190k words), natural expressions (slang and idioms), all 13k kanji, and names & places.
- **Six translation styles:** natural masculine (default), neutral, casual, polite, formal, romantic.
- **Learning:** learning mode on the keyboard (readings, romaji, meanings, grammar, mistake checks), plus a Learn screen with spaced-repetition flashcards, an adaptive quiz, kana practice, a sentence builder, kanji by JLPT level, words collected from your own typing, and progress stats. Pronunciation uses Android text-to-speech.
- **Utilities and look:** clipboard history with pins, voice typing, Gboard dark/light, Modern, Classic and custom-colour themes, key-press animation, One UI-style settings, and the KoTo app icon.

Earlier versions added touch-aware autocorrect, adaptive touch zones and Gboard proportions (v0.7), and glide typing, the 3-slot suggestion strip, emoji, gestures and more (v0.6). It has not had device accessibility, security or app-compatibility testing. Avoid typing sensitive data until you have assessed the app.

## Repository layout

- `app/` — the Android app source (this is what gets built).
- `signing/kotokey-personal-debug.jks` — fixed development signing key. **Keep it unchanged**: it is what lets each new APK install over the old one without uninstalling.
- `docs/release-notes/` — notes for every version.
- `packs/` — optional dictionary packs the app downloads on request (see `packs/README.md`).
- `tools/build_japanese_dictionary.py` — rebuilds the Japanese dictionary files from JMdict/KANJIDIC2/JMnedict and Mozc.
- `THIRD_PARTY_NOTICES.md` — licences for the bundled data.
- `archive/` — the old source zips (v0.2 → v0.6), kept for reference only. Nothing builds from them.
- `.github/workflows/build-apk.yml` — builds the APK on GitHub.

## Build an APK (GitHub, no Android Studio required)

1. Push changes to `main`, or open **Actions → Build KotoKey APK → Run workflow** and pick a branch.
2. When the run finishes, the APK is published to **Releases** as `KotoKey.apk` (tag `build-<versionCode>`), and also attached to the run as the `KotoKey-APK` artifact.
3. Install it on the phone. Future builds update the app in place, keeping your settings, learned words and translation models, as long as `signing/` is unchanged and `versionCode` in `app/build.gradle` goes up each release.

> Builds from before v0.6.1 (except v0.5.4 typing-learning) were signed with a random key. If Android says "App not installed" when updating, uninstall KotoKey once, then install. After that, updates work normally.
> The signing key's password is public; it is fine for personal installs but must not be used for a Play Store release.

## Build in Android Studio

Open this folder in a recent Android Studio, let it install Android SDK Platform 36 and sync Gradle, and run `:app:assembleDebug`. Output: `app/build/outputs/apk/debug/app-debug.apk`.

## Use

- Tap **⇄** or the **EN/かな** key to switch between English and Japanese (this also flips the translation direction).
- Type English; its Japanese translation appears after a short pause. Tap the translation strip to replace the most recent phrase, or **?** for a word-by-word breakdown.
- Prefer kana keys? Choose **Flick keyboard (12-key かな)** in Settings → Japanese: tap あ, or flick ← い ↑ う → え ↓ お; **゛小** adds ゛/゜ or makes kana small; **▸** confirms.
- After you pick a conversion, the bar suggests what usually comes next (は, を, です…). In the ▾ panel, tap one part of a long conversion to change just that word.
- In Japanese mode, type romaji: `nihongo` → `にほんご`, and the candidate bar offers 日本語, ニホンゴ and more. **Space** steps through candidates, **Enter** keeps what's shown, **▾** shows them all, and long-pressing a candidate explains it.
- **学** turns learning mode on or off; long-press it to open lessons and flashcards. **📋** opens clipboard history (long-press an item to pin it). **🎤** starts voice typing.
- Tap **?123** for symbols and numbers (**=\<** for more), **⇧** for shift (double-tap for caps lock), **⌫** to delete, **↵** for enter.
- Slide across letters to glide-type. Long-press letters for accents, slide on the space bar to move the cursor, slide left from **⌫** to delete words, tap **☺** for emoji.
- In password and number fields, translation, suggestions and learning are off.

## Privacy and model usage

KotoKey doesn't log keystrokes or have telemetry. Smart mode uses Android's on-device Gemini Nano (AICore); prompts and answers stay on the phone. The update check asks GitHub's public API for the latest release once a day while you use Settings (switch it off under About). Crash logs stay on the phone until you copy them into a report. Clipboard history is kept on the phone for 24 hours (pinned items until unpinned), skips copies apps mark as sensitive, and can be turned off. The microphone permission is requested only when you first use voice typing, which uses the phone's speech recognition service. The Android `INTERNET` permission is used to download ML Kit models and the dictionary packs you choose. **The translation call itself runs on-device after the models are installed.** GitHub Actions uses its own servers to build the APK; the phone does not download developer tools.

Google ML Kit translation guide: https://developers.google.com/ml-kit/language/translation/android

## Minimum compatibility

- Android 8 (API 26)+; intended for Samsung Galaxy S25+ / recent Android.
- Android target SDK 35 (compile SDK 36), Gradle 8.11.1, Android Gradle Plugin 8.9.1, Kotlin 2.3 (one file), Java 17.
- Smart mode needs Android 12+ and a phone with Gemini Nano; elsewhere it reports "not available".

## Developer structure

- `KotoKeyboardService.java`: keyboard rendering, input, candidate bar, flick layout, segment editing, learning panel, clipboard and voice.
- `SmartModel.kt` / `Smart.java` / `SmartCallback.java`: Smart mode (Gemini Nano via ML Kit's Prompt API) and its prompts.
- `JapanesePredictor.java`: next-word suggestions. `StudyReminder.java`, `WordWidget.java`: reminder and widget.
- `CrashLog.java`, `Backup.java`, `UpdateCheck.java`: crash log and reports, backup/restore, update check.
- `MainActivity.java` / `OneUi.java`: One UI-style settings; `LearnActivity.java`: lessons, flashcards and progress.
- `JapaneseDictionary.java`, `KanaKanjiConverter.java`, `Conjugator.java`, `Kana.java`: offline Japanese dictionary, conversion and conjugation.
- `JapaneseEngine.java`, `DictionaryPacks.java`, `KanjiDictionary.java`: loading, pack download/install/remove, kanji info.
- `JapaneseStyle.java`: translation styles; `JapaneseExplainer.java`: word notes and mistake checks.
- `Srs.java`, `StudyStore.java`: spaced repetition and study data.
- `ClipboardHistory.java`, `KeyboardTheme.java`: clipboard history and colour themes.
- `TranslationModels.java`: ML Kit translators. `RomajiKana.java`: romaji → hiragana.
- `Lexicon.java`, `Autocorrect.java`, `WordSuggestions.java`, `AdaptiveLearning.java`, `TouchModel.java`: English dictionary, autocorrect, learning and touch calibration.
- `GestureTyping.java` / `KeyboardSurface.java`: glide typing decoder and touch dispatch.
- `KeyAlternates.java`, `EmojiData.java`, `TypingText.java`, `GrammarTips.java`: accents, emoji, editing helpers, phrase notes.

## Data credits

- `app/src/main/assets/english_frequency.tsv`: derived from [wordfreq](https://github.com/rspeer/wordfreq) by Robyn Speer (CC BY-SA 4.0), filtered with [SCOWL](http://wordlist.aspell.net/) by Kevin Atkinson; shared under CC BY-SA 4.0.
- `app/src/main/assets/ja_core.tsv`, `kanji_core.tsv` and `packs/`: derived from JMdict, JMnedict and KANJIDIC2 © the Electronic Dictionary Research and Development Group, used under CC BY-SA 4.0; shared under the same licence. Conversion ranking uses Mozc's open-source dictionary costs (BSD; IPAdic © NAIST). Full notices are in `THIRD_PARTY_NOTICES.md`.
- App icon text is set in Inter (SIL Open Font Licence).
