package com.codelinecore.forgesentinel;

import org.json.JSONException;
import org.junit.Test;

import java.net.URI;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class FsTubeSearchTest {
    private static final String VIDEO_ID = "M7lc1UVf-VE";

    @Test
    public void acceptsOfficialWatchShortLiveAndShareLinks() {
        assertEquals(VIDEO_ID, FsTubeSearch.videoIdFromUrl("https://www.youtube.com/watch?t=8&v=" + VIDEO_ID));
        assertEquals(VIDEO_ID, FsTubeSearch.videoIdFromUrl("https://m.youtube.com/shorts/" + VIDEO_ID));
        assertEquals(VIDEO_ID, FsTubeSearch.videoIdFromUrl("https://youtube.com/live/" + VIDEO_ID));
        assertEquals(VIDEO_ID, FsTubeSearch.videoIdFromUrl("https://youtu.be/" + VIDEO_ID + "?si=shared"));
    }

    @Test
    public void rejectsOtherHostsAndMalformedVideoIds() {
        assertNull(FsTubeSearch.videoIdFromUrl("https://youtube.com.invalid/watch?v=" + VIDEO_ID));
        assertNull(FsTubeSearch.videoIdFromUrl("https://untrusted@youtube.com/watch?v=" + VIDEO_ID));
        assertNull(FsTubeSearch.videoIdFromUrl("https://youtu.be/invalid"));
        assertNull(FsTubeSearch.videoIdFromUrl("random query"));
    }

    @Test
    public void parsesBothResultLayoutsAndDeduplicatesById() throws JSONException {
        String html = """
                <script>var ytInitialData = {"contents":{"items":[
                    {"videoRenderer":{"videoId":"M7lc1UVf-VE","title":{"runs":[{"text":"First"}]},
                        "ownerText":{"simpleText":"Channel"}}},
                    {"lockupViewModel":{"contentId":"M7lc1UVf-VE","contentType":"LOCKUP_CONTENT_TYPE_VIDEO",
                        "metadata":{"lockupMetadataViewModel":{"title":{"content":"Duplicate"}}}}},
                    {"lockupViewModel":{"contentId":"abcdefghijk","contentType":"LOCKUP_CONTENT_TYPE_VIDEO",
                        "metadata":{"lockupMetadataViewModel":{"title":{"content":"Second"}}}}},
                    {"lockupViewModel":{"contentId":"abcdefghijl","contentType":"LOCKUP_CONTENT_TYPE_PLAYLIST",
                        "metadata":{"lockupMetadataViewModel":{"title":{"content":"Playlist"}}}}}
                ]}};</script>
                """;
        assertEquals(List.of(new FsTubeSearch.Video(VIDEO_ID, "First", "Channel"),
                new FsTubeSearch.Video("abcdefghijk", "Second", "")), FsTubeSearch.parseResults(html));
    }

    @Test
    public void acceptsEmptyResultsFromARecognizableSearchResponse() throws JSONException {
        assertTrue(FsTubeSearch.parseResults("var ytInitialData = {\"contents\":{\"items\":[]}};").isEmpty());
    }

    @Test
    public void readsEscapedMobileSearchData() throws JSONException {
        String html = "var ytInitialData = '"
                + "\\x7b\\x22contents\\x22:{\\x22videoWithContextRenderer\\x22:{"
                + "\\x22videoId\\x22:\\x22" + VIDEO_ID + "\\x22,"
                + "\\x22headline\\x22:{\\x22simpleText\\x22:\\x22NASA\\x27s Artemis\\x22},"
                + "\\x22shortBylineText\\x22:{\\x22simpleText\\x22:\\x22NASA\\x22}}}}';";
        assertEquals(List.of(new FsTubeSearch.Video(VIDEO_ID, "NASA's Artemis", "NASA")),
                FsTubeSearch.parseResults(html));
    }

    @Test(expected = JSONException.class)
    public void rejectsMalformedMobileSearchData() throws JSONException {
        FsTubeSearch.parseResults("var ytInitialData = '\\xXX';");
    }

    @Test
    public void followsOnlyOfficialHttpsSearchRedirects() {
        URI original = URI.create("https://www.youtube.com/results?search_query=NASA");
        URI mobile = URI.create("https://m.youtube.com/results?search_query=NASA");
        assertEquals(mobile, FsTubeSearch.searchRedirect(original, mobile.toString()));
        assertNull(FsTubeSearch.searchRedirect(original, "https://consent.youtube.com/results"));
        assertNull(FsTubeSearch.searchRedirect(original, "http://m.youtube.com/results"));
        assertNull(FsTubeSearch.searchRedirect(original, "https://m.youtube.com/sign-in"));
    }

    @Test(expected = JSONException.class)
    public void treatsConsentHtmlAsAnUnavailableSearch() throws JSONException {
        FsTubeSearch.parseResults("<html><title>Before you continue</title></html>");
    }
}
