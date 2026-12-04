package dev.railroadide.railroad.ide.ui.codeeditor;

import dev.railroadide.railroad.ide.completion.*;
import dev.railroadide.railroad.ide.sst.document.api.*;
import dev.railroadide.railroad.ide.sst.impl.java.JavaSemanticCompletionEngine;
import dev.railroadide.railroad.ide.sst.request.api.*;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.project.RailroadProject;
import dev.railroadide.railroad.settings.Settings;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Predicate;
import dev.railroadide.railroad.ui.RRListView;
import dev.railroadide.railroad.ide.sst.provider.api.CapabilityRegistry;
import dev.railroadide.railroad.ide.sst.provider.api.LanguageSession;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.text.Text;

import static dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorRequestTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

public class CodeEditorCompletionRequestTest {
    @TempDir
    public Path directory;

    @BeforeAll
    public static void initializeFx() throws Exception {
        startFx();
        onFx(() -> {
            Platform.setImplicitExit(false);
            return null;
        });
    }

    @Test
    public void acceptedCompletionKeepsItsRequestActiveWhileBuildingThePopup() throws Exception {
        try (Fixture fixture = open(context -> completion(context, "ACCEPTED"))) {
            FeatureRequestContext context = fixture.request();
            awaitRequests(fixture.editor.featureRequests);
            onFx(() -> {
                assertEquals(List.of("ACCEPTED"), fixture.editor.candidates());
                assertFalse(context.cancellationToken().isCancellationRequested());
                assertTrue(fixture.editor.activeCompletionPopup.get().isShowing());
                return null;
            });
        }
    }

    @Test
    public void supersededRequestCannotOverwriteNewerCandidates() throws Exception {
        var releaseOld = new CountDownLatch(1);
        var calls = new AtomicInteger();
        try (Fixture fixture = open(context -> {
            int call = calls.incrementAndGet();
            if (call == 1) {
                await(releaseOld);
            }

            return completion(context, call == 1 ? "OLD" : "NEW");
        })) {
            try {
                FeatureRequestContext old = fixture.request();
                FeatureRequestContext current = fixture.request();
                assertTrue(old.cancellationToken().isCancellationRequested());
                assertNotSame(old, current);
                awaitRequests(fixture.editor.featureRequests);
                onFx(() -> {
                    assertEquals(List.of("NEW"), fixture.editor.candidates());
                    return null;
                });

                releaseOld.countDown();
                awaitRequests(fixture.editor.featureRequests);
                onFx(() -> {
                    assertEquals(List.of("NEW"), fixture.editor.candidates());
                    return null;
                });
            } finally {
                releaseOld.countDown();
            }
        }
    }

    @Test
    public void escapeWhileComputingPreventsLateCompletionFromReopeningThePopup() throws Exception {
        assertEscapeRejectsCompletion(false);
    }

    @Test
    public void escapeRejectsCompletionAlreadyWaitingInTheFxQueue() throws Exception {
        assertEscapeRejectsCompletion(true);
    }

    private void assertEscapeRejectsCompletion(boolean alreadyQueued) throws Exception {
        var releaseResult = new CountDownLatch(1);
        try (Fixture fixture = open(context -> {
            await(releaseResult);
            return completion(context, "DISMISSED");
        })) {
            try {
                FeatureRequestContext context = fixture.request();
                if (alreadyQueued) {
                    try (FxBlocker blocker = FxBlocker.start(fixture.editor::escape)) {
                        releaseResult.countDown();
                        awaitRequests(fixture.editor.featureRequests);
                        blocker.releaseAndAwait();
                    }
                } else {
                    onFx(() -> {
                        fixture.editor.escape();
                        return null;
                    });

                    releaseResult.countDown();
                    awaitRequests(fixture.editor.featureRequests);
                }

                assertTrue(context.cancellationToken().isCancellationRequested());
                onFx(() -> {
                    assertTrue(fixture.editor.candidates().isEmpty(),
                        "Dismissed request must not repopulate candidates");
                    assertNull(fixture.editor.activeCompletionPopup.get());
                    return null;
                });
            } finally {
                releaseResult.countDown();
            }
        }
    }

    @Test
    public void aDifferentButEqualContextCannotPublishCompletion() throws Exception {
        try (Fixture fixture = open(context -> {
            var different = new FeatureRequestContext(context.workspaceSnapshot(), context.documentSnapshot(),
                context.cancellationToken(), context.deadline());
            assertNotSame(context, different);
            assertEquals(context, different);
            return completion(different, "WRONG_REQUEST");
        })) {
            fixture.request();
            awaitRequests(fixture.editor.featureRequests);
            onFx(() -> {
                assertTrue(fixture.editor.candidates().isEmpty());
                return null;
            });
        }
    }

    @Test
    public void unsupportedNullPayloadDismissesCompletionWithoutAnFxFailure() throws Exception {
        try (Fixture fixture = open(context -> new FeatureResult<>(context, null))) {
            FeatureRequestContext context = fixture.request();
            awaitRequests(fixture.editor.featureRequests);
            onFx(() -> {
                assertTrue(fixture.editor.candidates().isEmpty());
                assertNull(fixture.editor.activeCompletionPopup.get());
                assertTrue(context.cancellationToken().isCancellationRequested(),
                    "Unsupported completion dismisses the request");
                fixture.assertNoFxFailures();
                return null;
            });
        }
    }

    @Test
    public void emptyPayloadDismissesCompletionWithoutAnFxFailure() throws Exception {
        try (Fixture fixture = open(context -> new FeatureResult<>(context, CompletionResult.empty()))) {
            FeatureRequestContext context = fixture.request();
            awaitRequests(fixture.editor.featureRequests);
            onFx(() -> {
                assertTrue(fixture.editor.candidates().isEmpty());
                assertNull(fixture.editor.activeCompletionPopup.get());
                assertTrue(context.cancellationToken().isCancellationRequested());
                fixture.assertNoFxFailures();
                return null;
            });
        }
    }

    @Test
    public void replacingTheStoreRejectsPendingWorkEvenWhenCapturedDocumentsAreUnchanged() throws Exception {
        var releaseResult = new CountDownLatch(1);
        try (Fixture fixture = open(context -> {
            await(releaseResult);
            return completion(context, "OLD_STORE");
        })) {
            try {
                FeatureRequestContext context = fixture.request();
                onFx(() -> {
                    fixture.editor.setDocumentStore(replacementStore(context));
                    assertTrue(context.cancellationToken().isCancellationRequested());
                    return null;
                });

                releaseResult.countDown();
                awaitRequests(fixture.editor.featureRequests);
                onFx(() -> {
                    assertTrue(fixture.editor.candidates().isEmpty());
                    return null;
                });
            } finally {
                releaseResult.countDown();
            }
        }
    }

    @Test
    public void replacingTheStoreClearsAlreadyDisplayedCompletionState() throws Exception {
        try (Fixture fixture = open(context -> completion(context, "OLD_STORE"))) {
            FeatureRequestContext context = fixture.request();
            awaitRequests(fixture.editor.featureRequests);
            onFx(() -> {
                assertEquals(List.of("OLD_STORE"), fixture.editor.candidates());
                fixture.editor.setDocumentStore(replacementStore(context));
                assertTrue(context.cancellationToken().isCancellationRequested());
                assertTrue(fixture.editor.candidates().isEmpty());
                assertNull(fixture.editor.activeCompletionPopup.get());
                return null;
            });
        }
    }

    @Test
    public void confirmedCloseClearsAlreadyDisplayedCompletionState() throws Exception {
        try (Fixture fixture = open(context -> completion(context, "CLOSING"))) {
            FeatureRequestContext context = fixture.request();
            awaitRequests(fixture.editor.featureRequests);
            onFx(() -> {
                assertEquals(List.of("CLOSING"), fixture.editor.candidates());
                fixture.editor.discardChangesOnClose();
                fixture.editor.close();
                assertTrue(fixture.editor.isEditorClosed());
                assertTrue(context.cancellationToken().isCancellationRequested());
                assertTrue(fixture.editor.candidates().isEmpty());
                assertNull(fixture.editor.activeCompletionPopup.get());
                return null;
            });
        }
    }

    @Test
    public void editingImmediatelyCancelsPendingCompletion() throws Exception {
        var releaseResult = new CountDownLatch(1);
        try (Fixture fixture = open(context -> {
            await(releaseResult);
            return completion(context, "OLD_TEXT");
        })) {
            try {
                FeatureRequestContext context = fixture.request();
                onFx(() -> {
                    fixture.editor.replaceText("class Example { int changed; }");
                    assertTrue(context.cancellationToken().isCancellationRequested());
                    return null;
                });

                releaseResult.countDown();
                awaitRequests(fixture.editor.featureRequests);
                onFx(() -> {
                    assertTrue(fixture.editor.candidates().isEmpty());
                    return null;
                });
            } finally {
                releaseResult.countDown();
            }
        }
    }

    @Test
    public void providerFailureDoesNotPreventTheNextCompletionRequest() throws Exception {
        var calls = new AtomicInteger();
        try (Fixture fixture = open(context -> {
            if (calls.incrementAndGet() == 1)
                throw new CompletionException(new IllegalStateException("Provider failed"));

            return completion(context, "RECOVERED");
        })) {
            fixture.request();
            awaitRequests(fixture.editor.featureRequests);
            fixture.request();
            awaitRequests(fixture.editor.featureRequests);
            onFx(() -> {
                assertEquals(List.of("RECOVERED"), fixture.editor.candidates());
                return null;
            });
        }
    }

    @Test
    public void unloadedProviderCannotPublishAResultAlreadyQueuedForTheEditor() throws Exception {
        var releaseResult = new CountDownLatch(1);
        try (var session = new LanguageSession(
            CapabilityRegistry.empty());
            Fixture fixture = open(context -> {
                await(releaseResult);
                return completion(context, "UNLOADED");
            }, "this.", text -> text.endsWith("."), session.cancellationToken())) {
            try {
                FeatureRequestContext request = fixture.request();
                try (FxBlocker blocker = FxBlocker.start(() -> {
                })) {
                    releaseResult.countDown();
                    awaitRequests(fixture.editor.featureRequests);
                    assertFalse(request.cancellationToken().isCancellationRequested());
                    session.close();
                    assertTrue(request.cancellationToken().isCancellationRequested());
                    blocker.releaseAndAwait();
                }

                onFx(() -> {
                    assertTrue(fixture.editor.candidates().isEmpty());
                    assertNull(fixture.editor.activeCompletionPopup.get());
                    return null;
                });
            } finally {
                releaseResult.countDown();
            }
        }
    }

    @Test
    public void displayedCompletionCannotBeAcceptedAfterProviderUnload() throws Exception {
        try (var session = new LanguageSession(
            CapabilityRegistry.empty());
            Fixture fixture = open(context -> completion(context, "UNLOADED"), "this.",
                text -> text.endsWith("."), session.cancellationToken())) {
            fixture.request();
            awaitRequests(fixture.editor.featureRequests);
            onFx(() -> {
                assertEquals(List.of("UNLOADED"), fixture.editor.candidates());
                session.close();
                Method accept = CodeEditorPane.class.getDeclaredMethod("completeFromSelection", RRListView.class);
                accept.setAccessible(true);
                accept.invoke(fixture.editor, fixture.editor.activeCompletionList.get());
                assertEquals("this.", fixture.editor.getText());
                assertNull(fixture.editor.activeCompletionPopup.get());
                return null;
            });
        }
    }

    @Test
    public void typingAndBackspacingFilterTheDisplayedMembersAndEnterAcceptsTheSelection() throws Exception {
        try (Fixture fixture = open(context -> new FeatureResult<>(context, new CompletionResult(5, List.of(
            new CompletionItem("leaf", "leaf"), new CompletionItem("length", "length"),
            new CompletionItem("size", "size")))), "this", text -> text.endsWith("."))) {
            TestEditor editor = fixture.editor;
            onFx(() -> {
                editor.appendText(".");
                return null;
            });

            assertNotNull(fixture.provider.requests.poll(10, TimeUnit.SECONDS));
            awaitRequests(editor.featureRequests);
            onFx(() -> {
                RRListView<CompletionItem> list = editor.activeCompletionList.get();
                assertNotNull(list);
                editor.appendText("len");
                assertEquals(List.of(new CompletionItem("length", "length")), list.getItems());
                editor.deleteText(7, 8);
                assertSame(list, editor.activeCompletionList.get());
                assertEquals(2, list.getItems().size());
                editor.appendText("x");
                assertNull(editor.activeCompletionList.get());
                editor.deleteText(7, 8);
                assertEquals(2, editor.activeCompletionList.get().getItems().size());
                editor.press(KeyCode.DOWN, false);
                editor.activeCompletionList.get().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                    false, false, false, false));
                assertEquals("this.length", editor.getText());
                assertNull(editor.activeCompletionList.get());
                return null;
            });

            assertTrue(fixture.provider.requests.isEmpty());
        }
    }

    @Test
    public void pairedParenthesesOfferALambdaAndAcceptItInsideTheCall() throws Exception {
        String prefix = "class Example { void use(Runnable action) {} void run() { use";
        String suffix = "; } }";
        try (Fixture fixture = open(context -> {
            String text = ((TextDocumentSnapshot) context.documentSnapshot()).text();
            return new FeatureResult<>(context,
                JavaSemanticCompletionEngine.compute(text, prefix.length(), null, context::checkActive));
        }, prefix + suffix, "("::equals)) {
            TestEditor editor = fixture.editor;
            onFx(() -> {
                editor.insertText(prefix.length(), "()");
                editor.moveTo(prefix.length() + 1);
                return null;
            });

            assertNotNull(fixture.provider.requests.poll(10, TimeUnit.SECONDS));
            awaitRequests(editor.featureRequests);
            onFx(() -> {
                RRListView<CompletionItem> list = editor.activeCompletionList.get();
                assertNotNull(list);
                assertEquals(List.of("() ->"), list.getItems().stream().map(CompletionItem::label).toList());
                editor.press(KeyCode.ENTER, false);
                assertEquals(prefix + "(() -> )" + suffix, editor.getText());
                assertEquals(prefix.length() + "(() -> ".length(), editor.getCaretPosition());
                return null;
            });
        }
    }

    @Test
    public void typingAndAcceptingAJavaKeywordReplacesThePrefix() throws Exception {
        String prefix = "class Example { int run() { ";
        String suffix = " } }";
        try (Fixture fixture = open(context -> {
            String text = ((TextDocumentSnapshot) context.documentSnapshot()).text();
            return new FeatureResult<>(context,
                JavaSemanticCompletionEngine.compute(text, prefix.length(), null, context::checkActive));
        }, prefix + suffix, "r"::equals)) {
            TestEditor editor = fixture.editor;
            onFx(() -> {
                editor.moveTo(prefix.length());
                editor.insertText(editor.getCaretPosition(), "r");
                return null;
            });

            assertNotNull(fixture.provider.requests.poll(10, TimeUnit.SECONDS));
            awaitRequests(editor.featureRequests);
            onFx(() -> {
                editor.insertText(editor.getCaretPosition(), "et");
                RRListView<CompletionItem> list = editor.activeCompletionList.get();
                assertNotNull(list);
                CompletionItem keyword = CompletionItem.keyword("return");
                assertTrue(list.getItems().contains(keyword));
                list.getSelectionModel().select(keyword);
                editor.press(KeyCode.ENTER, false);
                assertEquals(prefix + "return" + suffix, editor.getText());
                assertEquals(prefix.length() + "return".length(), editor.getCaretPosition());
                return null;
            });
        }
    }

    @Test
    public void tabExpandsATemplateWhoseKeyWasTypedInFull() throws Exception {
        String prefix = "class Example { void run() { ";
        String suffix = " } }";
        try (Fixture fixture = openJava(prefix + suffix, prefix.length(), "s")) {
            TestEditor editor = fixture.editor;
            onFx(() -> {
                editor.insertText(editor.getCaretPosition(), "out");
                RRListView<CompletionItem> list = editor.activeCompletionList.get();
                assertNotNull(list);
                list.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, false, false, false, false));
                assertEquals(prefix + "System.out.println();" + suffix, editor.getText());
                assertEquals(prefix.length() + "System.out.println(".length(), editor.getCaretPosition());
                assertNull(editor.activeCompletionPopup.get());

                editor.insertText(editor.getCaretPosition(), "value");
                editor.press(KeyCode.TAB, false);
                assertEquals(prefix + "System.out.println(value);" + suffix, editor.getText());
                assertEquals(prefix.length() + "System.out.println(value);".length(), editor.getCaretPosition());
                return null;
            });
        }
    }

    @Test
    public void tabVisitsTemplateStopsAndMirrorsEditsIntoLinkedOccurrences() throws Exception {
        String prefix = "class Example { void run() { ";
        String suffix = " } }";
        try (Fixture fixture = openJava(prefix + suffix, prefix.length(), "f")) {
            TestEditor editor = fixture.editor;
            onFx(() -> {
                editor.insertText(editor.getCaretPosition(), "ori");
                editor.press(KeyCode.TAB, false);
                assertTrue(editor.getText().startsWith(prefix + "for (int i = 0; i < ; i++) {\n"), editor.getText());
                assertEquals("i", editor.getSelectedText());
                assertEquals(prefix.length() + "for (int ".length(), editor.getSelection().getStart());

                editor.replaceSelection("index");
                return null;
            });

            onFx(() -> {
                String loop = "for (int index = 0; index < ; index++) {\n";
                assertTrue(editor.getText().startsWith(prefix + loop), editor.getText());
                assertEquals(prefix.length() + "for (int index".length(), editor.getCaretPosition());

                editor.press(KeyCode.TAB, false);
                assertEquals(prefix.length() + "for (int index = 0; index < ".length(), editor.getCaretPosition());
                assertEquals(0, editor.getSelection().getLength());

                editor.insertText(editor.getCaretPosition(), "limit");
                return null;
            });

            onFx(() -> {
                String loop = "for (int index = 0; index < limit; index++) {\n";
                assertTrue(editor.getText().startsWith(prefix + loop), editor.getText());

                editor.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, true, false, false, false));
                assertEquals("index", editor.getSelectedText());
                editor.press(KeyCode.TAB, false);
                editor.press(KeyCode.TAB, false);
                assertEquals(editor.getText().indexOf("\n}", prefix.length()), editor.getCaretPosition());
                assertTrue(editor.getText().endsWith("\n}" + suffix), editor.getText());
                return null;
            });
        }
    }

    @Test
    public void editingOutsideTheCurrentStopEndsTheTemplateSoTabIndentsAgain() throws Exception {
        String prefix = "class Example { void run() { ";
        String suffix = " } }";
        try (Fixture fixture = openJava(prefix + suffix, prefix.length(), "s")) {
            TestEditor editor = fixture.editor;
            onFx(() -> {
                editor.insertText(editor.getCaretPosition(), "out");
                editor.press(KeyCode.TAB, false);
                String expanded = prefix + "System.out.println();" + suffix;
                assertEquals(expanded, editor.getText());

                editor.insertText(0, "// ");
                editor.moveTo(("// " + prefix + "System.out.println(").length());
                editor.press(KeyCode.TAB, false);
                assertNotEquals("// " + expanded, editor.getText());
                assertTrue(editor.getText().startsWith("// " + prefix + "System.out.println("), editor.getText());
                assertTrue(editor.getText().endsWith(");" + suffix), editor.getText());
                return null;
            });
        }
    }

    @Test
    public void tabExpandsAPostfixTemplateOverItsReceiver() throws Exception {
        String prefix = "class Item { } class Example { void run(Item item) { item";
        String suffix = " } }";
        try (Fixture fixture = openJava(prefix + suffix, prefix.length(), ".")) {
            TestEditor editor = fixture.editor;
            onFx(() -> {
                editor.insertText(editor.getCaretPosition(), "sout");
                editor.press(KeyCode.TAB, false);
                String statement = "System.out.println(item);";
                int receiver = prefix.length() - "item".length();
                assertEquals(prefix.substring(0, receiver) + statement + suffix, editor.getText());
                assertEquals(receiver + statement.length(), editor.getCaretPosition());
                return null;
            });
        }
    }

    @Test
    public void tabIndentsWhenTheTypedWordIsOnlyAPrefixOfATemplateKey() throws Exception {
        String prefix = "class Example { void run() { ";
        String suffix = " } }";
        try (Fixture fixture = openJava(prefix + suffix, prefix.length(), "s")) {
            TestEditor editor = fixture.editor;
            onFx(() -> {
                editor.insertText(editor.getCaretPosition(), "ou");
                RRListView<CompletionItem> list = editor.activeCompletionList.get();
                assertNotNull(list);
                list.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, false, false, false, false));
                assertTrue(editor.getText().startsWith(prefix + "sou"), editor.getText());
                assertFalse(editor.getText().contains("System.out"), editor.getText());
                assertTrue(editor.getText().length() > (prefix + "sou" + suffix).length(), editor.getText());
                assertNull(editor.activeCompletionPopup.get());
                return null;
            });
        }
    }

    private Fixture openJava(String source, int triggerAt, String typed) throws Exception {
        Fixture fixture = open(context -> {
            String text = ((TextDocumentSnapshot) context.documentSnapshot()).text();
            return new FeatureResult<>(context,
                JavaSemanticCompletionEngine.compute(text, triggerAt, null, context::checkActive));
        }, source, typed::equals);
        onFx(() -> {
            fixture.editor.moveTo(triggerAt);
            fixture.editor.insertText(triggerAt, typed);
            return null;
        });

        assertNotNull(fixture.provider.requests.poll(10, TimeUnit.SECONDS));
        awaitRequests(fixture.editor.featureRequests);
        return fixture;
    }

    @Test
    public void horizontalArrowsMoveTheCaretFromAutomaticAndManualCompletion() throws Exception {
        try (Fixture fixture = open(context -> new FeatureResult<>(context, new CompletionResult(5, List.of(
            new CompletionItem("leaf", "leaf"), new CompletionItem("length", "length")))), "this", "."::equals)) {
            TestEditor editor = fixture.editor;
            onFx(() -> {
                editor.appendText(".");
                return null;
            });

            assertNotNull(fixture.provider.requests.poll(10, TimeUnit.SECONDS));
            awaitRequests(editor.featureRequests);
            onFx(() -> {
                RRListView<CompletionItem> list = editor.activeCompletionList.get();
                assertNotNull(list);
                assertTrue(editor.activeCompletionPopup.get().isShowing());
                list.requestFocus();
                assertSame(list, editor.activeCompletionPopup.get().getScene().getFocusOwner());
                editor.press(KeyCode.DOWN, false);
                assertEquals(1, list.getSelectionModel().getSelectedIndex());
                editor.press(KeyCode.UP, false);
                assertEquals(0, list.getSelectionModel().getSelectedIndex());
                assertEquals(5, editor.getCaretPosition());

                editor.press(KeyCode.LEFT, false);
                assertEquals(4, editor.getCaretPosition());
                assertEquals("this.", editor.getText());
                assertNull(editor.activeCompletionPopup.get());

                editor.appendText("tail");
                editor.moveTo(5);
                editor.press(KeyCode.SPACE, true);
                return null;
            });

            assertNotNull(fixture.provider.requests.poll(10, TimeUnit.SECONDS));
            awaitRequests(editor.featureRequests);
            onFx(() -> {
                RRListView<CompletionItem> list = editor.activeCompletionList.get();
                assertNotNull(list);
                assertTrue(editor.activeCompletionPopup.get().isShowing());
                list.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.RIGHT, true, false, false, false));
                assertEquals(6, editor.getCaretPosition());
                assertEquals(5, editor.getAnchor());
                assertEquals("t", editor.getSelectedText());
                assertEquals("this.tail", editor.getText());
                assertNull(editor.activeCompletionPopup.get());
                return null;
            });
        }
    }

    @Test
    public void ranksPrefixesBeforePartialMatchesAndHonoursTheCaseSetting() throws Exception {
        boolean previous = Settings.AUTOCOMPLETE_CASE_SENSITIVE.getOrDefaultValue();
        try {
            for (boolean caseSensitive : List.of(false, true)) {
                onFx(() -> {
                    Settings.AUTOCOMPLETE_CASE_SENSITIVE.setValue(caseSensitive);
                    return null;
                });

                try (Fixture fixture = open(context -> new FeatureResult<>(context, new CompletionResult(5, List.of(
                    new CompletionItem("loadFile", "loadFile"), new CompletionItem("lfPrefix", "lfPrefix")))),
                    "this.", text -> text.endsWith("."))) {
                    fixture.request();
                    awaitRequests(fixture.editor.featureRequests);
                    onFx(() -> {
                        fixture.editor.appendText("lf");
                        RRListView<CompletionItem> list = fixture.editor.activeCompletionList.get();
                        assertNotNull(list);
                        List<String> names = list.getItems().stream().map(CompletionItem::insertText).toList();
                        assertEquals(caseSensitive ? List.of("lfPrefix") : List.of("lfPrefix", "loadFile"), names);
                        if (caseSensitive) {
                            int end = fixture.editor.getLength();
                            fixture.editor.replaceText(end - 1, end, "F");
                            assertEquals("loadFile", list.getSelectionModel().getSelectedItem().insertText());
                            fixture.editor.press(KeyCode.ENTER, false);
                            assertEquals("this.loadFile", fixture.editor.getText());
                        }

                        return null;
                    });
                }
            }
        } finally {
            onFx(() -> {
                Settings.AUTOCOMPLETE_CASE_SENSITIVE.setValue(previous);
                return null;
            });
        }
    }

    @Test
    public void keywordsRankAboveOtherPrefixMatchesButNotAboveAnExactName() throws Exception {
        try (Fixture fixture = open(context -> new FeatureResult<>(context, new CompletionResult(5, List.of(
            new CompletionItem("st", "st"), new CompletionItem("stack", "stack"),
            new CompletionItem("String", "String", "", "", CompletionItem.Kind.TYPE, false, false, null),
            new CompletionItem("static", "static", "", "", CompletionItem.Kind.KEYWORD, false, false, null)))),
            "this.", text -> text.endsWith("."))) {
            fixture.request();
            awaitRequests(fixture.editor.featureRequests);
            onFx(() -> {
                fixture.editor.appendText("s");
                RRListView<CompletionItem> list = fixture.editor.activeCompletionList.get();
                assertNotNull(list);
                assertEquals("static", list.getItems().getFirst().insertText());
                fixture.editor.appendText("t");
                assertEquals(List.of("st", "static"),
                    list.getItems().stream().map(CompletionItem::insertText).limit(2).toList());
                return null;
            });
        }
    }

    @Test
    public void prefixTypedDuringARequestFiltersItsResultAndCanBeRequestedAgain() throws Exception {
        var release = new CountDownLatch(1);
        try (Fixture fixture = open(context -> {
            if (((TextDocumentSnapshot) context.documentSnapshot()).text().equals("this.")) {
                await(release);
            }

            return new FeatureResult<>(context, new CompletionResult(5, List.of(
                new CompletionItem("length", "length"), new CompletionItem("size", "size"))));
        }, "this.", text -> text.endsWith("."))) {
            TestEditor editor = fixture.editor;
            try {
                FeatureRequestContext pending = fixture.request();
                onFx(() -> {
                    editor.appendText("l");
                    editor.appendText("e");
                    return null;
                });

                assertFalse(pending.cancellationToken().isCancellationRequested(),
                    "Restarting on every keystroke would starve a slow provider while the user keeps typing");
                assertNull(fixture.provider.requests.poll(200, TimeUnit.MILLISECONDS));
            } finally {
                release.countDown();
            }

            awaitRequests(editor.featureRequests);
            onFx(() -> {
                assertEquals(List.of(new CompletionItem("length", "length")),
                    editor.activeCompletionList.get().getItems());
                editor.escape();
                assertNull(editor.activeCompletionList.get());
                return null;
            });

            onFx(() -> {
                assertEquals("this.le", editor.getText());
                assertEquals(editor.getLength(), editor.getCaretPosition());
                editor.press(KeyCode.SPACE, true);
                return null;
            });

            assertNotNull(fixture.provider.requests.poll(10, TimeUnit.SECONDS));
            awaitRequests(editor.featureRequests);
            onFx(() -> {
                editor.press(KeyCode.ENTER, false);
                assertEquals("this.length", editor.getText());
                return null;
            });
        }
    }

    @Test
    public void aFullerRequestKeepsTheShownSuggestionsUntilItArrives() throws Exception {
        var release = new CountDownLatch(1);
        try (Fixture fixture = open(context -> {
            String text = ((TextDocumentSnapshot) context.documentSnapshot()).text();
            if (text.equals("this."))
                return new FeatureResult<>(context, new CompletionResult(5, List.of(
                    new CompletionItem("localCount", "localCount"), new CompletionItem("size", "size"))));

            await(release);
            return new FeatureResult<>(context, new CompletionResult(5, List.of(
                new CompletionItem("localCount", "localCount"), new CompletionItem("LocalDate", "LocalDate"))));
        }, "this.", text -> text.endsWith(".") || text.equals("l"))) {
            TestEditor editor = fixture.editor;
            try {
                fixture.request();
                awaitRequests(editor.featureRequests);
                onFx(() -> {
                    editor.appendText("l");
                    editor.appendText("o");
                    assertEquals(List.of(new CompletionItem("localCount", "localCount")),
                        editor.activeCompletionList.get().getItems());
                    return null;
                });

                FeatureRequestContext fuller = fixture.provider.requests.poll(10, TimeUnit.SECONDS);
                assertNotNull(fuller);
                assertEquals("this.l", ((TextDocumentSnapshot) fuller.documentSnapshot()).text());
            } finally {
                release.countDown();
            }

            awaitRequests(editor.featureRequests);
            onFx(() -> {
                assertEquals(List.of("localCount", "LocalDate"), editor.activeCompletionList.get().getItems()
                    .stream().map(CompletionItem::insertText).toList());
                return null;
            });
        }
    }

    @Test
    public void popupFitsFilteredRowsAndKeepsTheFullSignatureAccessible() throws Exception {
        var method = CompletionItem.method("length", "", "int", false);
        var field = CompletionItem.field("limit", "long", true);
        var text = new CompletionItem("size", "Size from provider");
        try (Fixture fixture = open(context -> new FeatureResult<>(context,
            new CompletionResult(5, List.of(method, field, text))), "this.", inserted -> inserted.endsWith("."))) {
            fixture.request();
            awaitRequests(fixture.editor.featureRequests);
            onFx(() -> {
                RRListView<CompletionItem> list = fixture.editor.activeCompletionList.get();
                assertEquals(3 * list.getFixedCellSize(), list.prefHeight(-1));
                list.applyCss();
                list.layout();
                List<String> labels = list.lookupAll(".list-cell").stream().map(Node::getAccessibleText).toList();
                assertTrue(labels.contains("length() : int"));
                assertTrue(labels.contains("limit : long (static)"));
                assertTrue(labels.contains("Size from provider"));
                Node staticCell = list.lookupAll(".list-cell").stream()
                    .filter(cell -> "limit : long (static)".equals(cell.getAccessibleText()))
                    .findFirst().orElseThrow();
                assertEquals("limit", ((Label) staticCell.lookup(".completion-name")).getText());
                assertTrue(staticCell.lookup(".completion-static-badge").isVisible());
                assertEquals(1, list.lookupAll(".completion-static-badge").stream().filter(Node::isVisible).count());
                fixture.editor.appendText("len");
                assertEquals(List.of(method), list.getItems());
                assertEquals(list.getFixedCellSize(), list.prefHeight(-1));
                list.layout();
                assertTrue(list.lookupAll(".completion-static-badge").stream().noneMatch(Node::isVisible));
                list.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.SPACE,
                    false, true, false, false));
                return null;
            });

            assertNotNull(fixture.provider.requests.poll(10, TimeUnit.SECONDS));
            awaitRequests(fixture.editor.featureRequests);
            onFx(() -> {
                fixture.editor.press(KeyCode.ENTER, false);
                assertEquals("this.length()", fixture.editor.getText());
                assertEquals("this.length()".length(), fixture.editor.getCaretPosition());
                return null;
            });
        }
    }

    @Test
    public void longSignaturesTruncateTheirParametersButKeepTheWholeName() throws Exception {
        String name = "getRenderBoundingBoxForMultiblockStructure";
        var override = CompletionItem.override(name, "CokeOvenBlockEntity, IndustriaBlockEntityRenderState",
            "IndustriaBlockEntityRenderer", new CompletionItem.Template("@Override", 0));
        try (Fixture fixture = open(context -> new FeatureResult<>(context,
            new CompletionResult(5, List.of(override))), "this.", inserted -> inserted.endsWith("."))) {
            fixture.request();
            awaitRequests(fixture.editor.featureRequests);
            onFx(() -> {
                RRListView<CompletionItem> list = fixture.editor.activeCompletionList.get();
                list.applyCss();
                list.layout();
                assertEquals(name, renderedText(list, ".completion-name"));
                assertEquals(override.detail(), renderedText(list, ".completion-detail"));
                assertNotEquals(override.suffix(), renderedText(list, ".completion-suffix"));
                return null;
            });
        }
    }

    private static String renderedText(RRListView<CompletionItem> list, String labelStyle) {
        Node label = list.lookupAll(labelStyle).stream()
            .filter(node -> node instanceof Label shown && !shown.getText().isEmpty())
            .findFirst()
            .orElseThrow();
        return ((Text) label.lookup(".text")).getText();
    }

    @Test
    public void pickingTheOverloadWithParametersPlacesTheCaretInsideItsOwnCall() throws Exception {
        assertCompletionEdit("outer(value.ge|)", "outer(value.get(|))",
            CompletionItem.method("get", "", "String", false),
            CompletionItem.method("get", "int", "String", false));
    }

    @Test
    public void pickingAMethodReusesExistingParenthesesAndPreservesArguments() throws Exception {
        assertCompletionEdit("value.su|b (offset, limit);", "value.substring (|offset, limit);",
            CompletionItem.method("substring", "int, int", "String", false));
        assertCompletionEdit("value.le| ( );", "value.length ( )|;",
            CompletionItem.method("length", "", "int", false));
    }

    @Test
    public void pickingTheArrayLengthFieldInsertsOnlyItsName() throws Exception {
        assertCompletionEdit("array.le|;", "array.length|;", CompletionItem.field("length", "int", false));
    }

    @Test
    public void pickingAnOverrideInsertsItsTemplateAndImportsAsOneEditWithTheCaretInTheBody() throws Exception {
        String imports = "package p;\nimport a.B;\n";
        String original = imports + "class A {\n    toS\n}";
        String declaration = "@Override\npublic String toString() {\n\treturn null;\n}";
        var override = CompletionItem.override("toString", "", "Object",
            new CompletionItem.Template(declaration, declaration.indexOf("return"), List.of(
                new CompletionItem.Insertion(original.indexOf("import a.B;"), "import a.A;\n"),
                new CompletionItem.Insertion(original.indexOf("import a.B;") + "import a.B;".length(),
                    "\nimport a.C;"))));
        try (Fixture fixture = open(context -> new FeatureResult<>(context,
            new CompletionResult(original.indexOf("toS"), List.of(override))), original, text -> !text.isEmpty())) {
            TestEditor editor = fixture.editor;
            onFx(() -> {
                editor.moveTo(original.indexOf("toS") + 2);
                editor.press(KeyCode.SPACE, true);
                return null;
            });

            assertNotNull(fixture.provider.requests.poll(10, TimeUnit.SECONDS));
            awaitRequests(editor.featureRequests);
            onFx(() -> {
                editor.press(KeyCode.ENTER, false);
                String expected = "package p;\nimport a.A;\nimport a.B;\nimport a.C;\n"
                    + "class A {\n    @Override\n    public String toString() {\n    "
                    + editor.indentationUnit() + "return null;\n    }\n}";
                assertEquals(expected, editor.getText());
                assertEquals(expected.indexOf("return"), editor.getCaretPosition());
                editor.undo();
                assertEquals(original, editor.getText());
                return null;
            });
        }
    }

    private void assertCompletionEdit(String before, String after, CompletionItem... suggestions) throws Exception {
        String original = before.replace("|", "");
        try (Fixture fixture = open(context -> new FeatureResult<>(context,
            new CompletionResult(original.indexOf('.') + 1, List.of(suggestions))), original, "."::equals)) {
            TestEditor editor = fixture.editor;
            onFx(() -> {
                editor.moveTo(before.indexOf('|'));
                editor.press(KeyCode.SPACE, true);
                return null;
            });

            assertNotNull(fixture.provider.requests.poll(10, TimeUnit.SECONDS));
            awaitRequests(editor.featureRequests);
            onFx(() -> {
                RRListView<CompletionItem> list = editor.activeCompletionList.get();
                assertEquals(List.of(suggestions), list.getItems());
                list.getSelectionModel().selectLast();
                list.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                    false, false, false, false, false, false, false, false, false, true, null));
                assertEquals(after.replace("|", ""), editor.getText());
                assertEquals(after.indexOf('|'), editor.getCaretPosition());
                assertNull(editor.activeCompletionPopup.get());
                editor.undo();
                assertEquals(original, editor.getText());
                return null;
            });
        }
    }

    @Test
    public void providerCanCompleteAfterColonWithoutEditorLanguageRules() throws Exception {
        assertCustomCompletion("name", ":", 5, "name:value", text -> text.endsWith(":"));
    }

    @Test
    public void providerCanReplaceAWordPrefixStartingAtZero() throws Exception {
        assertCustomCompletion("", "va", 0, "value", text -> !text.isEmpty());
    }

    private void assertCustomCompletion(
        String initial,
        String inserted,
        int replacementStart,
        String expected,
        Predicate<String> policy
    ) throws Exception {
        try (Fixture fixture = open(context -> new FeatureResult<>(context,
            new CompletionResult(replacementStart, List.of(new CompletionItem("value", "value")))), initial, policy)) {
            onFx(() -> {
                fixture.editor.moveTo(fixture.editor.getLength());
                fixture.editor.insertText(fixture.editor.getLength(), inserted);
                fixture.editor.moveTo(fixture.editor.getLength());
                return null;
            });

            assertNotNull(fixture.provider.requests.poll(10, TimeUnit.SECONDS), "Custom trigger was not dispatched");
            awaitRequests(fixture.editor.featureRequests);
            onFx(() -> {
                assertEquals(List.of("value"), fixture.editor.candidates());
                assertNotNull(fixture.editor.activeCompletionList.get());
                Method accept = CodeEditorPane.class.getDeclaredMethod("completeFromSelection",
                    RRListView.class);
                accept.setAccessible(true);
                accept.invoke(fixture.editor, fixture.editor.activeCompletionList.get());
                assertEquals(expected, fixture.editor.getText());
                return null;
            });
        }
    }

    private Fixture open(Function<FeatureRequestContext, FeatureResult<CompletionResult>> computation)
        throws Exception {
        return open(computation, "class Example { void call() { this.; } }", text -> text.endsWith("."));
    }

    private Fixture open(
        Function<FeatureRequestContext, FeatureResult<CompletionResult>> computation,
        String initialText,
        Predicate<String> triggerPolicy
    ) throws Exception {
        return open(computation, initialText, triggerPolicy, CancellationToken.none());
    }

    private Fixture open(
        Function<FeatureRequestContext, FeatureResult<CompletionResult>> computation,
        String initialText,
        Predicate<String> triggerPolicy,
        CancellationToken providerLifetime
    ) throws Exception {
        Path file = directory.resolve("Example.txt");
        Files.writeString(file, initialText);
        DocumentId id = DocumentId.create();
        var store = new DefaultDocumentStore("test", new WorkspaceConfigurationSnapshot(0, Set.of()));
        var provider = new ControlledProvider(computation, triggerPolicy);
        Fixture fixture = onFx(() -> {
            BlockingQueue<Throwable> failures = new LinkedBlockingQueue<>();
            Thread.UncaughtExceptionHandler previousHandler = Thread.currentThread().getUncaughtExceptionHandler();
            Thread.currentThread().setUncaughtExceptionHandler((_, failure) -> failures.add(failure));
            Project project = new RailroadProject(directory, "Completion request", new WritableImage(1, 1));
            var pane = new TestEditor(project, id, file,
                new CodeEditorConfig("java", provider, null, null, null, null, providerLifetime));
            store.publishBacking(pane.captureSnapshot());
            pane.setDocumentStore(store);
            var stage = new Stage();
            stage.setTitle("Railroad completion test");
            stage.setScene(new Scene(pane, 480, 240));
            stage.show();
            pane.requestFocus();
            return new Fixture(pane, stage, provider, failures, previousHandler);
        });

        onFx(() -> null);
        return fixture;
    }

    private static FeatureResult<CompletionResult> completion(FeatureRequestContext context, String label) {
        String text = ((TextDocumentSnapshot) context.documentSnapshot()).text();
        return new FeatureResult<>(context,
            new CompletionResult(text.indexOf('.') + 1, List.of(new CompletionItem(label, label))));
    }

    private static DefaultDocumentStore replacementStore(FeatureRequestContext context) {
        WorkspaceSnapshot workspace = context.workspaceSnapshot();
        var replacement = new DefaultDocumentStore(workspace.projectId(), workspace.configuration());
        workspace.documents().values().forEach(replacement::publishBacking);
        return replacement;
    }

    private record Fixture(
        TestEditor editor,
        Stage stage,
        ControlledProvider provider,
        BlockingQueue<Throwable> fxFailures,
        Thread.UncaughtExceptionHandler previousHandler
    ) implements AutoCloseable {
        private FeatureRequestContext request() throws Exception {
            onFx(() -> {
                editor.trigger();
                return null;
            });

            FeatureRequestContext context = provider.requests.poll(10, TimeUnit.SECONDS);
            assertNotNull(context, "Editor did not use the request-aware completion overload");
            return context;
        }

        private void assertNoFxFailures() {
            if (!fxFailures.isEmpty())
                throw new AssertionError("Uncaught JavaFX publication failure", fxFailures.peek());
        }

        @Override
        public void close() throws Exception {
            onFx(() -> {
                try {
                    editor.discardChangesOnClose();
                    editor.close();
                    editor.dispose();
                    stage.close();
                } finally {
                    Thread.currentThread().setUncaughtExceptionHandler(previousHandler);
                }

                return null;
            });

            CodeEditorRequestTestSupport.awaitRequests(editor.featureRequests);
            assertNoFxFailures();
        }
    }

    private static final class ControlledProvider implements CompletionProvider {
        private final BlockingQueue<FeatureRequestContext> requests = new LinkedBlockingQueue<>();
        private final Function<FeatureRequestContext, FeatureResult<CompletionResult>> computation;
        private final Predicate<String> triggerPolicy;

        private ControlledProvider(
            Function<FeatureRequestContext, FeatureResult<CompletionResult>> computation,
            Predicate<String> triggerPolicy
        ) {
            this.computation = computation;
            this.triggerPolicy = triggerPolicy;
        }

        @Override
        public boolean shouldTrigger(String linePrefix, String insertedText) {
            return triggerPolicy.test(insertedText);
        }

        @Override
        public CompletionResult compute(DocumentSnapshot snapshot, int triggerAt) {
            throw new AssertionError("Editor must use the request-aware completion overload");
        }

        @Override
        public FeatureResult<CompletionResult> compute(FeatureRequestContext context, int triggerAt) {
            assertSame(context.documentSnapshot(),
                context.workspaceSnapshot().document(context.documentSnapshot().id()).orElseThrow());
            String text = ((TextDocumentSnapshot) context.documentSnapshot()).text();
            assertTrue(triggerAt >= 0 && triggerAt < text.length());
            assertTrue(triggerPolicy.test(text.substring(triggerAt, triggerAt + 1)));
            requests.add(context);
            // Intentionally ignore cancellation so late-result rejection is tested in the editor.
            return computation.apply(context);
        }
    }

    private static final class TestEditor extends CodeEditorPane {
        private TestEditor(Project project, DocumentId id, Path file, CodeEditorConfig config) {
            super(project, id, file, config);
        }

        @Override
        protected boolean supportsHighlighting() {
            return false;
        }

        @Override
        protected boolean shouldRequestSignatureHelp(String text, int caret, boolean changed) {
            return false;
        }

        private void trigger() throws ReflectiveOperationException {
            Method method = CodeEditorPane.class.getDeclaredMethod("triggerCompletion", int.class);
            method.setAccessible(true);
            moveTo(getText().indexOf('.') + 1);
            method.invoke(this, getText().indexOf('.'));
        }

        private void escape() {
            press(KeyCode.ESCAPE, false);
        }

        private void press(KeyCode code, boolean control) {
            fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, control, false, false));
        }

        private List<String> candidates() {
            return completionCandidates.stream().map(CompletionItem::insertText).toList();
        }
    }
}
