package com.edupulse.ingestdynamic.fetch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceUrlTest {

    @Test
    void normalizesSchemeHostPortAndFragment() {
        SourceUrl url = SourceUrl.parse("  HTTPS://Docs.Example.ORG:443/a/./b/../Guide.html?lang=en#intro ");

        assertThat(url.value()).isEqualTo("https://docs.example.org/a/Guide.html?lang=en");
    }

    @Test
    void sameUrlWrittenDifferentlyGivesTheSameValue() {
        assertThat(SourceUrl.parse("http://example.org").value())
                .isEqualTo(SourceUrl.parse("http://EXAMPLE.org:80/#top").value())
                .isEqualTo("http://example.org/");
    }

    @Test
    void keepsNonDefaultPortAndEncodedCharacters() {
        assertThat(SourceUrl.parse("http://localhost:8089/docs/my%20file.pdf").value())
                .isEqualTo("http://localhost:8089/docs/my%20file.pdf");
    }

    @Test
    void displayNameIsHostAndPath() {
        assertThat(SourceUrl.parse("https://github.com/pgvector/pgvector/").displayName())
                .isEqualTo("github.com/pgvector/pgvector");
        assertThat(SourceUrl.parse("https://example.org").displayName()).isEqualTo("example.org");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ftp://example.org/file.pdf", "file:///etc/passwd", "javascript:alert(1)",
            "example.org/page", "/relative/path"})
    void rejectsUnsupportedSchemes(String raw) {
        assertThatThrownBy(() -> SourceUrl.parse(raw))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessageContaining("Only http and https");
    }

    @Test
    void rejectsMissingOrMalformedUrls() {
        assertThatThrownBy(() -> SourceUrl.parse(" ")).isInstanceOf(InvalidUrlException.class);
        assertThatThrownBy(() -> SourceUrl.parse("https://exa mple.org/")).isInstanceOf(InvalidUrlException.class);
        assertThatThrownBy(() -> SourceUrl.parse("https:///no-host")).isInstanceOf(InvalidUrlException.class)
                .hasMessageContaining("host");
        assertThatThrownBy(() -> SourceUrl.parse("https://example.org/" + "a".repeat(SourceUrl.MAX_LENGTH)))
                .isInstanceOf(InvalidUrlException.class);
    }

    @Test
    void rejectsCredentialsInTheUrl() {
        assertThatThrownBy(() -> SourceUrl.parse("https://user:secret@example.org/"))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessageNotContaining("secret");
    }
}
