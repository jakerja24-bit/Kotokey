package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * Optional offline dictionary packs: each can be downloaded, installed and removed on its own.
 * Files are served from this app's GitHub repository (packs/), stored on the phone, and used
 * with no network afterwards. Word packs live in a local SQLite database, one table per pack.
 */
public final class DictionaryPacks {

    public static final class Pack {
        public final String id, title, description, file;
        public final int sizeKb;
        public final boolean words;    // goes into the word database (else: kanji file)
        public final int costOffset;   // ranks pack words behind the core ones
        public final boolean predicts; // offer its words as you type a prefix
        Pack(String id, String title, String description, String file, int sizeKb, boolean words, int costOffset, boolean predicts) {
            this.id = id; this.title = title; this.description = description; this.file = file;
            this.sizeKb = sizeKb; this.words = words; this.costOffset = costOffset; this.predicts = predicts;
        }
    }

    public static final List<Pack> PACKS = Collections.unmodifiableList(java.util.Arrays.asList(
        new Pack("ja_full", "Complete Japanese dictionary",
            "All of JMdict: about 190,000 words and 280,000 spellings, with English meanings. Adds rare and technical words to kanji conversion and explanations.",
            "ja_full.tsv.gz", 6203, true, 60, true),
        new Pack("expressions", "Natural expressions",
            "Slang, colloquial speech, idioms, proverbs and set phrases from JMdict, so conversion knows casual words.",
            "expressions.tsv.gz", 774, true, 30, true),
        new Pack("kanji_full", "Advanced kanji",
            "Readings, meanings, stroke counts and levels for all 13,108 kanji in KANJIDIC2 (the app includes the 2,387 everyday ones).",
            "kanji_full.tsv.gz", 281, false, 0, false),
        new Pack("names", "Names & places",
            "About 740,000 Japanese surnames, given names, places and stations from JMnedict, for converting names.",
            "names.tsv.gz", 7434, true, 450, false)
    ));

    /** Where pack files are downloaded from; the dev branch is tried if main doesn't have them yet. */
    private static final String[] BASES = {
        "https://raw.githubusercontent.com/jakerja24-bit/Kotokey/main/packs/",
        "https://raw.githubusercontent.com/jakerja24-bit/Kotokey/claude/inspiring-thompson-5vwy76/packs/"
    };

    public interface Progress { void update(String status, boolean done, boolean ok); }

    private static final String PREFS = "dictionary_packs";
    private static SQLiteDatabase db;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static Pack find(String id) {
        for (Pack p : PACKS) if (p.id.equals(id)) return p;
        return null;
    }

    public static boolean installed(Context c, String id) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(id, false);
    }

    public static String installedSummary(Context c, String id) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!p.getBoolean(id, false)) return null;
        int n = p.getInt(id + ":count", 0);
        return n > 0 ? String.format(java.util.Locale.US, "%,d entries", n) : "installed";
    }

    static synchronized SQLiteDatabase database(Context c) {
        if (db == null || !db.isOpen()) {
            File f = c.getDatabasePath("dictionary_packs.db");
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            db = SQLiteDatabase.openOrCreateDatabase(f, null);
        }
        return db;
    }

    static File kanjiFile(Context c) { return new File(c.getFilesDir(), "packs/kanji_full.tsv"); }

    /** Download and install a pack on a background thread; progress is reported on the main thread. */
    public static void install(Context context, Pack pack, Progress progress) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            File dir = new File(app.getFilesDir(), "packs");
            dir.mkdirs();
            File gz = new File(dir, pack.file + ".part");
            try {
                download(pack, gz, progress);
                post(progress, "Installing…", false, true);
                int count = pack.words ? importWords(app, pack, gz, progress) : importKanji(app, gz);
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putBoolean(pack.id, true).putInt(pack.id + ":count", count).apply();
                JapaneseEngine.attachPacks(app);
                post(progress, String.format(java.util.Locale.US, "Installed · %,d entries", count), true, true);
            } catch (Exception e) {
                post(progress, "Couldn't install: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()), true, false);
            } finally {
                gz.delete();
            }
        }, "pack-" + pack.id).start();
    }

    public static void remove(Context context, Pack pack) {
        Context app = context.getApplicationContext();
        if (pack.words) {
            database(app).execSQL("DROP TABLE IF EXISTS " + table(pack));
        } else {
            kanjiFile(app).delete();
        }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(pack.id).remove(pack.id + ":count").apply();
        JapaneseEngine.attachPacks(app);
    }

    private static void post(Progress p, String status, boolean done, boolean ok) {
        if (p != null) MAIN.post(() -> p.update(status, done, ok));
    }

    private static void download(Pack pack, File target, Progress progress) throws IOException {
        IOException last = null;
        for (String base : BASES) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(base + pack.file).openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                if (conn.getResponseCode() != 200) { last = new IOException("server said " + conn.getResponseCode()); continue; }
                long total = conn.getContentLengthLong();
                try (InputStream in = conn.getInputStream(); OutputStream out = new FileOutputStream(target)) {
                    byte[] buf = new byte[64 * 1024];
                    long got = 0, lastShown = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        got += n;
                        if (got - lastShown > 256 * 1024) {
                            lastShown = got;
                            post(progress, total > 0
                                    ? String.format(java.util.Locale.US, "Downloading… %d%%", got * 100 / total)
                                    : String.format(java.util.Locale.US, "Downloading… %.1f MB", got / 1048576.0), false, true);
                        }
                    }
                }
                return;
            } catch (IOException e) {
                last = e;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        throw last != null ? last : new IOException("download failed");
    }

    static String table(Pack p) { return "pack_" + p.id; }

    private static int importWords(Context c, Pack pack, File gz, Progress progress) throws IOException {
        SQLiteDatabase d = database(c);
        String t = table(pack);
        d.execSQL("DROP TABLE IF EXISTS " + t);
        d.execSQL("CREATE TABLE " + t + " (reading TEXT, surface TEXT, cost INTEGER, pos TEXT, flags TEXT, gloss TEXT)");
        int count = 0;
        d.beginTransaction();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new GZIPInputStream(new FileInputStream(gz), 65536), StandardCharsets.UTF_8))) {
            SQLiteStatement insert = d.compileStatement("INSERT INTO " + t + " VALUES (?,?,?,?,?,?)");
            String line;
            while ((line = r.readLine()) != null) {
                JapaneseDictionary.Entry e = JapaneseDictionary.parse(line, pack.id);
                if (e == null) continue;
                insert.bindString(1, e.reading);
                insert.bindString(2, e.surface);
                insert.bindLong(3, e.cost + pack.costOffset);
                insert.bindString(4, e.pos);
                insert.bindString(5, e.flags);
                insert.bindString(6, e.gloss);
                insert.executeInsert();
                insert.clearBindings();
                if (++count % 20000 == 0)
                    post(progress, String.format(java.util.Locale.US, "Installing… %,d entries", count), false, true);
            }
            d.execSQL("CREATE INDEX " + t + "_r ON " + t + " (reading)");
            d.execSQL("CREATE INDEX " + t + "_s ON " + t + " (surface)");
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
        return count;
    }

    private static int importKanji(Context c, File gz) throws IOException {
        File out = kanjiFile(c);
        int lines = 0;
        try (InputStream in = new GZIPInputStream(new FileInputStream(gz)); OutputStream o = new FileOutputStream(out)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                o.write(buf, 0, n);
                for (int i = 0; i < n; i++) if (buf[i] == '\n') lines++;
            }
        }
        return Math.max(0, lines - 1);
    }

    /** Installed word packs as dictionary sources. */
    static List<JapaneseDictionary.Source> sources(Context c) {
        List<JapaneseDictionary.Source> out = new ArrayList<>();
        for (Pack p : PACKS) if (p.words && installed(c, p.id)) out.add(new SqlSource(database(c), p));
        return out;
    }

    static final class SqlSource implements JapaneseDictionary.Source {
        private final SQLiteDatabase db;
        private final Pack pack;
        private final String table;
        SqlSource(SQLiteDatabase db, Pack pack) { this.db = db; this.pack = pack; this.table = table(pack); }

        private List<JapaneseDictionary.Entry> query(String where, String[] args, String limit) {
            List<JapaneseDictionary.Entry> out = new ArrayList<>();
            try (Cursor cur = db.query(table, null, where, args, null, null, "cost", limit)) {
                while (cur.moveToNext()) {
                    out.add(new JapaneseDictionary.Entry(cur.getString(0), cur.getString(1), cur.getInt(2),
                            cur.getString(3), cur.getString(4), cur.getString(5), pack.id));
                }
            } catch (RuntimeException ignored) {
                // A pack being removed or reinstalled: just give no words this time.
            }
            return out;
        }

        @Override public List<JapaneseDictionary.Entry> exact(String reading) {
            if (pack.id.equals("names") && reading.length() < 2) return Collections.emptyList();
            return query("reading = ?", new String[] {reading}, "12");
        }

        @Override public List<JapaneseDictionary.Entry> prefix(String prefix, int limit) {
            if (!pack.predicts || prefix.length() < 2) return Collections.emptyList();
            return query("reading > ? AND reading < ?", new String[] {prefix, prefix + "\uffff"}, String.valueOf(limit));
        }

        @Override public List<JapaneseDictionary.Entry> written(String surface) {
            return query("surface = ?", new String[] {surface}, "8");
        }
    }

    private DictionaryPacks() {}
}
