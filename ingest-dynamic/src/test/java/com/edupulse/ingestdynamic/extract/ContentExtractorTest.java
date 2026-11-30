package com.edupulse.ingestdynamic.extract;

import com.edupulse.ingestcommon.chunk.PageText;
import com.edupulse.ingestcommon.document.DocumentIdentity;
import com.edupulse.ingestcommon.document.InvalidDocumentException;
import com.edupulse.ingestcommon.pdf.PdfParser;
import com.edupulse.ingestcommon.support.TestPdfs;
import com.edupulse.ingestdynamic.fetch.FetchedContent;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContentExtractorTest {

    private final ContentExtractor extractor =
            new ContentExtractor(new PdfParser(), new HtmlTextExtractor(), new MarkdownTextCleaner());

    @Test
    void extractsPdfPagesAndUsesTheRawBytesForTheChecksum() {
        byte[] pdf = TestPdfs.pdf(List.of("Page one."), List.of("Page two."));

        ExtractedContent content = extractor.extract(fetched("application/pdf", pdf), null);

        assertThat(content.format()).isEqualTo(ContentFormat.PDF);
        assertThat(content.pages()).extracting(PageText::pageNumber).containsExactly(1, 2);
        assertThat(content.checksum()).isEqualTo(DocumentIdentity.checksum(pdf));
    }

    @Test
    void htmlChecksumIgnoresChangesOutsideTheText() {
        byte[] first = "<html><body><main><p>Same text.</p></main><script>token='a1'</script></body></html>"
                .getBytes(StandardCharsets.UTF_8);
        byte[] second = "<html><body><main><p>Same text.</p></main><script>token='b2'</script></body></html>"
                .getBytes(StandardCharsets.UTF_8);

        ExtractedContent a = extractor.extract(fetched("text/html", first), null);
        ExtractedContent b = extractor.extract(fetched("text/html", second), null);

        assertThat(a.pages()).singleElement().extracting(PageText::text).isEqualTo("Same text.");
        assertThat(a.checksum()).isEqualTo(b.checksum());
    }

    @Test
    void usesTheExpectedFormatWhenGiven() {
        byte[] readme = "# Title\n\nSee [docs](docs.md).".getBytes(StandardCharsets.UTF_8);

        ExtractedContent content = extractor.extract(fetched("application/vnd.github.raw", readme),
                ContentFormat.MARKDOWN);

        assertThat(content.pages()).singleElement().extracting(PageText::text).isEqualTo("Title\n\nSee docs.");
    }

    @Test
    void returnsNoPagesWhenThereIsNoText() {
        ExtractedContent content = extractor.extract(fetched("text/html", "<nav>Menu</nav>"
                .getBytes(StandardCharsets.UTF_8)), null);

        assertThat(content.pages()).isEmpty();
    }

    @Test
    void rejectsABrokenPdf() {
        byte[] broken = "%PDF-1.7 broken".getBytes(StandardCharsets.ISO_8859_1);

        assertThatThrownBy(() -> extractor.extract(fetched("application/pdf", broken), null))
                .isInstanceOf(InvalidDocumentException.class);
    }

    @Test
    void readsTheCharsetParameter() {
        assertThat(ContentExtractor.charset("text/html; charset=\"ISO-8859-1\"")).hasValue(StandardCharsets.ISO_8859_1);
        assertThat(ContentExtractor.charset("text/html; charset=nonsense")).isEmpty();
        assertThat(ContentExtractor.charset(null)).isEmpty();
    }

    private static FetchedContent fetched(String contentType, byte[] body) {
        return new FetchedContent(URI.create("http://localhost/source"), contentType, body, Instant.now());
    }
}
