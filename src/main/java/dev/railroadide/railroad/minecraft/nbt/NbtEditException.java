package dev.railroadide.railroad.minecraft.nbt;

/**
 * Signals that an edit was refused, leaving the edited tag or document unchanged. The message is shown to the user.
 */
public class NbtEditException extends RuntimeException {
    /**
     * Describes why an edit was refused.
     *
     * @param message localized explanation
     */
    public NbtEditException(String message) {
        super(message);
    }

    /**
     * Describes why an edit was refused and preserves the underlying cause.
     *
     * @param message localized explanation
     * @param cause failure that made the edit impossible
     */
    public NbtEditException(String message, Throwable cause) {
        super(message, cause);
    }
}
