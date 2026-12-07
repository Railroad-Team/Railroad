package dev.railroadide.railroad.ide.completion;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAccessor;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * Template functions that do not depend on the language or position of an expansion.
 * <p>
 * The functions are {@code date([pattern])}, {@code time([pattern])}, {@code user()}, {@code uuid()},
 * {@code concat(text...)}, {@code upper(text)}, {@code lower(text)}, {@code capitalize(text)},
 * {@code decapitalize(text)}, {@code camelCase(text)} and {@code snakeCase(text)}. Patterns use
 * {@link DateTimeFormatter} syntax; an invalid pattern yields an empty string.
 */
public final class TemplateFunctions {
    private static final Map<String, TemplateFunction> STANDARD = Map.ofEntries(
        Map.entry("date", arguments -> format(LocalDate.now(), arguments, DateTimeFormatter.ISO_LOCAL_DATE)),
        Map.entry("time", arguments -> format(LocalTime.now().truncatedTo(ChronoUnit.SECONDS), arguments,
            DateTimeFormatter.ISO_LOCAL_TIME)),
        Map.entry("user", _ -> System.getProperty("user.name", "")),
        Map.entry("uuid", _ -> UUID.randomUUID().toString()),
        Map.entry("concat", arguments -> String.join("", arguments)),
        Map.entry("upper", text(text -> text.toUpperCase(Locale.ROOT))),
        Map.entry("lower", text(text -> text.toLowerCase(Locale.ROOT))),
        Map.entry("capitalize", text(TemplateFunctions::capitalize)),
        Map.entry("decapitalize", text(TemplateFunctions::decapitalize)),
        Map.entry("camelCase", text(TemplateFunctions::camelCase)),
        Map.entry("snakeCase", text(TemplateFunctions::snakeCase)));

    private TemplateFunctions() {
    }

    /**
     * Returns the language-independent functions.
     *
     * @return functions keyed by name
     */
    public static Map<String, TemplateFunction> standard() {
        return STANDARD;
    }

    /**
     * Upper-cases the first character of a text.
     *
     * @param text text to change
     * @return the text with its first character in upper case
     */
    public static String capitalize(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    /**
     * Lower-cases the first character of a text.
     *
     * @param text text to change
     * @return the text with its first character in lower case
     */
    public static String decapitalize(String text) {
        return text.isEmpty() ? text : Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }

    private static String camelCase(String text) {
        List<String> words = words(text);
        var builder = new StringBuilder();
        for (int index = 0; index < words.size(); index++) {
            String word = words.get(index).toLowerCase(Locale.ROOT);
            builder.append(index == 0 ? word : capitalize(word));
        }

        return builder.toString();
    }

    private static String snakeCase(String text) {
        return String.join("_", words(text)).toLowerCase(Locale.ROOT);
    }

    private static List<String> words(String text) {
        String separated = text.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2");
        return List.of(separated.split("[^A-Za-z0-9]+")).stream().filter(word -> !word.isEmpty()).toList();
    }

    private static TemplateFunction text(UnaryOperator<String> operation) {
        return arguments -> arguments.isEmpty() ? "" : operation.apply(arguments.getFirst());
    }

    private static String format(
        TemporalAccessor value,
        List<String> arguments,
        DateTimeFormatter fallback
    ) {
        if (arguments.isEmpty())
            return fallback.format(value);

        try {
            return DateTimeFormatter.ofPattern(arguments.getFirst()).format(value);
        } catch (IllegalArgumentException | DateTimeException exception) {
            return "";
        }
    }
}
