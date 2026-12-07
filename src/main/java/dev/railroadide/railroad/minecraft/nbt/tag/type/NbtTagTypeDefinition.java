package dev.railroadide.railroad.minecraft.nbt.tag.type;

import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.minecraft.nbt.NbtValueEditor;
import dev.railroadide.railroad.minecraft.nbt.io.NbtReader;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import org.jspecify.annotations.Nullable;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Describes how a binary tag type is identified, decoded, presented, and edited.
 *
 * @param <T> tag type produced by the reader
 * @param id type ID encoded in binary NBT
 * @param clazz Java class representing the tag
 * @param name display name for the tag type, or a translation key for it
 * @param readerFunction decodes a tag from a reader positioned at the start of its payload
 * @param display whether this tag type is marked for display
 * @param editor creates an editor for a tag's value, or {@code null} if the value cannot be edited directly
 * @param defaultValueSupplier creates the tag added to a document for this type, or {@code null} if users cannot add it
 */
public record NbtTagTypeDefinition<T extends NbtTag>(
    byte id,
    Class<? extends T> clazz,
    String name,
    Function<NbtReader, T> readerFunction,
    boolean display,
    @Nullable Function<T, NbtValueEditor<T>> editor,
    @Nullable Supplier<T> defaultValueSupplier
) {
    /**
     * Creates a tag definition marked for display.
     *
     * @param id type ID encoded in binary NBT
     * @param clazz Java class representing the tag
     * @param name display name for the tag type, or a translation key for it
     * @param readerFunction decodes a tag from a reader positioned at the start of its payload
     */
    public NbtTagTypeDefinition(byte id, Class<? extends T> clazz, String name, Function<NbtReader, T> readerFunction) {
        this(id, clazz, name, readerFunction, true, null, null);
    }

    /**
     * Creates an editor for the value of a tag of this type.
     *
     * @param tag edited tag
     * @return a new editor, or {@code null} if the value cannot be edited directly
     * @throws ClassCastException if the tag has another type
     */
    public @Nullable NbtValueEditor<T> createEditor(NbtTag tag) {
        return editor == null ? null : editor.apply(clazz.cast(tag));
    }

    /**
     * Returns the name shown to the user, translated when {@link #name()} is a known translation key.
     *
     * @return name of the tag type in the current language
     */
    public String displayName() {
        return L18n.hasTranslation(name) ? L18n.localize(name) : name;
    }
}
