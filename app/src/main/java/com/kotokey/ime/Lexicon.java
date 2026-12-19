package com.kotokey.ime;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Word list sorted by "key" (the word's letters only, lower case), so a prefix of key presses maps
 * to one contiguous range. "don't" and "dont" share the key "dont"; "its" and "it's" share "its".
 * Pure Java, used by autocorrect, suggestions and glide typing.
 */
final class Lexicon {
    /** Never suggested, glided or autocorrected to (they are still "known", so never corrected away). */
    private static final Set<String> BLOCKED = new HashSet<>(Arrays.asList(
            "fuck", "fucking", "fucked", "fucker", "fuckin", "shit", "shitty", "bitch", "bitches", "cunt",
            "dick", "dicks", "cock", "cocks", "pussy", "asshole", "bastard", "slut", "whore", "fag", "faggot",
            "nigger", "nigga", "retard", "retarded", "tits", "boobs", "porn", "cum", "wank", "twat", "motherfucker"));

    private String[] keys = new String[0];
    private String[] words = new String[0];
    private int[] freqs = new int[0];
    private boolean[] personal = new boolean[0];
    private int maxFreq = 1;
    private long totalFreq = 1;

    static String keyOf(String word) {
        StringBuilder b = new StringBuilder(word.length());
        for (int i = 0; i < word.length(); i++) {
            char c = Character.toLowerCase(word.charAt(i));
            if (c >= 'a' && c <= 'z') b.append(c);
        }
        return b.toString();
    }

    /** @param base word (display form, lower case) -> corpus frequency */
    synchronized void build(Map<String, Integer> base, Collection<String> personalWords) {
        List<Object[]> rows = new ArrayList<>(base.size() + personalWords.size());
        Set<String> seen = new HashSet<>();
        for (Map.Entry<String, Integer> e : base.entrySet()) {
            String key = keyOf(e.getKey());
            if (key.isEmpty() || !seen.add(e.getKey())) continue;
            rows.add(new Object[] {key, e.getKey(), Math.max(1, e.getValue()), false});
        }
        for (String w : personalWords) {
            String lower = w.toLowerCase(Locale.ROOT);
            String key = keyOf(lower);
            if (key.isEmpty() || !seen.add(lower)) continue;
            rows.add(new Object[] {key, lower, 60, true});
        }
        rows.sort((a, b) -> {
            int c = ((String) a[0]).compareTo((String) b[0]);
            return c != 0 ? c : Integer.compare((Integer) b[2], (Integer) a[2]);
        });
        int n = rows.size();
        keys = new String[n]; words = new String[n]; freqs = new int[n]; personal = new boolean[n];
        maxFreq = 1;
        long total = 0;
        for (int i = 0; i < n; i++) {
            Object[] r = rows.get(i);
            keys[i] = (String) r[0]; words[i] = (String) r[1]; freqs[i] = (Integer) r[2]; personal[i] = (Boolean) r[3];
            maxFreq = Math.max(maxFreq, freqs[i]);
            total += freqs[i];
        }
        totalFreq = Math.max(1, total);
    }

    synchronized void addPersonal(String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        String key = keyOf(lower);
        if (key.isEmpty() || indexOf(lower) >= 0) return;
        int at = lowerBound(key);
        int n = keys.length;
        keys = insert(keys, at, key);
        words = insert(words, at, lower);
        int[] f = new int[n + 1];
        System.arraycopy(freqs, 0, f, 0, at); f[at] = 60; System.arraycopy(freqs, at, f, at + 1, n - at);
        freqs = f;
        boolean[] p = new boolean[n + 1];
        System.arraycopy(personal, 0, p, 0, at); p[at] = true; System.arraycopy(personal, at, p, at + 1, n - at);
        personal = p;
    }

    synchronized void removePersonal(String word) {
        int i = indexOf(word.toLowerCase(Locale.ROOT));
        if (i < 0 || !personal[i]) return;
        keys = remove(keys, i); words = remove(words, i);
        int[] f = new int[freqs.length - 1];
        System.arraycopy(freqs, 0, f, 0, i); System.arraycopy(freqs, i + 1, f, i, freqs.length - i - 1);
        freqs = f;
        boolean[] p = new boolean[personal.length - 1];
        System.arraycopy(personal, 0, p, 0, i); System.arraycopy(personal, i + 1, p, i, personal.length - i - 1);
        personal = p;
    }

    private static String[] insert(String[] a, int at, String v) {
        String[] out = new String[a.length + 1];
        System.arraycopy(a, 0, out, 0, at); out[at] = v; System.arraycopy(a, at, out, at + 1, a.length - at);
        return out;
    }
    private static String[] remove(String[] a, int i) {
        String[] out = new String[a.length - 1];
        System.arraycopy(a, 0, out, 0, i); System.arraycopy(a, i + 1, out, i, a.length - i - 1);
        return out;
    }

    int size() { return keys.length; }
    String key(int i) { return keys[i]; }
    String word(int i) { return words[i]; }
    int freq(int i) { return freqs[i]; }
    boolean isPersonal(int i) { return personal[i]; }
    int maxFreq() { return maxFreq; }
    long totalFreq() { return totalFreq; }
    static boolean blocked(String word) { return BLOCKED.contains(word.toLowerCase(Locale.ROOT)); }
    boolean suggestable(int i) { return personal[i] || !BLOCKED.contains(words[i]); }

    /** First index whose key is >= {@code key}. */
    int lowerBound(String key) {
        int lo = 0, hi = keys.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (keys[mid].compareTo(key) < 0) lo = mid + 1; else hi = mid;
        }
        return lo;
    }

    /** Index of this exact display word (lower case), or -1. */
    int indexOf(String lowerWord) {
        String key = keyOf(lowerWord);
        for (int i = lowerBound(key); i < keys.length && keys[i].equals(key); i++)
            if (words[i].equals(lowerWord)) return i;
        return -1;
    }

    boolean isKnown(String typed) {
        return typed != null && !typed.isEmpty() && indexOf(typed.toLowerCase(Locale.ROOT)) >= 0;
    }

    int frequencyOf(String typed) {
        int i = indexOf(typed.toLowerCase(Locale.ROOT));
        return i < 0 ? 0 : freqs[i];
    }

    /**
     * Narrow the range [lo, hi) of keys sharing a prefix of length {@code depth} to those whose next
     * letter is {@code c}. Returns {newLo, newHi}, or null if no key continues with c.
     */
    int[] child(int lo, int hi, int depth, char c) {
        // Keys exactly `depth` long sort first in the range; skip them.
        int a = lo, b = hi;
        while (a < b) { // first index with charAt(depth) >= c
            int mid = (a + b) >>> 1;
            String k = keys[mid];
            if (k.length() <= depth || k.charAt(depth) < c) a = mid + 1; else b = mid;
        }
        int start = a;
        if (start >= hi || keys[start].length() <= depth || keys[start].charAt(depth) != c) return null;
        b = hi;
        while (a < b) { // first index with charAt(depth) > c
            int mid = (a + b) >>> 1;
            if (keys[mid].charAt(depth) <= c) a = mid + 1; else b = mid;
        }
        return new int[] {start, a};
    }

    /** The letters that continue keys in [lo, hi) at position {@code depth}, with their sub-ranges. */
    List<int[]> children(int lo, int hi, int depth) {
        List<int[]> out = new ArrayList<>();
        int i = lo;
        while (i < hi && keys[i].length() <= depth) i++;
        while (i < hi) {
            char c = keys[i].charAt(depth);
            int[] r = child(i, hi, depth, c);
            if (r == null) break;
            out.add(new int[] {c, r[0], r[1]});
            i = r[1];
        }
        return out;
    }

    /** Range of keys starting with {@code prefix}: {lo, hi}. */
    int[] prefixRange(String prefix) {
        int lo = lowerBound(prefix);
        int a = lo, b = keys.length;
        while (a < b) {
            int mid = (a + b) >>> 1;
            if (keys[mid].startsWith(prefix) || keys[mid].compareTo(prefix) < 0) a = mid + 1; else b = mid;
        }
        return new int[] {lo, a};
    }

    boolean hasPrefix(String prefix) {
        int[] r = prefixRange(prefix);
        return r[0] < r[1];
    }
}
