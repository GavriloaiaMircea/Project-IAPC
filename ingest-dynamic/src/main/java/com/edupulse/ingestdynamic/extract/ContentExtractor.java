package com.edupulse.ingestdynamic.extract;

import com.edupulse.ingestcommon.chunk.PageText;
import com.edupulse.ingestcommon.document.DocumentIdentity;
import com.edupulse.ingestcommon.pdf.PdfParser;
import com.edupulse.ingestdynamic.fetch.FetchedContent;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Picks the right extractor for a fetched source and computes its checksum.
 * <p>
 * For web pages and Markdown the checksum is taken over the extracted text, not the raw bytes,
 * so markup that changes on every request (session tokens, ads, timestamps in scripts) does not
 * make an unchanged page look new. PDFs use the raw bytes, like ingest-static.
 */
public class ContentExtractor {

    private final PdfParser pdfParser;
    private final HtmlTextExtractor htmlExtractor;
    private final MarkdownTextCleaner markdownCleaner;

    public ContentExtractor(PdfParser pdfParser, HtmlTextExtractor htmlExtractor, MarkdownTextCleaner markdownCleaner) {
        this.pdfParser = pdfParser;
        this.htmlExtractor = htmlExtractor;
        this.markdownCleaner = markdownCleaner;
    }

    /**
     * @param content        downloaded source
     * @param expectedFormat format known in advance (e.g. a README from the GitHub API), or null to detect it
     */
    public ExtractedContent extract(FetchedContent content, ContentFormat expectedFormat) {
        ContentFormat format = expectedFormat != null
                ? expectedFormat
                : ContentFormat.detect(content.contentType(), content.finalUri(), content.body());
        Optional<Charset> charset = charset(content.contentType());
        return switch (format) {
            case PDF -> new ExtractedContent(format, pdfParser.parse(content.body()),
                    DocumentIdentity.checksum(content.body()));
            case HTML -> fromText(format, htmlExtractor.extract(content.body(), charset.map(Charset::name).orElse(null),
                    content.finalUri().toString()).text());
            case MARKDOWN -> fromText(format, markdownCleaner.clean(decode(content.body(), charset)));
            case TEXT -> fromText(format, decode(content.body(), charset).strip());
        };
    }

    private static ExtractedContent fromText(ContentFormat format, String text) {
        List<PageText> pages = text.isBlank() ? List.of() : List.of(new PageText(1, text));
        return new ExtractedContent(format, pages, DocumentIdentity.checksum(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static String decode(byte[] body, Optional<Charset> charset) {
        return new String(body, charset.orElse(StandardCharsets.UTF_8));
    }

    /** Charset from {@code text/html; charset=ISO-8859-1}; empty when missing or unknown. */
    static Optional<Charset> charset(String contentType) {
        if (contentType == null) {
            return Optional.empty();
        }
        for (String parameter : contentType.split(";")) {
            String[] pair = parameter.strip().split("=", 2);
            if (pair.length == 2 && pair[0].strip().toLowerCase(Locale.ROOT).equals("charset")) {
                try {
                    return Optional.of(Charset.forName(pair[1].strip().replace("\"", "")));
                } catch (IllegalArgumentException e) {
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }
}
