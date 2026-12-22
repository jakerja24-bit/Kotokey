package com.kotokey.ime;

import android.content.Context;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Basic local suggestions, not a comprehensive language model. */
final class WordSuggestions {
    private static final String[] COMMON = (
            "hello hi hey good morning night afternoon evening how are you doing today tomorrow " +
            "thank thanks you your love beautiful wonderful lovely amazing happy sad tired " +
            "miss meeting work working busy sorry because really understand appreciate " +
            "speak japanese english translate translation keyboard " +
            "want wanted need know think thinking feel feeling can cannot would should " +
            "please okay alright yes no later soon always never again beautiful " +
            "conversation family friends time week weekend today tomorrow yesterday " +
            "together different important favorite special something anything every everyone " +
            "where when why what who which whatever nothing everything myself yourself " +
            "maybe definitely absolutely probably however therefore sometimes usually " +
            "house home food dinner breakfast lunch goodnight goodmorning love loving " +
            "the and this that there their they them then than with from have has had " +
            "was were will would could should about after before around through " +
            "going coming getting making taking saying said say told tell think thought " +
            "really already just still much many more most less little few some any " +
            "people person someone everybody nobody nobody else another other others " +
            "message messages texting text phone call calling called answer reply replied " +
            "relationship girlfriend boyfriend together apart alone lonely missing missed " +
            "school college university military navy ship deployment deployed " +
            "friend friends family mother father brother sister parent parents " +
            "morning afternoon evening tonight tomorrow yesterday yesterday " +
            "because although though enough definitely probably apparently " +
            "important interesting difficult different comfortable uncomfortable " +
            "beautiful awesome great excellent fantastic terrible awful " +
            "restaurant grocery shopping store street station train airport " +
            "water coffee tea rice chicken vegetables breakfast dinner lunch " +
            "please thanks thank sorry apologize apologies appreciate " +
            "remember forget forgot forgotten understand understood " +
            "always sometimes usually never often rarely frequently " +
            "weather sunny cloudy rainy raining cold warm hot freezing " +
            "start started starting finish finished finishing " +
            "right wrong correct correction spelling keyboard autocorrect").split("\\s+");
    /** Texting words that are not in the dictionary but are meant as typed. */
    private static final Set<String> SLANG = new HashSet<>(Arrays.asList(
            "imma", "tryna", "finna", "ngl", "bruh", "istg", "ikr", "hmu", "wyd", "wbu"));

    /** True for slang like "imma" or "tryna" that autocorrect should leave alone. */
    static boolean slang(String typed) { return typed != null && SLANG.contains(typed.toLowerCase(Locale.ROOT)); }

    private static final Map<String,String> TYPOS = new HashMap<>();
    static {
        TYPOS.put("thr", "the"); TYPOS.put("tje", "the"); TYPOS.put("yhr", "the");
        TYPOS.put("sutocprrect", "autocorrect"); TYPOS.put("autocottect", "autocorrect");
        TYPOS.put("tbsg", "that"); TYPOS.put("vwry", "very");
        TYPOS.put("teh", "the"); TYPOS.put("adn", "and");
        TYPOS.put("thier", "their"); TYPOS.put("recieve", "receive");
        TYPOS.put("wierd", "weird"); TYPOS.put("becuase", "because");
        TYPOS.put("dont", "don't"); TYPOS.put("im", "I'm");
        TYPOS.put("cant", "can't"); TYPOS.put("wont", "won't");
        TYPOS.put("youre", "you're"); TYPOS.put("ive", "I've");
        String[][] more = {
            {"wnat","want"},{"stoer","store"},{"woudl","would"},
            {"shoudl","should"},{"coudl","could"},{"tommorow","tomorrow"},
            {"tomorow","tomorrow"},{"definately","definitely"},
            {"definetly","definitely"},{"seperate","separate"},
            {"occured","occurred"},{"untill","until"},
            {"becasue","because"},{"beacuse","because"},
            {"freind","friend"},{"firend","friend"},
            {"wierd","weird"},{"wrok","work"},
            {"hvae","have"},{"waht","what"},{"whne","when"},
            {"thsi","this"},{"taht","that"},{"tihs","this"},
            {"jsut","just"},{"thansk","thanks"},{"sometihng","something"},
            {"alot","a lot"},{"idk","idk"},
            {"didnt","didn't"},{"doesnt","doesn't"},
            {"isnt","isn't"},{"wasnt","wasn't"},{"werent","weren't"},
            {"havent","haven't"},{"hasnt","hasn't"},{"couldnt","couldn't"},
            {"shouldnt","shouldn't"},{"wouldnt","wouldn't"}
        };
        for (String[] entry : more) TYPOS.put(entry[0], entry[1]);
    }

    // Offline frequency-ranked dictionary (about 38k words), loaded once from the app's assets.
    private static final Lexicon LEXICON = new Lexicon();
    private static final Map<String,Integer> BASE = new HashMap<>();
    private static final Set<String> PERSONAL = new HashSet<>();
    private static boolean loaded;
    private static Autocorrect fallback;
    static {
        // Built-in words work even before the asset is loaded (and in unit tests).
        for (String word : COMMON) BASE.put(word, 100);
        for (String fixed : TYPOS.values())
            if (fixed.indexOf(' ') < 0) BASE.put(fixed.toLowerCase(Locale.ROOT), 150);
        LEXICON.build(BASE, PERSONAL);
    }

    static synchronized void initialize(Context context) {
        if (loaded) return;
        loaded = true;
        try (java.io.InputStream in = context.getAssets().open("english_frequency.tsv")) {
            readFrequencies(in);
        } catch (Exception ignored) { /* Built-in words and the typo map remain available. */ }
        // Word pairs for autocorrect context: ~1 s of parsing, so off the main thread. Until it is
        // loaded, autocorrect simply works without context.
        final android.content.res.AssetManager assets = context.getAssets();
        new Thread(() -> {
            try (java.io.InputStream in = assets.open("english_bigrams.tsv")) {
                Bigrams.set(Bigrams.read(in));
            } catch (Exception | OutOfMemoryError ignored) { /* no context, same as before */ }
        }, "kotokey-bigrams").start();
        PERSONAL.addAll(context.getSharedPreferences("personal_dictionary", Context.MODE_PRIVATE)
                .getStringSet("words", Collections.emptySet()));
        LEXICON.build(BASE, PERSONAL);
        fallback = null;
    }

    private static void readFrequencies(java.io.InputStream in) throws java.io.IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) {
            int tab = line.indexOf('\t');
            if (tab < 1) continue;
            String word = line.substring(0, tab);
            int freq = Integer.parseInt(line.substring(tab + 1));
            BASE.put(word, Math.max(freq, BASE.containsKey(word) ? BASE.get(word) : 0));
        }
    }

    /**
     * The correction a space would make to {@code typed}, or null to keep it. Shared by the keyboard
     * and the autocorrect benchmark so both measure the same decision.
     */
    static String correctionFor(Autocorrect engine, String typed, java.util.List<float[]> taps,
                                String previous, Autocorrect.History history) {
        if (typed.isEmpty()) return null;
        if (typed.equals("i")) return "I";
        if (slang(typed)) return null;
        String fix = Contractions.alone(previous, typed);
        if (fix != null && fix.equals(typed)) return null;
        if (fix == null) fix = knownTypo(typed);
        if (fix == null) {
            Autocorrect.Result result = engine.decode(typed, taps, previous, history);
            if (result.correction != null) fix = Autocorrect.display(result.correction.word);
        }
        if (fix == null || fix.equals(typed)) return null;
        return fix;
    }

    /** Unit tests and the benchmark: load the real word list from a file. */
    static synchronized void initializeForTests(java.io.InputStream frequencies) throws java.io.IOException {
        if (loaded) return;
        loaded = true;
        readFrequencies(frequencies);
        LEXICON.build(BASE, PERSONAL);
        fallback = null;
    }

    static Lexicon lexicon() { return LEXICON; }

    /** Hand-written corrections that always apply (e.g. "alot" -> "a lot"), or null. */
    static String knownTypo(String word) {
        if (word == null) return null;
        String fix = TYPOS.get(word.toLowerCase(Locale.ROOT));
        return fix == null || fix.equalsIgnoreCase(word) ? null : fix;
    }

    static synchronized void learn(Context context, String word) {
        if (!TypingPrivacy.mayLearn()) return;
        String lower = word.toLowerCase(Locale.ROOT);
        if (lower.length() < 2 || !lower.matches("[a-z']+")) return;
        if (!PERSONAL.add(lower)) return;
        LEXICON.addPersonal(lower);
        context.getSharedPreferences("personal_dictionary", Context.MODE_PRIVATE).edit()
                .putStringSet("words", new HashSet<>(PERSONAL)).apply();
    }

    static synchronized boolean isKnown(String word) {
        return word != null && LEXICON.isKnown(word);
    }

    /** Removes a learned word (long-press a suggestion). Built-in dictionary words stay. */
    static synchronized void forget(Context context, String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        if (PERSONAL.remove(lower)) {
            LEXICON.removePersonal(lower);
            context.getSharedPreferences("personal_dictionary", Context.MODE_PRIVATE).edit()
                    .putStringSet("words", new HashSet<>(PERSONAL)).apply();
        }
    }

    private static synchronized Autocorrect defaultAutocorrect() {
        if (fallback == null) fallback = Autocorrect.withDefaultLayout(LEXICON);
        return fallback;
    }

    /** Correction for a word typed on a standard layout (no touch data), or null. */
    static String correction(String word) {
        if (word == null || word.isEmpty()) return null;
        String typo = knownTypo(word);
        String replacement = typo;
        if (replacement == null) {
            Autocorrect.Result result = defaultAutocorrect().decode(word, null, "", null);
            if (result.correction != null) replacement = Autocorrect.display(result.correction.word);
        }
        if (replacement == null || replacement.equals(word)) return null;
        return matchCase(replacement, word);
    }

    static String matchCase(String replacement, String typed) {
        if (typed.length() > 1 && typed.equals(typed.toUpperCase(Locale.ROOT)) && !typed.equals(typed.toLowerCase(Locale.ROOT)))
            return replacement.toUpperCase(Locale.ROOT);
        if (!typed.isEmpty() && Character.isUpperCase(typed.charAt(0)) && !replacement.isEmpty())
            return Character.toUpperCase(replacement.charAt(0)) + replacement.substring(1);
        return replacement;
    }

    /** Up to three suggestions for a partly typed word (no touch data). */
    static List<String> suggestions(String prefix) {
        List<String> found = new ArrayList<>();
        if (prefix == null || prefix.isEmpty()) return found;
        Autocorrect.Result result = defaultAutocorrect().decode(prefix, null, "", null);
        for (Autocorrect.Candidate c : result.candidates) {
            if (found.size() == 3) break;
            String word = matchCase(Autocorrect.display(c.word), prefix);
            if (!word.equalsIgnoreCase(prefix) && !found.contains(word)) found.add(word);
        }
        return found;
    }
    private WordSuggestions() {}
}
