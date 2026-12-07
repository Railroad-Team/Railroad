package dev.railroadide.railroad.minecraft.nbt.io.exception;

/**
 * Signals a failure to decode binary NBT or parse its string representation.
 */
public class NbtParseException extends RuntimeException {
    /**
     * Describes a parsing failure.
     *
     * @param message description of the invalid input or parser state
     */
    public NbtParseException(String message) {
        super(message);
    }

    /**
     * Describes a parsing failure and preserves its underlying cause.
     *
     * @param message context for the failure
     * @param cause exception encountered while reading or parsing the input
     */
    public NbtParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
