package com.kotokey.ime;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * How often one word follows another ("want to", "going to", "see you"), for autocorrect context.
 * About 100k pairs from SymSpell's English bigram dictionary (MIT licence). Stored as sorted
 * 64-bit hashes so the whole table is about 2 MB in memory and a lookup is a binary search.
 * Pure Java.
 */
final class Bigrams {
    private final long[] pairs;    // hash("a b"), sorted
    private final int[] counts;
    private final long[] firsts;   // hash("a"), sorted
    private final long[] totals;   // sum of counts of pairs starting with that word

    private Bigrams(long[] pairs, int[] counts, long[] firsts, long[] totals) {
        this.pairs = pairs; this.counts = counts; this.firsts = firsts; this.totals = totals;
    }

    private static volatile Bigrams current;

    /** The loaded table, or null while it is still loading (autocorrect then works without context). */
    static Bigrams current() { return current; }

    static void set(Bigrams b) { current = b; }

    static long hash(String s) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) { h ^= s.charAt(i); h *= 0x100000001b3L; }
        return h;
    }

    /** Reads "first second&lt;TAB&gt;count" lines; '#' lines are comments. */
    static Bigrams read(InputStream in) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        long[] keys = new long[1 << 17];
        int[] vals = new int[1 << 17];
        String[] firstWords = new String[1 << 17];
        int n = 0;
        String line;
        while ((line = r.readLine()) != null) {
            if (line.isEmpty() || line.charAt(0) == '#') continue;
            int tab = line.indexOf('\t'), space = line.indexOf(' ');
            if (tab < 0 || space < 0 || space > tab) continue;
            if (n == keys.length) {
                keys = Arrays.copyOf(keys, n * 2); vals = Arrays.copyOf(vals, n * 2);
                firstWords = Arrays.copyOf(firstWords, n * 2);
            }
            keys[n] = hash(line.substring(0, tab));
            vals[n] = Integer.parseInt(line.substring(tab + 1).trim());
            firstWords[n] = line.substring(0, space);
            n++;
        }
        // Sort pairs by hash, carrying counts along.
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        final long[] k = keys;
        Arrays.sort(order, (a, b) -> Long.compare(k[a], k[b]));
        long[] pairs = new long[n];
        int[] counts = new int[n];
        for (int i = 0; i < n; i++) { pairs[i] = keys[order[i]]; counts[i] = vals[order[i]]; }
        // Totals per first word.
        java.util.HashMap<Long, Long> sum = new java.util.HashMap<>();
        for (int i = 0; i < n; i++) sum.merge(hash(firstWords[i]), (long) vals[i], Long::sum);
        long[] firsts = new long[sum.size()];
        int j = 0;
        for (long f : sum.keySet()) firsts[j++] = f;
        Arrays.sort(firsts);
        long[] totals = new long[firsts.length];
        for (int i = 0; i < firsts.length; i++) totals[i] = sum.get(firsts[i]);
        return new Bigrams(pairs, counts, firsts, totals);
    }

    int count(String first, String second) {
        int i = Arrays.binarySearch(pairs, hash(first + " " + second));
        return i < 0 ? 0 : counts[i];
    }

    /** Sum of the counts of every stored pair that starts with {@code first} (0 if none). */
    long total(String first) {
        int i = Arrays.binarySearch(firsts, hash(first));
        return i < 0 ? 0 : totals[i];
    }

    int size() { return pairs.length; }
}
