package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorPane;
import dev.railroadide.railroad.ide.ui.codeeditor.TextEditorPane;
import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.CompoundTag;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtTargetVersion;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.plugin.spi.event.EventListener;
import dev.railroadide.railroad.project.FacetDetectedEvent;
import dev.railroadide.railroad.switchboard.SwitchboardRepositories;
import dev.railroadide.railroad.switchboard.pojo.MinecraftVersion;
import dev.railroadide.railroad.ui.RRToggleButton;
import dev.railroadide.railroad.ui.localized.LocalizedComboBox;
import dev.railroadide.railroad.ui.localized.LocalizedTooltip;
import dev.railroadide.railroad.ui.styling.ButtonSize;
import dev.railroadide.railroad.ui.styling.ButtonVariant;
import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Separator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.util.StringConverter;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.jspecify.annotations.Nullable;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome6.FontAwesomeSolid;
import org.reactfx.Subscription;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Shows an SNBT document as text, as a parsed tree, or as both side by side. The tree follows the editor's text,
 * including unsaved edits, and reads it like the selected Minecraft version. Search and navigation bring hidden text
 * back by opening the split layout. The layout
 * chosen with the toolbar is remembered for the project, and the Minecraft version for the file.
 */
public class SnbtEditorPane extends BorderPane {
    private static final Duration TREE_REFRESH_DELAY = Duration.ofMillis(250);
    private static final String LAYOUT_LOCATION = "snbt.json";

    private final Project project;
    private final TextEditorPane editor;
    private final VirtualizedScrollPane<TextEditorPane> source;
    private final NbtViewerPane viewer = new NbtViewerPane();
    private final SplitPane splitPane = new SplitPane();
    private final Map<LayoutType, RRToggleButton> layoutButtons = new EnumMap<>(LayoutType.class);
    private final ComboBox<VersionChoice> versions = new ComboBox<>();
    private final EventListener<FacetDetectedEvent> facetListener;
    private final Supplier<CompletableFuture<List<MinecraftVersion>>> availableVersions;
    private Path file;
    private boolean updatingVersions;
    private int latestVersionLoad;
    private @Nullable String projectVersion;
    private List<String> releases = List.of();
    private LayoutType layout;
    private double dividerPosition = 0.5;
    private int latestRefresh;
    private @Nullable Subscription textSubscription;

    /**
     * Creates a pane in the project's remembered layout. The caller keeps ownership of the editor and closes it.
     *
     * @param project project that remembers the layout
     * @param editor source editor of the SNBT document
     */
    public SnbtEditorPane(Project project, TextEditorPane editor) {
        this(project, editor, () -> SwitchboardRepositories.MINECRAFT.getAllVersions());
    }

    /**
     * Creates a pane that offers the given Minecraft versions. The caller keeps ownership of the editor and closes it.
     *
     * @param project project that remembers the layout and version
     * @param editor source editor of the SNBT document
     * @param availableVersions loads the versions when the picker first opens, called on a background thread
     */
    public SnbtEditorPane(
        Project project,
        TextEditorPane editor,
        Supplier<CompletableFuture<List<MinecraftVersion>>> availableVersions
    ) {
        this.availableVersions = Objects.requireNonNull(availableVersions, "availableVersions");
        this.project = Objects.requireNonNull(project, "project");
        this.editor = Objects.requireNonNull(editor, "editor");
        file = editor.getFilePath();
        source = new VirtualizedScrollPane<>(editor);
        getStyleClass().add("snbt-editor");

        var group = new ToggleGroup();
        var toolbar = new HBox(versions, new Separator(Orientation.VERTICAL), new HBox(
            createLayoutButton(LayoutType.TEXT, FontAwesomeSolid.CODE, "railroad.snbt.editor.layout.text", group),
            createLayoutButton(LayoutType.SPLIT, FontAwesomeSolid.COLUMNS, "railroad.snbt.editor.layout.split", group),
            createLayoutButton(LayoutType.TREE, FontAwesomeSolid.SITEMAP, "railroad.snbt.editor.layout.tree", group)));
        toolbar.getStyleClass().add("editor-toolbar");
        setTop(toolbar);

        versions.getStyleClass().setAll(LocalizedComboBox.DEFAULT_STYLE_CLASSES);
        versions.getStyleClass().add("ide-toolbar-selector");
        versions.setTooltip(new LocalizedTooltip("railroad.snbt.editor.version"));
        versions.setConverter(new StringConverter<>() {
            @Override
            public String toString(VersionChoice choice) {
                return choice == null ? "" : choice.describe();
            }

            @Override
            public VersionChoice fromString(String text) {
                throw new UnsupportedOperationException();
            }
        });

        versions.valueProperty().addListener((_, _, choice) -> {
            if (!updatingVersions && choice != null) {
                selectVersion(choice);
            }
        });

        facetListener = event -> {
            if (event.project() == project) {
                Platform.runLater(this::loadProjectVersion);
            }
        };

        Railroad.EVENT_BUS.subscribe(FacetDetectedEvent.class, facetListener);
        versions.setOnShowing(_ -> loadReleases());
        showVersions();
        loadProjectVersion();

        splitPane.getStyleClass().add("snbt-editor-split");
        setCenter(splitPane);

        editor.setRevealAction(() -> {
            if (layout == LayoutType.TREE) {
                showLayout(LayoutType.SPLIT);
            }
        });

        showLayout(project.getDataStore().readJson(LAYOUT_LOCATION, SnbtLayout.class).map(SnbtLayout::layoutType)
            .orElse(LayoutType.TEXT));
    }

    /**
     * Returns the layout currently shown.
     *
     * @return current layout
     */
    public LayoutType layoutType() {
        return layout;
    }

    /**
     * Shows a layout and remembers it for SNBT files opened later in the project.
     *
     * @param layoutType requested layout
     */
    public void applyLayout(LayoutType layoutType) {
        showLayout(layoutType);
        project.getDataStore().writeJson(LAYOUT_LOCATION, new SnbtLayout(layoutType));
    }

    /**
     * Returns the viewer that displays the parsed text.
     *
     * @return tree viewer, updated only while it is shown
     */
    public NbtViewerPane viewer() {
        return viewer;
    }

    /**
     * Stops following the editor's text and the project's version.
     */
    public void close() {
        latestVersionLoad++;
        Railroad.EVENT_BUS.unsubscribe(FacetDetectedEvent.class, facetListener);
        editor.setRevealAction(null);
        stopFollowingText();
    }

    @Override
    public void requestFocus() {
        applyCss();
        (layout == LayoutType.TREE ? viewer.treeView() : editor).requestFocus();
    }

    private RRToggleButton createLayoutButton(LayoutType type, Ikon icon, String tooltipKey, ToggleGroup group) {
        var button = new RRToggleButton("", icon);
        button.setSquare(true);
        button.setVariant(ButtonVariant.GHOST);
        button.setButtonSize(ButtonSize.SMALL);
        button.setTooltip(new LocalizedTooltip(tooltipKey));
        button.getStyleClass().add("icon-button");
        button.setToggleGroup(group);
        button.setOnAction(_ -> applyLayout(type));
        layoutButtons.put(type, button);
        return button;
    }

    /**
     * Returns the control that shows and selects the Minecraft version the file is written for.
     *
     * @return version picker, whose first choice is the version of the project
     */
    public ComboBox<VersionChoice> versionPicker() {
        return versions;
    }

    /**
     * Keeps the selected version after the file has been moved.
     *
     * @param path new location of the file
     */
    public void rebind(Path path) {
        VersionChoice choice = versions.getValue();
        if (!choice.ofProject()) {
            SnbtTargetVersion.select(project, file, null);
            SnbtTargetVersion.select(project, path, choice.id());
        }

        file = path;
        loadProjectVersion();
    }

    private void selectVersion(VersionChoice choice) {
        SnbtTargetVersion.select(project, file, choice.ofProject() ? null : choice.id());
        if (editor instanceof CodeEditorPane codeEditor) {
            codeEditor.refreshDiagnostics();
        }

        refreshTreeIfShown();
    }

    private void loadProjectVersion() {
        int load = ++latestVersionLoad;
        Path target = file;
        Thread.ofVirtual().name("railroad-snbt-version").start(() -> {
            String version = SnbtTargetVersion.ofModule(project, target).orElse(null);
            Platform.runLater(() -> {
                if (load == latestVersionLoad) {
                    projectVersion = version;
                    showVersions();
                }
            });
        });
    }

    private void loadReleases() {
        if (!releases.isEmpty())
            return;

        Thread.ofVirtual().name("railroad-snbt-releases").start(() -> {
            try {
                List<String> loaded = availableVersions.get().join().stream()
                    .filter(version -> version.getType() == MinecraftVersion.Type.RELEASE)
                    .sorted(Comparator.reverseOrder())
                    .map(MinecraftVersion::id)
                    .toList();
                Platform.runLater(() -> {
                    releases = loaded;
                    showVersions();
                });
            } catch (RuntimeException exception) {
                Railroad.LOGGER.warn("Failed to load the Minecraft versions to choose from", exception);
            }
        });
    }

    private void showVersions() {
        var ofProject = new VersionChoice(projectVersion, true);
        VersionChoice selected = SnbtTargetVersion.selected(project, file)
            .map(id -> new VersionChoice(id, false)).orElse(ofProject);
        List<VersionChoice> choices = new ArrayList<>();
        choices.add(ofProject);
        releases.forEach(id -> choices.add(new VersionChoice(id, false)));
        if (!choices.contains(selected)) {
            choices.add(1, selected);
        }

        updatingVersions = true;
        try {
            versions.getItems().setAll(choices);
            versions.setValue(selected);
        } finally {
            updatingVersions = false;
        }

        refreshTreeIfShown();
    }

    private void showLayout(LayoutType layoutType) {
        layoutButtons.get(layoutType).setSelected(true);
        if (layoutType == layout)
            return;

        if (layout == LayoutType.SPLIT) {
            dividerPosition = splitPane.getDividerPositions()[0];
        }

        layout = layoutType;
        ObservableList<Node> items = splitPane.getItems();
        if (layoutType == LayoutType.TREE) {
            items.remove(source);
        } else if (!items.contains(source)) {
            items.addFirst(source);
        }

        if (layoutType == LayoutType.TEXT) {
            items.remove(viewer);
            stopFollowingText();
        } else if (!items.contains(viewer)) {
            items.add(viewer);
            followText();
        }

        if (layoutType == LayoutType.SPLIT) {
            splitPane.setDividerPositions(dividerPosition);
        }
    }

    private void followText() {
        textSubscription = editor.multiPlainChanges().successionEnds(TREE_REFRESH_DELAY)
            .subscribe(_ -> refreshTree());
        refreshTree();
    }

    private void stopFollowingText() {
        latestRefresh++;
        if (textSubscription != null) {
            textSubscription.unsubscribe();
            textSubscription = null;
        }
    }

    private void refreshTreeIfShown() {
        if (textSubscription != null) {
            refreshTree();
        }
    }

    private void refreshTree() {
        String text = editor.getText();
        String version = versions.getValue().id();
        int refresh = ++latestRefresh;
        Thread.ofVirtual().name("railroad-snbt-tree").start(() -> {
            Runnable update = parse(text, version);
            Platform.runLater(() -> {
                if (refresh == latestRefresh) {
                    update.run();
                }
            });
        });
    }

    private Runnable parse(String text, @Nullable String version) {
        if (text.isBlank())
            return viewer::contentEmpty;

        try {
            NbtTag root = new CompoundTag(Map.of("", SnbtParser.parse(text, version)));
            return () -> viewer.contentParsed(root);
        } catch (NbtParseException exception) {
            return () -> viewer.contentInvalid(exception);
        }
    }

    /**
     * A Minecraft version that an SNBT file can be written for.
     *
     * @param id ID of the version, or null if the version of the project is unknown
     * @param ofProject whether this follows the version of the project instead of being fixed for the file
     */
    public record VersionChoice(@Nullable String id, boolean ofProject) {
        private String describe() {
            if (id == null)
                return L18n.localize("railroad.snbt.editor.version.unknown");

            return ofProject ? L18n.localize("railroad.snbt.editor.version.project", id) : id;
        }
    }

    /**
     * Stores the selected SNBT editor layout.
     *
     * @param layoutType text, split, or tree layout to display
     */
    public record SnbtLayout(LayoutType layoutType) {
    }

    /**
     * Selects which of the SNBT text and tree are visible.
     */
    public enum LayoutType {
        /**
         * Display only the text editor.
         */
        TEXT,
        /**
         * Display the text and the parsed tree side by side.
         */
        SPLIT,
        /**
         * Display only the parsed tree.
         */
        TREE
    }
}
