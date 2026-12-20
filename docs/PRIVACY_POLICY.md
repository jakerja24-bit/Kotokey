# KotoKey Privacy Policy

*Draft for v0.11.0. Fill in the bracketed parts and have it reviewed before publishing.*

Effective date: [DATE]
Developer: [DEVELOPER NAME], [COUNTRY]
Contact: [CONTACT EMAIL]

KotoKey is an English ⇄ Japanese keyboard for Android with translation and Japanese learning
tools. This policy explains what KotoKey does with information. In short: **what you type stays
on your phone.** KotoKey has no ads, no analytics, and no accounts, and its developer runs no
server that receives your data.

## What stays on your phone

KotoKey processes these on your phone only. They are never sent to the developer or anyone else:

- **What you type.** Keystrokes and text are used to show the letters, autocorrect,
  predictions, kana–kanji conversion and translation. Raw keystrokes are never recorded or
  transmitted.
- **Words learned from your typing** (to improve suggestions), your personal dictionary,
  conversion choices and touch-position calibration.
- **Translations.** Translation uses Google ML Kit's on-device models and, if you download it,
  an on-device translation model. Optional Smart mode uses Gemini Nano, which runs on the phone
  through Android's AICore. Text is not sent to a server to be translated.
- **Clipboard history** (if switched on). Items an app marks as sensitive (such as copied
  passwords) are never kept.
- **Flashcards, study progress, settings**, and the diagnostics log (below).

KotoKey never learns from or saves anything typed in **password fields**, or in fields whose app
asks keyboards not to learn (such as incognito browser tabs). Translation, learning mode and
clipboard history are off in password fields.

You can delete learned words in Settings → About → Forget my typing history, clear the
clipboard history in Settings → Clipboard & voice, and remove everything by uninstalling.
Cloud backup is turned off for KotoKey, so this data is not copied to the cloud. A direct phone-to-phone transfer that you start can move it to your new phone.

## Features that use the internet

- **Downloading models and dictionaries you choose:** ML Kit translation models (from Google),
  the optional natural-translation model and dictionary packs (from GitHub, which hosts
  KotoKey's files). These downloads send only the usual request information (such as your IP
  address) to those servers, under their privacy policies. They never include your text.
- **Google ML Kit** may send Google limited diagnostic and usage information about the ML Kit
  features (such as device model, Android version, app version and performance metrics), as
  described in Google's ML Kit documentation. It does not include the text you translate.
- **Voice typing (🎤)**, if you use it, sends audio to your phone's speech recognition service
  (usually Google's), under that service's privacy policy. KotoKey does not keep the audio.
- **KotoKey Premium** (Google Play version) is bought and managed through Google Play. Google
  Play processes the payment. KotoKey receives only the purchase record (product, status and a
  purchase token) to unlock Premium, and keeps a sealed copy on the phone so Premium works
  offline. Billing never receives anything you type. See Google's privacy policy.
- **Update check** (GitHub version only): asks GitHub whether a newer version exists.

## Accessibility service (optional floating translator)

If you turn on "KotoKey floating translator" in Android's Accessibility settings, KotoKey can
read the text on your screen **only at the moment you tap its bubble**, and the clipboard after
you tap Copy, to translate it on your phone. That text is shown to you and not saved, shared or
used for anything else. KotoKey asks you to agree to this before you turn it on, and you can
turn it off at any time.

## Permissions

- **Microphone:** only for voice typing, asked the first time you use it.
- **Notifications:** only for the optional daily study reminder.
- **Run at start-up:** to keep the study reminder scheduled after a restart.
- **Internet:** for the downloads, Premium and update check above.

## Diagnostics

KotoKey keeps a small log of crashes and problems (such as a slow key or a translation-model
error) **on your phone**. It contains no typed text. It is only shared if you copy it yourself
(Settings → About → Copy diagnostics) and send it.

## Children

KotoKey is not directed at children under 13 and does not knowingly collect information from
them. It collects no personal information from anyone.

## Changes and contact

If this policy changes, the new version will be posted at this address with a new effective
date. Questions: [CONTACT EMAIL].
