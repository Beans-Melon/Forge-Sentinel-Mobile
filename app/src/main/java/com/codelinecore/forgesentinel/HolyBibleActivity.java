package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * FS Holy Bible Pro — 100% offline KJV + BBE reader with Parallel mode,
 * Audio TTS, Highlights, Bookmarks, Study Notes, Search, Daily Verse, and Reading Plans.
 */
public class HolyBibleActivity extends Activity implements TextToSpeech.OnInitListener {

    private enum Tab { READ, SEARCH, SAVED, PLANS }

    private BibleEngine engine;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private Tab currentTab = Tab.READ;
    private int currentBook = 0;
    private int currentChapter = 1;
    private int pendingScrollVerse = 0;

    private FrameLayout rootLayout;
    private LinearLayout topChrome;
    private LinearLayout topBar;
    private LinearLayout contentContainer;
    private LinearLayout bottomChrome;
    private LinearLayout bottomBar;
    private ScrollView readerScroll;
    private LinearLayout readerColumn;
    private int insetTopPx = 0;
    private int insetBottomPx = 0;
    private int insetLeftPx = 0;
    private int insetRightPx = 0;
    private float currentRollFraction = 0f; // 0 = fully visible, 1 = rolled away

    private TextView bookChapterBtn;
    private TextView transBtn;
    private TextView ttsBtn;
    private TextView settingsBtn;

    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean ttsPlaying = false;
    private int ttsVerseIndex = 0;
    private List<BibleEngine.VerseItem> currentChapterVerses = new ArrayList<>();
    private final List<View> verseRowViews = new ArrayList<>();

    private int searchScope = BibleEngine.SCOPE_ALL;
    private String lastSearchQuery = "";
    private int savedFilter = 0; // 0=All, 1=Bookmarks, 2=Highlights, 3=Notes
    private String expandedPlanId = "gospels30";

    static final String EXTRA_WIDGET_VERSE = "fs_bible_widget_verse";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        engine = new BibleEngine(this);
        currentBook = engine.getCurrentBook();
        currentChapter = engine.getCurrentChapter();
        tts = new TextToSpeech(this, this);

        buildShell();
        int[] target = BibleEngine.parseVerseKey(
                java.util.Objects.toString(getIntent().getStringExtra(EXTRA_WIDGET_VERSE), ""));
        if (target != null && target[0] >= 0 && target[0] < BibleEngine.BOOK_NAMES.length
                && target[1] > 0 && target[1] <= BibleEngine.CHAPTER_COUNTS[target[0]] && target[2] > 0) {
            jumpTo(target[0], target[1], target[2]);
        } else {
            renderCurrentTab();
        }
    }

    @Override
    protected void onDestroy() {
        stopTts();
        if (tts != null) {
            tts.shutdown();
            tts = null;
        }
        executor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS && tts != null) {
            int res = tts.setLanguage(Locale.US);
            ttsReady = (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override
                public void onStart(String utteranceId) {
                    mainHandler.post(() -> highlightActiveTtsVerse());
                }

                @Override
                public void onDone(String utteranceId) {
                    mainHandler.post(() -> {
                        if (!ttsPlaying) return;
                        ttsVerseIndex++;
                        if (ttsVerseIndex < currentChapterVerses.size()) {
                            speakCurrentVerse();
                        } else {
                            advanceChapterForTts();
                        }
                    });
                }

                @Override
                public void onError(String utteranceId) {
                    mainHandler.post(() -> stopTts());
                }
            });
        }
    }

    // --- Theme Palette ---

    private int bgColor() {
        int t = engine.getTheme();
        if (t == BibleEngine.THEME_SEPIA) return 0xFFF4ECD8;
        if (t == BibleEngine.THEME_LIGHT) return 0xFFFAFAFA;
        return 0xFF0B0D10;
    }

    private int cardBgColor() {
        int t = engine.getTheme();
        if (t == BibleEngine.THEME_SEPIA) return 0xFFEAE0C8;
        if (t == BibleEngine.THEME_LIGHT) return 0xFFFFFFFF;
        return 0xFF14181F;
    }

    private int strokeColor() {
        int t = engine.getTheme();
        if (t == BibleEngine.THEME_SEPIA) return 0xFFD5C7A7;
        if (t == BibleEngine.THEME_LIGHT) return 0xFFE2E8F0;
        return 0xFF2A313D;
    }

    private int textPrimary() {
        int t = engine.getTheme();
        if (t == BibleEngine.THEME_SEPIA) return 0xFF3E2E1E;
        if (t == BibleEngine.THEME_LIGHT) return 0xFF111827;
        return 0xFFF5F7FA;
    }

    private int textMuted() {
        int t = engine.getTheme();
        if (t == BibleEngine.THEME_SEPIA) return 0xFF7A6652;
        if (t == BibleEngine.THEME_LIGHT) return 0xFF6B7280;
        return 0xFF94A3B8;
    }

    private int accentColor() {
        return UiTheme.ORANGE;
    }

    private int goldColor() {
        return 0xFFFBBF24;
    }

    // --- UI Shell (Edge-to-Edge Samsung Safe Insets + Auto-Rolling Top & Bottom Chrome) ---

    private void buildShell() {
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);

        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(bgColor());

        // Main full-bleed content container behind the floating top/bottom chrome
        contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        rootLayout.addView(contentContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Top Chrome (extends cleanly below status bar / camera cutout & rolls UP on scroll down)
        topChrome = new LinearLayout(this);
        topChrome.setOrientation(LinearLayout.VERTICAL);
        topChrome.setBackgroundColor(cardBgColor());
        topChrome.setElevation(dp(4));

        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(10), dp(12), dp(10), dp(10));
        topBar.setBackgroundColor(cardBgColor());

        TextView backBtn = pillButton("←", textPrimary(), cardBgColor(), strokeColor());
        backBtn.setOnClickListener(v -> finish());
        topBar.addView(backBtn, lpWrap(0, 6));

        bookChapterBtn = pillButton(BibleEngine.BOOK_NAMES[currentBook] + " " + currentChapter + " ▾",
                textPrimary(), bgColor(), strokeColor());
        bookChapterBtn.setOnClickListener(v -> showBookChapterPicker());
        LinearLayout.LayoutParams bcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bcLp.setMargins(0, 0, dp(6), 0);
        topBar.addView(bookChapterBtn, bcLp);

        transBtn = pillButton(transBadgeText(), accentColor(), bgColor(), accentColor());
        transBtn.setOnClickListener(v -> cycleTranslationMode());
        topBar.addView(transBtn, lpWrap(0, 6));

        ttsBtn = pillButton("▶", goldColor(), bgColor(), strokeColor());
        ttsBtn.setOnClickListener(v -> toggleTts());
        topBar.addView(ttsBtn, lpWrap(0, 6));

        settingsBtn = pillButton("Aa", textPrimary(), bgColor(), strokeColor());
        settingsBtn.setOnClickListener(v -> showReaderSettingsDialog());
        topBar.addView(settingsBtn, lpWrap(0, 0));

        topChrome.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View dividerTop = new View(this);
        dividerTop.setBackgroundColor(strokeColor());
        topChrome.addView(dividerTop, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        rootLayout.addView(topChrome, topLp);

        // Bottom Chrome (extends cleanly ABOVE Samsung nav/gesture bar & rolls DOWN on scroll down)
        bottomChrome = new LinearLayout(this);
        bottomChrome.setOrientation(LinearLayout.VERTICAL);
        bottomChrome.setBackgroundColor(cardBgColor());
        bottomChrome.setElevation(dp(4));

        View dividerBot = new View(this);
        dividerBot.setBackgroundColor(strokeColor());
        bottomChrome.addView(dividerBot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(cardBgColor());
        bottomBar.setPadding(dp(6), dp(8), dp(6), dp(10));
        bottomChrome.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams botLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        rootLayout.addView(bottomChrome, botLp);

        // Apply Android 11+ (API 30+) WindowInsets so Samsung Ultra status bar & gesture/3-button bar NEVER overlap buttons
        rootLayout.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars()
                            | android.view.WindowInsets.Type.displayCutout());
            insetTopPx = bars.top;
            insetBottomPx = bars.bottom;
            insetLeftPx = bars.left;
            insetRightPx = bars.right;
            applyChromeInsets();
            return insets;
        });

        setContentView(rootLayout);
        rootLayout.requestApplyInsets();
    }

    private void applyChromeInsets() {
        if (topChrome != null) {
            topChrome.setPadding(insetLeftPx, insetTopPx + dp(4), insetRightPx, 0);
        }
        if (bottomChrome != null) {
            bottomChrome.setPadding(insetLeftPx, 0, insetRightPx, insetBottomPx + dp(6));
        }
        if (readerColumn != null) {
            topChrome.post(this::syncReaderClearancePadding);
        }
    }

    private void syncReaderClearancePadding() {
        if (readerColumn == null) return;
        int topPad = Math.max(dp(68) + insetTopPx, topChrome != null ? topChrome.getHeight() + dp(10) : dp(72));
        int botPad = Math.max(dp(64) + insetBottomPx, bottomChrome != null ? bottomChrome.getHeight() + dp(18) : dp(72));
        readerColumn.setPadding(dp(14) + insetLeftPx, topPad, dp(14) + insetRightPx, botPad);
    }

    private void applyChromeRoll(float fraction) {
        currentRollFraction = Math.max(0f, Math.min(1f, fraction));
        if (topChrome != null && topChrome.getHeight() > 0) {
            topChrome.setTranslationY(-topChrome.getHeight() * currentRollFraction);
        }
        if (bottomChrome != null && bottomChrome.getHeight() > 0) {
            bottomChrome.setTranslationY(bottomChrome.getHeight() * currentRollFraction);
        }
    }

    private void showChromeBarsAnimated() {
        currentRollFraction = 0f;
        if (topChrome != null) {
            topChrome.animate().translationY(0f).setDuration(220L).start();
        }
        if (bottomChrome != null) {
            bottomChrome.animate().translationY(0f).setDuration(220L).start();
        }
    }

    private void attachScrollChromeAutoHide(ScrollView scroll) {
        final float rollDistancePx = Math.max(1f, dp(140));
        scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            int dy = scrollY - oldScrollY;
            if (scrollY <= dp(12)) {
                applyChromeRoll(0f);
                return;
            }
            if (dy > 0) {
                // Scrolling down -> smoothly roll top bar UP and bottom bar DOWN
                applyChromeRoll(currentRollFraction + (dy / rollDistancePx));
            } else if (dy < 0) {
                // Scrolling up -> smoothly roll top bar DOWN and bottom bar UP
                applyChromeRoll(currentRollFraction + (dy / (rollDistancePx * 0.7f)));
            }
        });
    }

    private void refreshChromeColors() {
        rootLayout.setBackgroundColor(bgColor());
        topChrome.setBackgroundColor(cardBgColor());
        topBar.setBackgroundColor(cardBgColor());
        bottomChrome.setBackgroundColor(cardBgColor());
        bottomBar.setBackgroundColor(cardBgColor());
        bookChapterBtn.setText(BibleEngine.BOOK_NAMES[currentBook] + " " + currentChapter + " ▾");
        stylePill(bookChapterBtn, textPrimary(), bgColor(), strokeColor());
        transBtn.setText(transBadgeText());
        stylePill(transBtn, accentColor(), bgColor(), accentColor());
        ttsBtn.setText(ttsPlaying ? "⏸" : "▶");
        stylePill(ttsBtn, ttsPlaying ? 0xFF4ADE80 : goldColor(), bgColor(), ttsPlaying ? 0xFF4ADE80 : strokeColor());
        stylePill(settingsBtn, textPrimary(), bgColor(), strokeColor());
        renderBottomNav();
    }

    private String transBadgeText() {
        if (engine.isParallelMode()) return "KJV+BBE";
        return engine.getTranslation();
    }

    private void renderBottomNav() {
        bottomBar.removeAllViews();
        addNavTab("Read", Tab.READ);
        addNavTab("Search", Tab.SEARCH);
        addNavTab("Saved", Tab.SAVED);
        addNavTab("Plans", Tab.PLANS);
    }

    private void addNavTab(String label, Tab tab) {
        boolean active = (currentTab == tab);
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(13f);
        tv.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
        tv.setTextColor(active ? accentColor() : textMuted());
        tv.setPadding(dp(4), dp(8), dp(4), dp(8));
        tv.setOnClickListener(v -> {
            if (currentTab != tab) {
                currentTab = tab;
                renderCurrentTab();
            }
        });
        bottomBar.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    private void renderCurrentTab() {
        showChromeBarsAnimated();
        refreshChromeColors();
        contentContainer.removeAllViews();
        if (currentTab == Tab.READ) {
            contentContainer.setPadding(0, 0, 0, 0);
            renderReadTab();
        } else {
            int topPad = Math.max(dp(64) + insetTopPx, topChrome != null ? topChrome.getHeight() : dp(64));
            int botPad = Math.max(dp(56) + insetBottomPx, bottomChrome != null ? bottomChrome.getHeight() : dp(56));
            contentContainer.setPadding(insetLeftPx, topPad, insetRightPx, botPad);
            if (currentTab == Tab.SEARCH) {
                renderSearchTab();
            } else if (currentTab == Tab.SAVED) {
                renderSavedTab();
            } else {
                renderPlansTab();
            }
        }
    }

    // --- READ TAB ---

    private void renderReadTab() {
        readerScroll = new ScrollView(this);
        readerScroll.setFillViewport(true);
        readerColumn = new LinearLayout(this);
        readerColumn.setOrientation(LinearLayout.VERTICAL);
        syncReaderClearancePadding();
        readerScroll.addView(readerColumn);
        attachScrollChromeAutoHide(readerScroll);
        contentContainer.addView(readerScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (topChrome != null) {
            topChrome.post(this::syncReaderClearancePadding);
        }

        TextView loading = new TextView(this);
        loading.setText("Loading " + BibleEngine.BOOK_NAMES[currentBook] + " " + currentChapter + "…");
        loading.setTextColor(textMuted());
        loading.setPadding(0, dp(24), 0, 0);
        loading.setGravity(Gravity.CENTER);
        readerColumn.addView(loading);

        final int b = currentBook;
        final int c = currentChapter;
        final String trans = engine.getTranslation();
        final boolean parallel = engine.isParallelMode();

        executor.execute(() -> {
            List<BibleEngine.VerseItem> primary = engine.getChapter(trans, b, c);
            List<BibleEngine.VerseItem> secondary = parallel
                    ? engine.getChapter(BibleEngine.TRANS_KJV.equals(trans) ? BibleEngine.TRANS_BBE : BibleEngine.TRANS_KJV, b, c)
                    : null;
            BibleEngine.VerseItem daily = engine.getDailyVerse(trans);
            Map<String, Integer> highlights = engine.getHighlights();
            List<BibleEngine.BookmarkItem> bookmarks = engine.getBookmarks();
            List<BibleEngine.NoteItem> notes = engine.getNotes();

            mainHandler.post(() -> {
                if (isFinishing() || currentTab != Tab.READ || b != currentBook || c != currentChapter) return;
                currentChapterVerses = primary;
                populateChapterViews(primary, secondary, daily, highlights, bookmarks, notes);
            });
        });
    }

    private void populateChapterViews(
            List<BibleEngine.VerseItem> primary,
            List<BibleEngine.VerseItem> secondary,
            BibleEngine.VerseItem daily,
            Map<String, Integer> highlights,
            List<BibleEngine.BookmarkItem> bookmarks,
            List<BibleEngine.NoteItem> notes) {
        readerColumn.removeAllViews();
        verseRowViews.clear();

        // Compact Daily Verse banner
        if (daily != null) {
            LinearLayout dailyCard = makeCard();
            TextView dTitle = new TextView(this);
            dTitle.setText("DAILY VERSE  •  " + daily.ref() + " (" + engine.getTranslation() + ")");
            dTitle.setTextSize(11f);
            dTitle.setTypeface(null, Typeface.BOLD);
            dTitle.setTextColor(goldColor());
            dailyCard.addView(dTitle);

            TextView dBody = new TextView(this);
            dBody.setText("“" + daily.text + "”");
            dBody.setTextSize(13f);
            dBody.setTextColor(textPrimary());
            dBody.setPadding(0, dp(4), 0, 0);
            dailyCard.addView(dBody);

            dailyCard.setOnClickListener(v -> jumpTo(daily.bookIdx, daily.chapter, daily.verse));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.setMargins(0, 0, 0, dp(12));
            readerColumn.addView(dailyCard, dlp);
        }

        // Chapter header
        TextView chTitle = new TextView(this);
        chTitle.setText(BibleEngine.BOOK_NAMES[currentBook] + " " + currentChapter);
        chTitle.setTextSize(22f);
        chTitle.setTypeface(null, Typeface.BOLD);
        chTitle.setTextColor(textPrimary());
        chTitle.setPadding(0, dp(2), 0, dp(10));
        readerColumn.addView(chTitle);

        int fontSize = engine.getFontSizeSp();
        String secLabel = BibleEngine.TRANS_KJV.equals(engine.getTranslation()) ? "BBE" : "KJV";
        View scrollTarget = null;

        for (int i = 0; i < primary.size(); i++) {
            BibleEngine.VerseItem v = primary.get(i);
            String vKey = v.key();
            int hlIdx = highlights.containsKey(vKey) ? highlights.get(vKey) : 0;
            boolean bookmarked = false;
            for (BibleEngine.BookmarkItem bm : bookmarks) {
                if (bm.key().equals(vKey)) {
                    bookmarked = true;
                    break;
                }
            }
            BibleEngine.NoteItem noteItem = null;
            for (BibleEngine.NoteItem n : notes) {
                if (n.key().equals(vKey)) {
                    noteItem = n;
                    break;
                }
            }

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(8), dp(6), dp(8), dp(6));

            if (hlIdx > 0 && hlIdx < BibleEngine.HIGHLIGHT_COLORS.length) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(BibleEngine.HIGHLIGHT_COLORS[hlIdx]);
                bg.setCornerRadius(dp(6));
                row.setBackground(bg);
            }

            SpannableStringBuilder ssb = new SpannableStringBuilder();
            String numStr = v.verse + "  ";
            ssb.append(numStr);
            ssb.setSpan(new ForegroundColorSpan(accentColor()), 0, numStr.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ssb.setSpan(new StyleSpan(Typeface.BOLD), 0, numStr.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ssb.setSpan(new RelativeSizeSpan(0.78f), 0, numStr.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

            if (bookmarked) {
                String bmStr = "★ ";
                int start = ssb.length();
                ssb.append(bmStr);
                ssb.setSpan(new ForegroundColorSpan(goldColor()), start, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (noteItem != null) {
                String nStr = "✎ ";
                int start = ssb.length();
                ssb.append(nStr);
                ssb.setSpan(new ForegroundColorSpan(0xFF4ADE80), start, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            ssb.append(v.text);

            TextView tv = new TextView(this);
            tv.setText(ssb);
            tv.setTextSize(fontSize);
            tv.setLineSpacing(0f, 1.35f);
            tv.setTextColor(textPrimary());
            row.addView(tv);

            if (secondary != null && i < secondary.size()) {
                TextView secTv = new TextView(this);
                secTv.setText(secLabel + ": " + secondary.get(i).text);
                secTv.setTextSize(Math.max(12f, fontSize - 2f));
                secTv.setLineSpacing(0f, 1.3f);
                secTv.setTextColor(textMuted());
                secTv.setPadding(dp(12), dp(4), 0, 0);
                row.addView(secTv);
            }

            if (noteItem != null) {
                TextView notePreview = new TextView(this);
                notePreview.setText("Note: " + noteItem.note);
                notePreview.setTextSize(12f);
                notePreview.setTextColor(0xFF4ADE80);
                notePreview.setPadding(dp(12), dp(3), 0, 0);
                row.addView(notePreview);
            }

            final int idx = i;
            row.setOnClickListener(view -> showVerseActionDialog(v, idx));
            readerColumn.addView(row);
            verseRowViews.add(row);

            if (pendingScrollVerse > 0 && v.verse == pendingScrollVerse) {
                scrollTarget = row;
            }
        }

        // Prev / Next Chapter Bar
        LinearLayout navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        navRow.setPadding(0, dp(18), 0, dp(12));

        TextView prevBtn = pillButton("← Previous", textPrimary(), cardBgColor(), strokeColor());
        prevBtn.setGravity(Gravity.CENTER);
        prevBtn.setOnClickListener(v -> moveChapter(-1));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        plp.setMargins(0, 0, dp(8), 0);
        navRow.addView(prevBtn, plp);

        TextView nextBtn = pillButton("Next Chapter →", accentColor(), cardBgColor(), accentColor());
        nextBtn.setGravity(Gravity.CENTER);
        nextBtn.setOnClickListener(v -> moveChapter(1));
        navRow.addView(nextBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        readerColumn.addView(navRow);

        if (scrollTarget != null) {
            final View target = scrollTarget;
            pendingScrollVerse = 0;
            readerScroll.post(() -> readerScroll.smoothScrollTo(0, Math.max(0, target.getTop() - dp(12))));
        }
        if (ttsPlaying) {
            highlightActiveTtsVerse();
        }
    }

    // --- SEARCH TAB ---

    private void renderSearchTab() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(12), dp(12), dp(12), dp(12));

        EditText searchInput = new EditText(this);
        searchInput.setHint("Search keyword or reference (e.g. John 3:16, love)");
        searchInput.setText(lastSearchQuery);
        searchInput.setTextColor(textPrimary());
        searchInput.setHintTextColor(textMuted());
        searchInput.setSingleLine(true);
        searchInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(cardBgColor());
        inputBg.setCornerRadius(dp(10));
        inputBg.setStroke(dp(1), strokeColor());
        searchInput.setBackground(inputBg);
        wrap.addView(searchInput);

        LinearLayout scopeRow = new LinearLayout(this);
        scopeRow.setOrientation(LinearLayout.HORIZONTAL);
        scopeRow.setPadding(0, dp(8), 0, dp(8));

        LinearLayout resultsCol = new LinearLayout(this);
        resultsCol.setOrientation(LinearLayout.VERTICAL);

        Runnable runSearch = () -> {
            lastSearchQuery = searchInput.getText().toString();
            executeSearch(lastSearchQuery, resultsCol);
        };

        addScopeChip(scopeRow, "All", BibleEngine.SCOPE_ALL, runSearch);
        addScopeChip(scopeRow, "Old Testament", BibleEngine.SCOPE_OT, runSearch);
        addScopeChip(scopeRow, "New Testament", BibleEngine.SCOPE_NT, runSearch);
        addScopeChip(scopeRow, BibleEngine.BOOK_NAMES[currentBook], BibleEngine.SCOPE_BOOK, runSearch);
        wrap.addView(scopeRow);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(resultsCol);
        wrap.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        contentContainer.addView(wrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                lastSearchQuery = s.toString();
                executeSearch(lastSearchQuery, resultsCol);
            }
        });

        if (!lastSearchQuery.trim().isEmpty()) {
            executeSearch(lastSearchQuery, resultsCol);
        }
    }

    private void addScopeChip(LinearLayout parent, String label, int scopeVal, Runnable onSelect) {
        boolean active = (searchScope == scopeVal);
        TextView chip = pillButton(label, active ? accentColor() : textMuted(),
                cardBgColor(), active ? accentColor() : strokeColor());
        chip.setTextSize(11f);
        chip.setOnClickListener(v -> {
            searchScope = scopeVal;
            renderCurrentTab();
        });
        parent.addView(chip, lpWrap(0, 6));
    }

    private void executeSearch(String query, LinearLayout resultsCol) {
        resultsCol.removeAllViews();
        String trimmed = query == null ? "" : query.trim();
        if (trimmed.isEmpty()) {
            TextView hint = new TextView(this);
            hint.setText("Type a reference (John 3:16, Ps 23) or any keyword across all 66 books.");
            hint.setTextColor(textMuted());
            hint.setPadding(0, dp(16), 0, 0);
            resultsCol.addView(hint);
            return;
        }

        int[] ref = BibleEngine.parseReference(trimmed);
        if (ref != null) {
            LinearLayout card = makeCard();
            TextView t = new TextView(this);
            t.setText("Jump to " + BibleEngine.BOOK_NAMES[ref[0]] + " " + ref[1] + (ref[2] > 0 ? ":" + ref[2] : ""));
            t.setTextColor(accentColor());
            t.setTypeface(null, Typeface.BOLD);
            t.setTextSize(15f);
            card.addView(t);
            card.setOnClickListener(v -> jumpTo(ref[0], ref[1], ref[2]));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, 0, dp(8));
            resultsCol.addView(card, lp);
        }

        if (trimmed.length() < 2) return;
        final String trans = engine.getTranslation();
        final int scope = searchScope;
        final int book = currentBook;
        executor.execute(() -> {
            List<BibleEngine.VerseItem> hits = engine.search(trans, trimmed, scope, book, 100);
            mainHandler.post(() -> {
                if (isFinishing() || currentTab != Tab.SEARCH) return;
                TextView countTv = new TextView(this);
                countTv.setText(hits.size() + (hits.size() == 100 ? "+" : "") + " matches in " + trans);
                countTv.setTextColor(textMuted());
                countTv.setTextSize(12f);
                countTv.setPadding(0, dp(4), 0, dp(8));
                resultsCol.addView(countTv);

                for (BibleEngine.VerseItem v : hits) {
                    LinearLayout card = makeCard();
                    TextView rTv = new TextView(this);
                    rTv.setText(v.ref());
                    rTv.setTextColor(accentColor());
                    rTv.setTypeface(null, Typeface.BOLD);
                    rTv.setTextSize(13f);
                    card.addView(rTv);

                    TextView bTv = new TextView(this);
                    bTv.setText(v.text);
                    bTv.setTextColor(textPrimary());
                    bTv.setTextSize(14f);
                    bTv.setPadding(0, dp(3), 0, 0);
                    card.addView(bTv);

                    card.setOnClickListener(view -> jumpTo(v.bookIdx, v.chapter, v.verse));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.setMargins(0, 0, 0, dp(8));
                    resultsCol.addView(card, lp);
                }
            });
        });
    }

    // --- SAVED TAB ---

    private void renderSavedTab() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(12), dp(12), dp(12), dp(12));

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(0, 0, 0, dp(10));
        addSavedChip(chips, "All", 0);
        addSavedChip(chips, "Bookmarks", 1);
        addSavedChip(chips, "Highlights", 2);
        addSavedChip(chips, "Notes", 3);
        wrap.addView(chips);

        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(col);
        wrap.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        contentContainer.addView(wrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        List<BibleEngine.BookmarkItem> bookmarks = engine.getBookmarks();
        Map<String, Integer> highlights = engine.getHighlights();
        List<BibleEngine.NoteItem> notes = engine.getNotes();
        int count = 0;

        if (savedFilter == 0 || savedFilter == 1) {
            for (BibleEngine.BookmarkItem bm : bookmarks) {
                count++;
                LinearLayout card = makeCard();
                TextView title = new TextView(this);
                title.setText("★  " + bm.ref());
                title.setTextColor(goldColor());
                title.setTypeface(null, Typeface.BOLD);
                card.addView(title);

                TextView body = new TextView(this);
                body.setText(bm.preview);
                body.setTextColor(textPrimary());
                body.setPadding(0, dp(3), 0, 0);
                card.addView(body);

                card.setOnClickListener(v -> jumpTo(bm.bookIdx, bm.chapter, bm.verse));
                addCardMargin(col, card);
            }
        }

        if (savedFilter == 0 || savedFilter == 3) {
            for (BibleEngine.NoteItem n : notes) {
                count++;
                LinearLayout card = makeCard();
                TextView title = new TextView(this);
                title.setText("✎  Note • " + n.ref());
                title.setTextColor(0xFF4ADE80);
                title.setTypeface(null, Typeface.BOLD);
                card.addView(title);

                TextView body = new TextView(this);
                body.setText(n.note);
                body.setTextColor(textPrimary());
                body.setPadding(0, dp(3), 0, 0);
                card.addView(body);

                card.setOnClickListener(v -> jumpTo(n.bookIdx, n.chapter, n.verse));
                addCardMargin(col, card);
            }
        }

        if (savedFilter == 0 || savedFilter == 2) {
            for (Map.Entry<String, Integer> e : highlights.entrySet()) {
                int[] p = BibleEngine.parseVerseKey(e.getKey());
                if (p == null) continue;
                count++;
                int hlIdx = e.getValue();
                LinearLayout card = makeCard();
                TextView title = new TextView(this);
                title.setText("●  " + BibleEngine.HIGHLIGHT_NAMES[hlIdx] + " Highlight • "
                        + BibleEngine.BOOK_NAMES[p[0]] + " " + p[1] + ":" + p[2]);
                title.setTextColor(BibleEngine.HIGHLIGHT_ACCENTS[hlIdx]);
                title.setTypeface(null, Typeface.BOLD);
                card.addView(title);

                card.setOnClickListener(v -> jumpTo(p[0], p[1], p[2]));
                addCardMargin(col, card);
            }
        }

        if (count == 0) {
            TextView empty = new TextView(this);
            empty.setText("No saved bookmarks, highlights, or study notes yet.\nTap any verse while reading to save it.");
            empty.setTextColor(textMuted());
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(32), dp(16), 0);
            col.addView(empty);
        }
    }

    private void addSavedChip(LinearLayout parent, String label, int filterVal) {
        boolean active = (savedFilter == filterVal);
        TextView chip = pillButton(label, active ? accentColor() : textMuted(),
                cardBgColor(), active ? accentColor() : strokeColor());
        chip.setTextSize(12f);
        chip.setOnClickListener(v -> {
            savedFilter = filterVal;
            renderCurrentTab();
        });
        parent.addView(chip, lpWrap(0, 6));
    }

    // --- PLANS & DAILY TAB ---

    private void renderPlansTab() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(12), dp(12), dp(24));
        scroll.addView(col);
        contentContainer.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Featured Daily Verse
        BibleEngine.VerseItem daily = engine.getDailyVerse(engine.getTranslation());
        if (daily != null) {
            LinearLayout dCard = makeCard();
            TextView h = new TextView(this);
            h.setText("VERSE OF THE DAY");
            h.setTextSize(11f);
            h.setTypeface(null, Typeface.BOLD);
            h.setTextColor(goldColor());
            dCard.addView(h);

            TextView body = new TextView(this);
            body.setText("“" + daily.text + "”");
            body.setTextSize(16f);
            body.setTextColor(textPrimary());
            body.setPadding(0, dp(6), 0, dp(4));
            dCard.addView(body);

            TextView refTv = new TextView(this);
            refTv.setText(daily.ref() + " (" + engine.getTranslation() + ")");
            refTv.setTextColor(accentColor());
            refTv.setTypeface(null, Typeface.BOLD);
            dCard.addView(refTv);

            LinearLayout actRow = new LinearLayout(this);
            actRow.setOrientation(LinearLayout.HORIZONTAL);
            actRow.setPadding(0, dp(10), 0, 0);

            TextView readBtn = pillButton("Open Chapter", accentColor(), bgColor(), accentColor());
            readBtn.setOnClickListener(v -> jumpTo(daily.bookIdx, daily.chapter, daily.verse));
            actRow.addView(readBtn, lpWrap(0, 8));

            TextView shareBtn = pillButton("Share", textPrimary(), bgColor(), strokeColor());
            shareBtn.setOnClickListener(v -> shareVerse(daily));
            actRow.addView(shareBtn, lpWrap(0, 0));

            dCard.addView(actRow);
            addCardMargin(col, dCard);
        }

        TextView plansHeading = new TextView(this);
        plansHeading.setText("Reading Plans");
        plansHeading.setTextSize(18f);
        plansHeading.setTypeface(null, Typeface.BOLD);
        plansHeading.setTextColor(textPrimary());
        plansHeading.setPadding(0, dp(6), 0, dp(8));
        col.addView(plansHeading);

        for (BibleEngine.ReadingPlan plan : engine.getPlans()) {
            Set<Integer> done = engine.getCompletedPlanDays(plan.id);
            int total = plan.days.size();
            int pct = total == 0 ? 0 : (done.size() * 100 / total);
            boolean expanded = plan.id.equals(expandedPlanId);

            LinearLayout card = makeCard();
            TextView title = new TextView(this);
            title.setText(plan.title + "  (" + done.size() + "/" + total + " • " + pct + "%)");
            title.setTextSize(15f);
            title.setTypeface(null, Typeface.BOLD);
            title.setTextColor(textPrimary());
            card.addView(title);

            TextView sub = new TextView(this);
            sub.setText(plan.subtitle);
            sub.setTextSize(12f);
            sub.setTextColor(textMuted());
            sub.setPadding(0, dp(2), 0, dp(6));
            card.addView(sub);

            card.setOnClickListener(v -> {
                expandedPlanId = expanded ? "" : plan.id;
                renderCurrentTab();
            });

            if (expanded) {
                int shown = 0;
                for (BibleEngine.PlanDay d : plan.days) {
                    boolean isDone = done.contains(d.day);
                    if (isDone && shown > 2 && done.size() < total) {
                        continue;
                    }
                    LinearLayout dayRow = new LinearLayout(this);
                    dayRow.setOrientation(LinearLayout.HORIZONTAL);
                    dayRow.setGravity(Gravity.CENTER_VERTICAL);
                    dayRow.setPadding(0, dp(6), 0, dp(6));

                    TextView check = pillButton(isDone ? "✓" : "○",
                            isDone ? 0xFF4ADE80 : textMuted(), bgColor(), isDone ? 0xFF4ADE80 : strokeColor());
                    check.setOnClickListener(v -> {
                        engine.togglePlanDay(plan.id, d.day);
                        renderCurrentTab();
                    });
                    dayRow.addView(check, lpWrap(0, 8));

                    TextView dayTv = new TextView(this);
                    dayTv.setText("Day " + d.day + ": " + d.label());
                    dayTv.setTextColor(isDone ? textMuted() : textPrimary());
                    dayTv.setTextSize(14f);
                    dayRow.addView(dayTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView go = pillButton("Read →", accentColor(), bgColor(), accentColor());
                    go.setTextSize(12f);
                    go.setOnClickListener(v -> jumpTo(d.bookIdx, d.startChapter, 0));
                    dayRow.addView(go);

                    card.addView(dayRow);
                    shown++;
                    if (shown >= 14) break;
                }
            }
            addCardMargin(col, card);
        }
    }

    // --- DIALOGS & VERSE ACTIONS ---

    private void showVerseActionDialog(BibleEngine.VerseItem v, int verseIdx) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(10));
        box.setBackgroundColor(cardBgColor());

        TextView title = new TextView(this);
        title.setText(v.ref() + " (" + engine.getTranslation() + ")");
        title.setTextSize(16f);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(textPrimary());
        box.addView(title);

        TextView preview = new TextView(this);
        preview.setText(v.text);
        preview.setTextSize(13f);
        preview.setTextColor(textMuted());
        preview.setPadding(0, dp(6), 0, dp(12));
        box.addView(preview);

        // Highlight swatches
        TextView hlLabel = new TextView(this);
        hlLabel.setText("Highlight Color");
        hlLabel.setTextSize(12f);
        hlLabel.setTextColor(textMuted());
        box.addView(hlLabel);

        HorizontalScrollView swatchScroll = new HorizontalScrollView(this);
        LinearLayout swatches = new LinearLayout(this);
        swatches.setOrientation(LinearLayout.HORIZONTAL);
        swatches.setPadding(0, dp(6), 0, dp(12));
        AlertDialog[] holder = new AlertDialog[1];

        for (int c = 1; c < BibleEngine.HIGHLIGHT_NAMES.length; c++) {
            final int colorIdx = c;
            TextView sw = pillButton(BibleEngine.HIGHLIGHT_NAMES[c],
                    BibleEngine.HIGHLIGHT_ACCENTS[c], bgColor(), BibleEngine.HIGHLIGHT_ACCENTS[c]);
            sw.setTextSize(11f);
            sw.setOnClickListener(view -> {
                engine.setHighlight(v.bookIdx, v.chapter, v.verse, colorIdx);
                holder[0].dismiss();
                renderCurrentTab();
            });
            swatches.addView(sw, lpWrap(0, 6));
        }
        TextView clearSw = pillButton("Clear", textMuted(), bgColor(), strokeColor());
        clearSw.setTextSize(11f);
        clearSw.setOnClickListener(view -> {
            engine.setHighlight(v.bookIdx, v.chapter, v.verse, 0);
            holder[0].dismiss();
            renderCurrentTab();
        });
        swatches.addView(clearSw);
        swatchScroll.addView(swatches);
        box.addView(swatchScroll);

        boolean isBm = engine.isBookmarked(v.bookIdx, v.chapter, v.verse);
        addDialogAction(box, isBm ? "★ Remove Bookmark" : "☆ Add Bookmark", () -> {
            boolean added = engine.toggleBookmark(v);
            holder[0].dismiss();
            Toast.makeText(this, added ? "Bookmarked " + v.ref() : "Bookmark removed", Toast.LENGTH_SHORT).show();
            renderCurrentTab();
        });
        addDialogAction(box, "✎ Add / Edit Study Note", () -> {
            holder[0].dismiss();
            showNoteEditorDialog(v);
        });
        addDialogAction(box, "⇄ Compare KJV & BBE", () -> {
            holder[0].dismiss();
            showCompareDialog(v);
        });
        addDialogAction(box, "▶ Listen From This Verse", () -> {
            holder[0].dismiss();
            startTtsFrom(verseIdx);
        });
        addDialogAction(box, "⧉ Copy Verse", () -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(v.ref(), v.ref() + " — " + v.text));
                Toast.makeText(this, "Copied " + v.ref(), Toast.LENGTH_SHORT).show();
            }
            holder[0].dismiss();
        });
        addDialogAction(box, "↗ Share Verse", () -> {
            holder[0].dismiss();
            shareVerse(v);
        });

        holder[0] = new AlertDialog.Builder(this).setView(box).create();
        holder[0].show();
    }

    private void showNoteEditorDialog(BibleEngine.VerseItem v) {
        BibleEngine.NoteItem existing = engine.getNote(v.bookIdx, v.chapter, v.verse);
        EditText input = new EditText(this);
        input.setHint("Write your study note or reflection…");
        input.setMinLines(4);
        if (existing != null) input.setText(existing.note);

        new AlertDialog.Builder(this)
                .setTitle("Note • " + v.ref())
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    engine.saveNote(v.bookIdx, v.chapter, v.verse, input.getText().toString());
                    renderCurrentTab();
                })
                .setNeutralButton("Delete", (d, w) -> {
                    engine.saveNote(v.bookIdx, v.chapter, v.verse, "");
                    renderCurrentTab();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showCompareDialog(BibleEngine.VerseItem v) {
        BibleEngine.VerseItem kjv = engine.getVerse(BibleEngine.TRANS_KJV, v.bookIdx, v.chapter, v.verse);
        BibleEngine.VerseItem bbe = engine.getVerse(BibleEngine.TRANS_BBE, v.bookIdx, v.chapter, v.verse);
        String msg = "KJV (King James Version):\n" + (kjv != null ? kjv.text : "-")
                + "\n\nBBE (Bible in Basic English):\n" + (bbe != null ? bbe.text : "-");
        new AlertDialog.Builder(this)
                .setTitle("Compare • " + v.ref())
                .setMessage(msg)
                .setPositiveButton("Close", null)
                .show();
    }

    private void showBookChapterPicker() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(14), dp(14), dp(14));
        box.setBackgroundColor(cardBgColor());

        EditText filter = new EditText(this);
        filter.setHint("Filter 66 books…");
        filter.setTextColor(textPrimary());
        filter.setHintTextColor(textMuted());
        filter.setSingleLine(true);
        box.addView(filter);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(380)));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Select Book & Chapter")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .create();

        Runnable populate = () -> {
            list.removeAllViews();
            String q = filter.getText().toString().trim().toLowerCase(Locale.ROOT);
            for (int i = 0; i < BibleEngine.BOOK_NAMES.length; i++) {
                final int bookIdx = i;
                String name = BibleEngine.BOOK_NAMES[i];
                if (!q.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(q)) continue;

                TextView row = new TextView(this);
                row.setText(name + "  (" + BibleEngine.CHAPTER_COUNTS[i] + " ch)");
                row.setTextSize(15f);
                row.setTextColor(i == currentBook ? accentColor() : textPrimary());
                row.setTypeface(null, i == currentBook ? Typeface.BOLD : Typeface.NORMAL);
                row.setPadding(dp(8), dp(10), dp(8), dp(10));
                row.setOnClickListener(v -> {
                    dialog.dismiss();
                    showChapterGridDialog(bookIdx);
                });
                list.addView(row);
            }
        };

        filter.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { populate.run(); }
        });

        populate.run();
        dialog.show();
    }

    private void showChapterGridDialog(int bookIdx) {
        int count = BibleEngine.CHAPTER_COUNTS[bookIdx];
        String[] items = new String[count];
        for (int i = 0; i < count; i++) {
            items[i] = BibleEngine.BOOK_NAMES[bookIdx] + " " + (i + 1);
        }
        new AlertDialog.Builder(this)
                .setTitle(BibleEngine.BOOK_NAMES[bookIdx] + " — Chapter")
                .setItems(items, (d, which) -> jumpTo(bookIdx, which + 1, 0))
                .show();
    }

    private void showReaderSettingsDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(14));
        box.setBackgroundColor(cardBgColor());

        TextView sizeTv = new TextView(this);
        sizeTv.setText("Font Size: " + engine.getFontSizeSp() + "sp");
        sizeTv.setTextColor(textPrimary());
        sizeTv.setTypeface(null, Typeface.BOLD);
        box.addView(sizeTv);

        LinearLayout sizeRow = new LinearLayout(this);
        sizeRow.setOrientation(LinearLayout.HORIZONTAL);
        sizeRow.setPadding(0, dp(6), 0, dp(12));
        Button minus = new Button(this);
        minus.setText("A-");
        minus.setOnClickListener(v -> {
            engine.setFontSizeSp(engine.getFontSizeSp() - 2);
            sizeTv.setText("Font Size: " + engine.getFontSizeSp() + "sp");
            renderCurrentTab();
        });
        Button plus = new Button(this);
        plus.setText("A+");
        plus.setOnClickListener(v -> {
            engine.setFontSizeSp(engine.getFontSizeSp() + 2);
            sizeTv.setText("Font Size: " + engine.getFontSizeSp() + "sp");
            renderCurrentTab();
        });
        sizeRow.addView(minus);
        sizeRow.addView(plus);
        box.addView(sizeRow);

        TextView themeTv = new TextView(this);
        themeTv.setText("Reading Theme");
        themeTv.setTextColor(textPrimary());
        themeTv.setTypeface(null, Typeface.BOLD);
        box.addView(themeTv);

        LinearLayout themeRow = new LinearLayout(this);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        themeRow.setPadding(0, dp(6), 0, dp(12));
        AlertDialog[] holder = new AlertDialog[1];

        addSettingChip(themeRow, "AMOLED", engine.getTheme() == BibleEngine.THEME_AMOLED, () -> {
            engine.setTheme(BibleEngine.THEME_AMOLED);
            holder[0].dismiss();
            renderCurrentTab();
        });
        addSettingChip(themeRow, "Sepia", engine.getTheme() == BibleEngine.THEME_SEPIA, () -> {
            engine.setTheme(BibleEngine.THEME_SEPIA);
            holder[0].dismiss();
            renderCurrentTab();
        });
        addSettingChip(themeRow, "Light", engine.getTheme() == BibleEngine.THEME_LIGHT, () -> {
            engine.setTheme(BibleEngine.THEME_LIGHT);
            holder[0].dismiss();
            renderCurrentTab();
        });
        box.addView(themeRow);

        TextView speedTv = new TextView(this);
        speedTv.setText("Audio Bible Speed");
        speedTv.setTextColor(textPrimary());
        speedTv.setTypeface(null, Typeface.BOLD);
        box.addView(speedTv);

        LinearLayout speedRow = new LinearLayout(this);
        speedRow.setOrientation(LinearLayout.HORIZONTAL);
        speedRow.setPadding(0, dp(6), 0, dp(12));
        float curSpeed = engine.getTtsSpeed();
        for (float sp : new float[]{0.85f, 1.0f, 1.25f, 1.5f}) {
            addSettingChip(speedRow, sp + "x", Math.abs(curSpeed - sp) < 0.05f, () -> {
                engine.setTtsSpeed(sp);
                holder[0].dismiss();
                if (ttsPlaying) speakCurrentVerse();
            });
        }
        box.addView(speedRow);

        addDialogAction(box, engine.isParallelMode()
                ? "✓ Parallel Translation (KJV + BBE): ON"
                : "Parallel Translation (KJV + BBE): OFF", () -> {
            engine.setParallelMode(!engine.isParallelMode());
            holder[0].dismiss();
            renderCurrentTab();
        });

        holder[0] = new AlertDialog.Builder(this)
                .setTitle("Reader Settings")
                .setView(box)
                .setPositiveButton("Done", null)
                .create();
        holder[0].show();
    }

    // --- AUDIO TTS ---

    private void toggleTts() {
        if (ttsPlaying) {
            stopTts();
        } else {
            startTtsFrom(0);
        }
    }

    private void startTtsFrom(int startIdx) {
        if (!ttsReady || currentChapterVerses.isEmpty()) {
            Toast.makeText(this, "Audio Bible is initializing…", Toast.LENGTH_SHORT).show();
            return;
        }
        ttsPlaying = true;
        ttsVerseIndex = Math.max(0, Math.min(startIdx, currentChapterVerses.size() - 1));
        refreshChromeColors();
        speakCurrentVerse();
    }

    private void speakCurrentVerse() {
        if (!ttsReady || !ttsPlaying || ttsVerseIndex < 0 || ttsVerseIndex >= currentChapterVerses.size()) {
            return;
        }
        tts.setSpeechRate(engine.getTtsSpeed());
        BibleEngine.VerseItem v = currentChapterVerses.get(ttsVerseIndex);
        Bundle params = new Bundle();
        params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "v_" + ttsVerseIndex);
        tts.speak(v.text, TextToSpeech.QUEUE_FLUSH, params, "v_" + ttsVerseIndex);
    }

    private void stopTts() {
        ttsPlaying = false;
        if (tts != null) tts.stop();
        refreshChromeColors();
        highlightActiveTtsVerse();
    }

    private void advanceChapterForTts() {
        if (!moveChapter(1)) {
            stopTts();
            return;
        }
        ttsVerseIndex = 0;
        mainHandler.postDelayed(() -> {
            if (ttsPlaying) speakCurrentVerse();
        }, 450);
    }

    private void highlightActiveTtsVerse() {
        for (int i = 0; i < verseRowViews.size(); i++) {
            View row = verseRowViews.get(i);
            if (ttsPlaying && i == ttsVerseIndex) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0x3338BDF8);
                bg.setCornerRadius(dp(6));
                bg.setStroke(dp(1), accentColor());
                row.setBackground(bg);
                if (readerScroll != null) {
                    readerScroll.smoothScrollTo(0, Math.max(0, row.getTop() - dp(36)));
                }
            } else {
                BibleEngine.VerseItem v = i < currentChapterVerses.size() ? currentChapterVerses.get(i) : null;
                int hl = v != null ? engine.getHighlight(v.bookIdx, v.chapter, v.verse) : 0;
                if (hl > 0 && hl < BibleEngine.HIGHLIGHT_COLORS.length) {
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(BibleEngine.HIGHLIGHT_COLORS[hl]);
                    bg.setCornerRadius(dp(6));
                    row.setBackground(bg);
                } else {
                    row.setBackgroundColor(Color.TRANSPARENT);
                }
            }
        }
    }

    // --- NAVIGATION & HELPERS ---

    private void cycleTranslationMode() {
        if (!engine.isParallelMode() && BibleEngine.TRANS_KJV.equals(engine.getTranslation())) {
            engine.setTranslation(BibleEngine.TRANS_BBE);
        } else if (!engine.isParallelMode() && BibleEngine.TRANS_BBE.equals(engine.getTranslation())) {
            engine.setParallelMode(true);
        } else {
            engine.setParallelMode(false);
            engine.setTranslation(BibleEngine.TRANS_KJV);
        }
        renderCurrentTab();
    }

    private void jumpTo(int bookIdx, int chapter, int verse) {
        currentBook = bookIdx;
        currentChapter = chapter;
        pendingScrollVerse = verse;
        engine.setCurrentPosition(bookIdx, chapter);
        currentTab = Tab.READ;
        renderCurrentTab();
    }

    private boolean moveChapter(int delta) {
        int b = currentBook;
        int c = currentChapter + delta;
        if (c < 1) {
            if (b == 0) return false;
            b--;
            c = BibleEngine.CHAPTER_COUNTS[b];
        } else if (c > BibleEngine.CHAPTER_COUNTS[b]) {
            if (b >= BibleEngine.BOOK_NAMES.length - 1) return false;
            b++;
            c = 1;
        }
        jumpTo(b, c, 0);
        return true;
    }

    private void shareVerse(BibleEngine.VerseItem v) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, v.ref() + " (" + engine.getTranslation() + ")\n“" + v.text + "”");
        startActivity(Intent.createChooser(send, "Share Verse"));
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardBgColor());
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), strokeColor());
        card.setBackground(bg);
        return card;
    }

    private void addCardMargin(LinearLayout parent, View card) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(10));
        parent.addView(card, lp);
    }

    private TextView pillButton(String label, int fg, int bg, int border) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(11.5f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setSingleLine(true);
        tv.setPadding(dp(8), dp(5), dp(8), dp(5));
        stylePill(tv, fg, bg, border);
        return tv;
    }

    private void stylePill(TextView tv, int fg, int bg, int border) {
        tv.setTextColor(fg);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(dp(10));
        gd.setStroke(dp(1), border);
        tv.setBackground(gd);
    }

    private void addDialogAction(LinearLayout parent, String label, Runnable action) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(14f);
        tv.setTextColor(textPrimary());
        tv.setPadding(dp(8), dp(10), dp(8), dp(10));
        tv.setOnClickListener(v -> action.run());
        parent.addView(tv);
    }

    private void addSettingChip(LinearLayout parent, String label, boolean active, Runnable onClick) {
        TextView chip = pillButton(label, active ? accentColor() : textMuted(),
                bgColor(), active ? accentColor() : strokeColor());
        chip.setTextSize(12f);
        chip.setOnClickListener(v -> onClick.run());
        parent.addView(chip, lpWrap(0, 6));
    }

    private LinearLayout.LayoutParams lpWrap(int leftDp, int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(leftDp), 0, dp(rightDp), 0);
        return lp;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
