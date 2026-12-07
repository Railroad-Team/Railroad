package dev.railroadide.railroad.ide.syntaxhighlighting;

import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;

import java.util.Collection;
import java.util.Collections;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Highlights SNBT keys, strings, numbers, booleans, operations and typed array prefixes.
 */
public final class SnbtSyntaxHighlighting {
    private static final Pattern PATTERN = Pattern.compile(
        "(?<STRING>\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*')"
            + "|(?<ARRAY>(?<=\\[)[BIL];)"
            + "|(?<BARE>[A-Za-z0-9_.+-]+)");

    private SnbtSyntaxHighlighting() {
    }

    /**
     * Computes editor style spans for the supplied SNBT text.
     *
     * @param text SNBT text to highlight
     * @return style spans containing syntax CSS classes
     */
    public static StyleSpans<Collection<String>> computeHighlighting(String text) {
        Matcher matcher = PATTERN.matcher(text);
        var spans = new StyleSpansBuilder<Collection<String>>();
        int lastEnd = 0;
        while (matcher.find()) {
            String styleClass = styleClass(text, matcher);
            if (styleClass == null)
                continue;

            spans.add(Collections.emptyList(), matcher.start() - lastEnd);
            spans.add(Collections.singleton(styleClass), matcher.end() - matcher.start());
            lastEnd = matcher.end();
        }

        spans.add(Collections.emptyList(), text.length() - lastEnd);
        return spans.create();
    }

    private static String styleClass(String text, Matcher matcher) {
        if (matcher.group("ARRAY") != null)
            return "keyword";

        if (isFollowedBy(text, matcher.end(), ':'))
            return "name";

        String bare = matcher.group("BARE");
        if (bare == null)
            return "string";

        if (SnbtParser.isNumber(bare))
            return "number";

        if (bare.equalsIgnoreCase("true") || bare.equalsIgnoreCase("false")
            || isFollowedBy(text, matcher.end(), '('))
            return "keyword";

        return "string";
    }

    private static boolean isFollowedBy(String text, int position, char expected) {
        while (position < text.length() && Character.isWhitespace(text.charAt(position))) {
            position++;
        }

        return position < text.length() && text.charAt(position) == expected;
    }
}
