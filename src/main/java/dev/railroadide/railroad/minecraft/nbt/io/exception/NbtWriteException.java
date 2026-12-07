package dev.railroadide.railroad.minecraft.nbt.io.exception;

public class NbtWriteException extends RuntimeException {
    public NbtWriteException(String message) {
        super(message);
    }

    public NbtWriteException(String message, Throwable cause) {
        super(message, cause);
    }
}
