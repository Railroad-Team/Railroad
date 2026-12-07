package dev.railroadide.railroad.minecraft.nbt.io;

import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtWriteException;

/**
 * Sequential output of binary NBT payloads, in the encoding that {@link NbtReader} reads.
 */
public interface NbtWriter {
    /**
     * Writes a boolean as one byte.
     *
     * @param value value to write, encoded as one for true and zero for false
     * @throws NbtWriteException if the value cannot be written
     */
    void writeBoolean(boolean value) throws NbtWriteException;

    /**
     * Writes a signed byte.
     *
     * @param value 8-bit signed value
     * @throws NbtWriteException if the value cannot be written
     */
    void writeByte(byte value) throws NbtWriteException;

    /**
     * Writes an unsigned byte.
     *
     * @param value value from 0 to 255, of which only the low eight bits are written
     * @throws NbtWriteException if the value cannot be written
     */
    void writeUnsignedByte(int value) throws NbtWriteException;

    /**
     * Writes an unsigned byte held in a signed Java byte.
     *
     * @param value the eight bits to write, with values above 127 represented as negative numbers
     * @throws NbtWriteException if the value cannot be written
     */
    void writeUnsignedByteAsByte(byte value) throws NbtWriteException;

    /**
     * Writes a big-endian signed short.
     *
     * @param value 16-bit signed value
     * @throws NbtWriteException if the value cannot be written
     */
    void writeShort(short value) throws NbtWriteException;

    /**
     * Writes a big-endian unsigned short.
     *
     * @param value value from 0 to 65535, of which only the low sixteen bits are written
     * @throws NbtWriteException if the value cannot be written
     */
    void writeUnsignedShort(int value) throws NbtWriteException;

    /**
     * Writes a big-endian unsigned short held in a signed Java short.
     *
     * @param value the sixteen bits to write, with values above 32767 represented as negative numbers
     * @throws NbtWriteException if the value cannot be written
     */
    void writeUnsignedShortAsShort(short value) throws NbtWriteException;

    /**
     * Writes a big-endian UTF-16 code unit.
     *
     * @param value code unit to write
     * @throws NbtWriteException if the value cannot be written
     */
    void writeChar(char value) throws NbtWriteException;

    /**
     * Writes a big-endian signed integer.
     *
     * @param value 32-bit signed value
     * @throws NbtWriteException if the value cannot be written
     */
    void writeInt(int value) throws NbtWriteException;

    /**
     * Writes a big-endian signed long.
     *
     * @param value 64-bit signed value
     * @throws NbtWriteException if the value cannot be written
     */
    void writeLong(long value) throws NbtWriteException;

    /**
     * Writes a big-endian IEEE 754 float, keeping the exact bits of NaN values.
     *
     * @param value 32-bit floating-point value
     * @throws NbtWriteException if the value cannot be written
     */
    void writeFloat(float value) throws NbtWriteException;

    /**
     * Writes a big-endian IEEE 754 double, keeping the exact bits of NaN values.
     *
     * @param value 64-bit floating-point value
     * @throws NbtWriteException if the value cannot be written
     */
    void writeDouble(double value) throws NbtWriteException;

    /**
     * Writes a string in modified UTF-8, preceded by its encoded length as an unsigned short.
     *
     * @param value string to write
     * @throws NbtWriteException if the string is longer than 65535 encoded bytes or cannot be written
     */
    void writeString(String value) throws NbtWriteException;
}
