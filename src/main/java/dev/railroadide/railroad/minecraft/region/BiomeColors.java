package dev.railroadide.railroad.minecraft.region;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;

/**
 * The colors a biome gives to the gray textures of plants and water.
 *
 * @param grass color of grass
 * @param foliage color of most leaves
 * @param dryFoliage color of leaf litter, which is the same as the foliage before Minecraft 1.21.5 added it
 * @param water color of water
 */
public record BiomeColors(Color grass, Color foliage, Color dryFoliage, Color water) {
    /**
     * Reads the colors of a biome. Those it does not set itself are picked from a color map by its temperature and
     * rainfall.
     *
     * @param assets files of the game and its mods
     * @param biome biome ID, such as {@code minecraft:plains}, which is also used for unknown biomes
     * @return colors of the biome
     * @throws IOException if the files cannot be read or are incomplete
     */
    public static BiomeColors load(GameAssets assets, String biome) throws IOException {
        JsonObject json = readBiome(assets, biome);
        if (json == null) {
            json = readBiome(assets, "minecraft:plains"); // a biome from a data pack or another mod
        }

        if (json == null)
            throw new IOException("The plains biome is missing");

        double temperature = Math.clamp(json.get("temperature").getAsDouble(), 0, 1);
        double downfall = Math.clamp(json.get("downfall").getAsDouble(), 0, 1) * temperature;
        JsonObject effects = json.getAsJsonObject("effects");

        Color grass = effects.has("grass_color")
            ? parseColor(effects.get("grass_color"))
            : pickColor(assets, "grass", temperature, downfall);
        Color foliage = effects.has("foliage_color")
            ? parseColor(effects.get("foliage_color"))
            : pickColor(assets, "foliage", temperature, downfall);
        Color dryFoliage = foliage;
        if (effects.has("dry_foliage_color")) {
            dryFoliage = parseColor(effects.get("dry_foliage_color"));
        } else if (hasColorMap(assets, "dry_foliage")) {
            dryFoliage = pickColor(assets, "dry_foliage", temperature, downfall);
        }

        Color water = parseColor(effects.get("water_color"));

        String modifier = effects.has("grass_color_modifier") ? effects.get("grass_color_modifier").getAsString() : "";
        // Minecraft only names the modifier in the biome file. What it does is hardcoded in the game.
        grass = switch (modifier) {
            case "swamp" -> Color.web("#6a7039");
            case "dark_forest" -> grass.interpolate(Color.web("#28340a"), 0.5);
            default -> grass;
        };

        return new BiomeColors(grass, foliage, dryFoliage, water);
    }

    private static boolean hasColorMap(GameAssets assets, String name) throws IOException {
        try (InputStream input = openColorMap(assets, name)) {
            return input != null;
        }
    }

    private static @Nullable InputStream openColorMap(GameAssets assets, String name) throws IOException {
        return assets.open("assets/minecraft/textures/colormap/" + name + ".png");
    }

    private static Color pickColor(GameAssets assets, String name, double temperature, double downfall)
        throws IOException {
        try (InputStream input = openColorMap(assets, name)) {
            if (input == null)
                throw new IOException("The " + name + " colors are missing");

            int x = (int) ((1 - temperature) * 255);
            int y = (int) ((1 - downfall) * 255);
            return new Image(input).getPixelReader().getColor(x, y);
        }
    }

    // older versions store colours as numbers, newer ones as "#3f76e4"

    private static Color parseColor(JsonElement color) {
        return color.getAsJsonPrimitive().isNumber()
            ? Color.web("#%06x".formatted(color.getAsInt()))
            : Color.web(color.getAsString());
    }

    private static @Nullable JsonObject readBiome(GameAssets assets, String biome) throws IOException {
        return assets.readJson("data/" + biome.replace(":", "/worldgen/biome/") + ".json");
    }
}
