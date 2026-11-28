package dev.railroadide.railroad.ide.projectexplorer.dialog;

import dev.railroadide.railroad.ide.projectexplorer.FileCreateType;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.lang.reflect.Method;

import static dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorRequestTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

public class CreateFileDialogTest {
    @BeforeAll
    public static void initializeFx() throws Exception {
        startFx();
        onFx(() -> {
            Platform.setImplicitExit(false);
            return null;
        });
    }

    @Test
    public void changingTheKindPreservesTheNameAndUpdatesTheSourceThatIsCreated(@TempDir Path folder) throws Exception {
        Path output = folder.resolve("Reader.java");
        String expected = "package example.io;\n\npublic interface Reader {\n\n}\n";
        List<Path> opened = new ArrayList<>();
        onFx(() -> {
            VBox form = createJavaForm(folder, "package example.io;\n\n", opened::add);
            var stage = new Stage();
            stage.setScene(new Scene(form));
            try {
                stage.show();
                TextField name = (TextField) form.lookup(".create-file-name");
                Button create = (Button) form.lookup(".create-file-submit");
                Label source = (Label) form.lookup(".create-file-source");
                assertTrue(create.isDisabled());
                name.setText("sealed");
                assertTrue(create.isDisabled());
                assertTrue(form.lookup(".create-file-error").isVisible());

                name.setText("Reader.java");
                assertFalse(create.isDisabled());
                assertTrue(source.getText().contains("public class Reader"));
                assertFalse(source.getText().contains("Reader()"));
                RadioButton interfaceChoice = (RadioButton) form.lookupAll(".create-file-kind").stream()
                    .filter(node -> node.getUserData().toString().equals("INTERFACE"))
                    .findFirst().orElseThrow();
                interfaceChoice.fire();
                assertEquals("Reader.java", name.getText());
                assertEquals(expected.stripTrailing(), source.getText());

                name.fireEvent(new ActionEvent());
                assertFalse(stage.isShowing());
            } finally {
                stage.hide();
            }

            return null;
        });

        assertEquals(List.of(output), opened);
        assertEquals(expected, Files.readString(output));
    }

    @Test
    public void duplicateNamesStayOpenAndKeepTheExistingSource(@TempDir Path folder) throws Exception {
        Path output = folder.resolve("Reader.java");
        Files.writeString(output, "class Reader {}\n");
        onFx(() -> {
            VBox form = createJavaForm(folder, "",
                _ -> fail("A duplicate file must never be opened as a newly created file"));
            var stage = new Stage();
            stage.setScene(new Scene(form));
            try {
                stage.show();
                TextField name = (TextField) form.lookup(".create-file-name");
                name.setText("Reader");
                ((Button) form.lookup(".create-file-submit")).fire();
                assertTrue(stage.isShowing());
                assertTrue(form.lookup(".create-file-error").isVisible());
                assertEquals("Reader", name.getText());
                name.setText("Other");
                assertFalse(form.lookup(".create-file-error").isVisible());
            } finally {
                stage.hide();
            }

            return null;
        });

        assertEquals("class Reader {}\n", Files.readString(output));
    }

    private static VBox createJavaForm(Path folder, String packagePrefix, Consumer<Path> onCreated)
        throws ReflectiveOperationException {
        Method createForm = CreateFileDialog.class.getDeclaredMethod("createForm", Path.class, FileCreateType.class,
            String.class, Consumer.class);
        createForm.setAccessible(true);
        return (VBox) createForm.invoke(null, folder, FileCreateType.JAVA_CLASS, packagePrefix, onCreated);
    }
}
