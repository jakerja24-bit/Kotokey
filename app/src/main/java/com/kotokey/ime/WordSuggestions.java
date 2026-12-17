package com.kotokey.ime;

import android.content.Context;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashMap;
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

    // Offline frequency-ranked dictionary. Loaded once from bundled app assets.
    private static final Map<String,Integer> FREQUENCY = new HashMap<>();
    private static final Set<String> PERSONAL = new HashSet<>();
    private static boolean loaded;
    static {
        // Built-in words work even before the asset is loaded (and in unit tests).
        for (String word : COMMON) FREQUENCY.put(word, 100);
    }
    static synchronized void initialize(Context context) {
        if (loaded) return;
        loaded = true;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("english_frequency.tsv"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int tab = line.indexOf('\t');
                if (tab < 1) continue;
                FREQUENCY.put(line.substring(0, tab), Integer.parseInt(line.substring(tab + 1)));
            }
        } catch (Exception ignored) { /* Basic typo map remains available. */ }
        for (String word : COMMON) FREQUENCY.put(word, Math.max(100, FREQUENCY.containsKey(word) ? FREQUENCY.get(word) : 0));
        PERSONAL.addAll(context.getSharedPreferences("personal_dictionary", Context.MODE_PRIVATE)
                .getStringSet("words", Collections.emptySet()));
    }

    static synchronized void learn(Context context, String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        if (lower.length() < 2 || !lower.matches("[a-z']+")) return;
        PERSONAL.add(lower);
        context.getSharedPreferences("personal_dictionary", Context.MODE_PRIVATE).edit()
                .putStringSet("words", new HashSet<>(PERSONAL)).apply();
    }

    /** Dictionary plus personal words, for glide typing. Personal words get a modest frequency. */
    static synchronized Map<String,Integer> dictionary() {
        Map<String,Integer> all = new HashMap<>(FREQUENCY);
        for (String word : PERSONAL) if (!all.containsKey(word)) all.put(word, 60);
        // Glide should also offer the corrected forms of common contractions (dont -> don't).
        for (String fixed : TYPOS.values())
            if (fixed.indexOf(' ') < 0 && !all.containsKey(fixed)) all.put(fixed, 150);
        return all;
    }

    static synchronized boolean isKnown(String word) {
        if (word == null) return false;
        String lower = word.toLowerCase(Locale.ROOT);
        return FREQUENCY.containsKey(lower) || PERSONAL.contains(lower);
    }

    /** Removes a learned word (long-press a suggestion). Built-in dictionary words stay. */
    static synchronized void forget(Context context, String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        if (PERSONAL.remove(lower))
            context.getSharedPreferences("personal_dictionary", Context.MODE_PRIVATE).edit()
                    .putStringSet("words", new HashSet<>(PERSONAL)).apply();
    }

    static String correction(String word) {
        if (word == null || word.length() < 2) return null;
        String lower = word.toLowerCase(Locale.ROOT);
        if (PERSONAL.contains(lower) || FREQUENCY.containsKey(lower)) return null;
        String replacement = TYPOS.get(lower);
        if (replacement == null && lower.length() >= 4) {
            // Avoid risky changes: only correct a clear, frequent, close match.
            String best = null;
            double bestScore = -1, runnerUp = -1;
            for (Map.Entry<String,Integer> entry : FREQUENCY.entrySet()) {
                String candidate = entry.getKey();
                if (Math.abs(candidate.length() - lower.length()) > 1) continue;
                int distance = damerauDistanceAtMostTwo(lower, candidate);
                if (distance > (lower.length() >= 6 ? 2 : 1)) continue;
                // Favor typos caused by a finger landing on an adjacent QWERTY key.
                double keyboardPenalty = keyboardPenalty(lower, candidate);
                if (keyboardPenalty > 3.4) continue;
                int freq = entry.getValue();
                if (freq < 12) continue;
                double score = Math.log(1 + freq) - (distance - 1) * 2.5 - keyboardPenalty * 1.1;
                if (score > bestScore) { runnerUp = bestScore; bestScore = score; best = candidate; }
                else if (score > runnerUp) runnerUp = score;
            }
            if (best != null && (bestScore - runnerUp > 1.1 || runnerUp < 0)) replacement = best;
        }
        if (replacement == null || replacement.equalsIgnoreCase(word)) return null;
        if (word.equals(word.toUpperCase(Locale.ROOT)) && word.length() > 1) return replacement.toUpperCase(Locale.ROOT);
        return Character.isUpperCase(word.charAt(0))
                ? Character.toUpperCase(replacement.charAt(0)) + replacement.substring(1) : replacement;
    }

    private static final String[] ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    private static double keyboardPenalty(String typed, String intended) {
        // Levenshtein alignment with a reduced cost for adjacent physical keys.
        int n = typed.length(), m = intended.length();
        double[][] d = new double[n + 1][m + 1];
        for (int i=0; i<=n; i++) d[i][0] = i;
        for (int j=0; j<=m; j++) d[0][j] = j;
        for (int i=1; i<=n; i++) for (int j=1; j<=m; j++) {
            double substitute = typed.charAt(i-1)==intended.charAt(j-1) ? 0 :
                    (neighbors(typed.charAt(i-1), intended.charAt(j-1)) ? 0.38 : 1.0);
            d[i][j] = Math.min(Math.min(d[i-1][j]+1, d[i][j-1]+1), d[i-1][j-1]+substitute);
            if (i>1 && j>1 && typed.charAt(i-1)==intended.charAt(j-2)
                    && typed.charAt(i-2)==intended.charAt(j-1))
                d[i][j] = Math.min(d[i][j], d[i-2][j-2]+0.65);
        }
        return d[n][m];
    }
    private static boolean neighbors(char a, char b) {
        for (int row=0; row<ROWS.length; row++) {
            int x=ROWS[row].indexOf(a);
            if (x<0) continue;
            for (int other=Math.max(0,row-1); other<=Math.min(ROWS.length-1,row+1); other++) {
                int y=ROWS[other].indexOf(b);
                if (y>=0 && Math.abs((x + (row==1?0.5:row==2?1.5:0)) -
                        (y + (other==1?0.5:other==2?1.5:0))) <= 1.25) return true;
            }
        }
        return false;
    }

    private static int damerauDistanceAtMostTwo(String a, String b) {
        int n = a.length(), m = b.length();
        if (Math.abs(n - m) > 1) return 3;
        int[][] d = new int[n + 1][m + 1];
        for (int i = 0; i <= n; i++) d[i][0] = i;
        for (int j = 0; j <= m; j++) d[0][j] = j;
        for (int i = 1; i <= n; i++) for (int j = 1; j <= m; j++) {
            int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
            d[i][j] = Math.min(Math.min(d[i-1][j] + 1, d[i][j-1] + 1), d[i-1][j-1] + cost);
            if (i > 1 && j > 1 && a.charAt(i-1) == b.charAt(j-2)
                    && a.charAt(i-2) == b.charAt(j-1))
                d[i][j] = Math.min(d[i][j], d[i-2][j-2] + 1);
        }
        return d[n][m];
    }

    static List<String> suggestions(String prefix) {
        List<String> found = new ArrayList<>();
        if (prefix == null || prefix.length() < 2) return found;
        String p = prefix.toLowerCase(Locale.ROOT);
        String fix = correction(prefix);
        if (fix != null) found.add(fix);
        List<Map.Entry<String,Integer>> matches = new ArrayList<>();
        for (Map.Entry<String,Integer> entry : FREQUENCY.entrySet()) {
            if (entry.getKey().startsWith(p) && !entry.getKey().equals(p)) matches.add(entry);
        }
        matches.sort((a,b) -> Integer.compare(b.getValue(), a.getValue()));
        for (Map.Entry<String,Integer> entry : matches) {
            if (found.size() == 3) break;
            if (!found.contains(entry.getKey())) found.add(entry.getKey());
        }
        return found;
    }
    private WordSuggestions() {}
}
