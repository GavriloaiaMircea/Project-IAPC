package com.edupulse.ingestdynamic.extract;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;
import org.jsoup.select.NodeFilter;
import org.jsoup.select.NodeTraversor;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Extracts the main readable text of an HTML page and drops the boilerplate around it.
 * <p>
 * Steps, in order:
 * <ol>
 *   <li>Cookie and consent banners: elements named after a consent tool or a cookie
 *       banner/notice/popup, and short blocks that talk about cookies and offer an
 *       "Accept"/"Reject" control.</li>
 *   <li>Non-content tags: scripts, styles, {@code nav}, {@code aside}, form controls, embeds.</li>
 *   <li>ARIA landmarks for navigation, banner, footer and search, and hidden elements.</li>
 *   <li>Elements whose id or class names them as navigation, menu, sidebar, footer, toolbar,
 *       table of contents, sharing or ads (e.g. {@code site-footer}, {@code mw-editsection}).</li>
 *   <li>Page-level {@code header} and every {@code footer}.</li>
 *   <li>The main content is taken from {@code main}, {@code [role=main]} or a single
 *       {@code article}, otherwise from {@code body}.</li>
 *   <li>Blocks that are mostly links (menus without semantic markup) are dropped.</li>
 * </ol>
 * The remaining text keeps its structure: headings, paragraphs and blocks are separated by a
 * blank line, list items and table rows by a line break, so the chunker can split on them.
 * Scripts are not executed, so banners injected by JavaScript never appear in the first place.
 */
public class HtmlTextExtractor {

    private static final String NON_CONTENT_TAGS = "script, style, noscript, template, iframe, object, embed, "
            + "svg, canvas, video, audio, map, link, meta, nav, aside, dialog, button, input, select, textarea, label";
    private static final String NON_CONTENT_ROLES = "[role~=(?i)^(navigation|banner|contentinfo|complementary|search"
            + "|menu|menubar|toolbar|dialog|alertdialog)$]";
    private static final String HIDDEN = "[hidden], [aria-hidden=true], "
            + "[style~=(?i)display\\s*:\\s*none|visibility\\s*:\\s*hidden]";

    /** Consent tools and banner-like names that mention cookies or consent. */
    private static final Pattern COOKIE_BANNER_NAME = Pattern.compile("(?i)onetrust|cookiebot|cookieyes|cookie-?law"
            + "|didomi|usercentrics|osano|iubenda|truste|qc-cmp|cc-window|cc-banner"
            + "|(cookie|consent).*(banner|bar|notice|popup|modal|dialog|overlay|wall|notification|alert|prompt|sdk)"
            + "|(banner|bar|notice|popup|modal|dialog|overlay|notification|alert|prompt).*(cookie|consent)");
    private static final Pattern MENTIONS_COOKIES = Pattern.compile("(?i)\\bcookies?\\b");
    private static final Pattern CONSENT_ACTION = Pattern.compile(
            "(?i)^\\s*(accept|agree|allow|ok|okay|got it|i understand|reject|decline|deny|close)\\b.*");
    private static final int COOKIE_NOTICE_MAX_LENGTH = 1000;

    private static final Set<String> BOILERPLATE_NAMES = Set.of("nav", "navbar", "navigation", "navbox", "menu",
            "menubar", "sidebar", "breadcrumb", "breadcrumbs", "footer", "masthead", "topbar", "toolbar", "toc",
            "social", "share", "sharing", "advert", "advertisement", "ads", "ad", "promo", "newsletter",
            "subscribe", "popup", "modal", "noprint", "editsection", "skip", "skiplink");
    private static final Set<String> NEVER_REMOVED_BY_NAME = Set.of("html", "body", "main", "article",
            "h1", "h2", "h3", "h4", "h5", "h6", "p", "pre", "code");
    private static final Pattern NAME_SEPARATOR = Pattern.compile("[\\s_-]+");

    private static final String LINK_LIST_CANDIDATES = "ul, ol, dl, div, section, table";
    private static final double MAX_LINK_DENSITY = 0.6;

    public ExtractedHtml extract(byte[] html, String charset, String baseUri) {
        Document document;
        try {
            document = Jsoup.parse(new ByteArrayInputStream(html), charset, baseUri);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read HTML from " + baseUri, e);
        }
        String title = document.title().strip();

        removeCookieBanners(document);
        document.select(NON_CONTENT_TAGS).remove();
        document.select(NON_CONTENT_ROLES).remove();
        document.select(HIDDEN).remove();
        removeByName(document);
        removePageHeadersAndFooters(document);

        Element root = mainContent(document);
        removeLinkLists(root);

        String text = TextCollector.collect(root);
        if (!text.isEmpty() && !title.isEmpty() && root.selectFirst("h1") == null) {
            text = title + "\n\n" + text;
        }
        return new ExtractedHtml(title, text);
    }

    private static void removeCookieBanners(Document document) {
        for (Element element : document.body().select("div, section, aside, footer, dialog, form, p, span, ul")) {
            if (element.parent() == null) {
                continue; // already removed with an ancestor
            }
            if (COOKIE_BANNER_NAME.matcher(element.id() + " " + element.className()).find()
                    || isCookieNotice(element)) {
                element.remove();
            }
        }
    }

    /** A short block about cookies with an accept/reject control, that is not the page content itself. */
    private static boolean isCookieNotice(Element element) {
        String text = element.text();
        if (text.length() > COOKIE_NOTICE_MAX_LENGTH || !MENTIONS_COOKIES.matcher(text).find()) {
            return false;
        }
        if (element.selectFirst("main, article, h1") != null) {
            return false;
        }
        for (Element control : element.select("a, button, input[type=button], input[type=submit]")) {
            String label = control.is("input") ? control.attr("value") : control.text();
            if (CONSENT_ACTION.matcher(label).matches()) {
                return true;
            }
        }
        return false;
    }

    private static void removeByName(Document document) {
        for (Element element : document.getAllElements()) {
            if (element.parent() == null || NEVER_REMOVED_BY_NAME.contains(element.normalName())) {
                continue;
            }
            String names = (element.id() + " " + element.className()).toLowerCase(Locale.ROOT).strip();
            if (!names.isEmpty() && Arrays.stream(NAME_SEPARATOR.split(names)).anyMatch(BOILERPLATE_NAMES::contains)) {
                element.remove();
            }
        }
    }

    /** Footers are dropped everywhere; headers only when they belong to the page, not to an article. */
    private static void removePageHeadersAndFooters(Document document) {
        document.select("footer").remove();
        for (Element header : document.select("header")) {
            if (header.parent() != null && header.closest("article, main, [role=main]") == null) {
                header.remove();
            }
        }
    }

    private static Element mainContent(Document document) {
        Element main = document.selectFirst("main, [role=main]");
        if (main != null) {
            return main;
        }
        Elements articles = document.select("article");
        if (articles.size() == 1) {
            return articles.first();
        }
        return document.body();
    }

    /** Drops menus and link lists that have no semantic markup: blocks whose text is mostly links. */
    private static void removeLinkLists(Element root) {
        for (Element block : root.select(LINK_LIST_CANDIDATES)) {
            if (block == root || block.parent() == null) {
                continue;
            }
            int textLength = block.text().length();
            Elements links = block.select("a");
            if (textLength == 0 || links.size() < 2) {
                continue;
            }
            int linkTextLength = links.stream().mapToInt(link -> link.text().length()).sum();
            if ((double) linkTextLength / textLength > MAX_LINK_DENSITY) {
                block.remove();
            }
        }
    }

    /**
     * Result of the extraction.
     *
     * @param title page title (may be empty)
     * @param text  main text, paragraphs separated by a blank line (may be empty)
     */
    public record ExtractedHtml(String title, String text) {
    }

    /** Walks the content tree and writes text with line and paragraph breaks around blocks. */
    private static final class TextCollector implements NodeFilter {

        private static final Set<String> PARAGRAPH_BLOCKS = Set.of("p", "div", "section", "article", "main",
                "header", "footer", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "dl", "table", "blockquote",
                "figure", "figcaption", "hr", "address", "details", "summary", "caption", "fieldset", "form");
        private static final Set<String> LINE_BLOCKS = Set.of("li", "tr", "dt", "dd", "br");
        private static final int LINE = 1;
        private static final int PARAGRAPH = 2;

        private final StringBuilder out = new StringBuilder();
        private int pendingBreak;
        private boolean pendingSpace;

        static String collect(Element root) {
            TextCollector collector = new TextCollector();
            NodeTraversor.filter(collector, root);
            return collector.out.toString().strip();
        }

        @Override
        public FilterResult head(Node node, int depth) {
            if (node instanceof TextNode textNode) {
                inline(textNode.text());
            } else if (node instanceof Element element) {
                String tag = element.normalName();
                if (tag.equals("pre")) {
                    requestBreak(PARAGRAPH);
                    preformatted(element.wholeText());
                    requestBreak(PARAGRAPH);
                    return FilterResult.SKIP_CHILDREN;
                }
                if ((tag.equals("td") || tag.equals("th")) && element.elementSiblingIndex() > 0) {
                    inline(" | ");
                }
                breakAround(tag);
            }
            return FilterResult.CONTINUE;
        }

        @Override
        public FilterResult tail(Node node, int depth) {
            if (node instanceof Element element) {
                breakAround(element.normalName());
            }
            return FilterResult.CONTINUE;
        }

        private void breakAround(String tag) {
            if (PARAGRAPH_BLOCKS.contains(tag)) {
                requestBreak(PARAGRAPH);
            } else if (LINE_BLOCKS.contains(tag)) {
                requestBreak(LINE);
            }
        }

        private void requestBreak(int level) {
            pendingBreak = Math.max(pendingBreak, level);
        }

        private void inline(String text) {
            if (text.isBlank()) {
                pendingSpace |= !text.isEmpty();
                return;
            }
            boolean leadingSpace = Character.isWhitespace(text.charAt(0));
            flush(leadingSpace);
            out.append(text.strip());
            pendingSpace = Character.isWhitespace(text.charAt(text.length() - 1));
        }

        private void preformatted(String text) {
            String code = text.strip();
            if (code.isEmpty()) {
                return;
            }
            flush(false);
            out.append(code);
        }

        private void flush(boolean leadingSpace) {
            if (!out.isEmpty()) {
                if (pendingBreak == PARAGRAPH) {
                    out.append("\n\n");
                } else if (pendingBreak == LINE) {
                    out.append('\n');
                } else if (pendingSpace || leadingSpace) {
                    out.append(' ');
                }
            }
            pendingBreak = 0;
            pendingSpace = false;
        }
    }
}
