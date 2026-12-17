package com.kotokey.ime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Offline glide (swipe) typing decoder.
 *
 * The finger path is compared with the ideal path through each candidate word's key centres
 * (a "location channel" shape match), then combined with word frequency and the user's own
 * learned words. Pure Java so it can be unit tested without Android.
 */
final class GestureTyping {
    private static final int SAMPLES = 40;
    private static final double SIGMA = 0.28;      // in key widths
    private static final double FREQ_WEIGHT = 0.25;
    private static final double CORNER_PENALTY = 1.6;

    private final Map<Character, float[]> centers;
    private final float keyWidth;

    /** @param centers key centre (x, y) for each lowercase letter, in the same space as the touch points. */
    GestureTyping(Map<Character, float[]> centers, float keyWidth) {
        this.centers = centers;
        this.keyWidth = Math.max(1f, keyWidth);
    }

    static final class Candidate {
        final String word;
        final double score;
        Candidate(String word, double score) { this.word = word; this.score = score; }
    }

    /**
     * @param history  personal learning and previous-word context, may be null
     */
    List<String> decode(List<float[]> path, Lexicon lexicon, String previous,
                        Autocorrect.History history, int limit) {
        List<String> out = new ArrayList<>();
        if (path == null || path.size() < 2 || lexicon == null || lexicon.size() == 0) return out;
        float[][] user = resample(path, SAMPLES);
        double userLength = length(path);
        if (userLength < keyWidth * 0.6) return out;

        List<float[]> corners = corners(path);
        Set<Character> starts = nearKeys(path.get(0), 1.15f);
        Set<Character> ends = nearKeys(path.get(path.size() - 1), 1.15f);
        List<Candidate> ranked = new ArrayList<>();
        Map<String, Boolean> seen = new HashMap<>();
        for (int index = 0; index < lexicon.size(); index++) {
            if (!lexicon.suggestable(index)) continue;
            String original = lexicon.word(index);
            String letters = lexicon.key(index);
            if (letters.length() < 2 || letters.length() > 24) continue;
            if (!starts.contains(letters.charAt(0))) continue;
            if (!ends.contains(letters.charAt(letters.length() - 1))) continue;
            List<float[]> ideal = idealPath(letters);
            if (ideal == null) continue;
            // A word whose letters all sit on one key can't be told apart by shape.
            if (ideal.size() < 2) continue;
            double idealLength = length(ideal);
            if (idealLength < userLength * 0.45 || idealLength > userLength * 1.9 + keyWidth) continue;
            if (!lettersNearPath(ideal, path)) continue;
            float[][] sampled = resample(ideal, SAMPLES);
            double distance = 0;
            for (int i = 0; i < SAMPLES; i++)
                distance += Math.hypot(sampled[i][0] - user[i][0], sampled[i][1] - user[i][1]);
            distance /= SAMPLES * keyWidth;
            // Each sharp turn of the finger should sit on one of the word's keys.
            int missed = 0;
            for (float[] corner : corners) {
                double nearest = Double.MAX_VALUE;
                for (float[] k : ideal) nearest = Math.min(nearest, Math.hypot(k[0] - corner[0], k[1] - corner[1]));
                if (nearest > keyWidth * 1.1) missed++;
            }
            double score = -(distance * distance) / (2 * SIGMA * SIGMA) - missed * CORNER_PENALTY
                    + FREQ_WEIGHT * Math.log(1 + Math.max(0, lexicon.freq(index)));
            String key = original.toLowerCase(Locale.ROOT);
            if (history != null) score += history.boost(previous, key);
            if (seen.containsKey(key)) continue;
            seen.put(key, true);
            ranked.add(new Candidate(Autocorrect.display(original), score));
        }
        ranked.sort((a, b) -> Double.compare(b.score, a.score));
        for (Candidate c : ranked) {
            if (out.size() >= limit) break;
            out.add(c.word);
        }
        return out;
    }

    /** Points where the path turns sharply (over ~60 degrees), measured on a smoothed copy. */
    private List<float[]> corners(List<float[]> path) {
        List<float[]> out = new ArrayList<>();
        float[][] p = resample(path, 48);
        int step = 3;
        float[] last = null;
        for (int i = step; i < p.length - step; i++) {
            double ax = p[i][0] - p[i - step][0], ay = p[i][1] - p[i - step][1];
            double bx = p[i + step][0] - p[i][0], by = p[i + step][1] - p[i][1];
            double la = Math.hypot(ax, ay), lb = Math.hypot(bx, by);
            if (la < keyWidth * 0.25 || lb < keyWidth * 0.25) continue;
            double cos = (ax * bx + ay * by) / (la * lb);
            if (cos < 0.5 && (last == null || Math.hypot(p[i][0] - last[0], p[i][1] - last[1]) > keyWidth * 0.8)) {
                last = p[i];
                out.add(p[i]);
            }
        }
        return out;
    }

    static String lettersOnly(String word) {
        StringBuilder b = new StringBuilder(word.length());
        for (int i = 0; i < word.length(); i++) {
            char c = Character.toLowerCase(word.charAt(i));
            if (c >= 'a' && c <= 'z') b.append(c);
        }
        return b.toString();
    }

    private List<float[]> idealPath(String letters) {
        List<float[]> points = new ArrayList<>(letters.length());
        char last = 0;
        for (int i = 0; i < letters.length(); i++) {
            char c = letters.charAt(i);
            if (c == last) continue; // double letters are a single stop on the path
            float[] center = centers.get(c);
            if (center == null) return null;
            points.add(center);
            last = c;
        }
        return points;
    }

    private boolean lettersNearPath(List<float[]> ideal, List<float[]> path) {
        double limit = keyWidth * 1.05;
        int from = 0;
        for (float[] key : ideal) {
            boolean found = false;
            // Letters must be passed in order, so continue searching from the last match.
            for (int i = from; i < path.size(); i++) {
                float[] p = path.get(i);
                if (Math.hypot(p[0] - key[0], p[1] - key[1]) <= limit) { from = i; found = true; break; }
            }
            if (!found) return false;
        }
        return true;
    }

    private Set<Character> nearKeys(float[] point, float radiusInKeys) {
        Set<Character> keys = new HashSet<>();
        char nearest = 0;
        double best = Double.MAX_VALUE;
        for (Map.Entry<Character, float[]> e : centers.entrySet()) {
            double d = Math.hypot(e.getValue()[0] - point[0], e.getValue()[1] - point[1]);
            if (d < best) { best = d; nearest = e.getKey(); }
            if (d <= keyWidth * radiusInKeys) keys.add(e.getKey());
        }
        if (nearest != 0) keys.add(nearest);
        return keys;
    }

    static double length(List<float[]> points) {
        double total = 0;
        for (int i = 1; i < points.size(); i++)
            total += Math.hypot(points.get(i)[0] - points.get(i - 1)[0], points.get(i)[1] - points.get(i - 1)[1]);
        return total;
    }

    /** Evenly spaced points along the polyline. */
    static float[][] resample(List<float[]> points, int count) {
        float[][] out = new float[count][2];
        double total = length(points);
        if (total <= 0) {
            for (int i = 0; i < count; i++) { out[i][0] = points.get(0)[0]; out[i][1] = points.get(0)[1]; }
            return out;
        }
        double step = total / (count - 1);
        int segment = 1;
        double walked = 0; // distance along the path at the start of the current segment
        for (int i = 0; i < count; i++) {
            double target = step * i;
            while (segment < points.size() - 1) {
                double seg = Math.hypot(points.get(segment)[0] - points.get(segment - 1)[0],
                        points.get(segment)[1] - points.get(segment - 1)[1]);
                if (walked + seg >= target) break;
                walked += seg;
                segment++;
            }
            float[] a = points.get(segment - 1), b = points.get(segment);
            double seg = Math.hypot(b[0] - a[0], b[1] - a[1]);
            double t = seg <= 0 ? 0 : Math.min(1, Math.max(0, (target - walked) / seg));
            out[i][0] = (float) (a[0] + (b[0] - a[0]) * t);
            out[i][1] = (float) (a[1] + (b[1] - a[1]) * t);
        }
        return out;
    }
}
