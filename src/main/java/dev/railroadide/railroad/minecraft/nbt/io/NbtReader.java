package dev.railroadide.railroad.minecraft.nbt.io;

import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;

/**
 * Sequential access to binary NBT payloads, with checks for collection lengths and nesting depth.
 */
public interface NbtReader {
    /**
     * Reads a boolean encoded in one byte.
     *
     * @return false for zero, true for any other value
     * @throws NbtParseException if the input ends early or cannot be read
     */
    boolean readBoolean() throws NbtParseException;

    /**
     * Reads a signed byte.
     *
     * @return the 8-bit signed value
     * @throws NbtParseException if the input ends early or cannot be read
     */
    byte readByte() throws NbtParseException;

    /**
     * Reads an unsigned byte.
     *
     * @return a value from 0 to 255
     * @throws NbtParseException if the input ends early or cannot be read
     */
    int readUnsignedByte() throws NbtParseException;

    /**
     * Reads an unsigned byte into a signed Java byte.
     *
     * @return the original eight bits, with values above 127 represented as negative numbers
     * @throws NbtParseException if the input ends early or cannot be read
     */
    byte readUnsignedByteAsByte() throws NbtParseException;

    /**
     * Reads a big-endian signed short.
     *
     * @return the 16-bit signed value
     * @throws NbtParseException if the input ends early or cannot be read
     */
    short readShort() throws NbtParseException;

    /**
     * Reads a big-endian unsigned short.
     *
     * @return a value from 0 to 65535
     * @throws NbtParseException if the input ends early or cannot be read
     */
    int readUnsignedShort() throws NbtParseException;

    /**
     * Reads a big-endian unsigned short into a signed Java short.
     *
     * @return the original sixteen bits, with values above 32767 represented as negative numbers
     * @throws NbtParseException if the input ends early or cannot be read
     */
    short readUnsignedShortAsShort() throws NbtParseException;

    /**
     * Reads a big-endian UTF-16 code unit.
     *
     * @return the decoded code unit
     * @throws NbtParseException if the input ends early or cannot be read
     */
    char readChar() throws NbtParseException;

    /**
     * Reads a big-endian signed integer.
     *
     * @return the 32-bit signed value
     * @throws NbtParseException if the input ends early or cannot be read
     */
    int readInt() throws NbtParseException;

    /**
     * Reads a big-endian signed long.
     *
     * @return the 64-bit signed value
     * @throws NbtParseException if the input ends early or cannot be read
     */
    long readLong() throws NbtParseException;

    /**
     * Reads a big-endian single-precision floating-point number.
     *
     * @return the decoded 32-bit floating-point value
     * @throws NbtParseException if the input ends early or cannot be read
     */
    float readFloat() throws NbtParseException;

    /**
     * Reads a big-endian double-precision floating-point number.
     *
     * @return the decoded 64-bit floating-point value
     * @throws NbtParseException if the input ends early or cannot be read
     */
    double readDouble() throws NbtParseException;

    /**
     * Reads a modified UTF-8 string prefixed by its unsigned two-byte length in bytes.
     *
     * @return the decoded string
     * @throws NbtParseException if the string is malformed or cannot be read
     */
    String readString() throws NbtParseException;

    /**
     * Enters a nested structure before reading its contents. Pair each successful entry with {@link #exitNested()}.
     *
     * @throws NbtParseException if entering the structure exceeds the permitted depth
     */
    void enterNested() throws NbtParseException;

    /**
     * Leaves the current nested structure after reading its contents.
     *
     * @throws NbtParseException if there is no open structure
     */
    void exitNested() throws NbtParseException;

    /**
     * Reads a signed 32-bit element count and checks that the remaining input can hold the elements.
     *
     * @param bytesPerElement minimum encoded size of one element in bytes
     * @return the nonnegative element count
     * @throws NbtParseException if the count is negative, exceeds the available data, or cannot be read
     */
    int readLength(int bytesPerElement) throws NbtParseException;
}
