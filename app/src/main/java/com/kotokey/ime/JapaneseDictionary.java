package com.kotokey.ime;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Offline Japanese dictionary: the bundled core (≈15,000 common JMdict words, ranked with
 * Mozc's open-source conversion costs) plus any installed packs, plus what you have chosen before.
 * Lines: reading \t written form \t cost \t part-of-speech codes \t usage tags \t English gloss.
 */
public final class JapaneseDictionary {

    public static final class Entry {
        public final String reading, surface, pos, flags, gloss, source;
        public final int cost;
        public Entry(String reading, String surface, int cost, String pos, String flags, String gloss, String source) {
            this.reading = reading; this.surface = surface; this.cost = cost;
            this.pos = pos == null ? "" : pos; this.flags = flags == null ? "" : flags;
            this.gloss = gloss == null ? "" : gloss; this.source = source;
        }
        public boolean hasPos(String code) { return hasCode(pos, code); }
        public boolean hasFlag(String code) { return hasCode(flags, code); }
        private static boolean hasCode(String list, String code) {
            for (String p : list.split(",")) if (p.equals(code)) return true;
            return false;
        }
        /** Conjugation classes this word belongs to (most words have one or none). */
        public List<String> classes() {
            List<String> out = new ArrayList<>();
            for (String p : pos.split(",")) if (Conjugator.conjugates(p)) out.add(p);
            return out;
        }
        @Override public String toString() { return surface + "(" + reading + ")"; }
    }

    /** A dictionary word as it appears in typed text, possibly conjugated. */
    public static final class Match {
        public final Entry entry;
        public final String reading;   // the typed kana
        public final String surface;   // written form of the typed word, e.g. 食べた
        public final String label;     // "plain" or a Conjugator form label
        public final int cost;
        Match(Entry entry, String reading, String surface, String label, int cost) {
            this.entry = entry; this.reading = reading; this.surface = surface; this.label = label; this.cost = cost;
        }
        public boolean inflected() { return !"plain".equals(label); }
    }

    /** Extra word sources (installed packs). */
    public interface Source {
        List<Entry> exact(String reading);
        List<Entry> prefix(String prefix, int limit);
        default List<Entry> written(String surface) { return Collections.emptyList(); }
    }

    private final Map<String, List<Entry>> core = new HashMap<>();
    private final Map<String, List<Entry>> bySurface = new HashMap<>();
    private String[] readings = new String[0];
    private final List<Source> sources = new CopyOnWriteArrayList<>();
    private final Map<String, Integer> chosen = new HashMap<>();
    private final Map<String, List<Match>> analyzeCache = Collections.synchronizedMap(
            new LinkedHashMap<String, List<Match>>(256, .75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, List<Match>> e) { return size() > 600; }
            });

    public static JapaneseDictionary load(InputStream in, String source) throws IOException {
        JapaneseDictionary d = new JapaneseDictionary();
        d.addAll(in, source);
        return d;
    }

    public void addAll(InputStream in, String source) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) {
            Entry e = parse(line, source);
            if (e == null) continue;
            core.computeIfAbsent(e.reading, k -> new ArrayList<>(2)).add(e);
            bySurface.computeIfAbsent(e.surface, k -> new ArrayList<>(1)).add(e);
        }
        readings = core.keySet().toArray(new String[0]);
        Arrays.sort(readings);
        analyzeCache.clear();
    }

    public static Entry parse(String line, String source) {
        if (line.isEmpty() || line.charAt(0) == '#') return null;
        String[] p = line.split("\t", -1);
        if (p.length < 6) return null;
        int cost;
        try { cost = Integer.parseInt(p[2]); } catch (NumberFormatException e) { return null; }
        return new Entry(p[0], p[1], cost, p[3], p[4], p[5], source);
    }

    public int size() { return core.size(); }

    /** Every bundled (core) entry, for building study decks. */
    public void forEachCore(java.util.function.Consumer<Entry> action) {
        for (List<Entry> list : core.values()) for (Entry e : list) action.accept(e);
    }

    public void addSource(Source s) { sources.add(s); analyzeCache.clear(); }
    public void removeSource(Source s) { sources.remove(s); analyzeCache.clear(); }
    public void clearSources() { sources.clear(); analyzeCache.clear(); }

    // ----- Your choices ---------------------------------------------------------------------

    /** Remember that {@code surface} was chosen for {@code reading}; it ranks first next time. */
    public synchronized void learn(String reading, String surface) {
        String key = reading + "\t" + surface;
        Integer n = chosen.get(key);
        chosen.put(key, n == null ? 1 : n + 1);
        analyzeCache.clear();
    }

    public synchronized void forgetChoice(String reading, String surface) {
        chosen.remove(reading + "\t" + surface);
        analyzeCache.clear();
    }

    public synchronized Map<String, Integer> choices() { return new HashMap<>(chosen); }

    public synchronized void setChoices(Map<String, Integer> saved) {
        chosen.clear();
        chosen.putAll(saved);
        analyzeCache.clear();
    }

    /** Lower is better. One pick moves a word ahead of the usual top choice; more picks keep it there. */
    synchronized int boost(String reading, String surface) {
        Integer n = chosen.get(reading + "\t" + surface);
        if (n == null || n <= 0) return 0;
        return Math.min(700, 450 + 60 * (n - 1));
    }

    // ----- Lookup ---------------------------------------------------------------------------

    /** Dictionary-form words read exactly {@code reading}, best first; one entry per written form. */
    public List<Entry> exact(String reading) {
        Map<String, Entry> bySurface = new LinkedHashMap<>();
        List<Entry> own = core.get(reading);
        if (own != null) for (Entry e : own) merge(bySurface, e);
        for (Source s : sources) {
            try { for (Entry e : s.exact(reading)) merge(bySurface, e); } catch (RuntimeException ignored) {}
        }
        List<Entry> out = new ArrayList<>(bySurface.values());
        out.sort(Comparator.comparingInt(e -> e.cost - boost(e.reading, e.surface)));
        return out;
    }

    private static void merge(Map<String, Entry> bySurface, Entry e) {
        Entry old = bySurface.get(e.surface);
        if (old == null || e.cost < old.cost) bySurface.put(e.surface, e);
    }

    /** Words starting with {@code prefix} (longer than it), best first. */
    public List<Entry> prefix(String prefix, int limit) {
        List<Entry> out = new ArrayList<>();
        int i = Arrays.binarySearch(readings, prefix);
        if (i < 0) i = -i - 1;
        int scanned = 0;
        for (; i < readings.length && readings[i].startsWith(prefix) && scanned < 4000; i++, scanned++) {
            if (readings[i].length() == prefix.length()) continue;
            out.addAll(core.get(readings[i]));
        }
        for (Source s : sources) {
            try { out.addAll(s.prefix(prefix, limit * 3)); } catch (RuntimeException ignored) {}
        }
        // Shorter completions first when costs are close: they're what you're most likely typing.
        out.sort(Comparator.comparingInt(e -> e.cost - boost(e.reading, e.surface)
                + 40 * (e.reading.length() - prefix.length())));
        List<Entry> unique = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Entry e : out) {
            if (seen.add(e.surface)) unique.add(e);
            if (unique.size() >= limit) break;
        }
        return unique;
    }

    /** Every way the kana {@code typed} can be one dictionary word, plain or conjugated; best first. */
    public List<Match> analyze(String typed) {
        List<Match> cached = analyzeCache.get(typed);
        if (cached != null) return cached;
        List<Match> out = new ArrayList<>();
        for (Entry e : exact(typed))
            out.add(new Match(e, typed, e.surface, "plain", e.cost - boost(typed, e.surface)));
        for (Conjugator.Inflection inf : Conjugator.deinflect(typed)) {
            for (Entry e : exact(inf.base)) {
                if (!e.hasPos(inf.cls) && !(inf.cls.equals("adji") && e.hasPos("adjix"))) continue;
                String surface = Conjugator.applyEnding(e.surface, inf.cls, inf.ending);
                if (surface == null) continue;
                // Conjugated forms cost a little more than the bare word, and rarer forms a bit more.
                int extra = inf.label.startsWith("polite") || inf.label.equals("past") || inf.label.equals("te")
                        || inf.label.equals("neg") ? 15 : 40;
                out.add(new Match(e, typed, surface, inf.label, e.cost + extra - boost(typed, surface)));
            }
        }
        out.sort(Comparator.comparingInt(m -> m.cost));
        // Keep one reading per written form.
        List<Match> unique = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Match m : out) if (seen.add(m.surface)) unique.add(m);
        analyzeCache.put(typed, unique);
        return unique;
    }

    /** Dictionary words written exactly {@code surface} (e.g. 行く), best first. */
    public List<Entry> written(String surface) {
        List<Entry> out = new ArrayList<>();
        List<Entry> own = bySurface.get(surface);
        if (own != null) out.addAll(own);
        for (Source s : sources) {
            try { out.addAll(s.written(surface)); } catch (RuntimeException ignored) {}
        }
        out.sort(Comparator.comparingInt(e -> e.cost));
        return out;
    }

    /**
     * Ways the written text (kanji and kana, e.g. 行きました) is one word, plain or conjugated.
     * Used to explain and restyle text that is already written, such as a translation.
     */
    public List<Match> analyzeWritten(String text) {
        List<Match> out = new ArrayList<>();
        for (Entry e : written(text)) out.add(new Match(e, e.reading, text, "plain", e.cost));
        for (Conjugator.Inflection inf : Conjugator.deinflect(text)) {
            for (Entry e : written(inf.base)) {
                if (!e.hasPos(inf.cls) && !(inf.cls.equals("adji") && e.hasPos("adjix"))) continue;
                out.add(new Match(e, e.reading, text, inf.label, e.cost + 20));
            }
        }
        // 来る written in kanji: 来ました, 来ない (the kanji stands for き/こ/く).
        int k = text.lastIndexOf('来');
        if (k >= 0) {
            String rest = text.substring(k + 1);
            for (Conjugator.Form f : Conjugator.forms("vk")) {
                if (f.ending.length() < 2 || !f.ending.substring(1).equals(rest)) continue;
                for (Entry e : written(text.substring(0, k + 1) + "る"))
                    if (e.hasPos("vk")) out.add(new Match(e, e.reading, text, f.label, e.cost + 20));
            }
        }
        out.sort(Comparator.comparingInt(m -> m.cost));
        return out;
    }

    /** The best-known match for a written word (for explanations of text already typed). */
    public Match describe(String reading, String surface) {
        for (Match m : analyze(reading)) if (m.surface.equals(surface)) return m;
        return null;
    }
}
