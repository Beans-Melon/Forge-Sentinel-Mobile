package com.codelinecore.forgesentinel;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class FsTubeSearch {
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_RESULTS = 24;
    private static final Pattern INITIAL_DATA = Pattern.compile(
            "(?:var\\s+ytInitialData|window\\[\"ytInitialData\"\\])\\s*=\\s*(?=\\{)");
    private static final Set<String> VIDEO_HOSTS = Set.of(
            "youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be");
    private static final Pattern VIDEO_PATH = Pattern.compile("/(?:shorts|live|embed)/([A-Za-z0-9_-]{11})/?");
    private static final Pattern SHORT_PATH = Pattern.compile("/([A-Za-z0-9_-]{11})/?");
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");

    record Video(String id, String title, String channel) {
        String watchUrl() {
            return "https://www.youtube.com/watch?v=" + id;
        }
    }

    private FsTubeSearch() {}

    static boolean isVideoId(String id) {
        return id != null && VIDEO_ID.matcher(id).matches();
    }

    static String resultsUrl(String query) {
        return Uri.parse("https://www.youtube.com/results").buildUpon()
                .appendQueryParameter("search_query", query).build().toString();
    }

    static String videoIdFromUrl(String text) {
        URI uri;
        try {
            uri = new URI(text);
        } catch (URISyntaxException invalidUrl) {
            return null;
        }
        String host = uri.getHost();
        if (host == null || !VIDEO_HOSTS.contains(host.toLowerCase(Locale.ROOT))
                || (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme()))
                || uri.getRawUserInfo() != null || uri.getPort() != -1) {
            return null;
        }
        if (host.equalsIgnoreCase("youtu.be")) {
            Matcher path = SHORT_PATH.matcher(uri.getRawPath());
            return path.matches() ? path.group(1) : null;
        }
        if ("/watch".equals(uri.getRawPath()) && uri.getRawQuery() != null) {
            for (String parameter : uri.getRawQuery().split("&")) {
                if (parameter.startsWith("v=")) {
                    String id = parameter.substring(2);
                    return isVideoId(id) ? id : null;
                }
            }
        }
        Matcher path = VIDEO_PATH.matcher(uri.getRawPath());
        return path.matches() ? path.group(1) : null;
    }

    static List<Video> search(String query) throws IOException, JSONException {
        HttpURLConnection connection = (HttpURLConnection) new URL(resultsUrl(query)).openConnection();
        try {
            connection.setConnectTimeout(9000);
            connection.setReadTimeout(9000);
            connection.setInstanceFollowRedirects(false);
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("YouTube search is unavailable");
            }
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream response = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (response.size() + count > MAX_RESPONSE_BYTES) {
                        throw new IOException("YouTube search response exceeded the size limit");
                    }
                    response.write(buffer, 0, count);
                }
                return parseResults(new String(response.toByteArray(), StandardCharsets.UTF_8));
            }
        } finally {
            connection.disconnect();
        }
    }

    static List<Video> parseResults(String html) throws JSONException {
        Matcher marker = INITIAL_DATA.matcher(html);
        if (!marker.find()) throw new JSONException("Missing YouTube search data");
        Object data = new JSONTokener(html.substring(marker.end())).nextValue();
        if (!(data instanceof JSONObject root) || root.optJSONObject("contents") == null) {
            throw new JSONException("Missing YouTube search results");
        }
        Map<String, Video> videos = new LinkedHashMap<>();
        collect(root.optJSONObject("contents"), videos, 0);
        return new ArrayList<>(videos.values());
    }

    private static void collect(Object node, Map<String, Video> videos, int depth) {
        if (depth > 48 || videos.size() >= MAX_RESULTS) return;
        if (node instanceof JSONArray items) {
            for (int i = 0; i < items.length() && videos.size() < MAX_RESULTS; i++) {
                collect(items.opt(i), videos, depth + 1);
            }
        } else if (node instanceof JSONObject object) {
            JSONObject renderer = object.optJSONObject("videoRenderer");
            if (renderer != null) {
                String id = renderer.optString("videoId");
                String title = renderText(renderer.optJSONObject("title"));
                if (isVideoId(id) && !title.trim().isEmpty()) {
                    videos.putIfAbsent(id, new Video(id, title,
                            renderText(renderer.optJSONObject("ownerText"))));
                }
                return;
            }
            JSONObject lockup = object.optJSONObject("lockupViewModel");
            if (lockup != null && "LOCKUP_CONTENT_TYPE_VIDEO".equals(lockup.optString("contentType"))) {
                JSONObject metadata = lockup.optJSONObject("metadata");
                JSONObject viewModel = metadata != null ? metadata.optJSONObject("lockupMetadataViewModel") : null;
                JSONObject titleText = viewModel != null ? viewModel.optJSONObject("title") : null;
                String id = lockup.optString("contentId");
                String title = renderText(titleText);
                if (isVideoId(id) && !title.trim().isEmpty()) {
                    videos.putIfAbsent(id, new Video(id, title, ""));
                }
                return;
            }
            Iterator<String> keys = object.keys();
            while (keys.hasNext() && videos.size() < MAX_RESULTS) {
                collect(object.opt(keys.next()), videos, depth + 1);
            }
        }
    }

    private static String renderText(JSONObject value) {
        if (value == null) return "";
        JSONArray runs = value.optJSONArray("runs");
        if (runs == null) return value.optString("simpleText", value.optString("content"));
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < runs.length(); i++) {
            JSONObject run = runs.optJSONObject(i);
            if (run != null) text.append(run.optString("text"));
        }
        return text.toString();
    }
}
