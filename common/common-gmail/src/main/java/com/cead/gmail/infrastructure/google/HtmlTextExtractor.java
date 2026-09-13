package com.cead.gmail.infrastructure.google;

import java.util.regex.Pattern;

/**
 * A lightweight, dependency-free HTML-to-plain-text reduction for an email body that has no
 * {@code text/plain} part - not a general-purpose HTML parser. Mirrors the reference Python
 * implementation's behavior: strip {@code script}/{@code style} content, turn block-level tags
 * into line breaks, drop every other tag, then collapse whitespace.
 */
final class HtmlTextExtractor {

    private static final Pattern SCRIPT_OR_STYLE = Pattern.compile("(?is)<(script|style)\\b[^>]*>.*?</\\1\\s*>");
    private static final Pattern BLOCK_TAGS =
            Pattern.compile(
                    "(?i)</?(address|article|blockquote|br|div|footer|h[1-6]|header|li|p|pre|section|table|tr)\\b[^>]*/?>");
    private static final Pattern ANY_TAG = Pattern.compile("<[^>]+>");
    private static final Pattern MULTI_SPACE = Pattern.compile("[ \\t]+");
    private static final Pattern SPACE_AROUND_NEWLINE = Pattern.compile(" *\\n *");
    private static final Pattern MULTI_BLANK_LINE = Pattern.compile("\\n{3,}");

    private HtmlTextExtractor() {}

    static String extractText(String html) {
        String withoutScripts = SCRIPT_OR_STYLE.matcher(html).replaceAll("");
        String withBreaks = BLOCK_TAGS.matcher(withoutScripts).replaceAll("\n");
        String withoutTags = ANY_TAG.matcher(withBreaks).replaceAll("");
        String unescaped = unescapeEntities(withoutTags).replace("\r", "");
        String collapsedSpaces = MULTI_SPACE.matcher(unescaped).replaceAll(" ");
        String trimmedLines = SPACE_AROUND_NEWLINE.matcher(collapsedSpaces).replaceAll("\n");
        return MULTI_BLANK_LINE.matcher(trimmedLines).replaceAll("\n\n").strip();
    }

    private static String unescapeEntities(String text) {
        return text.replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'");
    }
}
