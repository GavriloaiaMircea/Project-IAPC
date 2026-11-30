package com.edupulse.ingestdynamic.fetch;

import com.edupulse.ingestdynamic.support.LocalHttpServer;
import com.edupulse.ingestdynamic.support.TestProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebFetcherTest {

    private static final Instant NOW = Instant.parse("2026-11-30T10:15:30.123Z");

    private final LocalHttpServer server = new LocalHttpServer();
    private final WebFetcher fetcher = new WebFetcher(TestProperties.properties(), Clock.fixed(NOW, ZoneOffset.UTC));

    @AfterEach
    void tearDown() {
        server.close();
    }

    @Test
    void downloadsBodyContentTypeAndFetchTime() {
        server.serve("/page.html", "text/html; charset=utf-8", "<p>Hello</p>");

        FetchedContent content = fetcher.fetch(server.uri("/page.html"), Map.of());

        assertThat(new String(content.body(), StandardCharsets.UTF_8)).isEqualTo("<p>Hello</p>");
        assertThat(content.contentType()).isEqualTo("text/html; charset=utf-8");
        assertThat(content.fetchedAt()).isEqualTo(Instant.parse("2026-11-30T10:15:30Z"));
    }

    @Test
    void sendsUserAgentAndExtraHeaders() {
        server.serve("/readme", "text/plain", "# Title");

        fetcher.fetch(server.uri("/readme"), Map.of("Accept", "application/vnd.github.raw"));

        assertThat(server.requestHeaders().getLast())
                .containsEntry("User-agent", List.of("EduPulseIngest/test"))
                .containsEntry("Accept", List.of("application/vnd.github.raw"));
    }

    @Test
    void followsRedirectsAndReportsTheFinalUri() {
        server.serve("/new", "text/plain", "moved here").redirect("/old", "/new");

        FetchedContent content = fetcher.fetch(server.uri("/old"), Map.of());

        assertThat(content.finalUri()).isEqualTo(server.uri("/new"));
        assertThat(new String(content.body(), StandardCharsets.UTF_8)).isEqualTo("moved here");
    }

    @Test
    void failsOnErrorStatus() {
        assertThatThrownBy(() -> fetcher.fetch(server.uri("/missing"), Map.of()))
                .isInstanceOf(SourceFetchException.class)
                .hasMessageContaining("HTTP 404");
    }

    @Test
    void failsWhenTheServerIsTooSlow() {
        server.serveSlowly("/slow", Duration.ofSeconds(5));

        assertThatThrownBy(() -> fetcher.fetch(server.uri("/slow"), Map.of()))
                .isInstanceOf(SourceFetchException.class)
                .hasMessageContaining("Timed out");
    }

    @Test
    void failsWhenTheBodyIsTooLarge() {
        server.serve("/big.pdf", "application/pdf", new byte[200 * 1024]);

        assertThatThrownBy(() -> fetcher.fetch(server.uri("/big.pdf"), Map.of()))
                .isInstanceOf(SourceFetchException.class)
                .hasMessageContaining("larger than the limit");
    }

    @Test
    void failsWhenNothingListens() {
        assertThatThrownBy(() -> fetcher.fetch(URI.create("http://127.0.0.1:1/"), Map.of()))
                .isInstanceOf(SourceFetchException.class)
                .hasMessageContaining("Could not connect to 127.0.0.1");
    }
}
