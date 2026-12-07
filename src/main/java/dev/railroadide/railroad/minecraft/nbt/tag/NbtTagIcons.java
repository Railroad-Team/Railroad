package dev.railroadide.railroad.minecraft.nbt.tag;

import dev.railroadide.railroad.AppResources;
import javafx.scene.image.Image;
import org.jetbrains.annotations.ApiStatus;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads each built-in tag icon once and shares it between every tree cell that shows it.
 */
@ApiStatus.Internal
public final class NbtTagIcons {
    private static final Map<String, Image> ICONS = new ConcurrentHashMap<>();

    private NbtTagIcons() {
    }

    /**
     * Returns the shared image for a built-in tag icon, loading it on first use.
     *
     * @param fileName icon file name in Railroad's {@code images/nbt} resources
     * @return the shared icon image
     */
    public static Image get(String fileName) {
        return ICONS.computeIfAbsent(fileName,
            name -> new Image(AppResources.getResource("images/nbt/" + name).toExternalForm()));
    }
}
