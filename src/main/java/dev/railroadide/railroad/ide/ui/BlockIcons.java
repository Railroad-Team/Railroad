package dev.railroadide.railroad.ide.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.minecraft.region.BiomeColors;
import dev.railroadide.railroad.minecraft.region.GameAssets;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.*;

/**
 * Finds a picture for each block of Minecraft and of the mods in a project. The picture is one texture of the block's
 * model, not a render of the whole model.
 */
public class BlockIcons implements AutoCloseable {
    private static final List<String> ICON_KEYS = List.of(
        "all", "cross", "side", "particle", "bottom", "top", "north", "south", "east", "west");
    private static final List<String> MAP_KEYS = List.of(
        "content", "up", "top", "end", "all", "cross", "side", "plant", "particle");

    private final Map<String, Optional<Image>> icons = new HashMap<>();
    private final Map<String, Optional<Color>> colors = new HashMap<>();
    private final Map<String, BiomeColors> biomes = new HashMap<>();
    private final GameAssets assets;

    /**
     * Opens a client jar, which stays open until {@link #close()} is called.
     *
     * @param jar client jar to read
     * @param folders resource folders of mods, which are searched before the jar
     * @throws IOException if the jar cannot be opened
     */
    public BlockIcons(Path jar, List<Path> folders) throws IOException {
        assets = new GameAssets(jar, folders);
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

            try (InputStream input = assets.open(assetPath("textures", texture, ".png"))) {
                return input == null ? Optional.empty() : Optional.of(new Image(input));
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
     * Finds the color of a block on a map, which is the average color of its top. Grass, leaves and water are tinted
     * like
     * in Minecraft, which depends on the biome for most of them.
     *
     * @param block block ID, such as {@code minecraft:stone}
     * @param biome biome ID, such as {@code minecraft:plains}
     * @return average color, or null if the block has no known texture
     */
    public synchronized @Nullable Color findColor(String block, String biome) {
        Color color = colors.computeIfAbsent(block,
            name -> loadImage(name, MAP_KEYS)
                .map(BlockIcons::average))
            .orElse(null);
        if (color == null)
            return null;

        Color tint = tint(block, biomes.computeIfAbsent(biome, this::loadBiome));
        return Color.color(
            color.getRed() * tint.getRed(),
            color.getGreen() * tint.getGreen(),
            color.getBlue() * tint.getBlue(),
            color.getOpacity());
    }

    private BiomeColors loadBiome(String biome) {
        try {
            return BiomeColors.load(assets, biome);
        } catch (IOException | RuntimeException exception) {
            Railroad.LOGGER.warn("Failed to load the colors of {}", biome, exception);
            return new BiomeColors(Color.WHITE, Color.WHITE, Color.WHITE, Color.WHITE);
        }
    }

    private static Color average(Image image) {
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

        return Color.color(red / pixels, green / pixels, blue / pixels);
    }

    private static Color tint(String block, BiomeColors biome) {
        return switch (block) {
            case "minecraft:grass_block", "minecraft:grass", "minecraft:short_grass", "minecraft:tall_grass",
                "minecraft:fern", "minecraft:potted_fern", "minecraft:large_fern", "minecraft:bush",
                "minecraft:sugar_cane" -> biome.grass();
            case "minecraft:oak_leaves", "minecraft:jungle_leaves", "minecraft:acacia_leaves",
                "minecraft:dark_oak_leaves", "minecraft:mangrove_leaves", "minecraft:vine" -> biome.foliage();
            case "minecraft:leaf_litter" -> biome.dryFoliage();
            case "minecraft:birch_leaves" -> Color.web("#80a755");
            case "minecraft:spruce_leaves" -> Color.web("#619961");
            case "minecraft:lily_pad" -> Color.web("#208030");
            // Stems change color as they grow and redstone with its power. These are grown stems and unpowered
            // redstone.
            case "minecraft:melon_stem", "minecraft:attached_melon_stem", "minecraft:pumpkin_stem",
                "minecraft:attached_pumpkin_stem" -> Color.web("#e0c71c");
            case "minecraft:redstone_wire" -> Color.web("#4c0000");
            case "minecraft:water", "minecraft:bubble_column", "minecraft:water_cauldron" -> biome.water();
            default -> Color.WHITE;
        };
    }

    @Override
    public void close() {
        try {
            assets.close();
        } catch (IOException exception) {
            Railroad.LOGGER.warn("Failed to close the client jar", exception);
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
        return assets.readJson(assetPath(folder, id, ".json"));
    }

    private static String assetPath(String folder, String id, String extension) {
        int colon = id.indexOf(':');
        String namespace = colon < 0 ? "minecraft" : id.substring(0, colon);
        return "assets/" + namespace + "/" + folder + "/" + id.substring(colon + 1) + extension;
    }
}
