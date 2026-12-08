package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.ide.activity.BackgroundActivities;
import dev.railroadide.railroad.minecraft.nbt.NbtParser;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.region.ClientJar;
import dev.railroadide.railroad.minecraft.region.RegionChunk;
import dev.railroadide.railroad.minecraft.region.RegionFile;
import dev.railroadide.railroad.minecraft.region.WorldVersion;
import dev.railroadide.railroad.ui.RRButton;
import dev.railroadide.railroad.ui.localized.LocalizedLabel;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.text.TextAlignment;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/**
 * Shows the chunks of a Minecraft region file as a grid, and the NBT of the selected chunk beside it. The file and its
 * chunks are read in the background.
 */
public class RegionViewerPane extends BorderPane {
    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");

    private final NbtViewerPane viewer = new NbtViewerPane();
    private final BorderPane chunkPane = new BorderPane(viewer);
    private @Nullable Region selectedSquare;
    private @Nullable RegionChunk selectedChunk;
    private @Nullable BlockIcons icons;
    private boolean closed;

    /**
     * Creates a viewer and starts reading the file. The viewer is blank until the file is read.
     *
     * @param file region file to show
     */
    public RegionViewerPane(Path file) {
        getStyleClass().add("region-viewer");
        Thread.ofVirtual().name("railroad-region-load").start(() -> load(file));
    }

    private void load(Path file) {
        String version = findVersion(file);
        try {
            RegionFile regionFile = RegionFile.parse(Files.readAllBytes(file));
            BlockIcons icons = openIcons(version);
            Platform.runLater(() -> showRegion(regionFile, icons, version));
        } catch (IOException | NbtParseException exception) {
            Railroad.LOGGER.error("Failed to read region file: {}", file, exception);
            Platform.runLater(() -> setCenter(message("railroad.region.viewer.invalid", exception.getMessage())));
        }
    }

    private void showRegion(RegionFile regionFile, @Nullable BlockIcons icons, @Nullable String version) {
        setIcons(icons);
        if (icons == null && version != null) {
            chunkPane.setTop(createDownloadBar(version));
        }

        var splitPane = new SplitPane(createGrid(regionFile), chunkPane);
        splitPane.getStyleClass().add("region-viewer-split");
        splitPane.setDividerPositions(0.4);
        setCenter(splitPane);
    }

    private HBox createDownloadBar(String version) {
        var button = new RRButton("railroad.region.viewer.download", version);
        var bar = new HBox(8, button);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(8));
        button.setOnAction(_ -> {
            bar.setDisable(true);
            Thread.ofVirtual().name("railroad-client-jar").start(() -> download(version, bar, button));
        });

        return bar;
    }

    private void download(String version, HBox bar, RRButton button) {
        try (
            BackgroundActivities.Handle _ = BackgroundActivities.shared().start("railroad.region.viewer.downloading")) {
            var icons = new BlockIcons(ClientJar.download(version));
            Platform.runLater(() -> {
                setIcons(icons);
                chunkPane.setTop(null);
            });
        } catch (IOException | RuntimeException exception) {
            Railroad.LOGGER.error("Failed to download Minecraft {}", version, exception);
            Platform.runLater(() -> {
                bar.getChildren().setAll(button, new LocalizedLabel("railroad.region.viewer.download_failed"));
                bar.setDisable(false);
            });
        }
    }

    private void showChunk(RegionChunk chunk) {
        selectedChunk = chunk;
        Label problem = describeUnsupported(chunk);
        if (problem != null) {
            chunkPane.setCenter(problem);
            return;
        }

        Thread.ofVirtual().name("railroad-region-chunk").start(() -> {
            try {
                NbtTag tag = NbtParser.parse(chunk.data());
                showResult(chunk, () -> {
                    viewer.contentParsed(tag);
                    chunkPane.setCenter(viewer);
                });
            } catch (NbtParseException exception) {
                Railroad.LOGGER.warn("Failed to parse chunk {}, {}", chunk.localX(), chunk.localZ(), exception);
                showResult(chunk, () -> chunkPane.setCenter(message("railroad.region.viewer.chunk_invalid")));
            }
        });
    }

    private void showResult(RegionChunk chunk, Runnable show) {
        Platform.runLater(() -> {
            if (selectedChunk == chunk) {
                show.run();
            }
        });
    }

    private GridPane createGrid(RegionFile regionFile) {
        var grid = new GridPane();
        grid.setHgap(1);
        grid.setVgap(1);
        grid.setAlignment(Pos.CENTER);

        Region[][] squares = new Region[32][32];
        for (int x = 0; x < squares.length; x++) {
            for (int z = 0; z < squares[x].length; z++) {
                var square = new Region();
                square.setMinSize(16, 16);
                square.getStyleClass().add("region-chunk");
                squares[x][z] = square;
                grid.add(square, x, z);
            }
        }

        for (RegionChunk chunk : regionFile.chunks()) {
            Region square = squares[chunk.localX()][chunk.localZ()];
            square.getStyleClass().add("region-chunk-stored");
            square.setOnMouseClicked(_ -> {
                select(square);
                showChunk(chunk);
            });
        }

        return grid;
    }

    private void select(Region square) {
        if (selectedSquare != null) {
            selectedSquare.pseudoClassStateChanged(SELECTED, false);
        }

        square.pseudoClassStateChanged(SELECTED, true);
        selectedSquare = square;
    }

    /**
     * Closes the client jar the block icons come from. Call this on the JavaFX thread when the viewer is no longer
     * shown.
     */
    public void close() {
        closed = true;
        if (icons != null) {
            icons.close();
        }
    }

    private void setIcons(@Nullable BlockIcons loaded) {
        if (closed) {
            if (loaded != null) {
                loaded.close();
            }

            return;
        }

        icons = loaded;
        viewer.setAnnotator(new ChunkAnnotator(loaded));
    }

    private static @Nullable Label describeUnsupported(RegionChunk chunk) {
        int compression = chunk.compression();
        if (compression >= 128)
            return message("railroad.region.viewer.chunk_external");

        return switch (compression) {
            case 1, 2, 3 -> null;
            case 4 -> message("railroad.region.viewer.chunk_compression", "4 (LZ4)");
            default -> message("railroad.region.viewer.chunk_compression", compression);
        };
    }

    private static Label message(String key, Object... args) {
        var message = new LocalizedLabel(key, args);
        message.getStyleClass().add("region-viewer-message");
        message.setWrapText(true);
        message.setTextAlignment(TextAlignment.CENTER);
        return message;
    }

    private static @Nullable BlockIcons openIcons(@Nullable String version) {
        if (version == null)
            return null;

        try {
            Path jar = ClientJar.find(version).orElse(null);
            return jar == null ? null : new BlockIcons(jar);
        } catch (IOException | InvalidPathException exception) {
            Railroad.LOGGER.warn("Failed to load block icons for Minecraft {}", version, exception);
            return null;
        }
    }

    private static @Nullable String findVersion(Path file) {
        try {
            return WorldVersion.find(file).orElse(null);
        } catch (IOException | NbtParseException exception) {
            Railroad.LOGGER.warn("Failed to find the Minecraft version of {}", file, exception);
            return null;
        }
    }
}
