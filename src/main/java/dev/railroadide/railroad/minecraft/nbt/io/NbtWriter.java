package dev.railroadide.railroad.minecraft.nbt.io;

import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtWriteException;

public interface NbtWriter {
    void writeBoolean(boolean value) throws NbtWriteException;

    void writeByte(byte value) throws NbtWriteException;

    void writeUnsignedByte(int value) throws NbtWriteException;

    void writeUnsignedByteAsByte(byte value) throws NbtWriteException;

    void writeShort(short value) throws NbtWriteException;

    void writeUnsignedShort(int value) throws NbtWriteException;

    void writeUnsignedShortAsShort(short value) throws NbtWriteException;

    void writeChar(char value) throws NbtWriteException;

    void writeInt(int value) throws NbtWriteException;

    void writeLong(long value) throws NbtWriteException;

    void writeFloat(float value) throws NbtWriteException;

    void writeDouble(double value) throws NbtWriteException;

    void writeString(String value) throws NbtWriteException;
}
