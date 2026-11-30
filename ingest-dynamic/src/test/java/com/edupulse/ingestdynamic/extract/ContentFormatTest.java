package com.edupulse.ingestdynamic.extract;

import com.edupulse.ingestcommon.document.InvalidDocumentException;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContentFormatTest {

    private static final byte[] HTML = "<!DOCTYPE html><html><body>x</body></html>".getBytes(StandardCharsets.UTF_8);
    private static final byte[] PDF = "%PDF-1.7 ...".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] TEXT = "plain".getBytes(StandardCharsets.UTF_8);

    @Test
    void usesTheContentTypeHeader() {
        assertThat(detect("text/html; charset=UTF-8", "/page", TEXT)).isEqualTo(ContentFormat.HTML);
        assertThat(detect("application/pdf", "/download?id=7", PDF)).isEqualTo(ContentFormat.PDF);
        assertThat(detect("text/markdown", "/README", TEXT)).isEqualTo(ContentFormat.MARKDOWN);
        assertThat(detect("text/plain", "/notes.txt", TEXT)).isEqualTo(ContentFormat.TEXT);
    }

    @Test
    void plainTextWithMarkdownExtensionIsMarkdown() {
        assertThat(detect("text/plain; charset=utf-8", "/owner/repo/main/README.md", TEXT))
                .isEqualTo(ContentFormat.MARKDOWN);
    }

    @Test
    void recognizesPdfBytesWhateverTheHeaderSays() {
        assertThat(detect("application/octet-stream", "/file", PDF)).isEqualTo(ContentFormat.PDF);
        assertThat(detect("text/html", "/file", PDF)).isEqualTo(ContentFormat.PDF);
    }

    @Test
    void sniffsHtmlWhenTheHeaderIsMissing() {
        assertThat(detect(null, "/page", HTML)).isEqualTo(ContentFormat.HTML);
    }

    @Test
    void rejectsUnsupportedContent() {
        assertThatThrownBy(() -> detect("image/png", "/logo.png", new byte[]{1, 2, 3}))
                .isInstanceOf(InvalidDocumentException.class)
                .hasMessageContaining("Unsupported content type 'image/png'");
        assertThatThrownBy(() -> detect(null, "/blob", new byte[]{1, 2, 3}))
                .isInstanceOf(InvalidDocumentException.class);
    }

    private static ContentFormat detect(String contentType, String path, byte[] body) {
        return ContentFormat.detect(contentType, URI.create("http://localhost" + path), body);
    }
}
