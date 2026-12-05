package dev.railroadide.railroad.ide.ui.codeaction;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.ide.sst.document.api.DocumentUri;
import dev.railroadide.railroad.ide.sst.edit.api.WorkspaceEditPreview;
import dev.railroadide.railroad.ide.sst.edit.api.WorkspaceEditProblem;
import dev.railroadide.railroad.ide.sst.edit.api.WorkspaceEditResult;
import dev.railroadide.railroad.ide.sst.provider.api.CodeAction;
import dev.railroadide.railroad.ide.ui.codeeditor.SyntaxHighlightingProvider;
import dev.railroadide.railroad.ide.ui.refactor.WorkspaceEditPreviewView;
import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.ui.RRButton;
import dev.railroadide.railroad.ui.RRListView;
import dev.railroadide.railroad.ui.localized.LocalizedLabel;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.stage.Popup;
import org.jspecify.annotations.Nullable;
import org.kordamp.ikonli.fontawesome6.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.function.Function;

/**
 * Popup listing the code actions of one discovery. The selected action is resolved lazily and its changes are
 * previewed below the list. Apply, Enter, or a double click applies the selected action. Changes reaching beyond the
 * edited document, or annotated as needing confirmation, require confirmation. Unavailable actions show their
 * reason and are never applied.
 * <p>
 * The menu is keyboard driven: Up and Down select, Enter applies and Escape closes. Call on the JavaFX thread.
 */
public final class CodeActionMenu implements AutoCloseable {
    private static final double MIN_WIDTH = 380;
    private static final double MAX_WIDTH = 820;
    private static final double MAX_PREVIEW_HEIGHT = 340;

    private final CodeActionController controller;
    private final CodeActionController.Discovery discovery;
    private final Runnable onApplied;
    private final Popup popup = new Popup();
    private final RRListView<CodeAction> list = new RRListView<>();
    private final Label status = new Label();
    private final WorkspaceEditPreviewView preview = new WorkspaceEditPreviewView();
    private final VBox previewPane = new VBox(preview);
    private final VBox content = new VBox();
    private final RRButton apply = RRButton.primary("railroad.code_actions.apply");
    private final Map<CodeAction, CodeActionController.Resolution> resolutions = new HashMap<>();
    private @Nullable CodeAction pendingChoice;
    private @Nullable CodeAction confirmed;
    private boolean closed;

    /**
     * Builds the menu without showing it.
     *
     * @param controller controller that produced the discovery
     * @param discovery actions to offer; must contain at least one action
     * @param onApplied invoked after an action was applied and the menu closed
     */
    public CodeActionMenu(
        CodeActionController controller,
        CodeActionController.Discovery discovery,
        Runnable onApplied
    ) {
        this.controller = Objects.requireNonNull(controller, "controller");
        this.discovery = Objects.requireNonNull(discovery, "discovery");
        this.onApplied = Objects.requireNonNull(onApplied, "onApplied");
        if (discovery.actions().isEmpty())
            throw new IllegalArgumentException("A code action menu needs actions");

        list.getStyleClass().add("code-action-list");
        list.setAnimationsEnabled(false);
        list.setCellFactory(_ -> {
            var cell = new ActionCell();
            cell.setOnMouseClicked(event -> {
                if (!cell.isEmpty() && event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
                    choose();
                }
            });

            return cell;
        });

        list.getItems().setAll(discovery.actions());
        list.setFixedCellSize(30);
        list.setPrefHeight(Math.min(discovery.actions().size(), 6) * list.getFixedCellSize());
        list.getSelectionModel().selectedItemProperty().addListener((_, _, selected) -> {
            pendingChoice = null;
            confirmed = null;
            apply.setLocalizedText("railroad.code_actions.apply");
            apply.setDisable(true);
            if (selected != null) {
                requestResolution(selected);
            }
        });

        var title = new LocalizedLabel("railroad.code_actions.title");
        var header = new HBox(8, new FontIcon(FontAwesomeSolid.LIGHTBULB), title);
        header.getStyleClass().add("code-action-header");
        header.setAlignment(Pos.CENTER_LEFT);

        status.getStyleClass().add("code-action-status");
        status.setWrapText(true);
        status.setMinWidth(0);
        status.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(status, Priority.ALWAYS);
        apply.getStyleClass().add("code-action-apply");
        apply.setOnAction(_ -> choose());
        var footer = new HBox(12, status, apply);
        footer.getStyleClass().add("code-action-footer");
        footer.setAlignment(Pos.CENTER_LEFT);

        preview.getStyleClass().add("code-action-preview");
        preview.setMaxHeight(MAX_PREVIEW_HEIGHT);
        previewPane.getStyleClass().add("code-action-preview-pane");
        previewPane.managedProperty().bind(previewPane.visibleProperty());
        previewPane.setVisible(false);
        content.getChildren().setAll(header, list, previewPane, footer);
        content.getStyleClass().add("code-action-menu");
        content.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                choose();
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE) {
                close();
                event.consume();
            }
        });

        popup.getContent().add(content);
        popup.setAutoHide(true);
        popup.setHideOnEscape(true);
        popup.setOnHidden(_ -> close());
        list.getSelectionModel().select(discovery.actions().stream().filter(CodeAction::available)
            .findFirst().orElse(discovery.actions().getFirst()));
    }

    /**
     * Shows the menu with keyboard focus on the first action.
     *
     * @param owner node owning the popup
     * @param screenX screen x coordinate of the menu
     * @param screenY screen y coordinate of the menu
     */
    public void show(Node owner, double screenX, double screenY) {
        if (closed)
            return;

        if (owner.getScene() != null && owner.getScene().getWindow() != null
            && owner.getScene().getWindow().isShowing()) {
            fitWidth();
            popup.show(owner, screenX, screenY);
        }

        list.requestFocus();
    }

    /**
     * Returns the offered actions.
     *
     * @return actions in display order
     */
    public List<CodeAction> actions() {
        return List.copyOf(list.getItems());
    }

    /**
     * Selects an action, resolving and previewing it.
     *
     * @param index zero-based index into {@link #actions()}
     */
    public void select(int index) {
        list.getSelectionModel().select(index);
    }

    /**
     * Applies the selected action, as pressing Enter does. When it is still being resolved, it is applied once the
     * resolution arrives; when it changes other documents, the first call asks for confirmation.
     */
    public void choose() {
        CodeAction selected = list.getSelectionModel().getSelectedItem();
        if (closed || selected == null)
            return;

        CodeActionController.Resolution resolution = resolutions.get(selected);
        if (resolution == null) {
            pendingChoice = selected;
            return;
        }

        pendingChoice = null;
        if (resolution.status() != CodeActionController.Status.READY) {
            showResolution(resolution);
            return;
        }

        if (resolution.needsConfirmation() && confirmed != selected) {
            confirmed = selected;
            WorkspaceEditPreview changes = Objects.requireNonNull(resolution.preview());
            List<String> reasons = new ArrayList<>();
            if (!resolution.confirmationLabels().isEmpty()) {
                reasons.add(L18n.localize("railroad.code_actions.confirm_annotated",
                    String.join(", ", resolution.confirmationLabels())));
            }

            if (resolution.affectsOtherDocuments()) {
                reasons.add(L18n.localize("railroad.code_actions.confirm",
                    changes.documents().size() + changes.resources().size()));
            }

            status.setText(String.join("\n", reasons));
            apply.setLocalizedText("railroad.code_actions.apply_confirmed");
            return;
        }

        WorkspaceEditResult result = controller.apply(resolution);
        if (result.applied()) {
            close();
            onApplied.run();
            return;
        }

        confirmed = null;
        resolutions.put(selected, new CodeActionController.Resolution(CodeActionController.Status.FAILED,
            discovery, resolution.action(), resolution.preview(), L18n.localize(
                "railroad.code_actions.apply_failed", String.join("\n",
                    result.problems().stream().map(WorkspaceEditProblem::message).toList()))));
        showResolution(resolutions.get(selected));
    }

    /**
     * Returns the status line, which explains the selected action's state.
     *
     * @return status text
     */
    public String statusText() {
        return status.getText();
    }

    /**
     * Sets how the previewed code is syntax highlighted.
     *
     * @param highlighting provider for a document's language, returning null to leave it unhighlighted
     * @see WorkspaceEditPreviewView#highlighting
     */
    public void setPreviewHighlighting(Function<DocumentUri, @Nullable SyntaxHighlightingProvider> highlighting) {
        preview.setHighlighting(highlighting);
    }

    /**
     * Returns the previewed changes of the selected action, as {@link WorkspaceEditPreviewView#lines()} describes them.
     *
     * @return preview lines in display order
     */
    public List<String> previewLines() {
        return preview.lines();
    }

    /**
     * Reports whether the menu was closed.
     *
     * @return whether the menu is closed
     */
    public boolean isClosed() {
        return closed;
    }

    @Override
    public void close() {
        if (closed)
            return;

        closed = true;
        pendingChoice = null;
        controller.cancelResolution();
        popup.setOnHidden(null);
        popup.hide();
    }

    private void requestResolution(CodeAction action) {
        status.getStyleClass().remove("code-action-error");
        preview.clear();
        previewPane.setVisible(false);
        CodeActionController.Resolution cached = resolutions.get(action);
        if (cached != null) {
            showResolution(cached);
            return;
        }

        status.setText(L18n.localize("railroad.code_actions.computing"));
        controller.resolve(discovery, action).whenComplete((resolution, failure) -> {
            if (closed)
                return;

            if (failure != null) {
                Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                    ? failure.getCause()
                    : failure;
                if (cause instanceof CancellationException) {
                    if (list.getSelectionModel().getSelectedItem() == action) {
                        pendingChoice = null;
                        showResolution(new CodeActionController.Resolution(CodeActionController.Status.FAILED,
                            discovery, action, null, L18n.localize("railroad.code_actions.cancelled")));
                    }

                    return;
                }

                Railroad.LOGGER.error("Failed to resolve code action '{}'", action.title(), cause);
                resolution = new CodeActionController.Resolution(CodeActionController.Status.FAILED, discovery,
                    action, null, L18n.localize("railroad.code_actions.failed"));
            }

            resolutions.put(action, resolution);
            if (list.getSelectionModel().getSelectedItem() != action)
                return;

            showResolution(resolution);
            if (pendingChoice == action) {
                choose();
            }
        });
    }

    private void showResolution(CodeActionController.Resolution resolution) {
        preview.clear();
        WorkspaceEditPreview changes = resolution.preview();
        previewPane.setVisible(changes != null);
        if (changes != null) {
            preview.show(changes);
        }

        fitWidth();

        boolean ready = resolution.status() == CodeActionController.Status.READY;
        apply.setDisable(!ready);
        status.getStyleClass().remove("code-action-error");
        if (!ready) {
            status.getStyleClass().add("code-action-error");
        }

        status.setText(ready ? L18n.localize("railroad.code_actions.ready") : resolution.message());
    }

    /**
     * Widens the menu to show its action titles and previewed code without truncation, within limits.
     */
    private void fitWidth() {
        var measure = new Text();
        double titles = list.getItems().stream().mapToDouble(action -> {
            measure.setText(action.title());
            return measure.getLayoutBounds().getWidth();
        }).max().orElse(0) + 64;
        double changes = previewPane.isVisible() ? preview.prefWidth(-1) + 26 : 0;
        content.setPrefWidth(Math.clamp(Math.max(titles, changes), MIN_WIDTH, MAX_WIDTH));
    }

    private static final class ActionCell extends ListCell<CodeAction> {
        private final FontIcon icon = new FontIcon();

        @Override
        protected void updateItem(CodeAction item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().removeAll("code-action-unavailable", "code-action-preferred");
            setTooltip(null);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                return;
            }

            setText(item.title());
            setGraphic(icon);
            icon.setIconCode(item.available() ? FontAwesomeSolid.ANGLE_RIGHT : FontAwesomeSolid.BAN);
            if (!item.available()) {
                getStyleClass().add("code-action-unavailable");
                setTooltip(new Tooltip(item.unavailableReason()));
            } else if (item.preferred()) {
                icon.setIconCode(FontAwesomeSolid.STAR);
                getStyleClass().add("code-action-preferred");
            }
        }
    }
}
