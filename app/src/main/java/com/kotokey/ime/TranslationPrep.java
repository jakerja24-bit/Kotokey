package com.kotokey.ime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prepares text for the offline translation model and repairs what it gets wrong.
 *
 * <p>The ML Kit model translates word meaning, not intent: it turns "that doesn't sound natural"
 * into "natural sound can't be heard" and "a bunch of features" into "features with bundles". It
 * also loses emojis and misreads texting shorthand. Before translation this class therefore:
 * <ul>
 *   <li>takes emojis and emoticons out and puts them back at the end of the same sentence;</li>
 *   <li>expands shorthand and fixes common misspellings ("u r gonna" → "you are going to");</li>
 *   <li>rewrites figurative English into what it means ("piece of cake" → "very easy",
 *       "sounds good" → "that's good"), so the model translates the meaning.</li>
 * </ul>
 * For Japanese → English it does the same for internet slang (草, それな, ｗｗ).
 *
 * <p>This is a fixed list, so phrases it doesn't know still go through literally. The
 * downloadable natural-translation model (see {@link LocalLlm}) handles those.
 */
public final class TranslationPrep {

    /** Text ready for the model, plus the emojis to put back afterwards. */
    public static final class Prepared {
        public final String text;
        /** emojis.get(i) = what to append to sentence i of the translation ("" for none). */
        final List<String> emojis;
        /** Emojis/emoticons that stood alone (a message that is only "😂"), kept as they are. */
        final boolean onlySymbols;
        Prepared(String text, List<String> emojis, boolean onlySymbols) {
            this.text = text; this.emojis = emojis; this.onlySymbols = onlySymbols;
        }
    }

    // ----- Emoji protection -------------------------------------------------------------------

    /** Emoji, pictographs, variation selectors and joiners, plus a few text emoticons. */
    private static final Pattern SYMBOLS = Pattern.compile(
            "(?:[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{2190}-\\x{21FF}\\x{3030}\\x{303D}\\x{3297}\\x{3299}]"
            + "[\\x{FE0F}\\x{200D}\\x{1F3FB}-\\x{1F3FF}]*)+"
            + "|(?<![\\w])(?:[:;]-?[)(DPp]|<3|xD|XD|:'\\(|\\^\\^|\\^_\\^|\\(\\^\\^\\)|\\(笑\\)|（笑）)(?![\\w])");

    /** Pictographic emoji runs (no text emoticons): what a model can invent on its own. */
    private static final Pattern PICTOGRAPHS = Pattern.compile(
            "(?:[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}][\\x{FE0F}\\x{200D}\\x{1F3FB}-\\x{1F3FF}]*)+");

    /**
     * Remove emojis the translation added that the source never had (a language model likes to
     * decorate: "ramen tonight! 😎🍜"). Emojis the sender typed are kept.
     */
    static String dropInventedEmojis(String translated, String source) {
        if (translated == null) return null;
        Matcher m = PICTOGRAPHS.matcher(translated);
        StringBuilder out = new StringBuilder();
        int last = 0;
        boolean changed = false;
        while (m.find()) {
            out.append(translated, last, m.start());
            String run = m.group();
            StringBuilder kept = new StringBuilder();
            boolean keepModifiers = false;
            for (int i = 0; i < run.length(); ) {
                int cp = run.codePointAt(i);
                String ch = new String(Character.toChars(cp));
                boolean modifier = cp == 0xFE0F || cp == 0x200D || (cp >= 0x1F3FB && cp <= 0x1F3FF);
                if (modifier) { if (keepModifiers) kept.append(ch); }
                else { keepModifiers = source.contains(ch); if (keepModifiers) kept.append(ch); }
                i += Character.charCount(cp);
            }
            if (kept.length() != run.length()) changed = true;
            out.append(kept);
            last = m.end();
        }
        if (!changed) return translated;
        out.append(translated.substring(last));
        return out.toString().replaceAll("[ \\t]{2,}", " ").replaceAll(" +([.!?,。！？、])", "$1").trim();
    }

    /** Japanese laughter marks at a clause end: ｗｗｗ, www, 草. */
    private static final Pattern JA_LAUGH = Pattern.compile("(?:^|(?<=[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}ー！？!?。、 ]))(?:[wｗ]{2,}|[wｗ](?=$|[。！？!?\\s])|草(?=$|[。！？!?\\s]))");

    /** English laughter words, which the model translates literally or not at all. */
    private static final Pattern EN_LAUGH = Pattern.compile(
            "(?i)\\s*\\b(?:lol+|lmao+|lmfao|rofl|ha(?:ha)+h?|he(?:he)+|xd)\\b(?:\\s*,(?=\\s*$))?");

    /** Split off emojis per sentence. Sentences are counted the way {@link #restore} counts them. */
    static Prepared protect(String text, boolean japanese) {
        List<String> emojis = new ArrayList<>();
        StringBuilder clean = new StringBuilder();
        boolean any = false;
        for (String sentence : sentences(text)) {
            StringBuilder kept = new StringBuilder();
            Matcher m = SYMBOLS.matcher(sentence);
            int last = 0;
            StringBuilder found = new StringBuilder();
            while (m.find()) {
                kept.append(sentence, last, m.start());
                found.append(m.group());
                last = m.end();
            }
            kept.append(sentence.substring(last));
            String body = kept.toString();
            if (!japanese) {
                Matcher w = EN_LAUGH.matcher(body);
                if (w.find()) {
                    body = w.replaceAll("").replaceAll("^(\\s*),\\s*", "$1");
                    found.append("笑");
                }
            } else {
                Matcher w = JA_LAUGH.matcher(body);
                if (w.find()) {
                    body = w.replaceAll("");
                    found.append(" lol");
                }
            }
            if (body.trim().isEmpty() && found.length() > 0) {
                // A sentence that is only emojis belongs to the previous one ("I miss you. ❤️").
                if (!emojis.isEmpty()) {
                    emojis.set(emojis.size() - 1, emojis.get(emojis.size() - 1) + found);
                    continue;
                }
            }
            if (found.length() > 0) any = true;
            emojis.add(found.toString());
            clean.append(body.replaceAll("[ \\t]{2,}", " ").replaceAll(" +([.!?,。！？、])", "$1"));
        }
        String cleaned = clean.toString();
        boolean only = any && cleaned.trim().isEmpty();
        // Emoji-only messages stay as typed; laughter-only ones ("草", "lol") become the other language's.
        boolean laughter = only && SYMBOLS.matcher(text).replaceAll("").trim().length() > 0;
        return new Prepared(only ? (laughter ? String.join("", emojis).trim() : text) : cleaned, emojis, only);
    }

    /** Put emojis back at the end of the matching sentence of the translation. */
    static String restore(String translated, Prepared p) {
        if (translated == null || p.onlySymbols) return p.onlySymbols ? p.text : translated;
        boolean anything = false;
        for (String e : p.emojis) if (!e.isEmpty()) { anything = true; break; }
        if (!anything) return translated;
        List<String> parts = sentences(translated);
        StringBuilder out = new StringBuilder();
        if (parts.size() == p.emojis.size()) {
            for (int i = 0; i < parts.size(); i++) out.append(attach(parts.get(i), p.emojis.get(i)));
            return out.toString();
        }
        // Sentence counts differ (the model merged or split sentences): keep them all at the end.
        StringBuilder all = new StringBuilder();
        for (String e : p.emojis) all.append(e);
        return attach(translated, all.toString());
    }

    private static String attach(String sentence, String emoji) {
        if (emoji.isEmpty()) return sentence;
        String trimmed = sentence.replaceAll("\\s+$", "");
        String trailing = sentence.substring(trimmed.length());
        boolean latin = trimmed.matches("(?s).*[A-Za-z][.!?]?$");
        String e = emoji.trim();
        return trimmed + (latin ? " " : "") + e + trailing;
    }

    /** Sentences with their terminators and trailing spaces attached (both languages). */
    static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean end = c == '\n' || "。！？!?".indexOf(c) >= 0
                    || c == '.' && (i + 1 >= text.length() || Character.isWhitespace(text.charAt(i + 1)));
            if (!end) continue;
            int j = i + 1;
            while (j < text.length() && ("。！？!?.".indexOf(text.charAt(j)) >= 0
                    || Character.isWhitespace(text.charAt(j))
                    || isSymbolStart(text, j))) {
                j += Character.charCount(text.codePointAt(j));
            }
            out.add(text.substring(start, j));
            start = j;
            i = j - 1;
        }
        if (start < text.length()) out.add(text.substring(start));
        return out;
    }

    /** An emoji right after a full stop still belongs to that sentence ("Love you. ❤️"). */
    private static boolean isSymbolStart(String text, int i) {
        int cp = text.codePointAt(i);
        return cp >= 0x1F000 && cp <= 0x1FAFF || cp >= 0x2600 && cp <= 0x27BF || cp == 0xFE0F || cp == 0x200D;
    }

    // ----- English normalisation --------------------------------------------------------------

    /** Texting shorthand and frequent misspellings, matched as whole words, case-insensitive. */
    private static final Map<String, String> WORDS = new LinkedHashMap<>();
    static {
        String[][] w = {
            {"u", "you"}, {"ya", "you"}, {"yu", "you"}, {"ur", "your"}, {"r", "are"}, {"n", "and"},
            {"im", "I'm"}, {"ive", "I've"}, {"dont", "don't"}, {"cant", "can't"},
            {"wont", "won't"}, {"didnt", "didn't"}, {"doesnt", "doesn't"}, {"isnt", "isn't"},
            {"wasnt", "wasn't"}, {"arent", "aren't"}, {"werent", "weren't"}, {"havent", "haven't"},
            {"hasnt", "hasn't"}, {"wouldnt", "wouldn't"}, {"couldnt", "couldn't"}, {"shouldnt", "shouldn't"},
            {"thats", "that's"}, {"whats", "what's"}, {"wheres", "where's"}, {"hows", "how's"},
            {"theres", "there's"}, {"youre", "you're"}, {"theyre", "they're"},
            {"gonna", "going to"}, {"wanna", "want to"}, {"gotta", "have to"}, {"kinda", "kind of"},
            {"sorta", "sort of"}, {"lemme", "let me"}, {"gimme", "give me"}, {"dunno", "don't know"},
            {"tho", "though"}, {"thru", "through"}, {"pls", "please"}, {"plz", "please"},
            {"thx", "thanks"}, {"thnx", "thanks"}, {"ty", "thank you"}, {"tysm", "thank you so much"},
            {"idk", "I don't know"}, {"tbh", "to be honest"}, {"imo", "in my opinion"},
            {"btw", "by the way"}, {"omg", "oh my god"}, {"rn", "right now"}, {"nvm", "never mind"},
            {"ngl", "honestly"}, {"bc", "because"}, {"cuz", "because"}, {"cos", "because"}, {"coz", "because"},
            {"b4", "before"}, {"2day", "today"}, {"2nite", "tonight"}, {"tonite", "tonight"},
            {"tmrw", "tomorrow"}, {"tmr", "tomorrow"}, {"tmw", "tomorrow"}, {"2morrow", "tomorrow"},
            {"luv", "love"}, {"ppl", "people"}, {"msg", "message"}, {"prolly", "probably"},
            {"def", "definitely"}, {"jk", "just kidding"}, {"ily", "I love you"}, {"hbu", "how about you"},
            {"wyd", "what are you doing"}, {"hmu", "message me"}, {"irl", "in person"}, {"asap", "as soon as possible"},
            {"bday", "birthday"}, {"convo", "conversation"}, {"pic", "picture"}, {"pics", "pictures"},
            {"fav", "favorite"}, {"fave", "favorite"}, {"ofc", "of course"}, {"obv", "obviously"},
            {"ok", "OK"}, {"k", "OK"}, {"kk", "OK"}, {"okay", "OK"}, {"yeah", "yes"}, {"yea", "yes"}, {"yep", "yes"}, {"yup", "yes"},
            {"nope", "no"}, {"nah", "no"},
            // Misspellings
            {"definately", "definitely"}, {"definatly", "definitely"}, {"recieve", "receive"},
            {"wierd", "weird"}, {"alot", "a lot"}, {"untill", "until"}, {"tommorow", "tomorrow"},
            {"tommorrow", "tomorrow"}, {"tomorow", "tomorrow"}, {"beleive", "believe"}, {"seperate", "separate"},
            {"freind", "friend"}, {"freinds", "friends"}, {"becuase", "because"}, {"becasue", "because"},
            {"realy", "really"}, {"excitied", "excited"}, {"exited", "excited"}, {"beautifull", "beautiful"},
            {"buisness", "business"}, {"wich", "which"}, {"teh", "the"}, {"adn", "and"}, {"waht", "what"},
            {"thier", "their"}, {"truely", "truly"}, {"finaly", "finally"}, {"happend", "happened"},
            {"stoped", "stopped"}, {"comming", "coming"}, {"goin", "going"}, {"doin", "doing"},
            {"nothin", "nothing"}, {"somethin", "something"}, {"probly", "probably"}, {"basicly", "basically"},
            {"japaneese", "Japanese"}, {"japanes", "Japanese"}, {"japenese", "Japanese"}, {"japan", "Japan"},
            {"english", "English"}, {"i", "I"},
        };
        for (String[] p : w) WORDS.put(p[0], p[1]);
    }

    /**
     * Figurative or casual English → plain meaning. Each entry is a regular expression (matched
     * case-insensitively) and its replacement. Order matters: longer phrases first.
     */
    private static final String[][] MEANINGS = {
        // "its" typed for "it's"
        {"\\bits (a|an|so|not|ok|fine|just|really|too|very|going|been|time|over|true|late|cold|hot|my|your|the|all|getting|working|nice|good|great|fun|hard|easy)\\b", "it's $1"},
        // "sound" meaning "seem", not noise
        {"\\b(it|that|this|which)( still)? (doesn't|does not|didn't|did not) sound (natural|right|correct|good|bad|weird|real|normal)\\b", "$1$2 $3 seem $4"},
        {"\\b(doesn't|does not|didn't|did not|don't|do not) sound (natural|right|correct|good|bad|weird|real|normal|like)\\b", "$1 seem $2"},
        {"\\b(it|that|this) sounds like a (good )?plan\\b", "that is a good plan"},
        {"^sounds like a (good )?plan\\b", "that is a good plan"},
        {"^sounds (good|great|fun|perfect|nice|awesome)\\b", "that is $1"},
        {"\\b(it|that|this) sounds (good|great|fun|perfect|nice|awesome|amazing|hard|difficult|scary|weird|natural)\\b", "$1 seems $2"},
        {"\\bsounds like (?!a plan)", "it seems like "},
        // Quantities
        {"\\b(a whole bunch|a bunch|tons|loads|a ton|heaps) of\\b", "a lot of"},
        // Texting as a verb
        {"\\btexting (you|me|him|her|them)\\b", "messaging $1"},
        {"\\btext (you|me|him|her|them)\\b", "message $1"},
        {"\\btexted (you|me|him|her|them)\\b", "sent $1 a message"},
        {"\\btexts\\b", "messages"},
        {"\\b(send|sent) (you|me) a text\\b", "$1 $2 a message"},
        // Feelings expressed figuratively
        {"\\b(I'm|I am|we're|we are) (so |really |very )?excited (that|about how)\\b", "$1 $2happy $3"},
        {"\\b(I|we)('m| am|'re| are) (so |really |very )?excited to\\b", "$1 can't wait to"},
        {"\\b(I'm|I am|we're|we are) (so |really |very )?excited for\\b", "$1 $2looking forward to"},
        {"\\b(I'm|I am) (so |really |very )?excited\\b(?! to| for| that| about)", "$1 $2happy"},
        {"\\b(I'm|I am) (so |totally |completely )?beat\\b", "$1 $2exhausted"},
        {"\\b(I'm|I am) starving\\b", "I'm very hungry"},
        {"\\bI could eat a horse\\b", "I'm very hungry"},
        {"\\b(I'm|I am) (dead|dying)( lol)?$", "that is so funny"},
        {"\\bI'm dying\\b(?= laughing| of laughter)", "I can't stop laughing"},
        {"\\bon cloud nine\\b", "very happy"},
        {"\\bunder the weather\\b", "not feeling well"},
        {"\\bfreaking out\\b", "panicking"},
        {"\\bfreak out\\b", "panic"},
        {"\\bmy heart (melted|is melting)\\b", "that was so sweet"},
        {"\\b(I'm|I am) down\\b(?! (to|for|the|with|there))", "I'm in"},
        {"\\b(I'm|I am) down (for|to)\\b", "I want to do"},
        {"\\blow[- ]key\\b", "secretly"},
        {"\\bhigh[- ]key\\b", "really"},
        // Common idioms
        {"\\b(it's|it is|that's|that is|was) (a )?piece of cake\\b", "$1 very easy"},
        {"\\b(a )?piece of cake\\b", "very easy"},
        {"\\braining cats and dogs\\b", "raining very hard"},
        {"\\bbreak a leg\\b", "good luck"},
        {"\\bhit the (sack|hay)\\b", "go to bed"},
        {"\\bcall it a day\\b", "stop for today"},
        {"\\bcall it a night\\b", "stop for tonight"},
        {"\\bplay it by ear\\b", "decide when the time comes"},
        {"\\bcost(s|ed)? an arm and a leg\\b", "cost$1 a lot of money"},
        {"\\bspill the (beans|tea)\\b", "tell me everything"},
        {"\\b(take|took) a rain check\\b", "$1 it another time"},
        {"\\bget the hang of\\b", "get used to"},
        {"\\bgot the hang of\\b", "got used to"},
        {"\\bout of the blue\\b", "suddenly"},
        {"\\bonce in a blue moon\\b", "very rarely"},
        {"\\bit slipped my mind\\b", "I forgot"},
        {"\\bkeep me posted\\b", "let me know how it goes"},
        {"\\bpull(ed)? an all[- ]nighter\\b", "stay$1 up all night"},
        {"\\b(it's|it is) on me\\b", "I'll pay"},
        {"\\bmy treat\\b", "I'll pay"},
        {"\\bno big deal\\b", "it's not a problem"},
        {"\\bno worries\\b", "no problem"},
        {"\\bmy bad\\b", "sorry, my mistake"},
        {"\\b(you|he|she|they|we) (totally |really )?(killed|nailed) it\\b", "$1 did $2great"},
        {"\\b(I'm|I am) (all )?ears\\b", "I'm listening"},
        {"\\bhang(ing)? out\\b", "spend$1 time together"},
        {"\\bhung out\\b", "spent time together"},
        {"\\bcatch up\\b(?! on)", "talk"},
        {"\\bgrab (lunch|dinner|breakfast|food|a bite)\\b", "eat $1"},
        {"\\bgrab (a )?(coffee|drink|drinks|beer)\\b", "have $1$2"},
        {"\\bhead (out|home)\\b", "go $1"},
        {"\\bheading (out|home)\\b", "going $1"},
        {"\\brunning late\\b", "going to be late"},
        {"\\bwhat's up\\b", "how are you"},
        {"\\bwhat'?s good\\b", "how are you"},
        {"\\bfor real\\b", "really"},
        {"\\bit's lit\\b", "it's really fun"},
        {"\\bchill out\\b", "relax"},
        {"\\b(I'm|I am) just chilling\\b", "I'm just relaxing"},
        {"\\bmiss(ing)? you like crazy\\b", "miss$1 you so much"},
        {"\\bhit me up\\b", "message me"},
        {"\\bget back to (you|me)\\b", "reply to $1 later"},
        {"\\bbreak the ice\\b", "start a conversation"},
        {"\\bon the same page\\b", "in agreement"},
        {"\\bbite the bullet\\b", "just do it even though it's hard"},
        {"\\bthe ball is in your court\\b", "it's your decision now"},
        {"\\bbeat around the bush\\b", "avoid saying it directly"},
        {"\\bblow(ing)? off steam\\b", "relieve stress"},
        {"\\blet off steam\\b", "relieve stress"},
        {"\\bgo(ing)? the extra mile\\b", "do more than expected"},
        {"\\bin hot water\\b", "in trouble"},
        {"\\bkill(ing)? time\\b", "pass$1 the time"},
        {"\\bsleep on it\\b", "think about it overnight"},
        {"\\btake it easy\\b", "rest well"},
        {"\\bhang in there\\b", "don't give up"},
        {"\\bpiece of work\\b", "difficult person"},
        {"\\bbest of both worlds\\b", "advantages of both"},
        {"\\bwhen pigs fly\\b", "never"},
        {"\\bthat ship has sailed\\b", "it's too late now"},
        {"\\bnot my cup of tea\\b", "not something I like"},
        {"\\bfeeling blue\\b", "feeling sad"},
        {"\\bgot cold feet\\b", "got nervous and hesitated"},
        {"\\bcold feet\\b", "nervousness"},
        {"\\btie the knot\\b", "get married"},
        {"\\bcrush on\\b", "romantic feelings for"},
        {"\\bhave a crush\\b", "like someone"},
        {"\\bmean(s)? the world to me\\b", "mean$1 so much to me"},
        {"\\bhead over heels\\b", "deeply in love"},
        {"\\bbutterflies in my stomach\\b", "nervous excitement"},
    };
    private static final List<Pattern> MEANING_PATTERNS = new ArrayList<>();
    static {
        for (String[] m : MEANINGS) MEANING_PATTERNS.add(Pattern.compile(m[0], Pattern.CASE_INSENSITIVE | Pattern.MULTILINE));
    }

    private static final Pattern WORD = Pattern.compile("[A-Za-z][A-Za-z0-9']*|[0-9][A-Za-z0-9]+");

    /** Shorthand, spelling and figurative English → plain English the model translates well. */
    public static String normalizeEnglish(String text) {
        if (text == null || text.isEmpty()) return text;
        // 1. word fixes
        Matcher m = WORD.matcher(text);
        StringBuilder b = new StringBuilder();
        int last = 0;
        while (m.find()) {
            String w = m.group();
            String fix = WORDS.get(w.toLowerCase(Locale.ROOT));
            b.append(text, last, m.start());
            if (fix == null) {
                b.append(w);
            } else if (Character.isUpperCase(w.charAt(0)) && Character.isLowerCase(fix.charAt(0))) {
                b.append(Character.toUpperCase(fix.charAt(0))).append(fix.substring(1));
            } else {
                b.append(fix);
            }
            last = m.end();
        }
        b.append(text.substring(last));
        String s = b.toString();
        // 2. figurative → literal, per sentence so ^ and $ mean sentence start and end
        StringBuilder out = new StringBuilder();
        for (String sentence : sentences(s)) {
            String trimmed = sentence.replaceAll("\\s+$", "");
            String trail = sentence.substring(trimmed.length());
            String punct = "";
            Matcher p = Pattern.compile("[.!?。！？]+$").matcher(trimmed);
            if (p.find()) { punct = p.group(); trimmed = trimmed.substring(0, p.start()); }
            for (int i = 0; i < MEANING_PATTERNS.size(); i++)
                trimmed = MEANING_PATTERNS.get(i).matcher(trimmed).replaceAll(MEANINGS[i][1]);
            trimmed = trimmed.replaceAll(" {2,}", " ");
            out.append(capitalizeFirst(trimmed)).append(punct).append(trail);
        }
        return out.toString();
    }

    private static String capitalizeFirst(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetter(c)) {
                if (Character.isLowerCase(c)) return s.substring(0, i) + Character.toUpperCase(c) + s.substring(i + 1);
                return s;
            }
            if (!Character.isWhitespace(c)) return s;
        }
        return s;
    }

    // ----- Japanese → English -----------------------------------------------------------------

    /** Internet slang and casual contractions → standard Japanese the model knows. */
    private static final String[][] JA_SLANG = {
        {"それな", "本当にそうだね"}, {"ワロタ", "笑った"}, {"ウケる", "面白い"}, {"うける", "面白い"},
        {"マジで", "本当に"}, {"まじで", "本当に"}, {"マジ", "本当に"}, {"ガチで", "本当に"}, {"ガチ", "本当に"},
        {"あざっす", "ありがとう"}, {"あざす", "ありがとう"}, {"あざまる", "ありがとう"},
        {"りょ", "了解"}, {"おけまる", "オーケー"}, {"おけ", "オーケー"}, {"おつかれ", "お疲れ様"}, {"おつ", "お疲れ様"},
        {"ぴえん", "悲しい"}, {"エモい", "感動的だ"}, {"しんどい", "つらい"}, {"ヤバい", "すごい"}, {"やばい", "すごい"},
        {"推し", "一番好きな人"}, {"ドタキャン", "直前のキャンセル"}, {"リア充", "充実した生活の人"},
        {"めっちゃ", "とても"}, {"めちゃくちゃ", "とても"}, {"めちゃ", "とても"}, {"超", "とても"},
        {"ってか", "というか"}, {"てか", "というか"}, {"じゃん", "じゃないか"}, {"なぁ", "な"},
        {"会いたいな", "会いたい"}, {"寂しいな", "寂しい"},
    };

    public static String normalizeJapanese(String text) {
        if (text == null) return null;
        String s = text;
        for (String[] p : JA_SLANG) s = s.replace(p[0], p[1]);
        return s;
    }

    /** Small fixes to ML Kit's English: stiff set phrases and leftover honorific calques. */
    private static final String[][] EN_FIXES = {
        {"(?i)\\bthank you for your hard work\\b", "Thanks for all your work"},
        {"(?i)\\bplease take care of me\\b", "I look forward to working with you"},
        {"(?i)\\bI'm home\\b\\.?$", "I'm home!"},
        {"(?i)\\bI will receive it\\b", "Thanks for the food"},
        {"(?i)\\bgrass\\b(?=[.!]?$)", "lol"},
        {"\\bi\\b", "I"},
        {"\\s{2,}", " "},
    };

    public static String polishEnglish(String text) {
        if (text == null) return null;
        String s = text;
        for (String[] f : EN_FIXES) s = s.replaceAll(f[0], f[1]);
        return s.trim().isEmpty() ? text : s;
    }

    private TranslationPrep() {}
}
