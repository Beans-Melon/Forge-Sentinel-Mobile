package com.codelinecore.forgesentinel;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offline Holy Bible engine powering KJV & BBE translations, full-text & reference search,
 * multi-color highlights, bookmarks, study notes, reading plans, and daily verses.
 */
public final class BibleEngine {
    public static final String TRANS_KJV = "KJV";
    public static final String TRANS_BBE = "BBE";

    public static final int THEME_AMOLED = 0;
    public static final int THEME_SEPIA = 1;
    public static final int THEME_LIGHT = 2;

    public static final int SCOPE_ALL = 0;
    public static final int SCOPE_OT = 1;
    public static final int SCOPE_NT = 2;
    public static final int SCOPE_BOOK = 3;

    public static final int OT_BOOK_COUNT = 39;
    private static final String PREFS = "fs_holy_bible";

    public static final String[] BOOK_NAMES = {
            "Genesis", "Exodus", "Leviticus", "Numbers", "Deuteronomy",
            "Joshua", "Judges", "Ruth", "1 Samuel", "2 Samuel",
            "1 Kings", "2 Kings", "1 Chronicles", "2 Chronicles", "Ezra",
            "Nehemiah", "Esther", "Job", "Psalms", "Proverbs",
            "Ecclesiastes", "Song of Solomon", "Isaiah", "Jeremiah", "Lamentations",
            "Ezekiel", "Daniel", "Hosea", "Joel", "Amos",
            "Obadiah", "Jonah", "Micah", "Nahum", "Habakkuk",
            "Zephaniah", "Haggai", "Zechariah", "Malachi",
            "Matthew", "Mark", "Luke", "John", "Acts",
            "Romans", "1 Corinthians", "2 Corinthians", "Galatians", "Ephesians",
            "Philippians", "Colossians", "1 Thessalonians", "2 Thessalonians", "1 Timothy",
            "2 Timothy", "Titus", "Philemon", "Hebrews", "James",
            "1 Peter", "2 Peter", "1 John", "2 John", "3 John",
            "Jude", "Revelation"
    };

    public static final String[] BOOK_ABBRS = {
            "gen", "exo", "lev", "num", "deu", "jos", "jdg", "rut", "1sa", "2sa",
            "1ki", "2ki", "1ch", "2ch", "ezr", "neh", "est", "job", "psa", "pro",
            "ecc", "sng", "isa", "jer", "lam", "ezk", "dan", "hos", "jol", "amo",
            "oba", "jon", "mic", "nah", "hab", "zep", "hag", "zec", "mal",
            "mat", "mrk", "luk", "jhn", "act", "rom", "1co", "2co", "gal", "eph",
            "php", "col", "1th", "2th", "1ti", "2ti", "tit", "phm", "heb", "jas",
            "1pe", "2pe", "1jn", "2jn", "3jn", "jud", "rev"
    };

    public static final int[] CHAPTER_COUNTS = {
            50, 40, 27, 36, 34, 24, 21, 4, 31, 24,
            22, 25, 29, 36, 10, 13, 10, 42, 150, 31,
            12, 8, 66, 52, 5, 48, 12, 14, 3, 9,
            1, 4, 7, 3, 3, 3, 2, 14, 4,
            28, 16, 24, 21, 28, 16, 16, 13, 6, 6,
            4, 4, 5, 3, 6, 4, 3, 1, 13, 5,
            5, 3, 5, 1, 1, 1, 22
    };

    public static final String[] HIGHLIGHT_NAMES = {
            "None", "Gold", "Emerald", "Cyan", "Rose", "Violet", "Amber"
    };

    public static final int[] HIGHLIGHT_COLORS = {
            Color.TRANSPARENT,
            0x44FFD54F,
            0x444ADE80,
            0x4438BDF8,
            0x44FB7185,
            0x44C084FC,
            0x44FBBF24
    };

    public static final int[] HIGHLIGHT_ACCENTS = {
            0xFF888888,
            0xFFFFD54F,
            0xFF4ADE80,
            0xFF38BDF8,
            0xFFFB7185,
            0xFFC084FC,
            0xFFFBBF24
    };

    private static final int[][] DAILY_REFS = {
            {42, 3, 16}, {18, 23, 1}, {49, 4, 13}, {19, 3, 5}, {44, 8, 28},
            {22, 41, 10}, {5, 1, 9}, {39, 11, 28}, {23, 29, 11}, {18, 46, 1},
            {44, 12, 2}, {18, 119, 105}, {49, 4, 6}, {22, 40, 31}, {19, 18, 10},
            {44, 5, 8}, {47, 5, 22}, {18, 27, 1}, {57, 11, 1}, {58, 1, 5},
            {39, 6, 33}, {18, 37, 4}, {44, 15, 13}, {48, 2, 8}, {18, 121, 1},
            {22, 26, 3}, {19, 16, 3}, {54, 1, 7}, {42, 14, 27}, {18, 91, 1},
            {65, 21, 4}
    };

    private static final Pattern REF_PATTERN = Pattern.compile(
            "^\\s*([1-3]?\\s*[a-zA-Z]+(?:\\s+of\\s+[a-zA-Z]+)?)\\s+(\\d+)(?:\\s*:\\s*(\\d+))?\\s*$");

    public static final class VerseItem {
        public final int bookIdx;
        public final int chapter;
        public final int verse;
        public final String text;

        public VerseItem(int bookIdx, int chapter, int verse, String text) {
            this.bookIdx = bookIdx;
            this.chapter = chapter;
            this.verse = verse;
            this.text = text;
        }

        public String ref() {
            return BOOK_NAMES[bookIdx] + " " + chapter + ":" + verse;
        }

        public String key() {
            return verseKey(bookIdx, chapter, verse);
        }
    }

    public static final class BookmarkItem {
        public final int bookIdx;
        public final int chapter;
        public final int verse;
        public final String preview;
        public final long createdAt;

        public BookmarkItem(int bookIdx, int chapter, int verse, String preview, long createdAt) {
            this.bookIdx = bookIdx;
            this.chapter = chapter;
            this.verse = verse;
            this.preview = preview;
            this.createdAt = createdAt;
        }

        public String ref() {
            return BOOK_NAMES[bookIdx] + " " + chapter + ":" + verse;
        }

        public String key() {
            return verseKey(bookIdx, chapter, verse);
        }
    }

    public static final class NoteItem {
        public final int bookIdx;
        public final int chapter;
        public final int verse;
        public final String note;
        public final long updatedAt;

        public NoteItem(int bookIdx, int chapter, int verse, String note, long updatedAt) {
            this.bookIdx = bookIdx;
            this.chapter = chapter;
            this.verse = verse;
            this.note = note;
            this.updatedAt = updatedAt;
        }

        public String ref() {
            return BOOK_NAMES[bookIdx] + " " + chapter + ":" + verse;
        }

        public String key() {
            return verseKey(bookIdx, chapter, verse);
        }
    }

    public static final class PlanDay {
        public final int day;
        public final int bookIdx;
        public final int startChapter;
        public final int endChapter;

        public PlanDay(int day, int bookIdx, int startChapter, int endChapter) {
            this.day = day;
            this.bookIdx = bookIdx;
            this.startChapter = startChapter;
            this.endChapter = endChapter;
        }

        public String label() {
            if (startChapter == endChapter) {
                return BOOK_NAMES[bookIdx] + " " + startChapter;
            }
            return BOOK_NAMES[bookIdx] + " " + startChapter + "-" + endChapter;
        }
    }

    public static final class ReadingPlan {
        public final String id;
        public final String title;
        public final String subtitle;
        public final List<PlanDay> days;

        public ReadingPlan(String id, String title, String subtitle, List<PlanDay> days) {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
            this.days = days;
        }
    }

    private final Context appContext;
    private final SharedPreferences prefs;
    private final Map<String, List<VerseItem>[][]> cache = new HashMap<>();

    public BibleEngine(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String verseKey(int bookIdx, int chapter, int verse) {
        return bookIdx + ":" + chapter + ":" + verse;
    }

    public static int[] parseVerseKey(String key) {
        String[] p = key.split(":");
        if (p.length != 3) return null;
        try {
            return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private synchronized List<VerseItem>[][] ensureLoaded(String translation) {
        String key = TRANS_BBE.equals(translation) ? TRANS_BBE : TRANS_KJV;
        List<VerseItem>[][] books = cache.get(key);
        if (books != null) return books;

        books = new List[BOOK_NAMES.length][];
        for (int b = 0; b < BOOK_NAMES.length; b++) {
            books[b] = new List[CHAPTER_COUNTS[b]];
            for (int c = 0; c < CHAPTER_COUNTS[b]; c++) {
                books[b][c] = new ArrayList<>();
            }
        }

        String assetName = TRANS_BBE.equals(key) ? "bible_bbe.tsv" : "bible_kjv.tsv";
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(appContext.getAssets().open(assetName), StandardCharsets.UTF_8), 32768)) {
            String line;
            while ((line = br.readLine()) != null) {
                int p1 = line.indexOf('|');
                if (p1 <= 0) continue;
                int p2 = line.indexOf('|', p1 + 1);
                if (p2 <= p1) continue;
                int p3 = line.indexOf('|', p2 + 1);
                if (p3 <= p2) continue;

                int bi = Integer.parseInt(line.substring(0, p1));
                int ci = Integer.parseInt(line.substring(p1 + 1, p2));
                int vi = Integer.parseInt(line.substring(p2 + 1, p3));
                String text = line.substring(p3 + 1);
                if (bi >= 0 && bi < books.length && ci >= 1 && ci <= books[bi].length) {
                    books[bi][ci - 1].add(new VerseItem(bi, ci, vi, text));
                }
            }
        } catch (Exception ignored) {
        }

        cache.put(key, books);
        return books;
    }

    public List<VerseItem> getChapter(String translation, int bookIdx, int chapter) {
        if (bookIdx < 0 || bookIdx >= BOOK_NAMES.length) bookIdx = 0;
        if (chapter < 1 || chapter > CHAPTER_COUNTS[bookIdx]) chapter = 1;
        List<VerseItem>[][] books = ensureLoaded(translation);
        return Collections.unmodifiableList(books[bookIdx][chapter - 1]);
    }

    public VerseItem getVerse(String translation, int bookIdx, int chapter, int verse) {
        List<VerseItem> ch = getChapter(translation, bookIdx, chapter);
        for (VerseItem v : ch) {
            if (v.verse == verse) return v;
        }
        return ch.isEmpty() ? null : ch.get(0);
    }

    /**
     * Parses a human reference such as "John 3:16", "1 Cor 13", or "Ps 23:1".
     * Returns int[]{bookIdx, chapter, verse} (verse=0 if omitted), or null.
     */
    public static int[] parseReference(String input) {
        if (input == null) return null;
        Matcher m = REF_PATTERN.matcher(input);
        if (!m.matches()) return null;
        String rawBook = m.group(1).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        int ch = Integer.parseInt(m.group(2));
        int vs = m.group(3) != null ? Integer.parseInt(m.group(3)) : 0;

        String compact = rawBook.replace(" ", "");
        int found = -1;
        for (int i = 0; i < BOOK_NAMES.length; i++) {
            String full = BOOK_NAMES[i].toLowerCase(Locale.ROOT);
            String fullCompact = full.replace(" ", "");
            if (full.equals(rawBook) || fullCompact.equals(compact) || BOOK_ABBRS[i].equals(compact)) {
                found = i;
                break;
            }
        }
        if (found < 0) {
            for (int i = 0; i < BOOK_NAMES.length; i++) {
                String full = BOOK_NAMES[i].toLowerCase(Locale.ROOT);
                if (full.startsWith(rawBook) || full.replace(" ", "").startsWith(compact)) {
                    found = i;
                    break;
                }
            }
        }
        if (found < 0 || ch < 1 || ch > CHAPTER_COUNTS[found]) return null;
        return new int[]{found, ch, vs};
    }

    public List<VerseItem> search(String translation, String query, int scope, int currentBookIdx, int maxResults) {
        List<VerseItem> results = new ArrayList<>();
        if (query == null) return results;
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return results;

        List<VerseItem>[][] books = ensureLoaded(translation);
        int startBook = 0;
        int endBook = BOOK_NAMES.length - 1;
        if (scope == SCOPE_OT) {
            endBook = OT_BOOK_COUNT - 1;
        } else if (scope == SCOPE_NT) {
            startBook = OT_BOOK_COUNT;
        } else if (scope == SCOPE_BOOK && currentBookIdx >= 0 && currentBookIdx < BOOK_NAMES.length) {
            startBook = currentBookIdx;
            endBook = currentBookIdx;
        }

        for (int b = startBook; b <= endBook; b++) {
            for (int c = 0; c < books[b].length; c++) {
                for (VerseItem v : books[b][c]) {
                    if (v.text.toLowerCase(Locale.ROOT).contains(q)) {
                        results.add(v);
                        if (results.size() >= maxResults) return results;
                    }
                }
            }
        }
        return results;
    }

    public VerseItem getDailyVerse(String translation) {
        int dayOfYear = Calendar.getInstance().get(Calendar.DAY_OF_YEAR);
        int[] ref = DAILY_REFS[dayOfYear % DAILY_REFS.length];
        VerseItem v = getVerse(translation, ref[0], ref[1], ref[2]);
        return v != null ? v : getVerse(translation, 42, 3, 16);
    }

    // --- Reader State & Preferences ---

    public String getTranslation() {
        return prefs.getString("translation", TRANS_KJV);
    }

    public void setTranslation(String translation) {
        prefs.edit().putString("translation", TRANS_BBE.equals(translation) ? TRANS_BBE : TRANS_KJV).apply();
    }

    public boolean isParallelMode() {
        return prefs.getBoolean("parallel", false);
    }

    public void setParallelMode(boolean parallel) {
        prefs.edit().putBoolean("parallel", parallel).apply();
    }

    public int getCurrentBook() {
        int b = prefs.getInt("book_idx", 0);
        return (b >= 0 && b < BOOK_NAMES.length) ? b : 0;
    }

    public int getCurrentChapter() {
        int b = getCurrentBook();
        int c = prefs.getInt("chapter", 1);
        return (c >= 1 && c <= CHAPTER_COUNTS[b]) ? c : 1;
    }

    public void setCurrentPosition(int bookIdx, int chapter) {
        if (bookIdx < 0 || bookIdx >= BOOK_NAMES.length) bookIdx = 0;
        if (chapter < 1 || chapter > CHAPTER_COUNTS[bookIdx]) chapter = 1;
        prefs.edit().putInt("book_idx", bookIdx).putInt("chapter", chapter).apply();
    }

    public int getFontSizeSp() {
        return Math.max(14, Math.min(28, prefs.getInt("font_size", 18)));
    }

    public void setFontSizeSp(int sp) {
        prefs.edit().putInt("font_size", Math.max(14, Math.min(28, sp))).apply();
    }

    public int getTheme() {
        return prefs.getInt("theme", THEME_AMOLED);
    }

    public void setTheme(int theme) {
        prefs.edit().putInt("theme", theme).apply();
    }

    public float getTtsSpeed() {
        return prefs.getFloat("tts_speed", 1.0f);
    }

    public void setTtsSpeed(float speed) {
        prefs.edit().putFloat("tts_speed", speed).apply();
    }

    // --- Highlights ---

    public Map<String, Integer> getHighlights() {
        Map<String, Integer> map = new LinkedHashMap<>();
        try {
            JSONObject obj = new JSONObject(prefs.getString("highlights_json", "{}"));
            Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                String k = it.next();
                int colorIdx = obj.optInt(k, 0);
                if (colorIdx > 0 && colorIdx < HIGHLIGHT_COLORS.length) {
                    map.put(k, colorIdx);
                }
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    public int getHighlight(int bookIdx, int chapter, int verse) {
        Integer c = getHighlights().get(verseKey(bookIdx, chapter, verse));
        return c != null ? c : 0;
    }

    public void setHighlight(int bookIdx, int chapter, int verse, int colorIdx) {
        try {
            JSONObject obj = new JSONObject(prefs.getString("highlights_json", "{}"));
            String k = verseKey(bookIdx, chapter, verse);
            if (colorIdx <= 0 || colorIdx >= HIGHLIGHT_COLORS.length) {
                obj.remove(k);
            } else {
                obj.put(k, colorIdx);
            }
            prefs.edit().putString("highlights_json", obj.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    // --- Bookmarks ---

    public List<BookmarkItem> getBookmarks() {
        List<BookmarkItem> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("bookmarks_json", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new BookmarkItem(
                        o.getInt("b"),
                        o.getInt("c"),
                        o.getInt("v"),
                        o.optString("p", ""),
                        o.optLong("t", 0L)
                ));
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public boolean isBookmarked(int bookIdx, int chapter, int verse) {
        String key = verseKey(bookIdx, chapter, verse);
        for (BookmarkItem b : getBookmarks()) {
            if (b.key().equals(key)) return true;
        }
        return false;
    }

    public boolean toggleBookmark(VerseItem v) {
        List<BookmarkItem> list = getBookmarks();
        String target = v.key();
        boolean removed = false;
        Iterator<BookmarkItem> it = list.iterator();
        while (it.hasNext()) {
            if (it.next().key().equals(target)) {
                it.remove();
                removed = true;
            }
        }
        if (!removed) {
            String prev = v.text.length() > 110 ? v.text.substring(0, 110) + "…" : v.text;
            list.add(0, new BookmarkItem(v.bookIdx, v.chapter, v.verse, prev, System.currentTimeMillis()));
        }
        saveBookmarks(list);
        return !removed;
    }

    private void saveBookmarks(List<BookmarkItem> list) {
        try {
            JSONArray arr = new JSONArray();
            for (BookmarkItem b : list) {
                JSONObject o = new JSONObject();
                o.put("b", b.bookIdx);
                o.put("c", b.chapter);
                o.put("v", b.verse);
                o.put("p", b.preview);
                o.put("t", b.createdAt);
                arr.put(o);
            }
            prefs.edit().putString("bookmarks_json", arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    // --- Study Notes ---

    public List<NoteItem> getNotes() {
        List<NoteItem> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("notes_json", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new NoteItem(
                        o.getInt("b"),
                        o.getInt("c"),
                        o.getInt("v"),
                        o.optString("n", ""),
                        o.optLong("t", 0L)
                ));
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public NoteItem getNote(int bookIdx, int chapter, int verse) {
        String key = verseKey(bookIdx, chapter, verse);
        for (NoteItem n : getNotes()) {
            if (n.key().equals(key)) return n;
        }
        return null;
    }

    public void saveNote(int bookIdx, int chapter, int verse, String text) {
        List<NoteItem> list = getNotes();
        String key = verseKey(bookIdx, chapter, verse);
        Iterator<NoteItem> it = list.iterator();
        while (it.hasNext()) {
            if (it.next().key().equals(key)) it.remove();
        }
        String clean = text == null ? "" : text.trim();
        if (!clean.isEmpty()) {
            list.add(0, new NoteItem(bookIdx, chapter, verse, clean, System.currentTimeMillis()));
        }
        try {
            JSONArray arr = new JSONArray();
            for (NoteItem n : list) {
                JSONObject o = new JSONObject();
                o.put("b", n.bookIdx);
                o.put("c", n.chapter);
                o.put("v", n.verse);
                o.put("n", n.note);
                o.put("t", n.updatedAt);
                arr.put(o);
            }
            prefs.edit().putString("notes_json", arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    // --- Reading Plans ---

    public List<ReadingPlan> getPlans() {
        List<ReadingPlan> plans = new ArrayList<>();
        plans.add(buildRangePlan("gospels30", "Gospels in 30 Days", "Matthew through John (~3 chapters/day)", 39, 42, 3));
        plans.add(buildRangePlan("psalms_prov30", "Psalms & Proverbs", "Wisdom & worship daily", 18, 19, 6));
        plans.add(buildRangePlan("nt90", "New Testament in 90 Days", "All 260 NT chapters (~3 chapters/day)", 39, 65, 3));
        plans.add(buildRangePlan("bible365", "Whole Bible in 1 Year", "Genesis to Revelation (~3-4 chapters/day)", 0, 65, 3));
        return plans;
    }

    private static ReadingPlan buildRangePlan(String id, String title, String subtitle,
                                              int startBook, int endBook, int chaptersPerDay) {
        List<PlanDay> days = new ArrayList<>();
        int dayNum = 1;
        for (int b = startBook; b <= endBook; b++) {
            int total = CHAPTER_COUNTS[b];
            for (int c = 1; c <= total; c += chaptersPerDay) {
                int endC = Math.min(total, c + chaptersPerDay - 1);
                days.add(new PlanDay(dayNum++, b, c, endC));
            }
        }
        return new ReadingPlan(id, title, subtitle, days);
    }

    public Set<Integer> getCompletedPlanDays(String planId) {
        Set<Integer> done = new HashSet<>();
        Set<String> raw = prefs.getStringSet("plan_" + planId, Collections.emptySet());
        for (String s : raw) {
            try {
                done.add(Integer.parseInt(s));
            } catch (NumberFormatException ignored) {
            }
        }
        return done;
    }

    public boolean togglePlanDay(String planId, int dayNum) {
        Set<Integer> done = getCompletedPlanDays(planId);
        boolean nowDone;
        if (done.contains(dayNum)) {
            done.remove(dayNum);
            nowDone = false;
        } else {
            done.add(dayNum);
            nowDone = true;
        }
        Set<String> out = new HashSet<>();
        for (Integer d : done) out.add(String.valueOf(d));
        prefs.edit().putStringSet("plan_" + planId, out).apply();
        return nowDone;
    }
}
