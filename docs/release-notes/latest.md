# KotoKey v0.10.1 — More natural translations

versionCode 22 · installs over v0.9.x and the first v0.10 test build (no need to uninstall).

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

**New: optional natural-translation model (Settings → Natural translation model)**
- A one-time download of about 1.6 GB: TinySwallow 1.5B, a small open model trained specially for Japanese (by Sakana AI, Apache-2.0 licence), converted to run on phones. It reads the whole message and writes it the way a person would text it, in your chosen style. It also handles Japanese → English.
- It runs fully offline, *inside the keyboard*, so the Gemini Nano foreground problem doesn't apply. It needs Android 12+. 6 GB+ of RAM is recommended.
- After you pause typing, the bar shows the basic translation (⇄), then switches to **✨ Natural** a few seconds later.
- It runs in a separate process, so if memory runs low the keyboard keeps working.

**Honest limits:** see [docs/TRANSLATION_ENGINE.md](../TRANSLATION_ENGINE.md) for how this was tested on sentences that were never used for tuning, the scores, and what still goes wrong.
