package dev.railroadide.railroad.minecraft.nbt.snbt;

import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;

/**
 * Reports invalid SNBT text together with where in the text the problem was found.
 */
public class SnbtParseException extends NbtParseException {
    private final String reason;
    private final int offset;

    /**
     * Creates an exception for a problem at a position in the parsed text.
     *
     * @param reason what is wrong, without the position
     * @param offset zero-based character offset of the problem
     * @param line one-based line of the problem
     * @param column one-based column of the problem
     */
    public SnbtParseException(String reason, int offset, int line, int column) {
        super(reason + " at line " + line + ", column " + column);
        this.reason = reason;
        this.offset = offset;
    }

    /**
     * Returns what is wrong, without the position that {@link #getMessage()} includes.
     *
     * @return the problem description
     */
    public String reason() {
        return reason;
    }

    /**
     * Returns the zero-based character offset of the problem in the parsed text.
     *
     * @return the offset, which equals the text length for problems at the end of input
     */
    public int offset() {
        return offset;
    }
}
