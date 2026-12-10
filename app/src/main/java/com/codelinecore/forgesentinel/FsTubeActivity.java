package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class FsTubeActivity extends Activity {
    private static final int MAX_SAVED = 100;
    private final ExecutorService searchExecutor = Executors.newSingleThreadExecutor();
    private SharedPreferences preferences;
    private JSONObject savedVideos;
    private LinearLayout content;
    private EditText queryInput;
    private WebView player;
    private int searchGeneration;
    private boolean libraryOpen;
    private String lastQuery;
    private List<FsTubeSearch.Video> lastResults;
    private java.util.concurrent.Future<?> pendingSearch;
    private Button timerButton;
    private CountDownTimer screentimeTimer;
    private long remainingTimerMs;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(UiTheme.BG);
        getWindow().setNavigationBarColor(UiTheme.BG);
        preferences = getSharedPreferences("fs_tube", MODE_PRIVATE);
        savedVideos = readObject(preferences.getString("saved", ""));

        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        UiTheme.insetRoot(root, 12, 10, 12);

        LinearLayout toolbar = UiTheme.horizontal(this);
        toolbar.addView(UiTheme.compactButton(this, "‹ Browser", this::finish));
        TextView heading = UiTheme.sectionTitle(this, "FS TUBE");
        heading.setGravity(android.view.Gravity.CENTER);
        toolbar.addView(heading, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
        timerButton = UiTheme.compactButton(this, "⏱ Timer", this::showScreentimeTimerDialog);
        LinearLayout.LayoutParams timerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        timerLp.rightMargin = UiTheme.dp(this, 6);
        toolbar.addView(timerButton, timerLp);
        toolbar.addView(UiTheme.compactButton(this, "Library", this::showLibrary));
        UiTheme.add(this, root, toolbar, 12);

        LinearLayout search = UiTheme.horizontal(this);
        queryInput = new EditText(this);
        queryInput.setHint("Search or paste a YouTube link");
        queryInput.setTextColor(UiTheme.TEXT_PRIMARY);
        queryInput.setHintTextColor(UiTheme.TEXT_MUTED);
        queryInput.setSingleLine(true);
        queryInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        queryInput.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            searchVideos();
            return true;
        });
        search.addView(queryInput, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        search.addView(UiTheme.primaryButton(this, "Search", this::searchVideos));
        UiTheme.add(this, root, search, 12);

        ScrollView scroll = new ScrollView(this);
        content = UiTheme.vertical(this);
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        root.setFocusableInTouchMode(true);
        setContentView(root);
        root.requestFocus();
        showDiscover();
    }

    private void resetContent() {
        searchGeneration++;
        if (pendingSearch != null) {
            pendingSearch.cancel(true);
            pendingSearch = null;
        }
        if (player != null) {
            ((LinearLayout) player.getParent()).removeView(player);
            player.destroy();
            player = null;
        }
        content.removeAllViews();
    }

    private void showDiscover() {
        libraryOpen = false;
        resetContent();
        UiTheme.add(this, content, UiTheme.sectionTitle(this, "Discover"), 8);
        JSONObject last = readObject(preferences.getString("last", ""));
        FsTubeSearch.Video video = readVideo(last.optString("id"), last);
        if (video != null) {
            UiTheme.add(this, content, UiTheme.secondaryButton(this,
                    "Continue watching · " + video.title(), () -> showVideo(video)), 10);
        }
        UiTheme.add(this, content, UiTheme.secondaryButton(this,
                "Browse YouTube", () -> openBrowser("https://www.youtube.com/")), 8);
    }

    private void searchVideos() {
        String query = queryInput.getText().toString().trim();
        if (query.isEmpty()) {
            queryInput.setError("Enter a video search");
            return;
        }
        InputMethodManager keyboard = getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(queryInput.getWindowToken(), 0);
        libraryOpen = false;
        resetContent();
        String videoId = FsTubeSearch.videoIdFromUrl(query);
        if (videoId != null) {
            lastResults = null;
            showVideo(new FsTubeSearch.Video(videoId, "YouTube video", ""));
            return;
        }

        int generation = searchGeneration;
        addMessage("Searching…");
        pendingSearch = searchExecutor.submit(() -> {
            List<FsTubeSearch.Video> results;
            try {
                results = FsTubeSearch.search(query);
            } catch (IOException | JSONException unavailable) {
                results = null;
            }
            List<FsTubeSearch.Video> completed = results;
            runOnUiThread(() -> {
                if (generation != searchGeneration || isFinishing() || isDestroyed()) return;
                pendingSearch = null;
                lastQuery = query;
                lastResults = completed;
                showResults();
            });
        });
    }

    private void showResults() {
        libraryOpen = false;
        resetContent();
        UiTheme.add(this, content, UiTheme.sectionTitle(this, "Search results"), 8);
        if (lastResults == null) {
            addMessage("YouTube search could not load. Retry or open results in FS Browser.");
            UiTheme.add(this, content, UiTheme.secondaryButton(this, "Retry search", this::searchVideos), 8);
        } else if (lastResults.isEmpty()) {
            addMessage("No videos found for this search.");
        }
        UiTheme.add(this, content, UiTheme.secondaryButton(this,
                "Open YouTube results", () -> openBrowser(FsTubeSearch.resultsUrl(lastQuery))), 8);
        if (lastResults != null) {
            for (FsTubeSearch.Video video : lastResults) addVideo(video);
        }
    }

    private void showLibrary() {
        libraryOpen = true;
        resetContent();
        UiTheme.add(this, content, UiTheme.sectionTitle(this, "Saved library"), 8);
        if (savedVideos.length() == 0) addMessage("Save a video to find it here.");
        Iterator<String> keys = savedVideos.keys();
        while (keys.hasNext()) {
            String id = keys.next();
            FsTubeSearch.Video video = readVideo(id, savedVideos.optJSONObject(id));
            if (video != null) addVideo(video);
        }
    }

    private void addVideo(FsTubeSearch.Video video) {
        LinearLayout card = UiTheme.card(this);
        UiTheme.add(this, card, UiTheme.secondaryButton(this, video.title(),
                () -> showVideo(video)), 4);
        if (!video.channel().isEmpty()) {
            UiTheme.add(this, card, UiTheme.text(this, video.channel(), 13,
                    UiTheme.TEXT_MUTED, false), 2);
        }
        UiTheme.add(this, content, card, 8);
    }

    private void showVideo(FsTubeSearch.Video video) {
        resetContent();
        String backLabel = "‹ Discover";
        Runnable backAction = this::showDiscover;
        if (libraryOpen) {
            backLabel = "‹ Library";
            backAction = this::showLibrary;
        } else if (lastResults != null) {
            backLabel = "‹ Results";
            backAction = this::showResults;
        }
        UiTheme.add(this, content, UiTheme.compactButton(this, backLabel, backAction), 8);
        UiTheme.add(this, content, UiTheme.sectionTitle(this, video.title()), 6);
        if (!video.channel().isEmpty()) addMessage(video.channel());
        preferences.edit().putString("last", videoObject(video).toString()).apply();

        player = new WebView(this);
        WebSettings settings = player.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSafeBrowsingEnabled(true);
        player.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return request.isForMainFrame();
            }
        });
        int playerHeight = Math.max(UiTheme.dp(this, 200), Math.min(
                getResources().getDisplayMetrics().widthPixels * 9 / 16, UiTheme.dp(this, 360)));
        content.addView(player, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, playerHeight));
        String embed = "https://www.youtube-nocookie.com/embed/" + video.id()
                + "?playsinline=1&amp;rel=0";
        player.loadDataWithBaseURL("https://" + getPackageName() + "/",
                "<!doctype html><meta name='viewport' content='width=device-width, initial-scale=1'>"
                        + "<body style='margin:0;background:#000'><iframe title='YouTube video'"
                        + " referrerpolicy='strict-origin-when-cross-origin' src='" + embed + "'"
                        + " style='position:absolute;border:0;width:100%;height:100%'></iframe></body>",
                "text/html", "UTF-8", null);

        UiTheme.add(this, content, UiTheme.secondaryButton(this, "Watch in FS Browser",
                () -> openBrowser(video.watchUrl())), 6);
        android.widget.Button save = UiTheme.secondaryButton(this, saveLabel(video), () -> {});
        save.setOnClickListener(view -> {
            if (savedVideos.has(video.id())) {
                savedVideos.remove(video.id());
            } else if (savedVideos.length() < MAX_SAVED) {
                try {
                    savedVideos.put(video.id(), videoObject(video));
                } catch (JSONException error) {
                    addMessage("Could not save this video.");
                    return;
                }
            } else {
                android.widget.Toast.makeText(this, "The saved library is full.",
                        android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            preferences.edit().putString("saved", savedVideos.toString()).apply();
            save.setText(saveLabel(video));
        });
        UiTheme.add(this, content, save, 6);
    }

    private String saveLabel(FsTubeSearch.Video video) {
        return savedVideos.has(video.id()) ? "Remove from library" : "Save to library";
    }

    private void openBrowser(String url) {
        Intent intent = new Intent(this, BrowserActivity.class);
        intent.putExtra(BrowserActivity.EXTRA_OPEN_URL, url);
        startActivity(intent);
    }

    private void addMessage(String message) {
        UiTheme.add(this, content, UiTheme.text(this, message, 14, UiTheme.TEXT_MUTED, false), 8);
    }

    private static JSONObject readObject(String json) {
        try {
            return new JSONObject(json);
        } catch (JSONException invalid) {
            return new JSONObject();
        }
    }

    private static FsTubeSearch.Video readVideo(String id, JSONObject item) {
        if (!FsTubeSearch.isVideoId(id) || item == null) return null;
        String title = item.optString("title");
        return title.trim().isEmpty() ? null : new FsTubeSearch.Video(id, title, item.optString("channel"));
    }

    private static JSONObject videoObject(FsTubeSearch.Video video) {
        JSONObject item = new JSONObject();
        try {
            item.put("id", video.id());
            item.put("title", video.title());
            item.put("channel", video.channel());
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        return item;
    }

    @Override
    protected void onPause() {
        if (player != null) player.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (player != null) player.onResume();
    }

    private void showScreentimeTimerDialog() {
        LinearLayout box = UiTheme.vertical(this);
        box.setBackgroundColor(UiTheme.CARD);
        int pad = UiTheme.dp(this, 16);
        box.setPadding(pad, pad, pad, pad);

        UiTheme.add(this, box, UiTheme.text(this, "SCREENTIME TIMER (AUTO-CLOSE)", 13, UiTheme.ORANGE, true), 4);
        UiTheme.add(this, box, UiTheme.text(this,
                "When the timer hits 00:00, FS Tube immediately stops playback and completely closes the app (no background audio).",
                12, UiTheme.TEXT_MUTED, false), 10);

        if (screentimeTimer != null && remainingTimerMs > 0) {
            UiTheme.add(this, box, UiTheme.text(this,
                    "Active countdown: " + formatCountdown(remainingTimerMs),
                    13, UiTheme.GREEN, true), 8);
        }

        final AlertDialog[] holder = new AlertDialog[1];

        UiTheme.add(this, box, UiTheme.horizontalRail(this,
                UiTheme.miniPill(this, "5m", () -> { startScreentimeTimer(5); dismissSafe(holder[0]); }),
                UiTheme.miniPill(this, "15m", () -> { startScreentimeTimer(15); dismissSafe(holder[0]); }),
                UiTheme.miniPill(this, "30m", () -> { startScreentimeTimer(30); dismissSafe(holder[0]); }),
                UiTheme.miniPill(this, "45m", () -> { startScreentimeTimer(45); dismissSafe(holder[0]); }),
                UiTheme.miniPill(this, "60m", () -> { startScreentimeTimer(60); dismissSafe(holder[0]); })), 10);

        EditText customMinEt = new EditText(this);
        customMinEt.setHint("Custom minutes (1–240)");
        customMinEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        customMinEt.setTextColor(UiTheme.TEXT_PRIMARY);
        customMinEt.setHintTextColor(UiTheme.TEXT_MUTED);
        customMinEt.setTextSize(13f);
        customMinEt.setSingleLine(true);
        customMinEt.setPadding(UiTheme.dp(this, 10), UiTheme.dp(this, 8), UiTheme.dp(this, 10), UiTheme.dp(this, 8));
        customMinEt.setBackground(UiTheme.outlinedRounded(UiTheme.CARD_ALT, UiTheme.BORDER, 8, this));
        UiTheme.add(this, box, customMinEt, 10);

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setView(box)
                .setPositiveButton("Start Timer", (d, w) -> {
                    String raw = customMinEt.getText() != null ? customMinEt.getText().toString().trim() : "";
                    int mins = 0;
                    try {
                        mins = Integer.parseInt(raw);
                    } catch (NumberFormatException ignored) {}
                    if (mins < 1 || mins > 240) {
                        Toast.makeText(this, "Enter 1–240 minutes or tap a preset.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    startScreentimeTimer(mins);
                })
                .setNegativeButton("Close", null);

        if (screentimeTimer != null) {
            builder.setNeutralButton("Turn Off Timer", (d, w) -> cancelScreentimeTimer(true));
        }

        holder[0] = builder.create();
        holder[0].show();
    }

    private void startScreentimeTimer(int minutes) {
        cancelScreentimeTimer(false);
        long durationMs = minutes * 60_000L;
        remainingTimerMs = durationMs;
        updateTimerButtonUi();
        Toast.makeText(this, "Screentime timer set for " + minutes + " min", Toast.LENGTH_SHORT).show();

        screentimeTimer = new CountDownTimer(durationMs, 1000L) {
            @Override
            public void onTick(long millisUntilFinished) {
                remainingTimerMs = millisUntilFinished;
                updateTimerButtonUi();
            }

            @Override
            public void onFinish() {
                remainingTimerMs = 0L;
                screentimeTimer = null;
                enforceScreentimeShutdown();
            }
        }.start();
    }

    private void cancelScreentimeTimer(boolean notify) {
        if (screentimeTimer != null) {
            screentimeTimer.cancel();
            screentimeTimer = null;
        }
        remainingTimerMs = 0L;
        updateTimerButtonUi();
        if (notify) {
            Toast.makeText(this, "Screentime timer turned off", Toast.LENGTH_SHORT).show();
        }
    }

    private void updateTimerButtonUi() {
        if (timerButton == null) return;
        if (remainingTimerMs <= 0L) {
            timerButton.setText("⏱ Timer");
            timerButton.setTextColor(UiTheme.TEXT_PRIMARY);
            return;
        }
        timerButton.setText("⏱ " + formatCountdown(remainingTimerMs));
        if (remainingTimerMs <= 30_000L) {
            timerButton.setTextColor(UiTheme.RED);
        } else if (remainingTimerMs <= 120_000L) {
            timerButton.setTextColor(UiTheme.AMBER);
        } else {
            timerButton.setTextColor(UiTheme.ORANGE);
        }
    }

    private void enforceScreentimeShutdown() {
        // 1. Immediately halt WebView audio/video playback & destroy player
        if (player != null) {
            try {
                player.evaluateJavascript(
                        "document.querySelectorAll('video,audio').forEach(function(m){m.pause();m.src='';m.load();});",
                        null);
            } catch (Exception ignored) {}
            try {
                player.stopLoading();
                player.onPause();
                player.pauseTimers();
                player.loadUrl("about:blank");
                if (player.getParent() instanceof ViewGroup) {
                    ((ViewGroup) player.getParent()).removeView(player);
                }
                player.destroy();
            } catch (Exception ignored) {}
            player = null;
        }

        Toast.makeText(getApplicationContext(),
                "Screentime finished — closing FS Tube",
                Toast.LENGTH_LONG).show();

        // 2. Completely close the app & remove from Recents so nothing plays in the background
        finishAffinity();
        try {
            finishAndRemoveTask();
        } catch (Exception ignored) {}

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Process.killProcess(Process.myPid());
            System.exit(0);
        }, 300L);
    }

    private static String formatCountdown(long millis) {
        long totalSec = Math.max(0L, (millis + 999L) / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs);
        }
        return String.format(Locale.US, "%02d:%02d", mins, secs);
    }

    private static void dismissSafe(AlertDialog d) {
        if (d != null && d.isShowing()) d.dismiss();
    }

    @Override
    protected void onDestroy() {
        cancelScreentimeTimer(false);
        searchExecutor.shutdownNow();
        resetContent();
        super.onDestroy();
    }
}
