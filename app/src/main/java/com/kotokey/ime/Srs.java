package com.kotokey.ime;

/**
 * Spaced repetition (an SM-2 variant, like Anki's): each answer moves a card's next review
 * further out when you know it and back to today when you don't.
 */
public final class Srs {
    public static final int AGAIN = 0, HARD = 1, GOOD = 2, EASY = 3;
    /** Cards whose interval reaches this many days count as "learned". */
    public static final int MATURE_DAYS = 21;

    public static final class Card {
        public final String kind;      // word, kanji, kana
        public final String front;     // what you're tested on
        public final String reading;
        public final String meaning;
        public final int level;        // JLPT 5..1, 0 = none
        public final String source;    // saved, typed, jlpt, kana
        public double ease = 2.5;
        public int interval;           // days
        public int reps;
        public int lapses;
        public long due;               // epoch day
        public long added;             // epoch day

        public Card(String kind, String front, String reading, String meaning, int level, String source, long today) {
            this.kind = kind; this.front = front; this.reading = reading == null ? "" : reading;
            this.meaning = meaning == null ? "" : meaning; this.level = level; this.source = source;
            this.due = today; this.added = today;
        }

        public String key() { return kind + ":" + front; }
        public boolean isNew() { return reps == 0 && lapses == 0 && interval == 0; }
        public boolean mature() { return interval >= MATURE_DAYS; }

        String serialize() {
            return String.join("\t", kind, clean(front), clean(reading), clean(meaning), String.valueOf(level), source,
                    String.valueOf(ease), String.valueOf(interval), String.valueOf(reps), String.valueOf(lapses),
                    String.valueOf(due), String.valueOf(added));
        }

        static Card parse(String line) {
            String[] p = line.split("\t", -1);
            if (p.length < 12) return null;
            try {
                Card c = new Card(p[0], p[1], p[2], p[3], Integer.parseInt(p[4]), p[5], Long.parseLong(p[11]));
                c.ease = Double.parseDouble(p[6]);
                c.interval = Integer.parseInt(p[7]);
                c.reps = Integer.parseInt(p[8]);
                c.lapses = Integer.parseInt(p[9]);
                c.due = Long.parseLong(p[10]);
                return c;
            } catch (NumberFormatException e) {
                return null;
            }
        }

        private static String clean(String s) { return s.replace('\t', ' ').replace('\n', ' '); }
    }

    /** Apply an answer; returns the new interval in days (0 = see it again today). */
    public static int review(Card c, int grade, long today) {
        switch (grade) {
            case AGAIN:
                if (c.reps > 0) c.lapses++;
                c.reps = 0;
                c.interval = 0;
                c.ease = Math.max(1.3, c.ease - 0.2);
                break;
            case HARD:
                c.interval = Math.max(1, (int) Math.round(Math.max(1, c.interval) * 1.2));
                c.ease = Math.max(1.3, c.ease - 0.15);
                c.reps++;
                break;
            case EASY:
                c.interval = c.reps == 0 ? 4 : Math.max(c.interval + 1, (int) Math.round(c.interval * c.ease * 1.3));
                c.ease += 0.15;
                c.reps++;
                break;
            default:
                c.interval = c.reps == 0 ? 1 : c.reps == 1 ? 3 : Math.max(c.interval + 1, (int) Math.round(c.interval * c.ease));
                c.reps++;
        }
        c.due = today + c.interval;
        return c.interval;
    }

    /** What each button would schedule, for showing "1d", "3d"… under the answer buttons. */
    public static String preview(Card c, int grade, long today) {
        Card copy = Card.parse(c.serialize());
        if (copy == null) return "";
        int days = review(copy, grade, today);
        if (days == 0) return "<10m";
        if (days < 31) return days + "d";
        if (days < 365) return (days / 30) + "mo";
        return String.format(java.util.Locale.US, "%.1fy", days / 365.0);
    }

    /** Next level to study given recent quiz accuracy (adaptive difficulty). */
    public static int adaptLevel(int level, int answered, int correct) {
        if (answered < 15) return level;
        double accuracy = correct / (double) answered;
        if (accuracy >= 0.85 && level > 1) return level == 3 ? 1 : level - 1;  // N3–N2 share a list
        if (accuracy < 0.55 && level < 5) return level == 1 ? 3 : level + 1;
        return level;
    }

    private Srs() {}
}
