# KotoKey translation engine

How English ↔ Japanese translation works in KotoKey, what was wrong with it, what changed in
v0.10, how it was tested, and what it still gets wrong.

## 1. Why the old translations were bad

Example message (from a real user):

> I'm using it to text you and help me learn Japanese. I'm excited that it's working, but it
> still doesn't sound natural. I have a bunch of features I want to show you the next time we meet.

v0.9 output:

> 俺は君にテキストをテキストにしてる。俺は日本語を学ぶためにそれを使ってる。俺はそれがうまくいくことを興奮していますが、まだ自然な音が聞こえない。俺が君が次に君に会いたいと思う束のある機能を持ってる。

There were two separate causes:

| Problem in the output | Cause |
|---|---|
| テキストをテキストにして, 束のある機能 ("features with bundles"), 自然な音が聞こえない ("can't hear a natural sound"), 興奮して | **The translation model.** ML Kit's offline translator is a small neural model trained mostly on formal text. It translates words and phrases, not intent, and doesn't know texting language or figurative English. |
| 俺は at the start of every sentence | **KotoKey's own style rules.** ML Kit writes 私は everywhere; the old rules swapped every 私 for 俺 instead of dropping it, as Japanese does. |
| 興奮していますが… mid-sentence, plain at the end | **KotoKey's style rules** changed only the last verb of each sentence, so registers were mixed. |
| (fixed in v0.9.3) last sentence only | Earlier versions translated only the sentence at the cursor. |

**Is the ML Kit model fundamentally inadequate?** For natural casual Japanese, yes. Rules around it
can remove the pronoun and register problems and steer idioms. They cannot make a word-level
model understand meaning. That needs a language model that reads the whole message.

## 2. The v0.10 pipeline

```
message ─► TranslationPrep ─► ML Kit (offline) ─► JapaneseStyle ─► emojis back ─► translation bar  (⇄ Basic)
     └───────────────────────────► natural-translation model (optional, offline) ───────────────► (✨ Natural)
```

Every message is translated whole, in one request (no splitting since v0.9.3).

**TranslationPrep** (before ML Kit; `TranslationPrep.java`):
- Takes out emojis and emoticons and puts them back at the end of the same sentence. lol / haha
  become 笑; ｗｗｗ / 草 become "lol".
- Expands texting shorthand and fixes common misspellings (u, r, gonna, idk, tmrw, rn, definately…).
  Words that only look like shorthand are left alone ("lets", "ill", possessive "its").
- Rewrites about 100 figurative and idiomatic phrases into their meaning before translation:
  "doesn't sound natural" → "doesn't seem natural", "a bunch of" → "a lot of", "text you" →
  "message you", "I'm excited that" → "I'm happy that", "piece of cake" → "very easy",
  "hit the sack" → "go to bed", and so on.
- Japanese → English: common slang becomes standard Japanese first (それな, マジで, めっちゃ, ぴえん…).

**JapaneseStyle** (after ML Kit; `JapaneseStyle.java`):
- Drops the subject pronoun 私は/僕は/俺は at the start of a sentence, and あなたは in questions.
  Keeps 私が, 私も and 私の, which carry meaning.
- One register per sentence: every polite clause becomes plain in casual styles
  (ますが → けど, ますので → から, ですが → だけど), not just the final verb.
- Polite endings with particles: いい天気ですね → いい天気だね, 行きますよ → 行くよ.
- Remaining pronouns follow the style (俺/君 masculine, 僕/君 romantic, 私/あなた neutral and polite).
- Never feminine endings (わ, のよ, かしら, あたし) in any style. Masculine doesn't use だ on every
  sentence either: 大好きだ became 大好き, and 元気か became 元気？.

The keyboard, the floating bubble and the share-sheet translator all use the same pipeline
(`TranslationModels.translateMessage`).

**What this layer can't do:** it doesn't change ML Kit's word choice, and it can't rescue a
sentence ML Kit misunderstood. Phrases that aren't in its list still go through literally.

## 3. The optional natural-translation model

TinySwallow‑1.5B‑Instruct, a small open model trained for Japanese, run fully offline with
Google's LiteRT-LM runtime:
- It's downloaded once in Settings → Natural translation model (about 1.6 GB, from this project's releases).
- It runs inside KotoKey, in its own `:llm` process, so a crash or out-of-memory kill can't take
  the keyboard down.
- It needs Android 12+ and a 64-bit phone. About 6 GB of RAM is recommended.
- After a typing pause the translation bar shows ⇄ Basic first, then switches to ✨ Natural when
  the model answers.
- Its answers are rejected and Basic stays if the answer is empty, in the wrong language, much
  shorter than the message, rambling, or a copy of one of the prompt's examples.
- The prompt is `app/src/main/assets/translation_prompt.json`: rules plus four examples per
  style. The evaluation uses the same file.

Gemini Nano (Smart mode, v0.9) is still available on phones that have it, through the ✨ button.

## 4. How it was tested

`tools/translation_eval/`:
- `heldout_en_ja.json` (25 messages) and `heldout_ja_en.json` (10) were written and **committed
  before any tuning** (commit aa8bfa5). They cover everyday texting, relationships and romance,
  idioms, figurative speech, slang, typos, incomplete messages, humor, long messages, and
  polite/formal/neutral/casual styles. Nothing in them was used to write rules or prompt examples.
  A unit test fails if held-out text ever appears in the prompt.
- `dev_en_ja.json` (15, including the example above) and `dev_ja_en.json` (4) were used while
  developing.
- `eval_models.py` runs candidate models with the app's exact prompt, via
  `.github/workflows/translation-eval.yml`. Raw outputs: `results/`.

Caveat: the same person (the developer, with AI help) wrote the tests and the rules. Despite the
freeze, some bias toward phrasings the rules know is likely. Real messages will be messier.

### Model comparison (run 1, held-out sets, CPU)

Each output was judged by hand against the reference:
- **good**: natural, and the meaning is right;
- **OK**: the meaning is right but it's stiff or the register is off;
- **bad**: wrong meaning, unnatural, or broken.

| Model | Size on phone | EN→JA good / OK / bad (25) | JA→EN good / OK / bad (10) | Time per message (desktop CPU) |
|---|---|---|---|---|
| Qwen2.5‑1.5B‑Instruct | 1.6 GB | 2 / 11 / 12 | 4 / 2 / 4 | 2.3 s |
| Qwen2.5‑3B‑Instruct | ~3 GB | 4 / 9 / 12 | 5 / 5 / 0 | 5.2 s |
| FuguMT (Marian en→ja) | 0.3 GB | — (degenerate output in this harness; excluded) | — | 2.5 s |

What went wrong:
- **Qwen 1.5B** answered the example message with one of the prompt's own examples
  (ごめん、10分くらい遅れる). It answered "Please provide the text" to two Japanese messages,
  mixed in English words (新しい job に thrilled), and reversed meanings ("That plan sounds good"
  → "the plan doesn't suit me").
- **Qwen 3B** writes much more natural casual Japanese (今何食べたい？何でもOKだよ / 君の日本語、
  自分では思ってないくらい上手だよ) and its Japanese → English was good every time. But it still
  took some idioms literally (猫と犬が降って), made meaning errors (date → お見合い,
  new job → 新卒, "break a leg" → お疲れさまでした), once wrote a paragraph about translation
  instead of translating, and sometimes used feminine わ.

The ML Kit baseline can't be run off-device, so it isn't in the table. The example at the top
shows what it does with casual messages.

### Japanese-specialised models (runs 2–4)

The Qwen results led to testing two small models trained specifically for Japanese:

| Model | Licence | EN→JA held-out good / OK / bad (25) | Notes |
|---|---|---|---|
| **TinySwallow‑1.5B‑Instruct** (Sakana AI) | Apache‑2.0 | **12 / 9 / 4** | Much more natural Japanese than Qwen: 今夜何食べたい？何でもいいよ。/ 週末空いてる？天気良ければ桜見に行かない？ / 明日のプレゼン、頑張ってね！ |
| Sarashina2.2‑1B‑Instruct (SB Intuitions) | — | unusable | Repeated the first prompt example for almost every message. |

TinySwallow's failures:
- It sometimes returned the English unchanged: 4 of the 15 dev messages, including the example at the top, and 1 of 25 held-out. The app rejects these.
- It translated some slang and idioms wrongly: "mid" → 途中, "dead tired" → お疲れ様, "bruh that's wild" → すごいね.
- In Japanese → English, the few-shot prompt often made it reply about translating ("Sure thing! Here's the translation:") instead of translating.

**Prompt format** (chosen on the dev sets only):
- Adding a closing instruction ("write only the Japanese") made it *copy the prompt's examples*: run 3, `results/run3_*`. Reverted.
- Run 4 (`results/run4_*`) compared three formats on the dev sets:
  - few-shot (v1): best wording, but returns English on 4/15 messages;
  - Japanese instruction without examples (ja0): always Japanese, a bit looser (it took 猫と犬が降ってる literally, and once used ぜ);
  - examples as chat turns: worst; it copied examples and added "(Translation: …)".
- **App policy:**
  - English → Japanese: try v1 first; if the answer is rejected, retry once with ja0.
  - Japanese → English: ja0, which was right on all 4 dev messages.
  - If both fail, the basic translation stays.

The model is converted to the phone format in CI (`.github/workflows/build-natural-model.yml`:
int8 weights, 2048-token context) and published as a release asset. The app downloads it from
there, so no Hugging Face sign-in is needed.

CONVERTED_RESULTS

## 5. Known limitations

- **No small offline model reaches native-speaker quality.** In the tests above, the best
  on-device candidate still got about half of the unseen English → Japanese messages wrong or
  unnatural. Check important messages.
- The rule layer only knows the idioms and slang in its list. New slang ("mid", "bruh", "lmk")
  passes through literally unless the natural model is installed, and even the models miss many.
- Context is the current message only. KotoKey can't see the rest of the chat, so "it", "that"
  and who-did-what across messages can't be resolved.
- Formal/business Japanese (敬語) was the weakest category for every model.
- Pronoun dropping is a rule: the subject is also dropped in the rare sentence where
  Japanese would keep it for contrast (私は行くけど…).
- The natural model takes seconds per message on a phone, a lot of storage, and battery while it
  runs. It is unloaded after a quiet minute.
- Japanese → English slang handling is a small list.
