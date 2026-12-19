package com.kotokey.ime;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Builds the prompt for AI translation from {@code assets/translation_prompt.json}. The same file
 * drives the model evaluation in {@code tools/translation_eval}, so what was measured there is
 * exactly what the phone sends.
 */
public final class TranslationPrompt {
    private final JSONObject root;

    /** Every example answer in the prompt: small models sometimes copy one instead of translating. */
    /** Normalised example answer → the example inputs it answers. */
    private final java.util.Map<String, java.util.List<String>> exampleAnswers = new java.util.HashMap<>();

    TranslationPrompt(String json) throws Exception {
        root = new JSONObject(json);
        JSONObject styles = root.getJSONObject("styles");
        for (java.util.Iterator<String> it = styles.keys(); it.hasNext(); ) {
            JSONArray ex = styles.getJSONObject(it.next()).getJSONArray("examples");
            for (int i = 0; i < ex.length(); i++) {
                addExample(ex.getJSONArray(i).getString(0), ex.getJSONArray(i).getString(1));
            }
        }
        JSONArray ex = root.getJSONArray("ja_en_examples");
        for (int i = 0; i < ex.length(); i++) {
            addExample(ex.getJSONArray(i).getString(0), ex.getJSONArray(i).getString(1));
        }
    }

    private static String norm(String s) { return s.replaceAll("[\\s。、！？!?.,]", ""); }

    private void addExample(String input, String answer) {
        exampleAnswers.computeIfAbsent(norm(answer), k -> new java.util.ArrayList<>()).add(input);
    }

    /**
     * Whether a message says what an example input says. English: the source has at least 3 of
     * every 4 of the example's main words ("mins" counts for "minutes"). Japanese: most letter
     * pairs are shared.
     */
    static boolean sameMessage(String example, String source) {
        if (source.codePoints().anyMatch(c -> c >= 0x3040 && c <= 0x9fff)) return similarity(example, source) >= 0.6;
        java.util.List<String> want = mainWords(example), have = mainWords(source);
        if (want.isEmpty()) return similarity(example, source) >= 0.8;
        int found = 0;
        for (String w : want)
            for (String h : have)
                if (h.equals(w) || (h.length() >= 3 && w.length() >= 3 && (h.startsWith(w) || w.startsWith(h)))) { found++; break; }
        return found * 4 >= want.size() * 3;
    }

    private static final java.util.Set<String> SMALL_WORDS = new java.util.HashSet<>(java.util.Arrays.asList(
            "i", "im", "ive", "id", "ill", "me", "my", "you", "u", "ya", "your", "youre", "we", "it", "its", "is", "are",
            "am", "was", "be", "do", "did", "does", "the", "a", "an", "to", "of", "and", "so", "about", "that", "this",
            "lets", "let", "just", "really", "oh", "ok"));

    private static java.util.List<String> mainWords(String text) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String w : text.toLowerCase(java.util.Locale.ROOT).replaceAll("['’]", "").split("[^a-z0-9]+"))
            if (!w.isEmpty() && !SMALL_WORDS.contains(w)) out.add(w);
        return out;
    }

    /** How alike two messages are, 0–1 (shared letter pairs, ignoring case, spaces and punctuation). */
    static double similarity(String a, String b) {
        String x = a.toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s\\p{Punct}。、！？’‘]", "");
        String y = b.toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s\\p{Punct}。、！？’‘]", "");
        if (x.length() < 2 || y.length() < 2) return x.equals(y) ? 1 : 0;
        java.util.Map<String, Integer> pairs = new java.util.HashMap<>();
        for (int i = 0; i + 1 < x.length(); i++) pairs.merge(x.substring(i, i + 2), 1, Integer::sum);
        int shared = 0;
        for (int i = 0; i + 1 < y.length(); i++) {
            Integer n = pairs.get(y.substring(i, i + 2));
            if (n != null && n > 0) { shared++; pairs.put(y.substring(i, i + 2), n - 1); }
        }
        return 2.0 * shared / (x.length() - 1 + y.length() - 1);
    }

    /** True when the answer is one of the prompt's own examples (and the source wasn't). */
    public boolean copiedExample(String answer, String source) {
        if (answer == null) return false;
        // The answer is an example's answer word for word. That's only a copy when the message
        // isn't saying the same thing: "sorry im running 10 mins late" → "ごめん、10分くらい遅れる。"
        // is a right answer, not a copy.
        java.util.List<String> inputs = exampleAnswers.get(norm(answer));
        if (inputs != null) {
            boolean alike = false;
            for (String in : inputs) if (sameMessage(in, source)) alike = true;
            if (!alike) return true;
        }
        // Partly copied: "That doesn't sound right" → "わかった、10分くらい遅れるね" borrows the
        // late-by-10-minutes example. Its tell is a number the message never had.
        return inventsNumbers(answer, source);
    }

    private static final java.util.regex.Pattern DIGITS = java.util.regex.Pattern.compile("\\d+");
    private static final java.util.regex.Pattern NUMBER_WORDS = java.util.regex.Pattern.compile(
            "(?i)\\b(one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty|fifty"
            + "|hundred|thousand|million|half|dozen|couple)\\b|[一二三四五六七八九十百千万半]");

    /** True when the translation has a number (10, ５) that the source has neither as digits nor as a word. */
    static boolean inventsNumbers(String answer, String source) {
        if (answer == null || NUMBER_WORDS.matcher(source).find()) return false;
        java.util.Set<String> known = new java.util.HashSet<>();
        java.util.regex.Matcher m = DIGITS.matcher(ascii(source));
        while (m.find()) known.add(m.group());
        m = DIGITS.matcher(ascii(answer));
        while (m.find()) if (!known.contains(m.group())) return true;
        return false;
    }

    private static String ascii(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toCharArray()) b.append(c >= '０' && c <= '９' ? (char) ('0' + (c - '０')) : c);
        return b.toString();
    }

    private static TranslationPrompt cached;

    static synchronized TranslationPrompt get(android.content.Context context) {
        if (cached == null) {
            try (InputStream in = context.getAssets().open("translation_prompt.json")) {
                cached = new TranslationPrompt(read(in));
            } catch (Exception e) {
                throw new IllegalStateException("translation_prompt.json is missing or broken", e);
            }
        }
        return cached;
    }

    static String read(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * Prompt formats to try, in order, for one direction ("v1" few-shot or "ja0" Japanese
     * instruction). The next one is used only when the model's answer is rejected.
     */
    java.util.List<String> policy(boolean toJapanese) {
        java.util.List<String> out = new java.util.ArrayList<>();
        JSONObject p = root.optJSONObject("app_policy");
        JSONArray a = p == null ? null : p.optJSONArray(toJapanese ? "en_ja" : "ja_en");
        if (a != null) for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        if (out.isEmpty()) out.add("v1");
        return out;
    }

    /** The prompt for one format of {@link #policy}. */
    public String build(String variant, String text, String style, boolean toJapanese) {
        if (variant.equals("ja0"))
            return toJapanese ? japaneseInstruction("ja_instruction_en_ja", text, style)
                    : japaneseInstruction("ja_instruction_ja_en", text, null);
        return toJapanese ? englishToJapanese(text, style) : japaneseToEnglish(text);
    }

    /** English → Japanese few-shot prompt in the given style (a key of {@link JapaneseStyle#KEYS}). */
    public String englishToJapanese(String text, String style) {
        try {
            JSONObject styles = root.getJSONObject("styles");
            JSONObject s = styles.has(style) ? styles.getJSONObject(style) : styles.getJSONObject("masculine");
            StringBuilder b = new StringBuilder("You translate English text messages into Japanese.\n\n");
            JSONArray rules = root.getJSONArray("en_ja_rules");
            for (int i = 0; i < rules.length(); i++) b.append("- ").append(rules.getString(i)).append('\n');
            b.append("\nStyle: ").append(s.getString("desc")).append("\n\nExamples:\n");
            JSONArray ex = s.getJSONArray("examples");
            for (int i = 0; i < ex.length(); i++) {
                JSONArray pair = ex.getJSONArray(i);
                b.append("English: ").append(pair.getString(0)).append('\n')
                 .append("Japanese: ").append(pair.getString(1)).append("\n\n");
            }
            b.append("English: ").append(text.trim()).append("\nJapanese:");
            return b.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Japanese → English prompt. */
    public String japaneseToEnglish(String text) {
        try {
            StringBuilder b = new StringBuilder("You translate Japanese text messages into English.\n\n");
            JSONArray rules = root.getJSONArray("ja_en_rules");
            for (int i = 0; i < rules.length(); i++) b.append("- ").append(rules.getString(i)).append('\n');
            b.append("\nExamples:\n");
            JSONArray ex = root.getJSONArray("ja_en_examples");
            for (int i = 0; i < ex.length(); i++) {
                JSONArray pair = ex.getJSONArray(i);
                b.append("Japanese: ").append(pair.getString(0)).append('\n')
                 .append("English: ").append(pair.getString(1)).append("\n\n");
            }
            b.append("Japanese: ").append(text.trim()).append("\nEnglish:");
            return b.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** The "ja0" format: instructions in Japanese, no examples (small models copy examples). */
    private String japaneseInstruction(String key, String text, String style) {
        try {
            StringBuilder b = new StringBuilder();
            JSONArray lines = root.getJSONArray(key);
            for (int i = 0; i < lines.length(); i++) b.append(lines.getString(i)).append('\n');
            if (style != null) {
                JSONObject styles = root.getJSONObject("ja_style");
                b.append("- 文体：").append(styles.optString(style, styles.getString("masculine"))).append('\n');
                b.append("\n英語：").append(text.trim());
            } else {
                b.append("\n日本語：").append(text.trim());
            }
            return b.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static final java.util.regex.Pattern META = java.util.regex.Pattern.compile(
            "(?i)here'?s the translation|here is the translation|please provide|provide the (japanese|english)"
            + "|translat(e|ion|ing)|i need more context|let me know how|翻訳");

    /**
     * The model's answer → the translation: first answer only, no labels or quotes. Returns null
     * when the answer is unusable (empty, wrong language, or much shorter than the source).
     */
    private static final java.util.regex.Pattern SENTENCE = java.util.regex.Pattern.compile("[^。！？!?.\\n]+[。！？!?.:：]*\\s*|[。！？!?.\\n]+\\s*");

    /** Drop every sentence after the first that talks about translating (the model's own chatter). */
    static String dropMetaSentences(String text) {
        java.util.regex.Matcher m = SENTENCE.matcher(text);
        StringBuilder out = new StringBuilder();
        boolean first = true;
        while (m.find()) {
            String piece = m.group();
            if (!first && META.matcher(piece).find()) continue;
            if (!piece.trim().isEmpty()) first = false;
            out.append(piece);
        }
        return out.toString().trim();
    }

    public static String clean(String answer, String source, boolean toJapanese) {
        if (answer == null) return null;
        String out = answer.trim().replaceAll("(?m)\\s*[(（](Translation|訳)[:：].*$", "").trim();
        // "Here's the translation:" and similar: use the next line, if there is one.
        boolean aboutTranslation = META.matcher(source).find() || source.contains("訳");
        String firstLine = out.split("\n", 2)[0];
        java.util.regex.Matcher fs = SENTENCE.matcher(firstLine);
        String first = fs.lookingAt() ? fs.group() : firstLine;   // a preamble is the first sentence
        boolean preamble = META.matcher(first).find()
                || (firstLine.trim().matches("(?s).*[:：]$") && META.matcher(firstLine).find());
        if (!aboutTranslation && preamble) out = out.contains("\n") ? out.split("\n", 2)[1].trim() : "";
        // A small model sometimes signs off: "…満足してる。 Let me know if you need anything else translated!"
        if (!aboutTranslation) out = dropMetaSentences(out);
        if (!aboutTranslation && META.matcher(out.split("\n", 2)[0]).find()) return null;
        out = out.split("\\n\\s*(English|Japanese|英語|日本語)\\s*[:：]", 2)[0];
        out = out.replaceFirst("^(\\*\\*)?(Japanese|English|日本語|英語|訳)(\\*\\*)?\\s*[:：]\\s*(\\*\\*)?\\s*", "").trim();

        out = out.replace("**", "").replace("__", "");   // Markdown emphasis
        out = out.replaceAll("^[「\"'“]+|[」\"'”]+$", "").trim();
        out = TranslationPrep.dropInventedEmojis(out, source);
        out = out.replaceAll("^[「\"'“]+|[」\"'”]+$", "").trim();
        if (out.isEmpty()) return null;
        boolean hasJapanese = Kana.isJapanese(out);
        if (toJapanese && !hasJapanese) return null;
        if (!toJapanese && out.matches("(?s).*[\\u3040-\\u30ff].*")) return null;
        int srcLen = source.trim().length();
        // Japanese is about half as long as English; much shorter means the model dropped content.
        double ratio = toJapanese ? 0.18 : 0.6;
        if (srcLen > 20 && out.length() < srcLen * ratio) return null;
        if (out.length() > srcLen * (toJapanese ? 3 : 6) + 40) return null;   // rambling
        return out;
    }

}
