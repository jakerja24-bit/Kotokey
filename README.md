# KotoKey — English ↔ Japanese Android keyboard

**Status:** v0.7.0 beta. Builds on GitHub Actions; not yet tested on a device by the developer tooling.

KotoKey is a native Android `InputMethodService` that can be selected as your **default keyboard**. It provides English QWERTY, basic suggestions and common typo correction, numeric/symbol keys, romaji-to-hiragana entry, and live bidirectional translation via Google's on-device ML Kit models. Tapping the translation bar attempts to replace the currently typed phrase. A small built-in notes panel explains several common greetings.

v0.7 adds touch-aware autocorrect, adaptive touch zones, Gboard proportions and a 38k-word dictionary (see `docs/release-notes/V0.7_ACCURACY_NOTES.md`). v0.6 added Gboard-style typing: glide (swipe) typing, a 3-slot suggestion strip with autocorrect, auto-capitalization, caps lock, double-space period, long-press accents/symbols, space-bar cursor control, swipe-to-delete, a built-in emoji panel and a second symbols page (see `docs/release-notes/`). It does *not* yet have voice input, clipboard history, kanji conversion, or rich grammar explanations. It has not undergone device accessibility, security, or app compatibility testing. Avoid typing sensitive data until you have assessed the app.

## Repository layout

- `app/` — the Android app source (this is what gets built).
- `signing/kotokey-personal-debug.jks` — fixed development signing key. **Keep it unchanged**: it is what lets each new APK install over the old one without uninstalling.
- `docs/release-notes/` — notes for every version.
- `archive/` — the old source zips (v0.2 → v0.6), kept for reference only. Nothing builds from them.
- `.github/workflows/build-apk.yml` — builds the APK on GitHub.

## Build an APK (GitHub, no Android Studio required)

1. Push changes to `main`, or open **Actions → Build KotoKey APK → Run workflow** and pick a branch.
2. When the run finishes, download the `KotoKey-APK` artifact and extract `app-debug.apk`.
3. Install it on the phone. Future builds update the app in place, keeping your settings, learned words and translation models, as long as `signing/` is unchanged and `versionCode` in `app/build.gradle` goes up each release.

> Builds from before v0.6.1 (except v0.5.4 typing-learning) were signed with a random key. If Android says "App not installed" when updating, uninstall KotoKey once, then install. After that, updates work normally.
> The signing key's password is public; it is fine for personal installs but must not be used for a Play Store release.

## Build in Android Studio

Open this folder in a recent Android Studio, let it install Android SDK Platform 35 and sync Gradle, and run `:app:assembleDebug`. Output: `app/build/outputs/apk/debug/app-debug.apk`.

## Use

- Tap **EN → 日本語** at the top (or the **EN/かな** key) to switch writing language and translation direction.
- Type English; its Japanese translation appears after a short pause. Tap the translation strip to replace the most recent phrase.
- In Japanese mode, type `konnichiha` and the composition becomes `こんにちは`. This is **hiragana**, not kanji conversion.
- Tap **?123** for symbols and numbers (**=\<** for more), **⇧** for shift (double-tap for caps lock), **⌫** to delete, **↵** for enter.
- Slide across letters to glide-type. Long-press letters for accents, slide on the space bar to move the cursor, slide left from **⌫** to delete words, tap **☺** for emoji.
- Tap **?** for a small beginner grammar note when a matching phrase is recognized.
- In password and number entry fields, translations and text suggestions are disabled.

## Privacy and model usage

KotoKey doesn't log keystrokes, doesn't have telemetry, and doesn't request clipboard access. The Android `INTERNET` permission is used by the ML Kit dependency to download model files through Google's infrastructure. **The translation call itself runs on-device after the models are installed.** GitHub Actions uses its own servers to build the APK; the phone does not download developer tools.

Google ML Kit translation guide: https://developers.google.com/ml-kit/language/translation/android

## Minimum compatibility

- Android 8 (API 26)+; intended for Samsung Galaxy S25+ / recent Android.
- Android target SDK 35, Gradle 8.10.2, Android Gradle Plugin 8.7.3, Java 17.

## Developer structure

- `KotoKeyboardService.java`: keyboard rendering, input, and translation bar.
- `MainActivity.java`: setup, language model downloader, test input.
- `TranslationModels.java`: ML Kit translators.
- `RomajiKana.java`: romanized Japanese-to-hiragana composition.
- `WordSuggestions.java`: basic dictionary/typo suggestions.
- `GestureTyping.java` / `KeyboardSurface.java`: glide typing decoder and gesture capture.
- `KeyAlternates.java`, `EmojiData.java`, `TypingText.java`: long-press accents, emoji panel, editing helpers.
- `Lexicon.java`, `Autocorrect.java`: dictionary and touch-aware autocorrect/suggestions.
- `TouchModel.java`: per-user touch calibration (adaptive touch zones).

## Word list credits

`app/src/main/assets/english_frequency.tsv` is derived from [wordfreq](https://github.com/rspeer/wordfreq) data by Robyn Speer (CC BY-SA 4.0) and filtered with the [SCOWL](http://wordlist.aspell.net/) American English word list by Kevin Atkinson. The word list file is shared under CC BY-SA 4.0.
- `GrammarTips.java`: small example explanations.
- `.github/workflows/build-apk.yml`: GitHub Actions build (runs unit tests, then builds the APK).
