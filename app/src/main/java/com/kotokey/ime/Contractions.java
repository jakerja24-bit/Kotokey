package com.kotokey.ime;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Missing apostrophes that the spelling search can't decide alone.
 *
 * "dont", "im", "youre" already become "don't", "I'm", "you're": they aren't words without the
 * apostrophe. These are the harder ones:
 * <ul>
 *   <li>{@link #alone}: words that need only the previous word ("id" → "I'd", but "feel ill").</li>
 *   <li>{@link #beforeNext}: real words that are usually a typo for a contraction, depending on
 *   the word after them ("its fine" → "it's fine", "your welcome" → "you're welcome",
 *   "were going" → "we're going" but "they were going" stays). The keyboard fixes these
 *   when you finish the next word, and backspace puts them back.</li>
 * </ul>
 * The word-pair counts can't help here: their source dropped apostrophes, so "its" and "it's"
 * look the same in it. These are hand-written rules, kept narrow so correct text isn't changed.
 */
final class Contractions {

    private static Set<String> set(String words) { return new HashSet<>(Arrays.asList(words.split(" "))); }

    /** Words after which "ill" is the adjective, not "I'll". */
    private static final Set<String> ILL_ADJECTIVE = set(
            "feel feels felt feeling was is are were be been being am very so too really got gets getting "
            + "fell fall falls falling mentally seriously critically terminally chronically an the look looks "
            + "looked seem seems seemed become became sound sounds kinda pretty quite bit little slightly "
            + "become becoming make makes made speak spoke speaking");

    /** Words after which "lets" is the verb ("he lets me"), not "let's". */
    private static final Set<String> LETS_VERB = set(
            "he she it who that which this never always also just only nobody someone somebody everyone "
            + "everybody mom dad mum god nobody anyone anybody one rarely sometimes still");

    /** After these, "were" is the past tense: "they were going", "if you were here". */
    private static final Set<String> WERE_SUBJECT = set(
            "they we you i he she it there which who that these those people things what where why how when "
            + "if as both all them us guys ones kids friends parents was weren't");

    /** Words that start a new clause, where "were going" means "we're going". */
    private static final Set<String> CLAUSE_START = set(
            "and but so because cause cuz bc now then also yes yeah yep ok okay oh lol well hey");

    /** Next words that can follow "it's / you're / we're" but not "its / your / were" (or rarely). */
    private static final Set<String> AFTER_BE = set(
            "not so too just really gonna going being getting doing coming trying leaving "
            + "always never still almost already also actually literally totally probably definitely "
            + "kidding joking welcome done ready here back home busy sorry lucky supposed ok okay alright");

    /** Also enough for "it's": adjectives and more ("its fine" → "it's fine", "its me", "its been"). */
    private static final Set<String> AFTER_ITS = set(
            "a an very fine good great bad cool fun true fair right wrong sure over late early hard easy "
            + "nice weird funny crazy amazing awesome beautiful cute like kinda pretty about all there "
            + "been raining snowing me you him her us them that this what time cold hot dark "
            + "my your his our their possible impossible better worse");

    /** Also enough for "you're" ("your a genius"); adjectives aren't ("your good friend"). */
    private static final Set<String> AFTER_YOURE = set("a an there");

    /** After these, "your" + a describing word means "you're": "when your free", "if your sure". */
    private static final Set<String> YOURE_CLAUSE = set(
            "when if because cause cuz bc since unless while think hope guess bet know sure maybe and but so");

    private static final Set<String> STATES = set(
            "free good fine right wrong sure late early sick tired bored happy sad mad angry upset busy "
            + "ready home here there back awake asleep alone safe okay ok cool done");

    /** "were" + these at a sentence start is a question ("Were you there?"), so not proof. */
    private static final Set<String> WERE_QUESTION = set("there all");

    private Contractions() {}

    /**
     * The contraction for a typed word that only needs the previous word; the word itself when it
     * must be kept as typed ("I feel ill"); or null when these rules don't apply.
     * @param previous previous word in the sentence, lower or any case; empty at the start
     */
    static String alone(String previous, String typed) {
        if (typed == null || typed.isEmpty()) return null;
        String prev = previous == null ? "" : previous.toLowerCase(Locale.ROOT);
        switch (typed) {
            case "id": case "Id": return "I'd";
            case "ID": return typed;                      // an ID card
            case "ill": case "Ill": return ILL_ADJECTIVE.contains(prev) ? typed : "I'll";
            case "hed": return "he'd";
            case "Hed": return "He'd";
            case "yall": return "y'all";
            case "Yall": return "Y'all";
            case "lets": case "Lets": return LETS_VERB.contains(prev) ? typed : null;   // keep the verb
            default: return null;
        }
    }

    /** True when {@link #alone} says to keep the word exactly as typed ("feel ill", "he lets"). */
    static boolean keepsTyped(String previous, String typed) {
        String a = alone(previous, typed);
        return a != null && a.equals(typed);
    }

    /**
     * Once the next word is known: the contraction for {@code word}, or null to leave it.
     * @param before the word before {@code word} (empty at the start of a sentence)
     * @param word   "its", "your" or "were" as typed (any case)
     * @param next   the word typed after it
     */
    static String beforeNext(String before, String word, String next) {
        if (word == null || next == null || next.isEmpty()) return null;
        String w = word.toLowerCase(Locale.ROOT);
        String b = before == null ? "" : before.toLowerCase(Locale.ROOT);
        String n = next.toLowerCase(Locale.ROOT);
        String fix;
        switch (w) {
            case "its":
                if (!AFTER_BE.contains(n) && !AFTER_ITS.contains(n)) return null;
                fix = "it's";
                break;
            case "your":
                if (!AFTER_BE.contains(n) && !AFTER_YOURE.contains(n)
                        && !(YOURE_CLAUSE.contains(b) && STATES.contains(n))) return null;
                fix = "you're";
                break;
            case "were":
                if (WERE_SUBJECT.contains(b) || !(b.isEmpty() || CLAUSE_START.contains(b))) return null;
                if (!AFTER_BE.contains(n) || WERE_QUESTION.contains(n)) return null;
                fix = "we're";
                break;
            default:
                return null;
        }
        return WordSuggestions.matchCase(fix, word);
    }
}
