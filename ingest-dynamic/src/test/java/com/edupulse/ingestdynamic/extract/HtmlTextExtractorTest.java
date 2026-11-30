package com.edupulse.ingestdynamic.extract;

import com.edupulse.ingestdynamic.support.TestPages;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class HtmlTextExtractorTest {

    private final HtmlTextExtractor extractor = new HtmlTextExtractor();

    @Test
    void keepsTheMainContentWithItsStructure() {
        String text = extract(TestPages.articleWithBoilerplate());

        assertThat(text).startsWith("How long should personal data be kept?\n\nPersonal data must not be kept");
        assertThat(text)
                .contains("This is the storage limitation principle.")
                .contains("Setting retention periods\n\nControllers should set a retention period")
                .contains("Exam results: 50 years\nJob applications: 6 months")
                .contains("Record | Period\nCCTV footage | 30 days")
                .contains("retention.days = 30\nretention.review = yearly");
    }

    @Test
    void removesNavigationFootersCookieBannersAndOtherBoilerplate() {
        String text = extract(TestPages.articleWithBoilerplate());

        assertThat(text).doesNotContain(TestPages.BOILERPLATE_MARKERS);
    }

    @Test
    void keepsContentThatMerelyMentionsCookies() {
        String text = extract(TestPages.articleWithBoilerplate());

        assertThat(text).contains("KEPT-COOKIE-PARAGRAPH");
    }

    @Test
    void usesTheBodyWhenThereIsNoMainElementAndAddsTheTitle() {
        String html = """
                <html><head><title>Plain page</title></head><body>
                <div class="menu"><a href="/">Home</a></div>
                <div><p>First paragraph.</p><p>Second paragraph.</p></div>
                <footer>Footer</footer>
                </body></html>""";

        String text = extract(html.getBytes(StandardCharsets.UTF_8));

        assertThat(text).isEqualTo("Plain page\n\nFirst paragraph.\n\nSecond paragraph.");
    }

    @Test
    void keepsArticleHeadersButDropsThePageHeader() {
        String html = """
                <body><header>Site name</header>
                <article><header><h1>Article title</h1></header><p>Body.</p></article></body>""";

        assertThat(extract(html.getBytes(StandardCharsets.UTF_8))).isEqualTo("Article title\n\nBody.");
    }

    @Test
    void honoursTheDeclaredCharset() {
        byte[] latin1 = "<html><body><main><p>Données personnelles: café</p></main></body></html>"
                .getBytes(StandardCharsets.ISO_8859_1);

        var result = extractor.extract(latin1, "ISO-8859-1", "http://localhost/");

        assertThat(result.text()).contains("café");
    }

    @Test
    void returnsEmptyTextForAPageWithOnlyBoilerplate() {
        String html = "<html><body><nav><a href='/'>Home</a></nav><footer>Footer</footer>"
                + "<script>var x = 1;</script></body></html>";

        assertThat(extract(html.getBytes(StandardCharsets.UTF_8))).isEmpty();
    }

    private String extract(byte[] html) {
        return extractor.extract(html, null, "http://localhost/page.html").text();
    }
}
