# KotoKey dictionary packs

Optional offline packs the app downloads from here when you tap **Install** in
Settings → Japanese dictionaries. Each one installs and uninstalls on its own and
works without a network once installed.

| File | Pack | Contents |
|---|---|---|
| `ja_full.tsv.gz` | Complete Japanese dictionary | Every JMdict entry: ~190,000 words, ~280,000 spellings |
| `expressions.tsv.gz` | Natural expressions | Slang, colloquial words, idioms, proverbs, set phrases |
| `kanji_full.tsv.gz` | Advanced kanji | All 13,108 KANJIDIC2 characters |
| `names.tsv.gz` | Names & places | ~740,000 JMnedict names, places and stations |

The core dictionary (15,000 common words, 2,387 everyday kanji) is bundled in the app
(`app/src/main/assets/`), so nothing here is required.

Word lines are `reading ⇥ written form ⇥ cost ⇥ part of speech ⇥ usage tags ⇥ English`.
`tools/build_japanese_dictionary.py` rebuilds every file.

## Sources and licences

* **JMdict, JMnedict and KANJIDIC2** belong to the Electronic Dictionary Research and
  Development Group and are used under the Creative Commons Attribution-ShareAlike 4.0
  licence (https://www.edrdg.org/edrdg/licence.html). These derived files are shared
  under the same licence.
* Conversion ranking uses word costs from the **Mozc** open-source dictionary
  (`src/data/dictionary_oss`, IPAdic-based). Mozc is BSD-licensed; IPAdic is
  © 2000–2003 Nara Institute of Science and Technology and is used under its licence,
  which permits use and redistribution with this notice.
* Japanese word frequencies for words Mozc doesn't list come from **wordfreq**
  (CC BY-SA 4.0).
