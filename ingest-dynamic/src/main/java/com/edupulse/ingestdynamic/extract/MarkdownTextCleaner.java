package com.edupulse.ingestdynamic.extract;

import org.jsoup.parser.Parser;

import java.util.regex.Pattern;

/**
 * Turns Markdown (e.g. a repository README) into plain text for embedding.
 * <p>
 * Badges, images, HTML tags and comments, link targets, reference definitions, table rules and
 * heading markers are removed; link texts, headings, lists, tables and code are kept. Fenced
 * code blocks are copied unchanged (only the fence lines are dropped) so code like
 * {@code List<String>} is not mistaken for HTML.
 */
public class MarkdownTextCleaner {

    private static final Pattern FENCE = Pattern.compile("^\\s{0,3}(```|~~~).*");

    private static final Pattern HTML_COMMENT = Pattern.compile("(?s)<!--.*?-->");
    private static final Pattern IMAGE = Pattern.compile("!\\[[^\\]]*]\\([^)]*\\)|!\\[[^\\]]*]\\[[^\\]]*]");
    private static final Pattern EMPTY_LINK = Pattern.compile("\\[\\s*]\\([^)]*\\)|\\[\\s*]\\[[^\\]]*]");
    private static final Pattern INLINE_LINK = Pattern.compile("\\[([^\\]]+)]\\([^)]*\\)");
    private static final Pattern REFERENCE_LINK = Pattern.compile("\\[([^\\]]+)]\\[[^\\]]*]");
    private static final Pattern REFERENCE_DEFINITION = Pattern.compile("(?m)^[ \\t]{0,3}\\[[^\\]]+]:[ \\t]*\\S+.*$");
    private static final Pattern HTML_TAG = Pattern.compile("</?[A-Za-z][^>]*>");
    private static final Pattern HEADING_MARKER = Pattern.compile("(?m)^[ \\t]{0,3}#{1,6}[ \\t]+");
    private static final Pattern BOLD = Pattern.compile("\\*\\*([^*]+)\\*\\*");
    // Line patterns use [ \t] instead of \s so they never swallow the blank lines between paragraphs.
    private static final Pattern TABLE_RULE = Pattern.compile(
            "(?m)^[ \\t]*\\|?[ \\t]*:?-{3,}:?[ \\t]*(\\|[ \\t]*:?-{3,}:?[ \\t]*)*\\|?[ \\t]*$\\n?");
    private static final Pattern HORIZONTAL_RULE = Pattern.compile("(?m)^[ \\t]*([-*_][ \\t]*){3,}$");
    private static final Pattern TRAILING_SPACE = Pattern.compile("(?m)[ \\t]+$");
    private static final Pattern EXTRA_BLANK_LINES = Pattern.compile("\\n{3,}");

    public String clean(String markdown) {
        StringBuilder out = new StringBuilder();
        StringBuilder prose = new StringBuilder();
        boolean inFence = false;
        for (String line : markdown.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
            if (FENCE.matcher(line).matches()) {
                if (!inFence) {
                    out.append(cleanProse(prose.toString()));
                    prose.setLength(0);
                    out.append("\n\n");
                } else {
                    out.append("\n\n");
                }
                inFence = !inFence;
                continue;
            }
            (inFence ? out : prose).append(line).append('\n');
        }
        out.append(cleanProse(prose.toString()));
        String text = TRAILING_SPACE.matcher(out.toString()).replaceAll("");
        return EXTRA_BLANK_LINES.matcher(text).replaceAll("\n\n").strip();
    }

    private static String cleanProse(String text) {
        String result = HTML_COMMENT.matcher(text).replaceAll("");
        result = IMAGE.matcher(result).replaceAll("");
        result = EMPTY_LINK.matcher(result).replaceAll("");
        result = INLINE_LINK.matcher(result).replaceAll("$1");
        result = REFERENCE_LINK.matcher(result).replaceAll("$1");
        result = REFERENCE_DEFINITION.matcher(result).replaceAll("");
        result = HTML_TAG.matcher(result).replaceAll("");
        result = HEADING_MARKER.matcher(result).replaceAll("");
        result = BOLD.matcher(result).replaceAll("$1");
        result = TABLE_RULE.matcher(result).replaceAll("");
        result = HORIZONTAL_RULE.matcher(result).replaceAll("");
        return Parser.unescapeEntities(result, false);
    }
}
