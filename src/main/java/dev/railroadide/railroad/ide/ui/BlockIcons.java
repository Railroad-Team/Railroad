package dev.railroadide.railroad.ide.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.railroadide.railroad.Railroad;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Finds a picture for each block in a Minecraft client jar. The picture is one texture of the block's model, not a
 * render of the whole model.
 */
public class BlockIcons implements AutoCloseable {
    private static final List<String> ICON_KEYS = List.of(
        "all", "cross", "side", "particle", "bottom", "top", "north", "south", "east", "west");
    private static final List<String> MAP_KEYS = List.of("up", "top", "end", "all", "cross", "side", "particle");

    private final Map<String, Optional<Image>> icons = new HashMap<>();
    private final Map<String, Optional<Color>> colors = new HashMap<>();
    private final ZipFile jar;

    /**
     * Opens a client jar, which stays open until {@link #close()} is called.
     *
     * @param jar client jar to read
     * @throws IOException if the jar cannot be opened
     */
    public BlockIcons(Path jar) throws IOException {
        this.jar = new ZipFile(jar.toFile());
    }

    /**
     * Finds the icon of a block. Results are remembered, including blocks without an icon.
     *
     * @param block block ID, such as {@code minecraft:stone}
     * @return block texture, which is taller than it is wide if it is animated, or null if none could be loaded
     */
    public synchronized @Nullable Image findIcon(String block) {
        return icons.computeIfAbsent(block, name -> loadImage(name, ICON_KEYS))
            .orElse(null);
    }

    private Optional<Image> loadImage(String block, List<String> keys) {
        try {
            String texture = findTexture(block, keys);
            if (texture == null)
                return Optional.empty();

            ZipEntry entry = jar.getEntry(assetPath("textures", texture, ".png"));
            if (entry == null)
                return Optional.empty();

            try (InputStream input = jar.getInputStream(entry)) {
                return Optional.of(new Image(input));
            }
        } catch (IOException | RuntimeException exception) {
            Railroad.LOGGER.warn("Failed to load the icon of {}", block, exception);
            return Optional.empty();
        }
    }

    /**
     * Finds the texture that best represents a block, by following its blockstate to a model and that model's parents.
     *
     * @param block block ID, such as {@code minecraft:stone}
     * @param keys names of the model's textures to choose from, starting with the best one
     * @return texture ID, such as {@code minecraft:block/stone}, or null if the block has no known texture
     * @throws IOException if the jar cannot be read
     */
    public @Nullable String findTexture(String block, List<String> keys) throws IOException {
        JsonObject blockstate = readJson("blockstates", block);
        if (blockstate == null)
            return null;

        Map<String, String> textures = new HashMap<>();
        String model = findModel(blockstate);
        Set<String> visitedModels = new HashSet<>();
        while (model != null && visitedModels.add(model)) {
            JsonObject models = readJson("models", model);
            if (models == null)
                break;

            if (models.has("textures")) {
                for (Map.Entry<String, JsonElement> entry : models.getAsJsonObject("textures").entrySet()) {
                    JsonElement value = entry.getValue();
                    if (value.isJsonObject()) {
                        value = value.getAsJsonObject().get("sprite");
                    }

                    textures.putIfAbsent(entry.getKey(), value.getAsString());
                }
            }

            model = models.has("parent") ? models.get("parent").getAsString() : null;
        }

        for (String key : keys) {
            String texture = textures.get(key);
            Set<String> visitedVariables = new HashSet<>();
            while (texture != null && texture.startsWith("#")) {
                texture = visitedVariables.add(texture) ? textures.get(texture.substring(1)) : null;
            }

            if (texture != null)
                return texture;
        }

        return null;
    }

    /**
     * Finds the color of a block on a map, which is the average color of its top. Blocks that Minecraft tints by biome
     * get a fixed tint. Results are remembered, including blocks without a color.
     *
     * @param block block ID, such as {@code minecraft:stone}
     * @return average color, or null if the block has no known texture
     */
    public synchronized @Nullable Color findColor(String block) {
        return colors.computeIfAbsent(block,
            name -> loadImage(name, MAP_KEYS)
                .map(image -> average(image, tint(name))))
            .orElse(null);
    }

    private static Color average(Image image, Color tint) {
        double red = 0;
        double green = 0;
        double blue = 0;
        int pixels = 0;
        int size = (int) image.getWidth();
        for (int x = 0; x < size; x++) {
            for (int y = 0; y < size; y++) {
                Color pixel = image.getPixelReader().getColor(x, y);
                if (pixel.getOpacity() == 0)
                    continue;

                red += pixel.getRed();
                green += pixel.getGreen();
                blue += pixel.getBlue();
                pixels++;
            }
        }

        if (pixels == 0)
            return Color.TRANSPARENT;

        return Color.color(
            red / pixels * tint.getRed(),
            green / pixels * tint.getGreen(),
            blue / pixels * tint.getBlue());
    }

    private static Color tint(String block) {
        return switch (block) {
            case "minecraft:grass_block", "minecraft:short_grass", "minecraft:tall_grass", "minecraft:fern",
                "minecraft:large_fern", "minecraft:sugar_cane" -> Color.web("#91bd59");
            case "minecraft:oak_leaves", "minecraft:jungle_leaves", "minecraft:acacia_leaves",
                "minecraft:dark_oak_leaves", "minecraft:mangrove_leaves", "minecraft:vine" -> Color.web("#77ab2f");
            case "minecraft:birch_leaves" -> Color.web("#80a755");
            case "minecraft:spruce_leaves" -> Color.web("#619961");
            case "minecraft:lily_pad" -> Color.web("#208030");
            case "minecraft:water", "minecraft:bubble_column" -> Color.web("#3f76e4");
            default -> Color.WHITE;
        };
    }

    @Override
    public void close() {
        try {
            jar.close();
        } catch (IOException exception) {
            Railroad.LOGGER.warn("Failed to close {}", jar.getName(), exception);
        }
    }

    private static String findModel(JsonObject blockstate) {
        JsonElement model = blockstate.has("variants")
            ? blockstate.getAsJsonObject("variants").entrySet().iterator().next().getValue()
            : blockstate.getAsJsonArray("multipart").get(0).getAsJsonObject().get("apply");
        if (model.isJsonArray()) {
            model = model.getAsJsonArray().get(0);
        }

        return model.getAsJsonObject().get("model").getAsString();
    }

    private @Nullable JsonObject readJson(String folder, String id) throws IOException {
        ZipEntry entry = jar.getEntry(assetPath(folder, id, ".json"));
        if (entry == null)
            return null;

        try (var reader = new InputStreamReader(jar.getInputStream(entry), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static String assetPath(String folder, String id, String extension) {
        int colon = id.indexOf(':');
        String namespace = colon < 0 ? "minecraft" : id.substring(0, colon);
        return "assets/" + namespace + "/" + folder + "/" + id.substring(colon + 1) + extension;
    }
}
