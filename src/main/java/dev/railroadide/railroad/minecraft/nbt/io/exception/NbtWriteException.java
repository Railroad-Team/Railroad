package dev.railroadide.railroad.minecraft.nbt.io.exception;

/**
 * Signals a failure to encode binary NBT.
 */
public class NbtWriteException extends RuntimeException {
    /**
     * Describes a writing failure.
     *
     * @param message description of the value or state that cannot be written
     */
    public NbtWriteException(String message) {
        super(message);
    }

    /**
     * Describes a writing failure and preserves its underlying cause.
     *
     * @param message context for the failure
     * @param cause exception encountered while writing the output
     */
    public NbtWriteException(String message, Throwable cause) {
        super(message, cause);
    }
}
