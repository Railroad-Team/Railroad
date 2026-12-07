package dev.railroadide.railroad.minecraft.nbt.snbt;

import dev.railroadide.railroad.localization.L18n;

import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SNBT syntax that only some versions of Minecraft can read.
 */
public enum SnbtSyntax {
    /**
     * A string in single quotes, such as {@code 'text'}.
     */
    SINGLE_QUOTES("19w08a", "1.14", true),
    /**
     * A number such as {@code 0xFF}.
     */
    HEXADECIMAL_NUMBER("25w09a", "1.21.5", true),
    /**
     * A number such as {@code 0b101}.
     */
    BINARY_NUMBER("25w09a", "1.21.5", true),
    /**
     * Underscores between digits, such as {@code 1_000}.
     */
    DIGIT_SEPARATOR("25w09a", "1.21.5", true),
    /**
     * An int or signedness suffix, such as {@code 1i} or {@code 240ub}.
     */
    INTEGER_SUFFIX("25w09a", "1.21.5", true),
    /**
     * A double with an exponent but neither a decimal point nor a suffix, such as {@code 1e5}.
     */
    BARE_EXPONENT("25w09a", "1.21.5", true),
    /**
     * An escape sequence other than an escaped backslash or enclosing quote, such as {@code \n}.
     */
    ESCAPE_SEQUENCE("25w09a", "1.21.5", true),
    /**
     * An array element without the suffix of the array's type, such as {@code [B; 1]}.
     */
    CONVERTED_ARRAY_ELEMENT("25w09a", "1.21.5", true),
    /**
     * A list of elements that have different types.
     */
    MIXED_LIST("25w04a", "1.21.5", true),
    /**
     * A call such as {@code bool(1)} or {@code uuid("...")}.
     */
    OPERATION("25w10a", "1.21.5", true),
    /**
     * Unquoted text that starts like a number, such as {@code 1st}.
     */
    NUMBER_LIKE_TEXT("25w09a", "1.21.5", false),
    /**
     * A boolean in a byte array, such as {@code [B; true]}.
     */
    BOOLEAN_ARRAY_ELEMENT("25w09a", "1.21.5", false);

    private static final Pattern SNAPSHOT = Pattern.compile("[0-9]{2}w[0-9]{2}[a-z]");
    private static final Pattern RELEASE = Pattern.compile("[0-9]{1,9}(?:[.][0-9]{1,9})+");

    private final String snapshot;
    private final String release;
    private final boolean added;

    SnbtSyntax(String snapshot, String release, boolean added) {
        this.snapshot = snapshot;
        this.release = release;
        this.added = added;
    }

    /**
     * Returns whether a version of Minecraft can read this syntax.
     *
     * @param version ID of a release or development version, such as {@code 1.20.1}, {@code 25w09a} or
     *            {@code 1.21.5-pre1}
     * @return true if the version can read the syntax, or if the form of the ID is unknown
     */
    public boolean isReadableBy(String version) {
        Matcher snapshotMatcher = SNAPSHOT.matcher(version);
        if (snapshotMatcher.lookingAt())
            return snapshotMatcher.group().compareTo(snapshot) >= 0 == added;

        Matcher releaseMatcher = RELEASE.matcher(version);
        if (releaseMatcher.lookingAt())
            return Arrays.compare(parts(releaseMatcher.group()), parts(release)) >= 0 == added;

        return true;
    }

    private static int[] parts(String release) {
        return Arrays.stream(release.split("[.]")).mapToInt(Integer::parseInt).toArray();
    }

    /**
     * A place in SNBT text that uses version-dependent syntax.
     *
     * @param syntax the syntax used
     * @param start offset of its first character
     * @param end offset after its last character
     * @param otherwiseText whether versions that do not know the syntax read it as a string instead of rejecting it
     */
    public record Use(SnbtSyntax syntax, int start, int end, boolean otherwiseText) {
        /**
         * Explains what a version of Minecraft that cannot read this syntax does with it.
         *
         * @param version ID of the version the text is written for
         * @return localized explanation
         */
        public String describeProblem(String version) {
            String key = "railroad.snbt.syntax.too_old";
            if (syntax.added) {
                key = otherwiseText ? "railroad.snbt.syntax.read_as_text" : "railroad.snbt.syntax.too_new";
            }

            return L18n.localize(key, L18n.localize("railroad.snbt.syntax." + syntax.name().toLowerCase(Locale.ROOT)),
                syntax.release, version);
        }
    }
}
