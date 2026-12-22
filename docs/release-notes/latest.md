# KotoKey v0.11.2 (beta): keyboard above the navigation bar

- Fixed: on Android 15 and newer, the bottom row (?123, space, enter) sat behind the navigation
  bar. The keys now stay above it, with the keyboard colour underneath.

---

# KotoKey v0.11.1 (beta): space-bar misses and backspace

Installs over v0.11.0 and earlier GitHub versions. Everything you had stays.

**Space taps that hit the letter above the space bar**
- When your thumb lands on n, b, c, v, m or x instead of the space bar, the space now fixes it:
  "Butnwouldnt" → "But wouldn't", "putnit" → "put it", "beenclike" → "been like",
  "tjisnfor" → "this for", "butnutbworked" → "but it worked", "Gotnitn" → "Got it".
- A tap low on the key, toward the space bar, counts more strongly as a space.
- Safeguards: at most one misspelt word per split, the words must be a pair people really write
  together (unless the tap was clearly low), and real words stay ("canceled", "motherboards",
  "ringtones"). Slang stays as typed: imma, tryna, finna, ngl, bruh.
- The suggestion bar shows the split ("Got it") before you press space; backspace right after
  undoes it, as with any autocorrection.

**Backspace**
- Holding backspace starts more slowly: about 0.45 s before it repeats, then slow for the first
  few letters, so a long press no longer wipes most of a word. Whole words still start after
  about 3.5 s of holding.
- Settings → About → Problem log now notes when one backspace removed more than one letter, and
  why (undoing an autocorrection, a selection, a slide, or a long hold). It records only the
  kind and the number of letters, never your text.

Not tested on a phone yet. The test sets score the same as 0.11.0; "bruh" is no longer changed.

---

# KotoKey v0.11.0 (beta): ready for Google Play, with KotoKey Premium

Installs over v0.10.x from GitHub (no need to uninstall). Everything you had stays: settings,
learned words, flashcards, models and packs.

**This GitHub version stays fully unlocked.** Premium is sold only in the Google Play version,
because Google Play billing only works for apps installed from Google Play. To see what the free
plan would look like, go to Settings → KotoKey Premium → Preview the free plan (nothing is deleted).

**Google Play version (not published yet)**
- KotoKey Premium subscription: monthly or annual, prices from Google Play in your currency, the
  annual saving worked out from the real prices. Restore purchases and Manage subscription built in.
- Free forever: the whole keyboard, autocorrect, predictions, offline translation in the Neutral
  style, learning mode, flashcard reviews, kana quizzes, phrases, Dark and Light themes.
- Premium: the other translation styles, unlimited floating translations, quizzes, sentence
  builder, kanji by level, practice chat, practice from your own words, unlimited flashcards, ✨
  grammar explanations, and extra themes.
- Nothing ever pops up while you type. If Premium ends, the keyboard keeps working, and your
  Premium choices (style, theme) come back if you subscribe again.

**Privacy**
- Nothing is learned from fields that ask keyboards not to learn, such as incognito tabs (as
  well as passwords, as before).
- The floating translator now explains what it reads and asks you to agree before you turn it
  on. It reads nothing until you agree. If you already use it: open KotoKey → Translation →
  Floating translation bubble and tap Agree.
- The theme names no longer use another company's product names ("Dark (default)", "Light").

**Android 16**
- Built for Android 16 (API 36): the Back gesture works with the new system back handling, and
  the settings screens keep clear of the status and navigation bars.

**Behind the scenes**
- Every build is numbered automatically, so updates always install.
- GitHub Actions now also builds the Google Play bundle (AAB) and a release APK, signed from
  GitHub secrets when they're set, plus a lint report.

---

## Earlier: KotoKey v0.10.6 — More natural translations

versionCode 29 · installs over v0.9.x and the v0.10 test builds (no need to uninstall).

The built-in offline translator works word by word, so messages came out literal: repeated 俺は, polite and casual endings mixed in one sentence, and "doesn't sound natural" translated as a sound you can't hear. This release changes the whole translation pipeline.

**Better translations with no extra download**
- Japanese leaves out "I" and "you" when they're clear, and so does KotoKey now. The 俺は / 私は at the start of every sentence is gone. 俺が, 俺も and 俺の stay, because they carry meaning.
- One register for the whole sentence: 興奮していますが… becomes 興奮してるけど… in casual styles, not only the last verb.
- Figurative English and idioms are translated by their meaning: "sounds good", "doesn't sound right", "a bunch of", "piece of cake", "hit the sack", "running late" and about 90 more.
- Texting shorthand and common typos are understood: u, r, gonna, idk, tmrw, rn, definately, alot…
- Emojis stay at the end of their sentence. lol / haha become 笑, and ｗｗｗ / 草 become "lol" in English.
- No feminine endings (わ, のよ, かしら) in any style.
- Japanese → English understands common slang (それな, マジで, めっちゃ, ぴえん…).
- The share-sheet translator and the floating bubble use the same improvements, including your style.

**Fixed in 0.10.6 (build 29): ✨ Natural threw away right answers**
- If your message said the same as one of the model's built-in examples ("sorry im running 10 mins late"), the right translation was rejected as a copied example, and no ✨ Natural appeared. Now it's only a copy when your message is about something else.
- The problem log now says why a natural answer was rejected (copied an example, added a number, failed the cleanup), without saving the answer or your message.

**New in 0.10.6: apostrophes**
- "its fine" becomes "it's fine", "your welcome" → "you're welcome", "were going" → "we're going". The keyboard decides when you finish the next word, so "the dog wants its toy", "your mom" and "they were going" stay. Backspace right after puts it back, and that fix stops.
- "id" → "I'd", "ill" → "I'll" (but "I feel ill"), "yall" → "y'all", "hed" → "he'd". "He lets me" and "ID" stay.
- On the 60 test sentences it now fixes 44 of 51 typos (was 39), still without changing a correct word.

**New in 0.10.6: diagnostics**
- Settings → About → **Copy diagnostics** copies a report to paste to me: phone, Android version, RAM and storage, model status, how the last natural translation went, and recent problems and crashes.
- New problem log: model errors, keys slower than 0.15 s, and freezes over 2 s, with where in KotoKey's code it was stuck. It stays on your phone until you copy it, and never includes what you typed.

**New in 0.10.5 (build 27): faster typing response**
- Each key press now does only what the next key needs: the letter goes in and Shift updates. The suggestion bar and translation update right after, and fast typing shares one update instead of one per key.
- Autocorrect's search for the suggestion bar runs in the background, so it no longer holds up the next key. Space still corrects immediately.
- The key preview bubble is reused instead of being created for every press.
- Not yet measured on a phone; please tell me if it feels any different.

**New in 0.10.5: backspace stops eating whole words**
- After a swiped word, backspace removes one letter, not the whole word. To swap the whole word, tap an alternative on the strip.
- Sliding left on backspace (select words to delete) now needs a deliberate drag of about 1.5 keys. A tap that drifts sideways is just a backspace.
- Holding backspace deletes letters for about 3 seconds before it speeds up to whole words (it was 1.6 s).
- A tap has to slide a full key width before it counts as a swipe, so fast taps stop turning into swiped words.

**New in 0.10.5: smarter autocorrect**
- It leaves alone more words it doesn't know: plurals and word forms ("routers", "pics"), British spellings ("organised", "colour"), words written together ("cellphone"), and short words you typed exactly ("mic").
- "th" becomes "the" (it used to become "ht").
- The previous word helps a little ("see" after "you").
- Tested on a new benchmark: on common words it fixes 84% of simulated typos (was 82%), and it leaves alone 46% of valid words missing from its dictionary (was 36%). Correctly typed dictionary words are never changed. On 60 frozen test sentences it scores the same as before (39 of 51 typos fixed). What it still gets wrong: docs/AUTOCORRECT.md.

**Fixed in 0.10.4: tapping ✨ made the keyboard disappear**
- Gemini Nano only answers the app on screen, so ✨ briefly opens an invisible screen, and Android hid the keyboard. The keyboard now shows itself again when the answer is ready, with the ✨ AI translation on the bar.
- If the natural-translation model is downloaded, ✨ uses it instead. It runs inside the keyboard, so nothing leaves the screen.

**New: optional natural-translation model (Settings → Natural translation model)**
- A one-time download of about 1.57 GB: TinySwallow 1.5B, a small open model trained specially for Japanese (by Sakana AI, Apache-2.0 licence), converted to run on phones. It reads the whole message and writes it the way a person would text it, in your chosen style. It also handles Japanese → English.
- It runs fully offline, *inside the keyboard*, so the Gemini Nano foreground problem doesn't apply. It needs Android 12+ on a 64-bit ARM phone (almost every phone from the last several years). 6 GB+ of RAM is recommended.
- After you pause typing, the bar shows the basic translation (⇄), then switches to **✨ Natural** a few seconds later.
- It runs in a separate process, so if memory runs low the keyboard keeps working.
- New in 0.10.2–0.10.3: the model file is rebuilt (the first one couldn't run). Its answers are cleaned: no "Let me know if you need anything else translated!", no emojis you didn't type, and no answers that borrow the prompt's examples (spotted by numbers you never wrote). Messages that are only 草 / ｗｗｗ / lol translate directly. The APK is smaller (no emulator copy of the model runtime).
- On unseen test messages it wrote good, natural Japanese for 10 of 25, usable but imperfect for 12, and got 3 wrong. It's a big step up, not a native speaker. It hasn't been tried on a real phone yet, so please tell me if it shows "✨ model error".

**Honest limits:** see [docs/TRANSLATION_ENGINE.md](../TRANSLATION_ENGINE.md) for how this was tested on sentences that were never used for tuning, the scores, and what still goes wrong.
