package dev.railroadide.railroad.minecraft.nbt.snbt;

import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagType;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeDefinition;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeRegistry;
import dev.railroadide.railroad.settings.Settings;
import org.jspecify.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses the string representation of Named Binary Tag (SNBT) values.
 */
public final class SnbtParser {
    private static final String DIGITS = "[0-9](?:[0-9_]*[0-9])?";
    private static final Pattern INTEGER = Pattern.compile("(?<sign>[-+]?)(?:"
        + "0x(?<hex>[0-9a-f](?:[0-9a-f_]*[0-9a-f])?)"
        + "|0b(?<binary>[01](?:[01_]*[01])?)"
        + "|(?<decimal>0|[1-9](?:[0-9_]*[0-9])?))"
        + "(?:(?<signedness>[su])?(?<type>[bsil]))?", Pattern.CASE_INSENSITIVE);
    private static final Pattern DECIMAL = Pattern
        .compile("(?![-+]?[0-9_]+$)[-+]?(?:" + DIGITS + "(?:[.](?:" + DIGITS + ")?)?"
            + "|[.]" + DIGITS + ")(?:e[-+]?" + DIGITS + ")?(?<type>[fd])?", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHARACTER_NAME = Pattern.compile("[-a-zA-Z0-9 ]+");
    private static final Pattern NON_FINITE = Pattern.compile("[-+]?(?:NaN|Infinity)[fFdD]");

    private final String text;
    private final @Nullable String version;
    private final Consumer<SnbtSyntax.Use> syntaxUses;
    private boolean inOperation;
    private int position;
    private int depth;

    private SnbtParser(String text, @Nullable String version, Consumer<SnbtSyntax.Use> syntaxUses) {
        this.text = text;
        this.version = version;
        this.syntaxUses = syntaxUses;
    }

    /**
     * Parses one complete SNBT value, allowing surrounding whitespace and the syntax of every Minecraft version.
     *
     * @param text SNBT source text
     * @return the root tag represented by the text
     * @throws NbtParseException if the input is malformed or exceeds the configured nesting limit
     */
    public static NbtTag parse(String text) throws NbtParseException {
        return parse(text, (String) null);
    }

    /**
     * Parses one complete SNBT value, reading as text the numbers that a version of Minecraft does not recognise. Other
     * syntax that the version cannot read is still accepted.
     *
     * @param text SNBT source text
     * @param version ID of the Minecraft version, or null to recognise every form of number
     * @return the root tag represented by the text
     * @throws NbtParseException if the input is malformed or exceeds the configured nesting limit
     */
    public static NbtTag parse(String text, @Nullable String version) throws NbtParseException {
        return new SnbtParser(text, version, _ -> {
        }).readRoot();
    }

    /**
     * Parses one complete SNBT value and reports the syntax in it that only some Minecraft versions can read.
     *
     * @param text SNBT source text
     * @param syntaxUses receives each use of version-dependent syntax, up to the first error if there is one
     * @return the root tag represented by the text
     * @throws NbtParseException if the input is malformed or exceeds the configured nesting limit
     */
    public static NbtTag parse(String text, Consumer<SnbtSyntax.Use> syntaxUses) throws NbtParseException {
        return new SnbtParser(text, null, syntaxUses).readRoot();
    }

    /**
     * Returns whether a bare token is read as a number, whether or not the value fits its type.
     *
     * @param token an unquoted SNBT token
     * @return true if the token has the form of a byte, short, int, long, float or double
     */
    public static boolean isNumber(String token) {
        return INTEGER.matcher(token).matches() || DECIMAL.matcher(token).matches()
            || NON_FINITE.matcher(token).matches();
    }

    private NbtTag readRoot() {
        NbtTag tag = readValue();
        skipWhitespace();
        if (!isAtEnd())
            throw error("Unexpected characters after the end of the SNBT data", position);

        return tag;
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
            while (!tryConsume('}')) {
                skipWhitespace();
                int keyStart = position;
                String key = readKey();
                if (entries.containsKey(key))
                    throw error("Duplicate key '" + key + "' in compound tag", keyStart);

                expect(':');
                entries.put(key, readValue());
                expectSeparatorBefore('}');
            }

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
            case 'B' -> {
                List<Long> elements = readArrayElements('b', "a byte such as 1b");
                byte[] values = new byte[elements.size()];
                for (int index = 0; index < values.length; index++) {
                    values[index] = elements.get(index).byteValue();
                }

                yield new ByteArrayTag(values);
            }

            case 'I' -> new IntArrayTag(readArrayElements('i', "an integer such as 1").stream()
                .mapToInt(Long::intValue).toArray());
            case 'L' -> new LongArrayTag(readArrayElements('l', "a long such as 1L").stream()
                .mapToLong(Long::longValue).toArray());
            default -> readList();
        };
    }

    private List<Long> readArrayElements(char arrayType, String description) {
        position += 3; // Skip '[X;'
        List<Long> elements = new ArrayList<>();
        while (!tryConsume(']')) {
            skipWhitespace();
            int start = position;
            String token = readBareToken();
            IntegerLiteral literal = IntegerLiteral.parse(token);
            if (literal != null && literal.fits(arrayType)) {
                elements.add(readInteger(literal, literal.typeOr(arrayType), token, start));
                if (literal.syntax() != null) {
                    report(literal.syntax(), start);
                } else if (literal.typeOr('i') != arrayType) {
                    report(SnbtSyntax.CONVERTED_ARRAY_ELEMENT, start);
                }
            } else if (arrayType == 'b' && isBoolean(token)) {
                elements.add(token.equalsIgnoreCase("true") ? 1L : 0L);
                report(SnbtSyntax.BOOLEAN_ARRAY_ELEMENT, start);
            } else
                throw error("Expected " + description, start);

            expectSeparatorBefore(']');
        }

        return elements;
    }

    private ListTag readList() {
        enterNested();
        try {
            position++; // Skip '['
            List<NbtTag> entries = new ArrayList<>();
            byte elementType = NbtTagType.END.getId();
            boolean mixed = false;
            while (!tryConsume(']')) {
                skipWhitespace();
                int start = position;
                NbtTag entry = readValue();
                byte entryType = typeId(entry);
                if (entries.isEmpty()) {
                    elementType = entryType;
                } else if (entryType != elementType && !mixed) {
                    mixed = true;
                    report(SnbtSyntax.MIXED_LIST, start);
                }

                entries.add(entry);
                expectSeparatorBefore(']');
            }

            return mixed ? ListTag.mixed(entries) : new ListTag(elementType, entries);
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
            if (current == quote) {
                if (quote == '\'') {
                    report(SnbtSyntax.SINGLE_QUOTES, start);
                }

                return builder.toString();
            }

            if (current != '\\') {
                builder.append(current);
                continue;
            }

            if (isAtEnd())
                break;

            int escapeStart = position - 1;
            char escaped = text.charAt(position++);
            switch (escaped) {
                case '\\', '"', '\'' -> builder.append(escaped);
                case 'b' -> builder.append('\b');
                case 'f' -> builder.append('\f');
                case 'n' -> builder.append('\n');
                case 'r' -> builder.append('\r');
                case 's' -> builder.append(' ');
                case 't' -> builder.append('\t');
                case 'x' -> builder.appendCodePoint(readHexEscape(2));
                case 'u' -> builder.appendCodePoint(readHexEscape(4));
                case 'U' -> builder.appendCodePoint(readHexEscape(8));
                case 'N' -> builder.appendCodePoint(readNamedEscape());
                default -> throw error("Invalid escape sequence: '\\" + escaped + "'", escapeStart);
            }

            if (escaped != '\\' && escaped != quote) {
                report(SnbtSyntax.ESCAPE_SEQUENCE, escapeStart);
            }
        }

        throw error("Unterminated string", start);
    }

    private int readHexEscape(int length) {
        int start = position - 2;
        if (position + length > text.length())
            throw error("Incomplete Unicode escape sequence", start);

        int codePoint = 0;
        for (int index = 0; index < length; index++) {
            char digit = text.charAt(position++);
            if (!HexFormat.isHexDigit(digit))
                throw error("Invalid Unicode escape sequence", start);

            codePoint = codePoint * 16 + HexFormat.fromHexDigit(digit);
        }

        if (!Character.isValidCodePoint(codePoint))
            throw error("Invalid Unicode escape sequence", start);

        return codePoint;
    }

    private int readNamedEscape() {
        int start = position - 2;
        int end = text.indexOf('}', position);
        if (end >= 0 && text.charAt(position) == '{') {
            String name = text.substring(position + 1, end);
            if (CHARACTER_NAME.matcher(name).matches()) {
                try {
                    int codePoint = Character.codePointOf(name);
                    position = end + 1;
                    return codePoint;
                } catch (IllegalArgumentException _) {
                    throw error("Unknown Unicode character name: " + name, start);
                }
            }
        }

        throw error("Expected a Unicode character name such as \\N{Snowman}", start);
    }

    private NbtTag readPrimitive() {
        int start = position;
        String token = readBareToken();
        if (token.isEmpty())
            throw error("Expected a value but found " + describeCurrent(), start);

        NbtTag number = readNumber(token, start);
        if (number != null)
            return number;

        if ("0123456789+-.".indexOf(token.charAt(0)) >= 0) {
            report(SnbtSyntax.NUMBER_LIKE_TEXT, start);
            return new StringTag(token);
        }

        int end = position;
        if (tryConsume('('))
            return readOperation(token, start);

        position = end;
        return isBoolean(token) ? booleanTag(token.equalsIgnoreCase("true")) : new StringTag(token);
    }

    private NbtTag readOperation(String name, int start) {
        enterNested();
        boolean nested = inOperation;
        inOperation = true;
        try {
            List<NbtTag> arguments = new ArrayList<>();
            while (!tryConsume(')')) {
                arguments.add(readValue());
                expectSeparatorBefore(')');
            }

            NbtTag argument = arguments.size() == 1 ? arguments.getFirst() : null;
            NbtTag result = switch (name) {
                case "bool" -> {
                    Number number = numberValue(argument);
                    if (number == null)
                        throw error("Expected one number or boolean in bool()", start);

                    yield booleanTag(number.doubleValue() != 0);
                }

                case "uuid" -> {
                    if (!(argument instanceof StringTag(String uuid)))
                        throw error("Expected one string in uuid()", start);

                    yield uuidTag(uuid, start);
                }

                default -> throw error("Unknown operation: " + name, start);
            };

            report(SnbtSyntax.OPERATION, start);
            return result;
        } finally {
            inOperation = nested;
            exitNested();
        }
    }

    private IntArrayTag uuidTag(String text, int start) {
        try {
            UUID uuid = UUID.fromString(text);
            long most = uuid.getMostSignificantBits();
            long least = uuid.getLeastSignificantBits();
            return new IntArrayTag(new int[]{(int) (most >> 32), (int) most, (int) (least >> 32), (int) least});
        } catch (IllegalArgumentException _) {
            throw error("Invalid UUID: " + text, start);
        }
    }

    private static @Nullable Number numberValue(@Nullable NbtTag tag) {
        return switch (tag) {
            case ByteTag(byte value) -> value;
            case ShortTag(short value) -> value;
            case IntTag(int value) -> value;
            case LongTag(long value) -> value;
            case FloatTag(float value) -> value;
            case DoubleTag(double value) -> value;
            case null, default -> null;
        };
    }

    private static boolean isBoolean(String token) {
        return token.equalsIgnoreCase("true") || token.equalsIgnoreCase("false");
    }

    private static ByteTag booleanTag(boolean value) {
        return new ByteTag((byte) (value ? 1 : 0));
    }

    private @Nullable NbtTag readNumber(String token, int start) {
        if (NON_FINITE.matcher(token).matches()) {
            String value = token.substring(0, token.length() - 1);
            return Character.toLowerCase(token.charAt(token.length() - 1)) == 'f'
                ? new FloatTag(Float.parseFloat(value))
                : new DoubleTag(Double.parseDouble(value));
        }

        IntegerLiteral literal = IntegerLiteral.parse(token);
        if (literal != null) {
            if (isTextInVersion(literal.syntax()))
                return new StringTag(token);

            char type = literal.typeOr('i');
            long value = readInteger(literal, type, token, start);
            reportNumber(literal.syntax(), start);
            return switch (type) {
                case 'b' -> new ByteTag((byte) value);
                case 's' -> new ShortTag((short) value);
                case 'i' -> new IntTag((int) value);
                default -> new LongTag(value);
            };
        }

        Matcher decimal = DECIMAL.matcher(token);
        if (!decimal.matches())
            return null;

        SnbtSyntax syntax = null;
        if (token.contains("_")) {
            syntax = SnbtSyntax.DIGIT_SEPARATOR;
        } else if (decimal.group("type") == null && !token.contains(".")) {
            syntax = SnbtSyntax.BARE_EXPONENT;
        }

        if (isTextInVersion(syntax))
            return new StringTag(token);

        reportNumber(syntax, start);
        String digits = token.replace("_", "");
        if ("f".equalsIgnoreCase(decimal.group("type"))) {
            float value = Float.parseFloat(digits);
            if (Float.isInfinite(value))
                throw error("Float value is out of range: " + token, start);

            return new FloatTag(value);
        }

        double value = Double.parseDouble(digits);
        if (Double.isInfinite(value))
            throw error("Double value is out of range: " + token, start);

        return new DoubleTag(value);
    }

    private long readInteger(IntegerLiteral literal, char type, String token, int start) {
        int bits = switch (type) {
            case 'b' -> Byte.SIZE;
            case 's' -> Short.SIZE;
            case 'i' -> Integer.SIZE;
            default -> Long.SIZE;
        };

        boolean inRange = literal.signed()
            ? literal.value().bitLength() < bits
            : !literal.negative() && literal.value().bitLength() <= bits;
        if (!inRange)
            throw error("Number is out of range: " + token, start);

        return literal.value().longValue();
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

    private boolean isTextInVersion(@Nullable SnbtSyntax syntax) {
        return syntax != null && version != null && !inOperation && !syntax.isReadableBy(version);
    }

    private void reportNumber(@Nullable SnbtSyntax syntax, int start) {
        if (syntax != null) {
            syntaxUses.accept(new SnbtSyntax.Use(syntax, start, position, !inOperation));
        }
    }

    private void report(SnbtSyntax syntax, int start) {
        syntaxUses.accept(new SnbtSyntax.Use(syntax, start, position, false));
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

    /**
     * Consumes the comma after an element. Every version of Minecraft allows one before the closing bracket too.
     */
    private void expectSeparatorBefore(char closing) {
        if (tryConsume(','))
            return;

        if (isAtEnd() || peek() != closing)
            throw error("Expected '" + closing + "'", position);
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

    /**
     * An integer as written. Decimal numbers are signed and other numbers unsigned, unless their suffix says otherwise.
     *
     * @param value the written value, which may be out of range
     * @param negative whether the number has a minus sign
     * @param signed whether the number has the range of a signed type
     * @param type lowercase type suffix, or null if there is none
     * @param syntax version-dependent syntax of the number itself, or null if every version can read it
     */
    private record IntegerLiteral(
        BigInteger value,
        boolean negative,
        boolean signed,
        @Nullable Character type,
        @Nullable SnbtSyntax syntax
    ) {
        private static final String TYPES = "bsil";

        private static @Nullable IntegerLiteral parse(String token) {
            Matcher matcher = INTEGER.matcher(token);
            if (!matcher.matches())
                return null;

            SnbtSyntax syntax = null;
            int radix = 10;
            String digits = matcher.group("decimal");
            if (matcher.group("hex") != null) {
                syntax = SnbtSyntax.HEXADECIMAL_NUMBER;
                radix = 16;
                digits = matcher.group("hex");
            } else if (matcher.group("binary") != null) {
                syntax = SnbtSyntax.BINARY_NUMBER;
                radix = 2;
                digits = matcher.group("binary");
            } else if (digits.contains("_")) {
                syntax = SnbtSyntax.DIGIT_SEPARATOR;
            }

            String signedness = matcher.group("signedness");
            String type = matcher.group("type");
            if (syntax == null && (signedness != null || "i".equalsIgnoreCase(type))) {
                syntax = SnbtSyntax.INTEGER_SUFFIX;
            }

            boolean negative = matcher.group("sign").equals("-");
            var value = new BigInteger(digits.replace("_", ""), radix);
            return new IntegerLiteral(negative ? value.negate() : value, negative,
                signedness == null ? radix == 10 : signedness.equalsIgnoreCase("s"),
                type == null ? null : Character.toLowerCase(type.charAt(0)), syntax);
        }

        private char typeOr(char defaultType) {
            return type == null ? defaultType : type;
        }

        private boolean fits(char arrayType) {
            if (type == null || type == arrayType)
                return true;

            return arrayType != 'b' && TYPES.indexOf(type) < TYPES.indexOf(arrayType);
        }
    }
}
