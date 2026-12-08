package dev.railroadide.railroad.ide.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.railroadide.railroad.Railroad;
import javafx.scene.image.Image;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Finds a picture for each block in a Minecraft client jar. The picture is one texture of the block's model, not a
 * render of the whole model.
 */
public class BlockIcons implements AutoCloseable {
    private final Map<String, Optional<Image>> icons = new HashMap<>();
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
    public @Nullable Image findIcon(String block) {
        return icons.computeIfAbsent(block, this::loadIcon).orElse(null);
    }

    private Optional<Image> loadIcon(String block) {
        try {
            String texture = findTexture(block);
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
     * @return texture ID, such as {@code minecraft:block/stone}, or null if the block has no known texture
     * @throws IOException if the jar cannot be read
     */
    public @Nullable String findTexture(String block) throws IOException {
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

        String[] bestKeys = {"all", "cross", "side", "particle", "bottom", "top", "north", "south", "east", "west"};

        for (String key : bestKeys) {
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
