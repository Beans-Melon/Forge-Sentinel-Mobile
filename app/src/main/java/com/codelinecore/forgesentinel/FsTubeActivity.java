package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class FsTubeActivity extends Activity {
    private static final int MAX_SAVED = 100;
    private static final String PLAYER_ORIGIN = "https://fstube.forgesentinel.local/";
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
        toolbar.addView(UiTheme.compactButton(this, "Library", this::showLibrary));
        UiTheme.add(this, root, toolbar, 12);

        LinearLayout search = UiTheme.horizontal(this);
        queryInput = new EditText(this);
        queryInput.setHint("Search videos");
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
        int generation = searchGeneration;
        addMessage("Searching…");
        pendingSearch = searchExecutor.submit(() -> {
            List<FsTubeSearch.Video> results = new ArrayList<>();
            try {
                results = FsTubeSearch.search(query);
            } catch (java.io.IOException | JSONException ignored) {
                // The browser fallback handles consent pages and unavailable search responses.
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
        if (lastResults.isEmpty()) addMessage("No videos could be loaded in FS TUBE.");
        UiTheme.add(this, content, UiTheme.secondaryButton(this,
                "Open YouTube results", () -> openBrowser(FsTubeSearch.resultsUrl(lastQuery))), 8);
        for (FsTubeSearch.Video video : lastResults) addVideo(video);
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
        int playerHeight = Math.min(
                getResources().getDisplayMetrics().widthPixels * 9 / 16, UiTheme.dp(this, 360));
        content.addView(player, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, playerHeight));
        String embed = "https://www.youtube-nocookie.com/embed/" + video.id()
                + "?playsinline=1&amp;rel=0";
        player.loadDataWithBaseURL(PLAYER_ORIGIN,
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

    @Override
    protected void onDestroy() {
        searchExecutor.shutdownNow();
        resetContent();
        super.onDestroy();
    }
}
