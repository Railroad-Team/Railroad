package dev.railroadide.railroad.ide.projectexplorer.dialog;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.Services;
import dev.railroadide.railroad.ide.language.jvm.JvmProjectResolver;
import dev.railroadide.railroad.ide.language.jvm.JvmSourceSets;
import dev.railroadide.railroad.ide.projectexplorer.FileCreateType;
import dev.railroadide.railroad.ide.sst.document.api.DocumentStore;
import dev.railroadide.railroad.ide.sst.document.api.WorkspaceSnapshot;
import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.ui.RRButton;
import dev.railroadide.railroad.ui.RRTextField;
import dev.railroadide.railroad.ui.localized.LocalizedLabel;
import dev.railroadide.railroad.window.WindowBuilder;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import javax.lang.model.SourceVersion;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Consumer;

/**
 * Creates files or directories from the user's selected type and name.
 */
public final class CreateFileDialog {
    private static final String KEY = "railroad.dialog.create_file.";
    private static final Set<String> RESTRICTED_TYPE_NAMES = Set.of("var", "yield", "record", "sealed", "permits");

    private CreateFileDialog() {
    }

    /**
     * Shows a creation dialog owned by the supplied window.
     *
     * @param owner window owning the creation dialog
     * @param path filesystem path to operate on
     * @param type kind of file or directory to create
     */
    public static void open(Window owner, Path path, FileCreateType type) {
        VBox form = createForm(path, type, type == FileCreateType.JAVA_CLASS ? packageDeclaration(path) : "",
            file -> {
                if (type != FileCreateType.FOLDER) {
                    Services.EDITOR_TAB_MANAGER.openAndFocus(file);
                }
            });

        var scene = new Scene(form);
        WindowBuilder.create()
            .title(titleKey(type), true)
            .stageStyle(StageStyle.UTILITY)
            .owner(owner)
            .modality(Modality.WINDOW_MODAL)
            .resizable(false)
            .scene(scene)
            .build();
        if (form.lookup(".create-file-name") instanceof TextField name) {
            name.requestFocus();
            name.selectAll();
        }
    }

    private static VBox createForm(Path path, FileCreateType type, String packagePrefix, Consumer<Path> onCreated) {
        boolean java = type == FileCreateType.JAVA_CLASS;
        var title = new LocalizedLabel(titleKey(type));
        title.getStyleClass().add("create-file-title");
        var location = new Label(path.toString());
        location.getStyleClass().add("create-file-location");
        location.setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
        location.setMaxWidth(Double.MAX_VALUE);
        location.setMinWidth(0);
        location.setTooltip(new Tooltip(path.toString()));
        var header = new VBox(3, title, location);
        header.getStyleClass().add("create-file-header");

        var name = new RRTextField();
        if (type == FileCreateType.FOLDER) {
            name.setText("New Folder");
        }

        name.getStyleClass().add("create-file-name");
        var nameLabel = new LocalizedLabel(KEY + (java ? "type_name" : "name"));
        nameLabel.setLabelFor(name);
        if (java) {
            name.setPromptText("Example");
        }

        var kinds = new ToggleGroup();
        var choices = new HBox(6);
        if (java) {
            for (JavaKind kind : JavaKind.values()) {
                var choice = new RadioButton(L18n.localize(KEY + kind.keyword));
                choice.getStyleClass().add("create-file-kind");
                choice.setUserData(kind);
                choice.setToggleGroup(kinds);
                choice.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(choice, Priority.ALWAYS);
                choices.getChildren().add(choice);
            }

            kinds.selectToggle(kinds.getToggles().getFirst());
        }

        var source = new Label();
        source.getStyleClass().add("create-file-source");
        source.setMaxWidth(Double.MAX_VALUE);
        source.setMinWidth(0);
        var preview = new VBox(6, new LocalizedLabel(KEY + "source_preview"), source);

        var error = new Label();
        error.getStyleClass().add("create-file-error");
        error.setWrapText(true);
        error.visibleProperty().bind(error.textProperty().isNotEmpty());
        error.managedProperty().bind(error.visibleProperty());
        error.visibleProperty().addListener((_, _, _) -> {
            if (error.getScene() != null && error.getScene().getWindow() instanceof Stage stage) {
                stage.sizeToScene();
            }
        });

        var cancel = RRButton.secondary("railroad.generic.cancel");
        cancel.setCancelButton(true);
        cancel.setOnAction(_ -> name.getScene().getWindow().hide());
        var create = RRButton.primary(KEY + "create");
        create.getStyleClass().add("create-file-submit");
        create.setDefaultButton(true);
        var footer = new HBox(8, cancel, create);
        footer.getStyleClass().add("create-file-footer");
        footer.setAlignment(Pos.CENTER_RIGHT);

        Runnable update = () -> {
            String value = name.getText().strip();
            boolean valid = !value.isEmpty() && (!java || validTypeName(javaName(value)));
            create.setDisable(!valid);
            error.setText(!value.isEmpty() && !valid ? L18n.localize(KEY + "invalid_type_name") : "");
            if (java) {
                JavaKind selected = (JavaKind) kinds.getSelectedToggle().getUserData();
                source
                    .setText(javaSource(packagePrefix, selected, valid ? javaName(value) : "Example").stripTrailing());
            }
        };

        name.textProperty().addListener(_ -> update.run());
        kinds.selectedToggleProperty().addListener((_, _, selected) -> {
            if (selected != null) {
                update.run();
            }
        });

        update.run();

        create.setOnAction(_ -> {
            String value = name.getText().strip();
            try {
                Path created;
                switch (type) {
                    case FOLDER -> created = Files.createDirectories(path.resolve(value));
                    case FILE -> created = Files.createFile(path.resolve(value));
                    case JAVA_CLASS -> {
                        String className = javaName(value);
                        JavaKind selected = (JavaKind) kinds.getSelectedToggle().getUserData();
                        created = path.resolve(className + ".java");
                        Files.writeString(created, javaSource(packagePrefix, selected, className),
                            StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                    }

                    case JSON, TXT -> {
                        created = path.resolve(type == FileCreateType.JSON ? value + ".json" : value + ".txt");
                        Files.createDirectories(created.getParent());
                        Files.writeString(created, type == FileCreateType.JSON ? "{\n\n}\n" : "",
                            StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                    }

                    default -> throw new IllegalStateException("Unexpected entry type: " + type);
                }

                name.getScene().getWindow().hide();
                onCreated.accept(created);
            } catch (FileAlreadyExistsException exception) {
                error.setText(L18n.localize(KEY + "already_exists"));
            } catch (InvalidPathException exception) {
                error.setText(L18n.localize(KEY + "invalid_path"));
            } catch (IOException exception) {
                Railroad.LOGGER.error("Failed to create entry in {}", path, exception);
                error.setText(L18n.localize(KEY + "write_failed"));
            }
        });

        name.setOnAction(_ -> create.fire());

        var form = new VBox(header, new VBox(6, nameLabel, name));
        form.getStyleClass().add("create-file-dialog");
        if (java) {
            form.getChildren().addAll(choices, preview);
        }

        form.getChildren().addAll(error, footer);
        return form;
    }

    private static String titleKey(FileCreateType type) {
        return KEY + "title." + type.name().toLowerCase(Locale.ROOT);
    }

    private static String javaName(String value) {
        return value.endsWith(".java") ? value.substring(0, value.length() - ".java".length()) : value;
    }

    private static boolean validTypeName(String name) {
        return SourceVersion.isIdentifier(name) && !SourceVersion.isKeyword(name)
            && !RESTRICTED_TYPE_NAMES.contains(name);
    }

    private static String javaSource(String packagePrefix, JavaKind kind, String name) {
        return packagePrefix + "public " + kind.declaration + " " + name + " {\n\n}\n";
    }

    private static String packageDeclaration(Path directory) {
        Optional<Path> relative = Services.IDE_STATE.getDocumentStore().map(DocumentStore::capture)
            .map(WorkspaceSnapshot::configuration)
            .flatMap(configuration -> JvmSourceSets.relativeSourcePath(configuration, directory));
        if (relative.isEmpty()) {
            Project project = Services.IDE_STATE.getCurrentProject();
            if (project != null) {
                Path normalized = JvmSourceSets.lookupPath(directory);
                relative = JvmProjectResolver.conventionalSourceRoots(project.getPath()).stream()
                    .map(JvmSourceSets::lookupPath)
                    .filter(normalized::startsWith)
                    .findFirst()
                    .map(root -> root.relativize(normalized));
            }
        }

        if (relative.isEmpty() || relative.get().toString().isEmpty())
            return "";

        var name = new StringJoiner(".");
        for (Path folder : relative.get()) {
            String part = folder.toString();
            if (!SourceVersion.isIdentifier(part) || SourceVersion.isKeyword(part))
                return "";

            name.add(part);
        }

        return "package " + name + ";\n\n";
    }

    private enum JavaKind {
        CLASS("class", "class"),
        INTERFACE("interface", "interface"),
        ENUM("enum", "enum"),
        ANNOTATION("annotation", "@interface");

        private final String keyword;
        private final String declaration;

        JavaKind(String keyword, String declaration) {
            this.keyword = keyword;
            this.declaration = declaration;
        }
    }
}
