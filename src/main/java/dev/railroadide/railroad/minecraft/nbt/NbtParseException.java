package dev.railroadide.railroad.minecraft.nbt;

public class NbtParseException extends RuntimeException {
    public NbtParseException(String message) {
        super(message);
    }

    public NbtParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
