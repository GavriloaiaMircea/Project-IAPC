package com.edupulse.ingestdynamic.support;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * Loads HTML fixtures from src/test/resources/pages.
 */
public final class TestPages {

    /** Markers that only appear in boilerplate of article-with-boilerplate.html. */
    public static final String[] BOILERPLATE_MARKERS = {"TRACKING-SCRIPT-TEXT", "Skip to main content", "HEADER-LOGO",
            "NAV-ITEM", "CONSENT-TOOL-BANNER", "HANDMADE-COOKIE-NOTICE", "BREADCRUMB-TRAIL", "SIDEBAR-HEADING",
            "SIDEBAR-TEXT", "LINK-LIST", "SHARE-WIDGET", "INVISIBLE-TEXT", "FOOTER-TEXT", "Accept all", "Got it"};

    private TestPages() {
    }

    public static byte[] articleWithBoilerplate() {
        return load("/pages/article-with-boilerplate.html");
    }

    private static byte[] load(String resource) {
        try (InputStream in = TestPages.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing test resource " + resource);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
