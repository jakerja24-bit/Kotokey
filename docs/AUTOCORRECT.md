# Autocorrect: how it works and how well

## How it decides
Each letter you tap keeps the point where your finger landed. A beam search walks the 38k-word
dictionary and scores every candidate by:
- how far its keys are from your taps;
- edit costs for a missed, extra, swapped or doubled letter, or a wrong vowel;
- how common the word is;
- what you have typed before.

A correction is applied on space only when all of these hold:
1. It is close enough to what you typed, for the word's length.
2. It is clearly likelier than "you meant exactly what you typed" (new in 0.10.5). A rare
   candidate needs a near-perfect match; a very common one can be a few slips away. This
   stops "mic"→"mix" and "pics"→"pick", while "teh"→"the" still goes through.
3. What you typed isn't a regular form of a dictionary word, unless the fix is a form of that
   same word (new in 0.10.5). "routers", "organised", "colours" and "camcorders" stay;
   "commited"→"committed" and "begining"→"beginning" are still fixed. Consonant + y plurals
   ("grocerys") are not treated as real forms.
4. Two dictionary words written together ("cellphone", "webpage") are never turned into a
   different single word (new in 0.10.5). One cheap fix is still allowed ("everthing"→"everything").

Other changes in 0.10.5:
- A missed last letter is now a correction: "th"→"the". It used to become "ht", because "the"
  was only offered as a completion.
- The previous word gives a little context ("see" after "you", "store" after "the"). This uses
  100k word pairs from SymSpell's English bigram dictionary (MIT licence), loaded in the
  background. Its weight is small, because the benchmark showed a strong weight hurts pairs the
  table doesn't contain.

Undoing a correction with backspace still restores your word, and that correction isn't made again.

## Benchmark
Run it with `AutocorrectBenchmark` (app unit-test sources). The data is in `tools/autocorrect_eval/`.
`AutocorrectQualityTest` fails the build if the numbers drop.

The sets:
- **Simulated typing.** 3000 word pairs sampled from the bigram list. Every letter is a touch
  scattered around its key (σ = 0.3 key), and 12% of words also get a spelling-type error.
  "Seen" pairs are in the context table. "Unseen" pairs are the 139k pairs outside it, which
  are mostly rarer words.
- **Dev misspellings.** 82 common real misspellings.
- **Unknown valid words.** About 600 real words and names missing from the dictionary (from
  SymSpell's word list), typed exactly. Autocorrect should leave them alone. There are two
  halves: dev and held-out.
- **Held-out sentences.** 60 texting sentences with typos, written and committed before any
  tuning, and used only for reporting.

Every parameter was chosen on the dev sets.

| Set | Before (0.10.4) | After (0.10.5) |
|---|---|---|
| Simulated typos fixed, common (seen) pairs | 81.9% | **84.4%** |
| Simulated typos fixed, rarer (unseen) pairs | **80.8%** | 76.9% |
| Correctly typed dictionary words changed | 0% | 0% |
| Dev misspellings fixed | 89.0% | 89.0% |
| Unknown valid words left alone (dev) | 37.3% | **47.1%** |
| Unknown valid words left alone (**held-out**) | 35.7% | **46.2%** |
| **Held-out sentences**: typos fixed | 39/51 | 39/51 |
| **Held-out sentences**: correct words changed | 0/235 | 0/235 |

What this means:
- Autocorrect now leaves alone noticeably more words it doesn't know, and fixes slightly more
  slips in common words.
- The price is fewer fixes for typos of rare words, which it now trusts less.
- On the held-out sentences it's a tie (39 of 51 both). One miss changed kind: "probly" used
  to be left as it was, and is now changed to "problem", which is wrong.

## Known limitations
- **Apostrophe words by context:** "its fine", "were almost", "your free". "its"/"it's",
  "were"/"we're" and "your"/"you're" are all real words. The word-pair table has no apostrophes,
  so context can't pick between them. 5 of the 12 held-out misses are this.
- **Typos that are real dictionary entries** ("se", "mich", "ther"→"the") aren't fixed, or are
  fixed to the wrong word.
- **Informal spellings** ("tonite", "probly") aren't known.
- **Slang and names** missing from the dictionary can still be changed ("bruh"→"brush",
  "ramen"→"ramon"). Undo once and it stops. Words you keep typing are learned.
- Context is only the previous word.
