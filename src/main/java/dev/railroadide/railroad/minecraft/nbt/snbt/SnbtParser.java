package dev.railroadide.railroad.minecraft.nbt.snbt;

import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagType;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeDefinition;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeRegistry;
import dev.railroadide.railroad.settings.Settings;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Parses the string representation of Named Binary Tag (SNBT) values.
 */
public final class SnbtParser {
    private static final Pattern BYTE = integer("b");
    private static final Pattern SHORT = integer("s");
    private static final Pattern LONG = integer("l");
    private static final Pattern INT = integer("");
    private static final Pattern FLOAT = decimal("[.]?", "f");
    private static final Pattern DOUBLE = decimal("[.]?", "d");
    private static final Pattern DOUBLE_WITHOUT_SUFFIX = decimal("[.]", "");
    private static final Pattern NON_FINITE = Pattern.compile("[-+]?(?:NaN|Infinity)[fFdD]");

    private final String text;
    private int position;
    private int depth;

    /**
     * Initializes a parser at the beginning of the supplied text.
     *
     * @param text SNBT source text
     */
    public SnbtParser(String text) {
        this.text = text;
        this.position = 0;
        this.depth = 0;
    }

    /**
     * Parses one complete SNBT value, allowing surrounding whitespace.
     *
     * @param text SNBT source text
     * @return the root tag represented by the text
     * @throws NbtParseException if the input is malformed or exceeds the configured nesting limit
     */
    public static NbtTag parse(String text) throws NbtParseException {
        var parser = new SnbtParser(text);
        NbtTag tag = parser.readValue();
        parser.skipWhitespace();
        if (!parser.isAtEnd())
            throw parser.error("Unexpected characters after the end of the SNBT data", parser.position);

        return tag;
    }

    /**
     * Returns whether a bare token is read as a number, whether or not the value fits its type.
     *
     * @param token an unquoted SNBT token
     * @return true if the token has the form of a byte, short, int, long, float or double
     */
    public static boolean isNumber(String token) {
        return BYTE.matcher(token).matches() || SHORT.matcher(token).matches() || INT.matcher(token).matches()
            || LONG.matcher(token).matches() || FLOAT.matcher(token).matches() || DOUBLE.matcher(token).matches()
            || DOUBLE_WITHOUT_SUFFIX.matcher(token).matches() || NON_FINITE.matcher(token).matches();
    }

    private NbtTag readValue() {
        skipWhitespace();
        return switch (peek()) {
            case '{' -> readCompound();
            case '[' -> readListOrArray();
            case '"', '\'' -> new StringTag(readQuotedString());
            default -> readPrimitive();
        };
    }

    private CompoundTag readCompound() {
        enterNested();
        try {
            position++; // Skip '{'
            Map<String, NbtTag> entries = new LinkedHashMap<>();
            if (tryConsume('}'))
                return new CompoundTag(entries);

            do {
                skipWhitespace();
                int keyStart = position;
                String key = readKey();
                if (entries.containsKey(key))
                    throw error("Duplicate key '" + key + "' in compound tag", keyStart);

                expect(':');
                entries.put(key, readValue());
            } while (tryConsume(','));

            expect('}');
            return new CompoundTag(entries);
        } finally {
            exitNested();
        }
    }

    private String readKey() {
        char current = peek();
        if (current == '"' || current == '\'')
            return readQuotedString();

        String key = readBareToken();
        if (key.isEmpty())
            throw error("Expected a key but found " + describeCurrent(), position);

        return key;
    }

    private NbtTag readListOrArray() {
        boolean typed = position + 2 < text.length() && text.charAt(position + 2) == ';';
        char type = typed ? text.charAt(position + 1) : '\0';
        return switch (type) {
            case 'B' -> readByteArray();
            case 'I' -> new IntArrayTag(readArrayElements(IntTag.class, "an integer such as 1")
                .stream()
                .mapToInt(IntTag::value)
                .toArray());
            case 'L' -> new LongArrayTag(readArrayElements(LongTag.class, "a long such as 1L")
                .stream()
                .mapToLong(LongTag::value)
                .toArray());
            default -> readList();
        };
    }

    private ByteArrayTag readByteArray() {
        List<ByteTag> elements = readArrayElements(ByteTag.class, "a byte such as 1b");
        byte[] values = new byte[elements.size()];
        for (int index = 0; index < values.length; index++) {
            values[index] = elements.get(index).value();
        }

        return new ByteArrayTag(values);
    }

    private <T extends NbtTag> List<T> readArrayElements(Class<T> type, String description) {
        position += 3; // Skip '[X;'
        List<T> elements = new ArrayList<>();
        if (tryConsume(']'))
            return elements;

        do {
            skipWhitespace();
            int start = position;
            NbtTag element = readValue();
            if (!type.isInstance(element))
                throw error("Expected " + description, start);

            elements.add(type.cast(element));
        } while (tryConsume(','));

        expect(']');
        return elements;
    }

    private ListTag readList() {
        enterNested();
        try {
            position++; // Skip '['
            List<NbtTag> entries = new ArrayList<>();
            if (tryConsume(']'))
                return new ListTag(NbtTagType.END.getId(), entries);

            byte elementType = NbtTagType.END.getId();
            do {
                skipWhitespace();
                int start = position;
                NbtTag entry = readValue();
                byte entryType = typeId(entry);
                if (entries.isEmpty()) {
                    elementType = entryType;
                } else if (entryType != elementType)
                    throw error("List elements must be of the same type", start);

                entries.add(entry);
            } while (tryConsume(','));

            expect(']');
            return new ListTag(elementType, entries);
        } finally {
            exitNested();
        }
    }

    private String readQuotedString() {
        int start = position;
        char quote = text.charAt(position++);
        var builder = new StringBuilder();
        while (!isAtEnd()) {
            char current = text.charAt(position++);
            if (current == quote)
                return builder.toString();

            if (current != '\\') {
                builder.append(current);
                continue;
            }

            if (isAtEnd())
                break;

            char escaped = text.charAt(position++);
            switch (escaped) {
                case '\\', '"', '\'' -> builder.append(escaped);
                case 'b' -> builder.append('\b');
                case 'f' -> builder.append('\f');
                case 'n' -> builder.append('\n');
                case 'r' -> builder.append('\r');
                case 't' -> builder.append('\t');
                case 'u' -> builder.append(readUnicodeEscape());
                default -> throw error("Invalid escape sequence: '\\" + escaped + "'", position - 2);
            }
        }

        throw error("Unterminated string", start);
    }

    private char readUnicodeEscape() {
        int start = position - 2; // before the '\\u'
        if (position + 4 > text.length())
            throw error("Incomplete Unicode escape sequence", start);

        int value = 0;
        for (int index = 0; index < 4; index++) {
            int digit = Character.digit(text.charAt(position + index), 16);
            if (digit < 0)
                throw error("Invalid Unicode escape sequence", start);

            value = value * 16 + digit;
        }

        position += 4;
        return (char) value;
    }

    private NbtTag readPrimitive() {
        int start = position;
        String token = readBareToken();
        if (token.isEmpty())
            throw error("Expected a value but found " + describeCurrent(), start);

        NbtTag number = readNumber(token, start);
        if (number != null)
            return number;

        if (token.equalsIgnoreCase("true"))
            return new ByteTag((byte) 1);

        if (token.equalsIgnoreCase("false"))
            return new ByteTag((byte) 0);

        return new StringTag(token);
    }

    private NbtTag readNumber(String token, int start) {
        if (NON_FINITE.matcher(token).matches()) {
            String value = token.substring(0, token.length() - 1);
            return Character.toLowerCase(token.charAt(token.length() - 1)) == 'f'
                ? new FloatTag(Float.parseFloat(value))
                : new DoubleTag(Double.parseDouble(value));
        }

        try {
            if (BYTE.matcher(token).matches())
                return new ByteTag(Byte.parseByte(token.substring(0, token.length() - 1)));

            if (SHORT.matcher(token).matches())
                return new ShortTag(Short.parseShort(token.substring(0, token.length() - 1)));

            if (INT.matcher(token).matches())
                return new IntTag(Integer.parseInt(token));

            if (LONG.matcher(token).matches())
                return new LongTag(Long.parseLong(token.substring(0, token.length() - 1)));

            if (FLOAT.matcher(token).matches()) {
                float value = Float.parseFloat(token);
                if (Float.isInfinite(value))
                    throw error("Float value is out of range: " + token, start);

                return new FloatTag(value);
            }

            if (DOUBLE.matcher(token).matches() || DOUBLE_WITHOUT_SUFFIX.matcher(token).matches()) {
                double value = Double.parseDouble(token);
                if (Double.isInfinite(value))
                    throw error("Double value is out of range: " + token, start);

                return new DoubleTag(value);
            }
        } catch (NumberFormatException _) {
            throw error("Invalid number format: " + token, start);
        }

        return null;
    }

    private String readBareToken() {
        int start = position;
        while (!isAtEnd() && isBareCharacter(peek())) {
            position++;
        }

        return text.substring(start, position);
    }

    /**
     * Returns whether a character may appear in an unquoted SNBT key or value.
     *
     * @param c the character to check
     * @return true for ASCII letters, digits and {@code _ - . +}
     */
    public static boolean isBareCharacter(char c) {
        return c >= '0' && c <= '9' ||
            c >= 'A' && c <= 'Z' ||
            c >= 'a' && c <= 'z' ||
            c == '_' || c == '-' || c == '.' || c == '+';
    }

    private static byte typeId(NbtTag tag) {
        NbtTagTypeDefinition<?> definition = NbtTagTypeRegistry.findByClass(tag.getClass());
        if (definition == null)
            throw new NbtParseException("No tag type registered for " + tag.getClass().getSimpleName());

        return definition.id();
    }

    private String describeCurrent() {
        return isAtEnd() ? "end of input" : "'" + peek() + "'";
    }

    private void enterNested() {
        int maxDepth = Settings.NBT_MAX_DEPTH.getOrDefaultValue();
        if (++depth > maxDepth)
            throw error("Exceeded maximum NBT depth of " + maxDepth, position);
    }

    private void exitNested() {
        if (depth > 0) {
            depth--;
        } else
            throw error("Cannot exit nested structure when not in a nested structure", position);

    }

    private void skipWhitespace() {
        while (!isAtEnd() && Character.isWhitespace(peek())) {
            position++;
        }
    }

    private void expect(char expected) {
        if (!tryConsume(expected))
            throw error("Expected '" + expected + "'", position);
    }

    private boolean tryConsume(char expected) {
        skipWhitespace();
        if (!isAtEnd() && peek() == expected) {
            position++;
            return true;
        }

        return false;
    }

    private char peek() {
        if (isAtEnd())
            return '\0';

        return text.charAt(position);
    }

    private boolean isAtEnd() {
        return position >= text.length();
    }

    private SnbtParseException error(String message, int offset) {
        int line = 1;
        int column = 1;
        for (int index = 0; index < offset && index < text.length(); index++) {
            if (text.charAt(index) == '\n') {
                line++;
                column = 1;
            } else {
                column++;
            }
        }

        return new SnbtParseException(message, Math.min(offset, text.length()), line, column);
    }

    private static Pattern integer(String suffix) {
        return Pattern.compile("[-+]?(?:0|[1-9][0-9]*)" + suffix, Pattern.CASE_INSENSITIVE);
    }

    private static Pattern decimal(String wholeNumberDot, String suffix) {
        return Pattern.compile(
            "[-+]?(?:[0-9]+" + wholeNumberDot + "|[0-9]*[.][0-9]+)(?:e[-+]?[0-9]+)?" + suffix,
            Pattern.CASE_INSENSITIVE);
    }
}
