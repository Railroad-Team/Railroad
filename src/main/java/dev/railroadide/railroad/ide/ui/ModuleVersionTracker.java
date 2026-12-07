package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtTargetVersion;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.plugin.spi.event.EventListener;
import dev.railroadide.railroad.project.FacetDetectedEvent;
import javafx.application.Platform;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Follows the Minecraft version of the module that contains an open file. Versions are loaded on a background thread.
 * Use it on the JavaFX thread.
 */
public final class ModuleVersionTracker implements AutoCloseable {
    private final Project project;
    private final Runnable onLoaded;
    private final EventListener<FacetDetectedEvent> facetListener;
    private Path file;
    private int latestLoad;
    private boolean closed;
    private @Nullable String version;

    /**
     * Starts loading the version and following its changes.
     *
     * @param project project containing the file
     * @param file open file
     * @param onLoaded called on the JavaFX thread each time the version has been loaded
     */
    public ModuleVersionTracker(Project project, Path file, Runnable onLoaded) {
        this.project = Objects.requireNonNull(project, "project");
        this.file = Objects.requireNonNull(file, "file");
        this.onLoaded = Objects.requireNonNull(onLoaded, "onLoaded");
        facetListener = event -> {
            if (event.project() == project) {
                Platform.runLater(this::load);
            }
        };

        Railroad.EVENT_BUS.subscribe(FacetDetectedEvent.class, facetListener);
        load();
    }

    /**
     * Returns the latest loaded version.
     *
     * @return ID of the version, or null if it is unknown or not loaded yet
     */
    public @Nullable String version() {
        return version;
    }

    /**
     * Follows the version at a new location after the file has been moved.
     *
     * @param path new location of the file
     */
    public void rebind(Path path) {
        file = Objects.requireNonNull(path, "path");
        load();
    }

    /**
     * Stops following the version.
     */
    @Override
    public void close() {
        closed = true;
        Railroad.EVENT_BUS.unsubscribe(FacetDetectedEvent.class, facetListener);
    }

    private void load() {
        if (closed)
            return;

        int load = ++latestLoad;
        Path target = file;
        Thread.ofVirtual().name("railroad-module-version").start(() -> {
            String loaded = SnbtTargetVersion.ofModule(project, target).orElse(null);
            Platform.runLater(() -> {
                if (!closed && load == latestLoad) {
                    version = loaded;
                    onLoaded.run();
                }
            });
        });
    }
}
