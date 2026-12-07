package dev.railroadide.railroad.window;

import dev.railroadide.railroad.theme.ThemeManager;
import io.github.palexdev.mfxresources.fonts.MFXFontIcon;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.scene.text.Text;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

public class AlertStyleTest {
    private static final Map<String, ThemeColors> THEMES = Map.of(
        "default-dark", new ThemeColors(Color.web("#2e3440"), Color.web("#eceff4")),
        "default-light", new ThemeColors(Color.web("#fafafc"), Color.web("#2e3440")));

    @BeforeAll
    public static void startJavaFx() throws Exception {
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyStarted) {
            Platform.runLater(started::countDown);
        }

        assertTrue(started.await(10, TimeUnit.SECONDS));
        onFx(() -> {
            Platform.setImplicitExit(false);
            ThemeManager.init();
        });
    }

    @Test
    public void alertsFollowTheAppliedTheme() throws Exception {
        onFx(() -> THEMES.forEach((theme, colors) -> {
            Set<Paint> iconColors = new HashSet<>();
            for (AlertType type : AlertType.values()) {
                Scene scene = AlertBuilder.create()
                    .alertType(type)
                    .title("Title", false)
                    .content("Message", false)
                    .buildScene();
                assertThemed(theme, colors, scene);

                Text message = (Text) scene.getRoot().lookup(".alert-message").lookup("Text");
                assertEquals(colors.foreground(), message.getFill());
                MFXFontIcon icon = (MFXFontIcon) scene.getRoot().lookup(".alert-icon");
                iconColors.add(icon.getColor());
            }

            assertEquals(AlertType.values().length, iconColors.size(), "Each alert type needs its own accent");
        }));
    }

    @Test
    public void customContentDialogsFollowTheAppliedTheme() throws Exception {
        onFx(() -> THEMES.forEach((theme, colors) -> {
            var content = new VBox(new Label("Name"));
            Scene scene = DialogBuilder.create()
                .title("Title", false)
                .contentNode(content)
                .buildScene();
            assertThemed(theme, colors, scene);
            assertSame(content, scene.getRoot().lookup(".alert-content"));
        }));
    }

    private static void assertThemed(String theme, ThemeColors colors, Scene scene) {
        ThemeManager.applyThemeToScene(theme, scene);
        scene.getRoot().applyCss();

        Region card = (Region) scene.getRoot().lookup(".alert-card");
        assertNotEquals(Insets.EMPTY, card.getPadding(), theme);
        assertEquals(colors.background(), card.getBackground().getFills().getFirst().getFill(), theme);
        Label title = (Label) scene.getRoot().lookup(".alert-title");
        assertEquals(colors.foreground(), title.getTextFill(), theme);
    }

    private static void onFx(Runnable action) throws Exception {
        var task = new FutureTask<Void>(action, null);
        Platform.runLater(task);
        task.get(20, TimeUnit.SECONDS);
    }

    private record ThemeColors(Color background, Color foreground) {
    }
}
