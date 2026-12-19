# KotoKey v0.10.4 — More natural translations

versionCode 25 · installs over v0.9.x and the v0.10 test builds (no need to uninstall).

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
