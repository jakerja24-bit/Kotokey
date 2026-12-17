# KotoKey v0.9.2 — full-message translation

versionCode 18 · installs over v0.9.1.

- **The whole message is translated**, not just the last sentence. Before, only the text after the last ". " (and at most 240 characters) was translated, so long or multi-sentence messages came out partly translated.
- **Context is kept:** messages up to about 300 characters are translated in one go. Longer ones are split only between whole sentences, into the biggest groups that fit, because the offline model drops words from very long input. Sentences are never cut in the middle.
- Line breaks are kept. Tapping the translation replaces the whole message.
- The ✨ AI (Smart mode) always sees the whole message, keeps every line of its answer (before, only the first line was kept), and an answer that looks cut short is ignored in favour of the basic translation.
- The same fix applies to "Translate" on selected text and to the floating bubble.
