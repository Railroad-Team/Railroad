package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import dev.railroadide.railroad.minecraft.region.Heightmap;
import dev.railroadide.railroad.minecraft.region.SectionBlocks;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Explains the parts of a chunk's NBT that are hard to read: section heights, block entity positions, the blocks in a
 * palette and packed heightmaps.
 */
public class ChunkAnnotator implements NbtAnnotator {
    private final @Nullable BlockIcons icons;

    /**
     * Creates an annotator for chunks.
     *
     * @param icons icons to show beside palette entries, or null to show only their names
     */
    public ChunkAnnotator(@Nullable BlockIcons icons) {
        this.icons = icons;
    }

    @Override
    public @Nullable Node annotate(List<String> path, NbtTag tag) {
        if (path.size() == 2 && path.getFirst().equals("Heightmaps") && tag instanceof LongArrayTag(long[] longs))
            return renderHeightmap(longs);

        if (!(tag instanceof CompoundTag compound))
            return null;

        String text = null;
        Image icon = null;
        if (path.size() == 2 && path.getFirst().equals("sections")) {
            text = describeSection(compound);
        }

        if (path.size() == 2 && path.getFirst().equals("block_entities")) {
            text = describeBlockEntity(compound);
        }

        if (path.size() == 5 && path.getFirst().equals("sections") && path.get(3).equals("palette")) {
            text = describePalette(compound);
            icon = text == null || icons == null ? null : icons.findIcon(text);
        }

        if (text == null)
            return null;

        Node label = NbtTag.defaultRender(text, "nbt-annotation");
        if (icon == null)
            return label;

        var note = new HBox(4, createView(icon, 16), label);
        note.setAlignment(Pos.CENTER_LEFT);
        return note;
    }

    private @Nullable Node renderHeightmap(long[] longs) {
        int[] heights = Heightmap.unpack(longs);
        if (heights == null)
            return null;

        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int height : heights) {
            if (height < lowest) {
                lowest = height;
            }

            if (height > highest) {
                highest = height;
            }
        }

        var image = new WritableImage(SectionBlocks.SIZE, SectionBlocks.SIZE);
        for (int x = 0; x < SectionBlocks.SIZE; x++) {
            for (int z = 0; z < SectionBlocks.SIZE; z++) {
                int height = heights[x + z * SectionBlocks.SIZE];
                double brightness = highest == lowest ? 0.5 : (double) (height - lowest) / (highest - lowest);
                image.getPixelWriter().setColor(x, z, Color.gray(brightness));
            }
        }

        ImageView view = createView(image, 16);
        var tooltip = new Tooltip(L18n.localize("railroad.region.viewer.heightmap", lowest, highest));
        tooltip.setGraphic(createView(image, 192));
        tooltip.setContentDisplay(ContentDisplay.TOP);
        tooltip.setShowDelay(Duration.millis(200));
        Tooltip.install(view, tooltip);
        return view;
    }

    private static ImageView createView(Image image, int size) {
        var view = new ImageView(image);
        view.setFitWidth(size);
        view.setFitHeight(size);
        view.setSmooth(false);
        view.setViewport(new Rectangle2D(0, 0, image.getWidth(), image.getWidth()));
        return view;
    }

    private static @Nullable String describeSection(CompoundTag section) {
        if (!(section.entries().get("Y") instanceof ByteTag(byte value)))
            return null;

        int bottom = value * SectionBlocks.SIZE;
        return L18n.localize("railroad.region.viewer.section", bottom, bottom + SectionBlocks.SIZE - 1);
    }

    private static @Nullable String describeBlockEntity(CompoundTag blockEntity) {
        if (!(blockEntity.entries().get("id") instanceof StringTag(String value))
            || !(blockEntity.entries().get("x") instanceof IntTag(int x))
            || !(blockEntity.entries().get("y") instanceof IntTag(int y))
            || !(blockEntity.entries().get("z") instanceof IntTag(int z)))
            return null;

        return L18n.localize("railroad.region.viewer.block_entity", value, x, y, z);
    }

    private @Nullable String describePalette(CompoundTag palette) {
        if (!(palette.entries().get("Name") instanceof StringTag(String name)))
            return null;

        return name;
    }
}
