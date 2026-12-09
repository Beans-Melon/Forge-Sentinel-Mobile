package com.codelinecore.forgesentinel;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BrowserHandoffTest {
    @Test
    public void acceptsSecureRelyingSitesWithoutDiscardingTheirPaths() {
        assertEquals("https://www.pinterest.com/login/",
                BrowserHandoff.httpsPage("https://www.pinterest.com/login/").toString());
        assertEquals("https://example.org/login?next=%2Faccount",
                BrowserHandoff.httpsPage("https://example.org/login?next=%2Faccount").toString());
    }

    @Test
    public void rejectsUnsafeHandoffTargets() {
        for (String url : new String[]{
                null, "fs://home", "about:blank", "javascript:alert(1)", "http://www.pinterest.com/",
                "https://accounts.google.com@evil.example/", "https://example.org:8443/", "https://"
        }) {
            assertNull(String.valueOf(url), BrowserHandoff.httpsPage(url));
        }
    }

    @Test
    public void matchesGoogleAuthPathsOnlyOnTheExactOfficialHost() {
        assertTrue(BrowserHandoff.isGoogleSignIn("https://accounts.google.com/o/oauth2/v2/auth"));
        assertTrue(BrowserHandoff.isGoogleSignIn("https://accounts.google.com/gsi/select"));
        assertTrue(BrowserHandoff.isGoogleSignIn("https://accounts.google.com/v3/signin/identifier"));
        assertFalse(BrowserHandoff.isGoogleSignIn("https://accounts.google.com/"));
        assertFalse(BrowserHandoff.isGoogleSignIn("https://accounts.google.com.evil.example/o/oauth2/v2/auth"));
        assertFalse(BrowserHandoff.isGoogleSignIn("https://www.pinterest.com/o/oauth2/v2/auth"));
    }
}
