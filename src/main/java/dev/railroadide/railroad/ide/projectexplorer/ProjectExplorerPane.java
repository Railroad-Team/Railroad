package dev.railroadide.railroad.ide.projectexplorer;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.Services;
import dev.railroadide.railroad.ide.sst.document.api.*;
import dev.railroadide.railroad.ide.sst.request.api.*;
import dev.railroadide.railroad.ide.ProjectWorkspaceConfiguration;
import dev.railroadide.railroad.ide.edit.WorkspaceEditService;
import dev.railroadide.railroad.ide.language.LanguageSupportRegistry;
import dev.railroadide.railroad.ide.sst.provider.api.SstCapabilities;
import dev.railroadide.railroad.ide.ui.refactor.RenameDialog;
import dev.railroadide.railroad.ide.ui.refactor.WorkspaceEditPreviewView;
import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.ide.sst.provider.api.ProviderExecutor;
import java.time.Duration;
import java.util.Map;
import java.util.function.Function;
import java.util.concurrent.CompletableFuture;
import dev.railroadide.railroad.command.CommandButtons;
import dev.railroadide.railroad.command.CommandContext;
import dev.railroadide.railroad.command.Commands;
import dev.railroadide.railroad.command.ExplorerTarget;
import dev.railroadide.railroad.gradle.model.GradleBuildModel;
import dev.railroadide.railroad.gradle.model.GradleModelListener;
import dev.railroadide.railroad.gradle.service.GradleModelService;
import dev.railroadide.railroad.ide.language.index.ProjectLanguageIndexCoordinator;
import dev.railroadide.railroad.ide.projectexplorer.dialog.CopyModalDialog;
import dev.railroadide.railroad.ide.projectexplorer.dialog.CreateFileDialog;
import dev.railroadide.railroad.ide.projectexplorer.dialog.DeleteDialog;
import dev.railroadide.railroad.ide.projectexplorer.task.FileCopyTask;
import dev.railroadide.railroad.ide.projectexplorer.task.SearchTask;
import dev.railroadide.railroad.ide.projectexplorer.task.WatchTask;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.project.facet.FacetManager;
import dev.railroadide.railroad.settings.Settings;
import dev.railroadide.railroad.settings.keybinds.KeybindContexts;
import dev.railroadide.railroad.settings.keybinds.KeybindHandler;
import dev.railroadide.railroad.ui.RRButton;
import dev.railroadide.railroad.ui.RRTextField;
import dev.railroadide.railroad.ui.RRVBox;
import dev.railroadide.railroad.ui.id.UIIds;
import dev.railroadide.railroad.ui.localized.LocalizedTooltip;
import dev.railroadide.railroad.ui.styling.ButtonSize;
import dev.railroadide.railroad.ui.styling.ButtonVariant;
import dev.railroadide.railroad.utility.FileUtils;
import dev.railroadide.railroad.utility.ShutdownHooks;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome6.FontAwesomeSolid;
import org.kordamp.ikonli.fontawesome6.FontAwesomeRegular;
import org.kordamp.ikonli.javafx.FontIcon;

import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BiConsumer;
import javafx.beans.binding.Bindings;
import dev.railroadide.railroad.ide.language.index.ProjectLanguageIndexService;
import java.util.stream.Collectors;
import dev.railroadide.railroad.ide.sst.edit.api.WorkspaceEditResult;
import dev.railroadide.railroad.ide.sst.provider.api.LanguageSession;
import dev.railroadide.railroad.ide.sst.provider.api.RenameProvider;

/**
 * Project filesystem browser with search, file operations, watching, and editor navigation.
 */
public class ProjectExplorerPane extends RRVBox implements WatchTask.FileChangeListener, AutoCloseable {
    private static boolean fileChangeListenerEnabled = true;
    private final Project project;
    private final ExecutorService executorService = Executors.newFixedThreadPool(3);
    private final SstScheduler.Scope indexRequests = SstScheduler.shared().newScope();
    private final Future<ProjectLanguageIndexCoordinator> projectLanguageIndexCoordinator;
    private final StringProperty messageProperty = new SimpleStringProperty();
    private final TreeView<PathItem> treeView = new TreeView<>();
    private final TextField searchField;
    private final ShutdownHooks.Registration shutdownRegistration;
    private boolean closed;
    private RenameDialog renameDialog;
    private long renameRequest;
    private volatile ProjectStructure structure = ProjectStructure.EMPTY;
    private GradleModelService gradleModels;
    private final GradleModelListener gradleModelListener = new GradleModelListener() {
        @Override
        public void modelReloadStarted() {
        }

        @Override
        public void modelReloadSucceeded(GradleBuildModel model) {
            updateStructure(ProjectStructure.fromGradle(model));
        }

        @Override
        public void modelReloadFailed(Throwable error) {
        }
    };

    private final BiConsumer<Boolean, Boolean> compactPackagesListener = (_, _) -> Platform.runLater(() -> {
        if (!closed) {
            refreshProjectExplorer();
        }
    });

    /**
     * Builds the project tree and starts filesystem watching that keeps project indexes current.
     *
     * @param project project displayed by the explorer
     */
    public ProjectExplorerPane(Project project) {
        this.project = project;
        shutdownRegistration = ShutdownHooks.registerHook(() -> {
            indexRequests.close();
            executorService.shutdownNow();
        });

        ProjectLanguageIndexService.Session indexSession = Services.PROJECT_LANGUAGE_INDEX_SERVICE.session(project);
        this.projectLanguageIndexCoordinator = submitIndex("initialize", _ -> {
            try {
                return new ProjectLanguageIndexCoordinator(project, indexSession);
            } catch (RuntimeException exception) {
                Railroad.LOGGER.error("Failed to initialize project indexes for {}", project.getPath(), exception);
                throw exception;
            }
        });

        try {
            Path rootPath = project.getPath();
            getStyleClass().add("rr-project-explorer");

            this.searchField = new RRTextField("railroad.ide.project_explorer.search_field");
            this.searchField.getStyleClass().add("rr-search-field");

            Node header = createModernHeader(project);

            this.treeView.getSelectionModel().setSelectionMode(SelectionMode.SINGLE);
            this.treeView
                .setRoot(new PathTreeItem(new PathItem(rootPath), Settings.COMPACT_MIDDLE_PACKAGES.getValue()));
            this.treeView.setEditable(true);
            this.treeView.getStyleClass().add("rr-tree-view");
            this.treeView.setCellFactory(_ -> {
                var cell = new PathTreeCell(messageProperty, () -> structure, this::reviewJavaRename);
                handleDragDrop(cell);
                return cell;
            });

            this.treeView.getSelectionModel().selectedItemProperty().addListener((_, _, selectedItem) -> {
                if (selectedItem == null)
                    return;

                Path selectedPath = selectedItem.getValue().getPath();
                if (Files.isRegularFile(selectedPath)) {
                    Services.EDITOR_TAB_MANAGER.openPreview(selectedPath);
                }
            });

            this.treeView.getRoot().setExpanded(true);
            this.treeView.setMinHeight(0);
            VBox.setVgrow(this.treeView, Priority.ALWAYS);
            sortTreeItems(this.treeView.getRoot());

            handleSearchEvents(rootPath);
            trackProjectStructure(rootPath);

            var watchTask = new WatchTask(rootPath, this);
            this.executorService.submit(watchTask);

            var message = new Label();
            message.textProperty().bind(messageProperty);
            message.setWrapText(true);
            message.visibleProperty().bind(messageProperty.isNotEmpty());
            message.managedProperty().bind(message.visibleProperty());
            getChildren().addAll(header, this.treeView, message);

            KeybindHandler.registerCapture(KeybindContexts.of("railroad:project_explorer"), this.treeView);

            Services.UI_MANAGER.assignWhileAttached(UIIds.IDE.PROJECT_EXPLORER, this);
            Settings.COMPACT_MIDDLE_PACKAGES.addListener(compactPackagesListener);
        } catch (RuntimeException | Error failure) {
            try {
                close();
            } catch (RuntimeException cleanup) {
                Throwable cause = failure;
                cause.addSuppressed(cleanup);
            }

            throw failure;
        }
    }

    private void trackProjectStructure(Path rootPath) {
        if (!project.hasFacet(FacetManager.GRADLE)) {
            structure = ProjectStructure.conventional(rootPath);
            return;
        }

        gradleModels = project.getGradleManager().getGradleModelService();
        gradleModels.addListener(gradleModelListener);
        gradleModels.getCachedModel().ifPresent(model -> updateStructure(ProjectStructure.fromGradle(model)));
    }

    private void updateStructure(ProjectStructure updated) {
        structure = updated;
        if (Platform.isFxApplicationThread()) {
            treeView.refresh();
        } else {
            Platform.runLater(() -> {
                if (!closed) {
                    treeView.refresh();
                }
            });
        }
    }

    private <T> CompletableFuture<T> submitIndex(Object key, Function<RequestContext, T> operation) {
        WorkspaceSnapshot workspace = Services.IDE_STATE.getDocumentStore().map(DocumentStore::capture)
            .filter(snapshot -> snapshot.projectId().equals(project.getId()))
            .orElseGet(() -> new WorkspaceSnapshot(project.getId(), Map.of(),
                ProjectWorkspaceConfiguration.initial(project), 0));
        var cancellation = new CancellationTokenSource();
        Duration budget = Duration.ofMinutes(5);
        var context = new WorkspaceRequestContext(workspace, cancellation.token(), Deadline.after(budget));
        return indexRequests.submit(key, RequestPriority.BACKGROUND_INDEXING, context, cancellation,
            () -> ProviderExecutor.shared().executeWithContext("project-index", context, budget, operation));
    }

    @Override
    public void close() {
        if (closed)
            return;

        closed = true;
        if (renameDialog != null) {
            renameDialog.close();
        }

        Settings.COMPACT_MIDDLE_PACKAGES.removeListener(compactPackagesListener);
        if (gradleModels != null) {
            gradleModels.removeListener(gradleModelListener);
        }

        shutdownRegistration.close();
        indexRequests.close();
        projectLanguageIndexCoordinator.cancel(true);
        executorService.shutdownNow();
    }

    /**
     * Opens the selected file in the editor, or advances the selection for a directory.
     */
    public void openSelectedItem() {
        selectedTreeItem().ifPresent(selectedItem -> {
            PathItem item = selectedItem.getValue();
            if (Files.isDirectory(item.getPath())) {
                this.treeView.getSelectionModel().selectNext();
            } else {
                Services.EDITOR_TAB_MANAGER.open(item.getPath());
            }
        });
    }

    /**
     * Prompts to delete the selected filesystem entry.
     */
    public void deleteSelectedItem() {
        selectedTreeItem().ifPresent(selectedItem -> DeleteDialog.open(selectedItem.getValue().getPath()));
    }

    /**
     * Marks the selected entry for a clipboard move.
     */
    public void cutSelectedItem() {
        selectedTreeItem().ifPresent(selectedItem -> cut((PathTreeItem) selectedItem, this.treeView));
    }

    /**
     * Copies the selected filesystem entry to the clipboard.
     */
    public void copySelectedItem() {
        selectedTreeItem().ifPresent(selectedItem -> copy(selectedItem.getValue()));
    }

    /**
     * Pastes clipboard files into the selected entry.
     */
    public void pasteIntoSelectedItem() {
        selectedTreeItem().ifPresent(selectedItem -> paste(selectedItem.getValue()));
    }

    /**
     * Opens the creation dialog using the selected entry as its target path.
     *
     * @param type kind of file or directory to create
     */
    public void createFileInSelectedItem(FileCreateType type) {
        selectedTreeItem().ifPresent(
            selectedItem -> CreateFileDialog.open(getScene().getWindow(), selectedItem.getValue().getPath(), type));
    }

    /**
     * Starts inline editing of the selected entry's name.
     */
    public void renameSelectedItem() {
        selectedTreeItem().ifPresent(selectedItem -> commandTarget().rename());
    }

    private void reviewJavaRename(Path path, String newFileName) {
        if (closed || renameDialog != null || Services.IDE_STATE.getCurrentProject() != project)
            return;

        DocumentStore store = Services.IDE_STATE.getDocumentStore().orElseThrow();
        long request = ++renameRequest;
        CompletableFuture<Void> scan = Services.IDE_STATE.initialDocumentScan();
        if (!scan.isDone()) {
            messageProperty.set(L18n.localize("railroad.activity.scanning_files"));
        }

        scan.whenCompleteAsync((_, failure) -> {
            if (closed || request != renameRequest || Services.IDE_STATE.getDocumentStore().orElse(null) != store)
                return;

            if (failure != null) {
                messageProperty.set(L18n.localize("railroad.project_explorer.rename_unavailable", path.getFileName()));
                return;
            }

            messageProperty.set("");
            showJavaRename(store, path, newFileName);
        }, Platform::runLater);
    }

    private void showJavaRename(DocumentStore store, Path path, String newFileName) {
        DocumentUri uri = DocumentUri.fromPath(path);
        DocumentSnapshot source = Services.IDE_STATE.findDocumentIdentity(uri)
            .flatMap(identity -> store.current(identity.id())).orElse(null);
        if (!(source instanceof TextDocumentSnapshot text) || !source.uri().equals(uri)) {
            messageProperty.set(L18n.localize("railroad.project_explorer.rename_unavailable", path.getFileName()));
            return;
        }

        LanguageSession session = LanguageSupportRegistry.get(text.languageId())
            .map(support -> LanguageSupportRegistry.runtime().session(project, support.id(), "")).orElse(null);
        RenameProvider provider = session == null ? null : session.capability(SstCapabilities.RENAME).orElse(null);
        if (provider == null) {
            messageProperty.set(L18n.localize("railroad.project_explorer.rename_unavailable", path.getFileName()));
            return;
        }

        var request = new RenameDialog.Request(path.getFileName().toString(),
            L18n.localize("railroad.rename.kind.file"),
            provider::renameFile, session.cancellationToken(), store, text, this::workspaceEdits);
        renameDialog = new RenameDialog(request, newFileName, resume -> {
            boolean applied = renameDialog.state() == RenameDialog.State.APPLIED;
            renameDialog = null;
            if (closed)
                return;

            if (applied) {
                refreshProjectExplorer();
                revealPath(path.resolveSibling(newFileName));
            }

            treeView.requestFocus();
            if (resume) {
                TreeItem<PathItem> item = PathTreeItem.find(treeView.getRoot(), path);
                if (item != null) {
                    new ExplorerTarget(treeView, item, getScene().getWindow()).rename(newFileName);
                }
            }
        });

        renameDialog.setPreviewHighlighting(WorkspaceEditPreviewView.highlighting(project));
        renameDialog.show(getScene().getWindow());
    }

    private Optional<WorkspaceEditService> workspaceEdits() {
        return !closed && Services.IDE_STATE.getCurrentProject() == project
            ? Services.IDE_STATE.getWorkspaceEdits()
            : Optional.empty();
    }

    /**
     * Returns whether the project's workspace history contains an edit to undo or redo from the explorer.
     *
     * @param redo true to redo the next edit, false to undo the last edit
     * @return true if the requested history step is available for the current project
     */
    public boolean canStepWorkspaceHistory(boolean redo) {
        return workspaceEdits().map(service -> redo ? service.canRedo() : service.canUndo()).orElse(false);
    }

    /**
     * Applies one project undo or redo and displays any conflict in the explorer.
     *
     * @param redo true to redo the next edit, false to undo the last edit
     */
    public void stepWorkspaceHistory(boolean redo) {
        workspaceEdits().ifPresent(service -> {
            WorkspaceEditResult result = redo ? service.redo() : service.undo();
            messageProperty.set(result.problems().stream().map(problem -> problem.message())
                .collect(Collectors.joining("\n")));
        });
    }

    /**
     * Reveals the selected entry in the system file explorer.
     */
    public void openSelectedItemInExplorer() {
        selectedTreeItem().ifPresent(selectedItem -> FileUtils.openInExplorer(selectedItem.getValue().getPath()));
    }

    /**
     * Opens a terminal for the selected filesystem entry.
     */
    public void openSelectedItemInTerminal() {
        selectedTreeItem().ifPresent(selectedItem -> FileUtils.openInTerminal(selectedItem.getValue().getPath()));
    }

    /**
     * Captures the current explorer selection for command dispatch.
     *
     * @return explicit selected-entry target
     */
    public ExplorerTarget commandTarget() {
        return new ExplorerTarget(treeView, treeView.getSelectionModel().getSelectedItem(),
            getScene() == null ? null : getScene().getWindow());
    }

    private ExplorerTarget rootCommandTarget() {
        return new ExplorerTarget(treeView, treeView.getRoot(), getScene().getWindow());
    }

    private Optional<TreeItem<PathItem>> selectedTreeItem() {
        return Optional.ofNullable(this.treeView.getSelectionModel().getSelectedItem());
    }

    /**
     * Suspends filesystem change handling across project explorer panes.
     */
    public static void disableFileChangeListener() {
        fileChangeListenerEnabled = false;
    }

    /**
     * Enables filesystem change handling across project explorer panes.
     */
    public static void enableFileChangeListener() {
        fileChangeListenerEnabled = true;
    }

    /**
     * Places the entry on the clipboard for moving and updates cut markers in the tree.
     *
     * @param pathItem filesystem tree item
     * @param treeView tree containing the item and any previous cut selection
     */
    public static void cut(PathTreeItem pathItem, TreeView<PathItem> treeView) {
        pathItem.getValue().setCut(true);

        // get the clipboard content
        Clipboard clipboard = Clipboard.getSystemClipboard();
        if (clipboard.hasFiles() && clipboard.hasString() && clipboard.getString().equals("cut")) {
            for (File file : clipboard.getFiles()) {
                Path path = file.toPath();

                // we need to find the cells that match the path and set them to not cut
                TreeItem<PathItem> rootItem = treeView.getRoot();
                TreeItem<PathItem> item = PathTreeItem.find(rootItem, path);
                if (item == null)
                    continue;

                item.getValue().setCut(false);
            }
        }

        ClipboardContent content = new ClipboardContent();
        content.putFiles(List.of(pathItem.getValue().getPath().toFile()));
        content.putString("cut");
        clipboard.setContent(content);
    }

    /**
     * Places the entry on the system clipboard for copying.
     *
     * @param item filesystem item to operate on
     */
    public static void copy(PathItem item) {
        var clipboard = Clipboard.getSystemClipboard();
        ClipboardContent content = new ClipboardContent();
        content.putFiles(List.of(item.getPath().toFile()));
        clipboard.setContent(content);
    }

    /**
     * Copies clipboard files into the target entry, prompting on conflicts and removing cut sources.
     *
     * @param item filesystem item to operate on
     */
    public static void paste(PathItem item) {
        var clipboard = Clipboard.getSystemClipboard();
        if (clipboard.hasFiles()) {
            List<File> files = clipboard.getFiles();
            boolean isCut = clipboard.hasString() && clipboard.getString().equals("cut");
            for (File file : files) {
                Path targetPath = Path.of(item.getPath().toAbsolutePath().toString(), file.getName());
                if (Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                    var replaceProperty = new SimpleBooleanProperty();
                    CopyModalDialog.open(replaceProperty);
                    replaceProperty.addListener((_, _, newValue) -> {
                        if (newValue) {
                            new FileCopyTask(file.toPath(), targetPath).run();
                        }
                    });
                } else {
                    new FileCopyTask(file.toPath(), targetPath).run();
                }

                if (!isCut)
                    continue;

                Path path = file.toPath();
                if (Files.isDirectory(path)) {
                    FileUtils.deleteFolder(path);
                } else {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException exception) {
                        Railroad.LOGGER.error("Error while deleting file", exception);
                    }
                }
            }
        }
    }

    /**
     * Recursively expands the subtree, loading children as needed.
     *
     * @param treeItem root of the subtree to update
     */
    public static void expandAll(TreeItem<PathItem> treeItem) {
        treeItem.setExpanded(true);
        for (TreeItem<PathItem> child : treeItem.getChildren()) {
            expandAll(child);
        }
    }

    /**
     * Recursively collapses the subtree.
     *
     * @param treeItem root of the subtree to update
     */
    public static void collapseAll(TreeItem<PathItem> treeItem) {
        treeItem.setExpanded(false);
        for (TreeItem<PathItem> child : treeItem.getChildren()) {
            collapseAll(child);
        }
    }

    private Node createModernHeader(Project project) {
        var header = new VBox();
        header.getStyleClass().add("project-explorer-header");
        var titleRow = new HBox();
        titleRow.getStyleClass().add("project-explorer-title-row");
        titleRow.setAlignment(Pos.CENTER_LEFT);

        // Project icon and name
        var projectInfo = new HBox();
        projectInfo.getStyleClass().add("project-explorer-project-info");
        projectInfo.setAlignment(Pos.CENTER_LEFT);
        var projectIcon = new FontIcon(FontAwesomeRegular.FOLDER);
        projectIcon.getStyleClass().add("project-icon");
        var projectName = new Label(project.getAlias());
        projectName.getStyleClass().add("project-name");
        projectName.setMinWidth(0);
        projectName.setTooltip(new Tooltip(project.getAlias()));
        projectInfo.setMinWidth(0);
        HBox.setHgrow(projectInfo, Priority.ALWAYS);
        projectInfo.getChildren().addAll(projectIcon, projectName);

        // Search field
        this.searchField.getStyleClass().add("project-explorer-search-field");
        this.searchField.setMaxWidth(Double.MAX_VALUE);

        // Action buttons
        var actionButtons = new HBox();
        actionButtons.getStyleClass().add("project-explorer-action-buttons");
        actionButtons.setAlignment(Pos.CENTER_RIGHT);

        var refreshButton = new RRButton("", FontAwesomeSolid.SYNC_ALT);
        refreshButton.setVariant(ButtonVariant.GHOST);
        refreshButton.setButtonSize(ButtonSize.SMALL);
        refreshButton.getStyleClass().add("project-explorer-button");
        refreshButton.setTooltip(new LocalizedTooltip("railroad.generic.refresh"));
        CommandButtons.bind(refreshButton, Commands.REFRESH_EXPLORER,
            () -> CommandContext.withArgument(project, this, this));

        var collapseAllButton = new RRButton("", FontAwesomeSolid.COMPRESS_ALT);
        collapseAllButton.setVariant(ButtonVariant.GHOST);
        collapseAllButton.setButtonSize(ButtonSize.SMALL);
        collapseAllButton.getStyleClass().add("project-explorer-button");
        collapseAllButton.setTooltip(new LocalizedTooltip("railroad.generic.collapse_all"));
        CommandButtons.bind(collapseAllButton, Commands.COLLAPSE_EXPLORER,
            () -> CommandContext.withArgument(project, this, rootCommandTarget()));

        var expandAllButton = new RRButton("", FontAwesomeSolid.EXPAND_ALT);
        expandAllButton.setVariant(ButtonVariant.GHOST);
        expandAllButton.setButtonSize(ButtonSize.SMALL);
        expandAllButton.getStyleClass().add("project-explorer-button");
        expandAllButton.setTooltip(new LocalizedTooltip("railroad.generic.expand_all"));
        CommandButtons.bind(expandAllButton, Commands.EXPAND_EXPLORER,
            () -> CommandContext.withArgument(project, this, rootCommandTarget()));

        actionButtons.getChildren().addAll(refreshButton, collapseAllButton, expandAllButton);

        // Keep search usable even when the dock is narrow or the project name is long.
        titleRow.getChildren().addAll(projectInfo, actionButtons);
        header.getChildren().addAll(titleRow, this.searchField);
        HBox.setHgrow(actionButtons, Priority.NEVER);
        actionButtons.setMinWidth(HBox.USE_PREF_SIZE);

        var searchButton = new RRButton("", FontAwesomeSolid.SEARCH);
        searchButton.setVariant(ButtonVariant.GHOST);
        searchButton.setButtonSize(ButtonSize.SMALL);
        searchButton.getStyleClass().add("project-explorer-button");
        var searchTooltip = new LocalizedTooltip("railroad.ide.project_explorer.search_field");
        searchButton.setTooltip(searchTooltip);
        searchButton.accessibleTextProperty().bind(searchTooltip.textProperty());

        var popupSearch = new RRTextField("railroad.ide.project_explorer.search_field");
        popupSearch.getStyleClass().add("project-explorer-search-field");
        popupSearch.textProperty().bindBidirectional(searchField.textProperty());
        popupSearch.prefWidthProperty().bind(searchField.fontProperty().map(font -> font.getSize() * 20));
        popupSearch.setMinWidth(TextField.USE_PREF_SIZE);
        var searchMenu = new ContextMenu(new CustomMenuItem(popupSearch, false));
        searchButton.setOnAction(_ -> {
            searchMenu.show(searchButton, Side.BOTTOM, 0, 0);
            popupSearch.requestFocus();
        });

        searchMenu.setOnHidden(_ -> searchButton.requestFocus());
        sceneProperty().addListener((_, _, scene) -> {
            if (scene == null) {
                searchMenu.hide();
            }
        });

        var narrow = Bindings.createBooleanBinding(
            () -> header.getWidth() - header.getInsets().getLeft()
                - header.getInsets().getRight() < searchField.getFont().getSize() * 14,
            header.widthProperty(), header.insetsProperty(), searchField.fontProperty());
        searchField.visibleProperty().bind(narrow.not());
        searchField.managedProperty().bind(searchField.visibleProperty());
        searchButton.visibleProperty().bind(narrow);
        searchButton.managedProperty().bind(searchButton.visibleProperty());
        narrow.addListener((_, _, isNarrow) -> {
            if (!isNarrow) {
                searchMenu.hide();
            }
        });

        actionButtons.getChildren().addFirst(searchButton);

        return header;
    }

    /**
     * Refreshes the project tree using the existing filesystem scan.
     */
    public void refreshProjectExplorer() {
        if (!searchField.getText().isBlank()) {
            search(searchField.getText());
            return;
        }

        List<Path> expanded = new ArrayList<>();
        collectExpandedPaths(treeView.getRoot(), expanded);
        Path selected = selectedTreeItem().map(item -> item.getValue().getPath()).orElse(null);
        treeView
            .setRoot(new PathTreeItem(new PathItem(project.getPath()), Settings.COMPACT_MIDDLE_PACKAGES.getValue()));
        ((PathTreeItem) treeView.getRoot()).restoreExpanded();
        restoreExpandedPaths(treeView.getRoot(), expanded);
        if (selected != null) {
            revealPath(selected);
        }
    }

    private static void restoreExpandedPaths(TreeItem<PathItem> root, List<Path> expanded) {
        for (Path path : expanded) {
            TreeItem<PathItem> item = PathTreeItem.find(root, path);
            while (item != null) {
                if (item instanceof PathTreeItem pathTreeItem) {
                    pathTreeItem.restoreExpanded();
                } else {
                    item.setExpanded(true);
                }

                item = item.getParent();
            }
        }
    }

    private static void collectExpandedPaths(TreeItem<PathItem> item, List<Path> expanded) {
        if (!item.isExpanded())
            return;

        expanded.add(item.getValue().getPath());
        for (TreeItem<PathItem> child : getLoadedChildren(item)) {
            collectExpandedPaths(child, expanded);
        }
    }

    @Override
    public void onFileChange(Path path, WatchEvent.Kind<?> kind) {
        if (!fileChangeListenerEnabled)
            return;

        try {
            // This callback runs on the watcher thread. Wait here so changes observed
            // during initialization are applied after the initial index is ready.
            ProjectLanguageIndexCoordinator coordinator = projectLanguageIndexCoordinator.get();
            submitIndex(path, request -> {
                coordinator.handleFileChange(path, kind, request);
                return null;
            }).get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return;
        } catch (CancellationException exception) {
            Services.PROJECT_LANGUAGE_INDEX_SERVICE.invalidateProject(project);
            return;
        } catch (ExecutionException exception) {
            Services.PROJECT_LANGUAGE_INDEX_SERVICE.invalidateProject(project);
            Railroad.LOGGER.warn("Project index update was not completed for {}; invalidating cached indexes", path,
                exception.getCause());
        }

        if (kind != StandardWatchEventKinds.ENTRY_CREATE && kind != StandardWatchEventKinds.ENTRY_DELETE)
            return;

        // A new sibling can split a compact package; deletion can join it again.
        Platform.runLater(() -> {
            if (closed)
                return;

            if (!searchField.getText().isBlank()) {
                search(searchField.getText());
                return;
            }

            List<Path> expanded = new ArrayList<>();
            collectExpandedPaths(treeView.getRoot(), expanded);
            TreeItem<PathItem> selected = treeView.getSelectionModel().getSelectedItem();
            ((PathTreeItem) treeView.getRoot()).refresh(path);
            restoreExpandedPaths(treeView.getRoot(), expanded);
            if (selected != null) {
                treeView.getSelectionModel()
                    .select(PathTreeItem.find(treeView.getRoot(), selected.getValue().getPath()));
            }
        });
    }

    private void handleDragDrop(PathTreeCell cell) {
        cell.setOnDragDetected(event -> {
            TreeItem<PathItem> item = cell.getTreeItem();
            if (item != null && item.isLeaf()) {
                Dragboard dragboard = cell.startDragAndDrop(TransferMode.COPY);
                ClipboardContent content = new ClipboardContent();
                List<File> files = List.of(item.getValue().getPath().toFile());
                content.putFiles(files);
                dragboard.setContent(content);
                event.consume();
            }
        });

        cell.setOnDragOver(event -> {
            TreeItem<PathItem> item = cell.getTreeItem();
            if ((item != null && !item.isLeaf()) && event.getGestureSource() != cell
                && event.getDragboard().hasFiles()) {
                Path targetPath = cell.getTreeItem().getValue().getPath();
                PathTreeCell sourceCell = (PathTreeCell) event.getGestureSource();
                Path sourceParentPath = sourceCell.getTreeItem().getValue().getPath().getParent();
                if (sourceParentPath.compareTo(targetPath) != 0) {
                    event.acceptTransferModes(TransferMode.COPY);
                }
            }

            event.consume();
        });

        cell.setOnDragEntered(event -> {
            TreeItem<PathItem> item = cell.getTreeItem();
            if ((item != null && !item.isLeaf()) && event.getGestureSource() != cell
                && event.getDragboard().hasFiles()) {
                Path targetPath = cell.getTreeItem().getValue().getPath();
                PathTreeCell sourceCell = (PathTreeCell) event.getGestureSource(); // TODO: This breaks if from external
                                                                                   // source
                Path sourceParentPath = sourceCell.getTreeItem().getValue().getPath().getParent();
                if (sourceParentPath.compareTo(targetPath) != 0) {
                    cell.getStyleClass().add("project-explorer-drag-target");
                }
            }

            event.consume();
        });

        cell.setOnDragExited(event -> {
            cell.getStyleClass().remove("project-explorer-drag-target");
            event.consume();
        });

        cell.setOnDragDropped(event -> {
            Dragboard dragboard = event.getDragboard();
            boolean success = false;
            if (dragboard.hasFiles()) {
                Path sourcePath = dragboard.getFiles().getFirst().toPath();
                Path targetPath = Path.of(
                    cell.getTreeItem().getValue().getPath().toAbsolutePath().toString(),
                    sourcePath.getFileName().toString());

                if (Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
                    Platform.runLater(() -> {
                        var replaceProperty = new SimpleBooleanProperty();
                        CopyModalDialog.open(replaceProperty);
                        replaceProperty.addListener((_, _, newValue) -> {
                            if (newValue) {
                                this.executorService.submit(new FileCopyTask(sourcePath, targetPath));
                            }
                        });
                    });
                } else {
                    var task = new FileCopyTask(sourcePath, targetPath);
                    this.executorService.submit(task);

                    task.setOnSucceeded(_ -> Platform.runLater(() -> {
                        refreshProjectExplorer();
                    }));
                }

                success = true;
            }

            event.setDropCompleted(success);
            event.consume();
        });
    }

    private void handleSearchEvents(Path rootPath) {
        searchField.textProperty().addListener((_, _, query) -> {
            if (query.isBlank()) {
                searchGeneration++;
                treeView.setRoot(new PathTreeItem(new PathItem(rootPath), Settings.COMPACT_MIDDLE_PACKAGES.getValue()));
                treeView.getRoot().setExpanded(true);
            } else {
                search(query);
            }
        });
    }

    private long searchGeneration;

    private void search(String query) {
        long generation = ++searchGeneration;
        var task = new SearchTask(project.getPath(), query);
        task.setOnSucceeded(_ -> {
            if (!closed && generation == searchGeneration) {
                updateTreeViewWithSearchResults(task.getMatchedPaths());
            }
        });

        executorService.submit(task);
    }

    private void updateTreeViewWithSearchResults(List<Path> matchedPaths) {
        var root = PathTreeItem.filtered(project.getPath());
        for (Path path : matchedPaths) {
            findOrCreateTreeItem(root, path);
        }

        PathTreeItem.compactFilteredPackages(root, Settings.COMPACT_MIDDLE_PACKAGES.getValue());
        sortTreeItems(root);
        treeView.setRoot(root);
        expandAllFolders(root);
    }

    private TreeItem<PathItem> findOrCreateTreeItem(TreeItem<PathItem> rootItem, Path path) {
        if (path == null || path.equals(rootItem.getValue().getPath()))
            return rootItem;

        TreeItem<PathItem> parent = findOrCreateTreeItem(rootItem, path.getParent());
        for (TreeItem<PathItem> child : parent.getChildren()) {
            if (child.getValue().getPath().equals(path))
                return child;
        }

        var item = PathTreeItem.filtered(path);
        parent.getChildren().add(item);
        return item;
    }

    private void sortTreeItems(TreeItem<PathItem> parentItem) {
        if (parentItem == null)
            return;

        ObservableList<TreeItem<PathItem>> children = getLoadedChildren(parentItem);
        if (!children.isEmpty()) {
            children.sort(new PathTreeItemComparator());
            for (TreeItem<PathItem> child : children) {
                sortTreeItems(child);
            }
        }
    }

    private static ObservableList<TreeItem<PathItem>> getLoadedChildren(TreeItem<PathItem> item) {
        if (item instanceof PathTreeItem pathTreeItem && !pathTreeItem.areChildrenLoaded())
            return FXCollections.emptyObservableList();

        return item.getChildren();
    }

    private void expandAllFolders(TreeItem<PathItem> item) {
        if (item != null && !item.isLeaf()) {
            item.setExpanded(true);
            for (TreeItem<PathItem> child : item.getChildren()) {
                expandAllFolders(child);
            }
        }
    }

    /**
     * Resolves a directory from the current explorer selection.
     *
     * @return selected directory, the selected file's parent, or the project root if nothing is selected
     */
    public Path getSelectedDirectory() {
        TreeItem<PathItem> selected = treeView.getSelectionModel().getSelectedItem();

        if (selected == null)
            return project.getPath();

        Path path = selected.getValue().getPath();
        return Files.isDirectory(path) ? path : path.getParent();
    }

    /**
     * Expands ancestors and selects the requested path within the project tree.
     *
     * @param path filesystem path to operate on
     */
    public void revealPath(Path path) {
        TreeItem<PathItem> item = findTreeItemForReveal(path);
        if (item != null) {
            TreeItem<PathItem> parent = item.getParent();
            while (parent != null) {
                parent.setExpanded(true);
                parent = parent.getParent();
            }

            treeView.getSelectionModel().select(item);
            treeView.scrollTo(treeView.getRow(item));
        }
    }

    private TreeItem<PathItem> findTreeItemForReveal(Path path) {
        return PathTreeItem.find(treeView.getRoot(), path);
    }
}
