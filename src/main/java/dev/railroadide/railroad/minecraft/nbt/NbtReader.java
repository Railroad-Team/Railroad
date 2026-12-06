package dev.railroadide.railroad.minecraft.nbt;

public interface NbtReader {
    boolean readBoolean() throws NbtParseException;

    byte readByte() throws NbtParseException;

    int readUnsignedByte() throws NbtParseException;

    byte readUnsignedByteAsByte() throws NbtParseException;

    short readShort() throws NbtParseException;

    int readUnsignedShort() throws NbtParseException;

    short readUnsignedShortAsShort() throws NbtParseException;

    char readChar() throws NbtParseException;

    int readInt() throws NbtParseException;

    long readLong() throws NbtParseException;

    float readFloat() throws NbtParseException;

    double readDouble() throws NbtParseException;

    String readString() throws NbtParseException;

    void enterNested() throws NbtParseException;

    void exitNested() throws NbtParseException;

    int readLength(int bytesPerElement) throws NbtParseException;
}
