package dev.railroadide.railroad.ide.sst.impl.java;

import dev.railroadide.railroad.ide.diagnostics.DiagnosticOrigin;
import dev.railroadide.railroad.ide.diagnostics.DiagnosticSeverity;
import dev.railroadide.railroad.ide.diagnostics.EditorDiagnostic.TextEditorDiagnostic;
import dev.railroadide.railroad.ide.diagnostics.JavaDiagnosticsProvider;
import dev.railroadide.railroad.ide.diagnostics.rules.java.JavaSemanticRules;
import dev.railroadide.railroad.ide.language.LanguageSupports;
import dev.railroadide.railroad.ide.sst.document.api.*;
import dev.railroadide.railroad.ide.sst.edit.api.WorkspaceChange;
import dev.railroadide.railroad.ide.sst.provider.api.CodeAction;
import dev.railroadide.railroad.ide.sst.provider.api.CodeActionRequest;
import dev.railroadide.railroad.ide.sst.request.api.CancellationToken;
import dev.railroadide.railroad.ide.sst.request.api.CancellationTokenSource;
import dev.railroadide.railroad.ide.sst.request.api.Deadline;
import dev.railroadide.railroad.ide.sst.request.api.FeatureRequestContext;
import dev.railroadide.railroad.plugin.spi.editor.TextReplacement;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

public class JavaCodeActionsTest {
    @TempDir
    public static Path directory;
    private static JavaSstServices services;
    private static final AtomicInteger WORKSPACES = new AtomicInteger();
    private final String root = "w" + WORKSPACES.incrementAndGet() + "/";
    private final Map<String, TextDocumentSnapshot> documents = new LinkedHashMap<>();
    private DefaultDocumentStore store;

    @BeforeAll
    public static void startServices() {
        LanguageSupports.initialize();
        services = new JavaSstServices();
    }

    @AfterAll
    public static void closeServices() {
        services.close();
    }

    @Test
    public void offersNumericAndReferenceCastsForReportedAssignments() {
        String file = "p/Example.java";
        source(file, """
            package p;
            class Example {
                void use(long count, Object value) {
                    int size = /* keep */ count + 1;
                    String name;
                    name = value;
                }
            }
            """);
        List<TextEditorDiagnostic> diagnostics = incompatibleAssignments(file);
        assertEquals(2, diagnostics.size());
        for (TextEditorDiagnostic diagnostic : diagnostics) {
            TextRange range = diagnostic.location().range();
            CodeAction action = single(actions(file, new CodeActionRequest(range, List.of(diagnostic))));
            String fixed = applied(file, resolve(file, action));
            switch (action.title()) {
                case "Cast to int" -> assertTrue(fixed.contains("int size = /* keep */ (int) (count + 1);"), fixed);
                case "Cast to String" -> assertTrue(fixed.contains("name = (String) value;"), fixed);
                default -> fail(action.title());
            }

            assertEquals(List.of(diagnostic), action.diagnostics());
        }
    }

    @Test
    public void skipsImpossibleCastsAndRejectsAnActionFromAnOlderRevision() {
        String file = "p/Example.java";
        source(file, """
            package p;
            class Example {
                void use(long count, String text) {
                    boolean flag = count;
                    Integer boxed = text;
                    int size = count;
                }
            }
            """);
        List<TextEditorDiagnostic> diagnostics = incompatibleAssignments(file);
        assertEquals(3, diagnostics.size());
        List<CodeAction> fixes = diagnostics.stream().flatMap(diagnostic -> actions(file,
            new CodeActionRequest(diagnostic.location().range(), List.of(diagnostic))).stream()).toList();
        CodeAction cast = single(fixes);
        assertEquals("Cast to int", cast.title());
        overlay(file, text(file).replace("int size", "long size"));
        assertFalse(resolve(file, cast).available());
    }

    private List<TextEditorDiagnostic> incompatibleAssignments(String file) {
        return new JavaDiagnosticsProvider(null, null, services::capture).compute(context(file)).value().stream()
            .filter(diagnostic -> JavaSemanticRules.INCOMPATIBLE_ASSIGNMENT.id().equals(diagnostic.code()))
            .toList();
    }

    @Test
    public void reportsMissingMethodsAndImplementsThemFromTheCapturedWorkspace() {
        source("p/Contract.java", """
            package p;
            interface Contract<T> {
                void accept(T value);
                default boolean ready() { return true; }
            }
            """);
        overlay("p/Contract.java", text("p/Contract.java").replace("void accept", "boolean accept"));
        source("p/Parent.java", """
            package p;
            abstract class Parent<T> {
                protected abstract T read(int... offsets) throws java.io.IOException;
                public abstract void close();
            }
            """);
        String file = "p/Child.java";
        source(file, """
            package p;

            class Child extends Parent<String> implements Contract<String> {
                @Override
                public void close() {}
            }
            """);

        TextEditorDiagnostic diagnostic = missingImplementations(file).getFirst();
        assertEquals(DiagnosticSeverity.ERROR, diagnostic.kind());
        assertEquals("Child", text(file).substring(diagnostic.location().range().start,
            diagnostic.location().range().end));
        assertEquals("'Child' must implement the inherited methods read, accept", diagnostic.message());
        CodeAction action = single(actions(file, new CodeActionRequest(new TextRange(0, 0), List.of(diagnostic))));
        assertEquals("Implement missing methods", action.title());
        assertTrue(action.preferred());
        assertEquals(List.of(diagnostic), action.diagnostics());
        assertNull(action.edit());

        String fixed = applied(file, resolve(file, action));
        assertEquals("""
            package p;

            import java.io.IOException;

            class Child extends Parent<String> implements Contract<String> {
                @Override
                public void close() {}

                @Override
                protected String read(int... offsets) throws IOException {
                    return null;
                }

                @Override
                public boolean accept(String value) {
                    return false;
                }
            }
            """, fixed);
        overlay(file, fixed);
        assertTrue(missingImplementations(file).isEmpty());
        assertTrue(actionsAt(file, "Child").isEmpty());
        assertFalse(resolve(file, action).available());
    }

    @Test
    public void reportsAMissingDefaultSuperConstructorAndCreatesAMatchingConstructor() {
        source("p/Parent.java", """
            package p;
            public class Parent<T> {
                protected Parent(T value, java.util.List<String> names) throws java.io.IOException {}
            }
            """);
        String file = "p/Child.java";
        source(file, """
            package p;

            class Child extends Parent<Integer> {
            }
            """);

        TextEditorDiagnostic diagnostic = single(missingSuperConstructors(file));
        assertEquals(DiagnosticSeverity.ERROR, diagnostic.kind());
        assertEquals("Child", text(file).substring(diagnostic.location().range().start,
            diagnostic.location().range().end));
        assertEquals("There is no default constructor available in 'Parent'", diagnostic.message());
        CodeAction action = single(actions(file, new CodeActionRequest(new TextRange(0, 0), List.of(diagnostic))));
        assertEquals("Create constructor matching super", action.title());
        assertTrue(action.preferred());
        assertEquals(List.of(diagnostic), action.diagnostics());

        String fixed = applied(file, resolve(file, action));
        assertEquals("""
            package p;

            import java.io.IOException;
            import java.util.List;

            class Child extends Parent<Integer> {
                protected Child(Integer value, List<String> names) throws IOException {
                    super(value, names);
                }
            }
            """, fixed);
        overlay(file, fixed);
        assertTrue(missingSuperConstructors(file).isEmpty());
        assertTrue(actionsAt(file, "Child").isEmpty());
        assertFalse(resolve(file, action).available());
    }

    @Test
    public void reportsConstructorsWithoutAnExplicitCallOnlyWhenTheImplicitOneCannotResolve() {
        String file = "p/Types.java";
        source(file, """
            package p;
            class Base { Base(int x) {} }
            class Calls extends Base { Calls() { super(1); } }
            class Delegates extends Base { Delegates() { this(2); } Delegates(int y) { super(y); } }
            class Forgets extends Base { Forgets(String s) { s.length(); } }
            abstract class Abstract extends Base {}
            class Plain extends Object {}
            class Defaulted extends Implicit {}
            class Implicit {}
            class Spread extends Varargs {}
            class Varargs { Varargs(String... names) {} }
            class Nested extends Hidden {}
            class Hidden { private Hidden() {} Hidden(int x) {} }
            interface Shape {}
            class Implementing implements Shape {}
            """);

        List<String> sites = missingSuperConstructors(file).stream()
            .map(diagnostic -> text(file).substring(diagnostic.location().range().start,
                diagnostic.location().range().end) + "@" + diagnostic.location().range().start)
            .toList();
        assertEquals(List.of("Forgets@" + text(file).indexOf("Forgets(String"),
            "Abstract@" + text(file).indexOf("Abstract extends")), sites);
        assertTrue(actionsAt(file, "Forgets(String").isEmpty(), "A class with constructors gets no new one");
        assertEquals("Create constructor matching super", single(actionsAt(file, "Abstract extends")).title());
    }

    @Test
    public void offersEveryAccessibleConstructorOfALibrarySuperclass() {
        String file = "p/Stream.java";
        source(file, """
            package p;

            class Stream extends java.io.FileInputStream {
            }
            """);

        TextEditorDiagnostic diagnostic = single(missingSuperConstructors(file));
        assertEquals("There is no default constructor available in 'FileInputStream'", diagnostic.message());
        List<CodeAction> actions = actionsAt(file, "Stream extends");
        assertEquals(List.of("Create constructor matching super 'FileInputStream(File)'",
            "Create constructor matching super 'FileInputStream(FileDescriptor)'",
            "Create constructor matching super 'FileInputStream(String)'"),
            actions.stream().map(CodeAction::title).sorted().toList());
        assertEquals(1, actions.stream().filter(CodeAction::preferred).count());

        CodeAction byName = actions.stream().filter(action -> action.title().endsWith("(String)'")).findFirst()
            .orElseThrow();
        String fixed = applied(file, resolve(file, byName));
        assertTrue(fixed.contains("import java.io.FileNotFoundException;"), fixed);
        assertTrue(fixed.matches("(?s).*public Stream\\(String \\w+\\) throws FileNotFoundException \\{\\n"
            + "        super\\(\\w+\\);\\n    }.*"), fixed);
        overlay(file, fixed);
        assertTrue(missingSuperConstructors(file).isEmpty());
    }

    private List<TextEditorDiagnostic> missingSuperConstructors(String file) {
        return new JavaDiagnosticsProvider(null, null, services::capture).compute(context(file)).value().stream()
            .filter(diagnostic -> JavaSemanticRules.NO_DEFAULT_SUPER_CONSTRUCTOR.id().equals(diagnostic.code()))
            .toList();
    }

    private static <T> T single(List<T> values) {
        assertEquals(1, values.size(), values::toString);
        return values.getFirst();
    }

    @Test
    public void combinesCovariantMethodsAndKeepsCollidingTypeNamesUsable() {
        String file = "p/Child.java";
        source(file, """
            package p;
            interface First {
                Number size() throws java.io.IOException;
                java.util.Date created();
            }
            interface Second {
                Integer size() throws InterruptedException;
                java.sql.Date updated();
            }
            class Child implements First, Second {}
            """);

        String fixed = applied(file, resolve(file, single(actionsAt(file, "Child"))));
        assertTrue(fixed.contains("import java.util.Date;"), fixed);
        assertFalse(fixed.contains("import java.sql.Date;"), fixed);
        assertTrue(fixed.contains("public Integer size() {"), fixed);
        assertTrue(fixed.contains("public Date created() {"), fixed);
        assertTrue(fixed.contains("public java.sql.Date updated() {"), fixed);
        assertEquals(3, fixed.lines().filter(line -> line.strip().equals("@Override")).count());
        overlay(file, fixed);
        assertTrue(missingImplementations(file).isEmpty());
    }

    @Test
    public void respectsInheritedImplementationsAndImplicitRecordMethods() {
        String file = "p/Complete.java";
        source(file, """
            package p;
            interface Base { void run(); }
            interface DefaultRun extends Base { default void run() {} }
            abstract class Parent implements Base { public void run() {} }
            class FromParent extends Parent implements Base {}
            class FromDefault implements Base, DefaultRun {}
            abstract class Deferred implements Base {}
            class Unresolved extends Missing implements Base {}
            interface View { String name(); boolean equals(Object other); }
            record Complete(String name) implements View {}
            enum ConstantBodies implements Base { VALUE { public void run() {} } }
            """);

        assertTrue(missingImplementations(file).isEmpty());
        for (String name : List.of("FromParent", "FromDefault", "Deferred", "Complete", "ConstantBodies")) {
            assertTrue(actionsAt(file, name).isEmpty(), name);
        }
    }

    @Test
    public void implementsRawMethodsAndAnonymousClasses() {
        String file = "Example.java";
        source(file, """
            import java.util.List;

            interface Example<T> { <S> S first(List<T> values); }
            class Raw implements Example {}
            class Use {
                Example<String> value = new Example<String>() {};
                Example<Long> inferred = new Example<>() {};
            }
            """);

        assertEquals(3, missingImplementations(file).size());
        CodeAction raw = single(actionsAt(file, "Raw"));
        CodeAction anonymous = single(actionsAt(file, "new Example"));
        String rawFixed = applied(file, resolve(file, raw));
        assertTrue(rawFixed.contains("public Object first(List values)"), rawFixed);
        String anonymousFixed = applied(file, resolve(file, anonymous));
        assertTrue(anonymousFixed.contains("public <S> S first(List<String> values)"), anonymousFixed);
        CodeAction inferred = single(actionsAt(file, "new Example<>"));
        String inferredFixed = applied(file, resolve(file, inferred));
        assertTrue(inferredFixed.contains("public <S> S first(List<Long> values)"), inferredFixed);
    }

    @Test
    public void implementsBinaryMethodsInTheSelectedNestedTypeWithWindowsLineEndings() {
        String file = "Outer.java";
        source(file, "class Outer {\r\n\tstatic class Inner implements Runnable {}\r\n}\r\n");
        assertEquals(1, missingImplementations(file).size());
        assertTrue(actionsAt(file, "Outer").isEmpty());
        assertEquals("class Outer {\r\n\tstatic class Inner implements Runnable {\r\n"
            + "\t\t@Override\r\n\t\tpublic void run() {\r\n\r\n\t\t}\r\n\t}\r\n}\r\n",
            applied(file, resolve(file, single(actionsAt(file, "Inner")))));
    }

    @Test
    public void addsTheEnumConstantTerminatorBeforeImplementingMethods() {
        String file = "Example.java";
        source(file, "enum Example implements Runnable { FIRST, SECOND }\n");
        assertEquals("""
            enum Example implements Runnable { FIRST, SECOND;

                @Override
                public void run() {

                }
            }
            """, applied(file, resolve(file, single(actionsAt(file, "Example")))));
    }

    @Test
    public void addsTheOnlyMatchingTypeLazilyInSortedPosition() {
        source("p/A.java", """
            package p;

            import java.util.Map;

            class A {
                ArrayList<String> names;
                Map<String, String> values;
            }
            """);
        CodeAction action = single(actionsAt("p/A.java", "ArrayList<"));
        assertEquals("Import 'java.util.ArrayList'", action.title());
        assertTrue(action.available());
        assertTrue(action.preferred());
        assertNull(action.edit(), "Discovery must not compute the edit");

        CodeAction resolved = resolve("p/A.java", action);
        assertTrue(resolved.isResolved());
        assertEquals("""
            package p;

            import java.util.ArrayList;
            import java.util.Map;

            class A {
                ArrayList<String> names;
                Map<String, String> values;
            }
            """, applied("p/A.java", resolved));
    }

    @Test
    public void addsImportsAfterThePackageOrAtTheTopWhenThereAreNone() {
        source("p/A.java", """
            package p;

            class A { ArrayList<String> names; }
            """);
        assertEquals("""
            package p;

            import java.util.ArrayList;

            class A { ArrayList<String> names; }
            """, applied("p/A.java", resolve("p/A.java", single(actionsAt("p/A.java", "ArrayList")))));

        source("B.java", """
            // header
            class B { ArrayList<String> names; }
            """);
        assertEquals("""
            // header
            import java.util.ArrayList;

            class B { ArrayList<String> names; }
            """, applied("B.java", resolve("B.java", single(actionsAt("B.java", "ArrayList")))));
    }

    @Test
    public void importsQualifiersOfMemberAccessesAndMethodReferences() {
        source("p/A.java", """
            package p;
            class A {
                Object empty = Collections.emptyList();
                Runnable sort = Arrays::asList;
            }
            """);
        assertEquals("Import 'java.util.Collections'", single(actionsAt("p/A.java", "Collections.")).title());
        assertEquals("Import 'java.util.Arrays'", single(actionsAt("p/A.java", "Arrays::")).title());
        assertTrue(actionsAt("p/A.java", "emptyList").isEmpty());
    }

    @Test
    public void ambiguousNamesAreExplainedButNeverApplied() {
        source("p/A.java", """
            package p;
            class A { List<String> names; }
            """);
        CodeAction action = single(actionsAt("p/A.java", "List<"));
        assertFalse(action.available());
        assertNull(action.edit());
        assertTrue(action.unavailableReason().contains("java.util.List"), action.unavailableReason());
        assertTrue(action.unavailableReason().contains("java.awt.List"), action.unavailableReason());
        assertSame(action, resolve("p/A.java", action));
    }

    @Test
    public void offersNothingWhenTheNameMayAlreadyResolve() {
        source("p/Helper.java", """
            package p;
            public class Helper {}
            """);
        source("p/A.java", """
            package p;
            import java.util.*;
            import q.ArrayDeque;
            class A<Deque> {
                String text;
                Helper helper;
                ArrayList<String> fromWildcard;
                ArrayDeque<String> imported;
                Deque typeParameter;
                java.util.ArrayList<String> qualified;
                class Collections {}
                Collections local;
            }
            """);
        for (String marker : List.of("String text", "Helper helper", "ArrayList<String> from", "ArrayDeque<",
            "Deque typeParameter", "java.util", "Collections local")) {
            assertEquals(List.of(), actionsAt("p/A.java", marker), marker);
        }
    }

    @Test
    public void inheritedMemberTypesBlockImportsOfNestedNames() {
        source("q/Entry.java", "package q; public class Entry<K, V> {}");
        source("p/A.java", """
            package p;
            class A extends java.util.HashMap<String, String> {
                Entry<String, String> first;
                ArrayList<String> names;
            }
            """);
        assertEquals(List.of(), actionsAt("p/A.java", "Entry<"));
        assertEquals("Import 'java.util.ArrayList'", single(actionsAt("p/A.java", "ArrayList")).title());
    }

    @Test
    public void importsMinecraftFluidsWhenOnlyAnUnrelatedNestedTypeSharesItsName() throws IOException {
        Path library = Files.createDirectories(directory.resolve(root).resolve("dependency"));
        Path source = library.resolve("Fluids.java");
        Files.writeString(source, """
            package net.minecraft.world.level.material;
            public class Fluids { public static final Object WATER = new Object(); }
            """);
        Path classes = Files.createDirectory(library.resolve("classes"));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-proc:none", "-d",
            classes.toString(), source.toString()));
        store().publishConfiguration(new WorkspaceConfigurationSnapshot(1, Set.of("main"), Map.of(
            "module.main.sources", directory.resolve(root).toString(), "module.main.classpath", classes.toString())));
        source("q/TagList.java", """
            package q;
            public class TagList { public static class Fluids {} }
            """);
        source("p/A.java", """
            package p;
            class Parent {}
            class Tags extends q.TagList { Fluids tag; }
            class A extends Parent {
                Object fluid = Fluids.WATER;
            }
            """);

        assertEquals(List.of(), actionsAt("p/A.java", "Fluids tag"));
        CodeAction action = single(actionsAt("p/A.java", "Fluids.WATER"));
        assertEquals("Import 'net.minecraft.world.level.material.Fluids'", action.title());
        assertTrue(applied("p/A.java", resolve("p/A.java", action))
            .startsWith("package p;\n\nimport net.minecraft.world.level.material.Fluids;\n"));
    }

    @Test
    public void importsProjectTypesAndExplainsInaccessibleOnes() {
        source("q/Widget.java", """
            package q;
            public class Widget {}
            """);
        source("q/Hidden.java", """
            package q;
            class Hidden {}
            """);
        source("q/Marker.java", """
            package q;
            public @interface Marker {}
            """);
        source("r/Marker.java", """
            package r;
            public class Marker {}
            """);
        source("p/A.java", """
            package p;
            @Marker
            class A { Widget widget; Hidden hidden; }
            """);
        CodeAction widget = single(actionsAt("p/A.java", "Widget widget"));
        assertEquals("Import 'q.Widget'", widget.title(), widget::toString);
        CodeAction hidden = single(actionsAt("p/A.java", "Hidden hidden"));
        assertFalse(hidden.available());
        assertTrue(hidden.unavailableReason().contains("not accessible"), hidden.unavailableReason());
        CodeAction marker = single(actionsAt("p/A.java", "Marker"));
        assertEquals("Import 'q.Marker'", marker.title());
        assertTrue(applied("p/A.java", resolve("p/A.java", marker)).startsWith("package p;\n\nimport q.Marker;\n"));
    }

    @Test
    public void removesUnusedSingleAndStaticImportsButNotUsedOnes() {
        source("p/A.java", """
            package p;

            import java.util.Map;
            import java.util.List;
            import java.util.Set;
            import java.io.*;
            import static java.util.Collections.emptyList;
            import static java.util.Collections.singleton;

            /** Holds a {@link Set}. */
            class A {
                List<String> names = emptyList();
            }
            """);
        CodeAction map = single(actionsAt("p/A.java", "java.util.Map"));
        assertEquals("Remove unused import 'java.util.Map'", map.title());
        assertNull(map.edit());
        assertEquals("""
            package p;

            import java.util.List;
            import java.util.Set;
            import java.io.*;
            import static java.util.Collections.emptyList;
            import static java.util.Collections.singleton;

            /** Holds a {@link Set}. */
            class A {
                List<String> names = emptyList();
            }
            """, applied("p/A.java", resolve("p/A.java", map)));
        assertEquals("Remove unused import 'static java.util.Collections.singleton'",
            single(actionsAt("p/A.java", "singleton")).title());
        for (String used : List.of("java.util.List", "java.util.Set", "java.io", "emptyList;")) {
            assertEquals(List.of(), actionsAt("p/A.java", used), used);
        }
    }

    @Test
    public void importsUsedThroughUnicodeEscapesAreKept() {
        source("p/A.java", """
            package p;

            import java.util.List;
            import java.util.Map;
            import java.util.Set;
            import java.util.\\u0041rrayList;

            class A {
                \\u004Cist<String> names;
                S\\u0065t<String> unique;
                String text = "\\\\u004Dap";
            }
            """);
        for (String used : List.of("java.util.List", "java.util.Set")) {
            assertEquals(List.of(), actionsAt("p/A.java", used), used);
        }

        CodeAction map = single(actionsAt("p/A.java", "java.util.Map"));
        assertEquals("Remove unused import 'java.util.Map'", map.title());
        assertEquals(text("p/A.java").replace("import java.util.Map;\n", ""),
            applied("p/A.java", resolve("p/A.java", map)));
        CodeAction escaped = single(actionsAt("p/A.java", "java.util.\\u0041"));
        assertEquals("Remove unused import 'java.util.ArrayList'", escaped.title());
        assertEquals(text("p/A.java").replace("import java.util.\\u0041rrayList;\n", ""),
            applied("p/A.java", resolve("p/A.java", escaped)));
        assertEquals(List.of("java.util.Map", "java.util.\\u0041rrayList"), unusedImportDiagnostics("p/A.java"),
            "An escaped backslash in a literal is not an escape");

        source("p/B.java", """
            package p;
            import java.util.\\u004Cist;
            import java.util.List;
            class B { Object names = List.of(); }
            """);
        assertEquals(List.of(), actionsAt("p/B.java", "List.of"), "An escaped import already makes the name resolve");
        assertEquals("Remove duplicate import 'java.util.List'",
            single(actionsAt("p/B.java", "import java.util.List")).title());
    }

    @Test
    public void importsLinkedOnlyFromDocumentationCommentsAreKept() {
        source("p/A.java", """
            package p;

            import java.util.List;
            import java.util.Map;
            import java.util.Optional;
            import java.util.Set;

            /// Holds a [List] and refers to {@link Optional}.
            class A {
                /** Keyed by {@linkplain Set sets}. */
                int size;
            }
            """);
        for (String used : List.of("java.util.List", "java.util.Optional", "java.util.Set")) {
            assertEquals(List.of(), actionsAt("p/A.java", used), used);
        }

        assertEquals("Remove unused import 'java.util.Map'", single(actionsAt("p/A.java", "java.util.Map")).title());
        assertEquals(List.of("java.util.Map"), unusedImportDiagnostics("p/A.java"));

        source("p/B.java", """
            package p;
            import java.util.List;
            // Not documentation: [List]
            //////// [List] ////////
            class B {}
            """);
        assertEquals("Remove unused import 'java.util.List'", single(actionsAt("p/B.java", "java.util.List")).title());
    }

    @Test
    public void inaccessibleTypesNeverMakeAnImportAmbiguous() {
        source("q/Widget.java", """
            package q;
            public class Widget {}
            """);
        source("r/Widget.java", """
            package r;
            class Widget {}
            """);
        source("s/Gadget.java", """
            package s;
            class Gadget {}
            """);
        source("t/Gadget.java", """
            package t;
            class Gadget {}
            """);
        source("p/A.java", """
            package p;
            class A { Widget widget; Gadget gadget; }
            """);
        CodeAction widget = single(actionsAt("p/A.java", "Widget widget"));
        assertEquals("Import 'q.Widget'", widget.title(), widget::toString);
        assertTrue(widget.available());
        assertEquals("package p;\n\nimport q.Widget;\nclass A { Widget widget; Gadget gadget; }\n",
            applied("p/A.java", resolve("p/A.java", widget)));

        CodeAction gadget = single(actionsAt("p/A.java", "Gadget gadget"));
        assertFalse(gadget.available());
        assertEquals("No 'Gadget' is accessible from this file: s.Gadget, t.Gadget", gadget.unavailableReason());
    }

    @Test
    public void removesOnlyTheRepeatedCopyOfADuplicateImport() {
        source("p/A.java", """
            package p;
            import java.util.List;
            import java.util.List; import java.util.Set;
            class A { List<String> names; Set<String> set; }
            """);
        int second = text("p/A.java").indexOf("import java.util.List", 20);
        assertEquals(List.of(), actionsAt("p/A.java", "java.util.List"));
        CodeAction duplicate = single(actions("p/A.java", CodeActionRequest.at(second + 2)));
        assertEquals("Remove duplicate import 'java.util.List'", duplicate.title());
        assertEquals("""
            package p;
            import java.util.List;
            import java.util.Set;
            class A { List<String> names; Set<String> set; }
            """, applied("p/A.java", resolve("p/A.java", duplicate)));
    }

    @Test
    public void currentDiagnosticsWidenDiscoveryButStaleOnesAreIgnored() {
        source("p/A.java", """
            package p;
            import java.util.Map;
            class A {}
            """);
        TextDocumentSnapshot saved = documents.get("p/A.java");
        int target = saved.text().indexOf("java.util.Map");
        TextEditorDiagnostic current = diagnostic(saved, target, target + "java.util.Map".length(),
            JavaCodeActions.UNUSED_IMPORT);
        var away = new CodeActionRequest(new TextRange(saved.text().length() - 2,
            saved.text().length() - 2), List.of(current));
        CodeAction action = single(actions("p/A.java", away));
        assertEquals(List.of(current), action.diagnostics());

        TextDocumentSnapshot edited = overlay("p/A.java", saved.text() + "\n");
        var stale = new CodeActionRequest(new TextRange(edited.text().length() - 1,
            edited.text().length() - 1), List.of(current));
        assertEquals(List.of(), actions("p/A.java", stale));
    }

    @Test
    public void unsavedEditsDecideWhetherAnImportIsUsed() {
        source("p/A.java", """
            package p;
            import java.util.Map;
            class A {}
            """);
        assertEquals(1, actionsAt("p/A.java", "java.util.Map").size());
        overlay("p/A.java", """
            package p;
            import java.util.Map;
            class A { Map<String, String> values; }
            """);
        assertEquals(List.of(), actionsAt("p/A.java", "java.util.Map"));
    }

    @Test
    public void resolutionRechecksTheDocumentAndRejectsFixesThatNoLongerApply() {
        source("p/A.java", """
            package p;
            import java.util.Map;
            class A { ArrayList<String> names; }
            """);
        CodeAction removal = single(actionsAt("p/A.java", "java.util.Map"));
        CodeAction addition = single(actionsAt("p/A.java", "ArrayList"));
        overlay("p/A.java", """
            package p;
            import java.util.Map;
            import java.util.ArrayList;
            class A { ArrayList<String> names; Map<String, String> values; }
            """);
        assertFalse(resolve("p/A.java", removal).available());
        assertFalse(resolve("p/A.java", addition).available());
        assertFalse(resolve("p/A.java", CodeAction.deferred("Mystery", "java:unknown")).available());
    }

    @Test
    public void cancelledRequestsStopBeforeProducingActions() {
        source("p/A.java", """
            package p;
            import java.util.Map;
            class A {}
            """);
        var cancellation = new CancellationTokenSource();
        cancellation.cancel();
        var context = new FeatureRequestContext(store().capture(), documents.get("p/A.java"),
            cancellation.token(), Deadline.none());
        assertThrows(CancellationException.class, () -> services.actions(context, CodeActionRequest.at(20)));
        assertThrows(CancellationException.class,
            () -> services.resolve(context, CodeAction.deferred("Remove", "java:remove-unused-import:11")));
    }

    @Test
    public void unusedImportInspectionReportsOnlyProvablyUnusedImports() {
        source("p/A.java", """
            package p;
            import java.util.Map;
            import java.util.List;
            import java.util.Set;
            import java.io.*;
            /** {@link Set} */
            class A { List<String> names; }
            """);
        List<TextEditorDiagnostic> unused = new JavaDiagnosticsProvider(null, null, services::capture)
            .compute(context("p/A.java")).value().stream()
            .filter(diagnostic -> JavaCodeActions.UNUSED_IMPORT.equals(diagnostic.code()))
            .toList();
        assertEquals(1, unused.size(), unused::toString);
        TextRange range = unused.getFirst().location().range();
        assertEquals("java.util.Map", text("p/A.java").substring(range.start, range.end));
    }

    @Test
    public void importsUsedOnlyByPackageAnnotationsAreKept() {
        source("q/Marker.java", """
            package q;
            public @interface Marker {}
            """);
        source("p/package-info.java", """
            @Marker
            package p;

            import q.Marker;
            """);
        assertEquals(List.of(), actionsAt("p/package-info.java", "q.Marker"));
        assertTrue(new JavaDiagnosticsProvider(null, null, services::capture).compute(context("p/package-info.java"))
            .value().stream().noneMatch(diagnostic -> JavaCodeActions.UNUSED_IMPORT.equals(diagnostic.code())));
    }

    @Test
    public void insertsAfterTrailingCommentsBeforeStaticImportsAndAboveTypeDocumentation() {
        source("p/A.java", """
            package p;
            import java.util.Map; // values
            class A { ArrayList<String> a; Map<String, String> m; Set<String> s; }
            """);
        assertEquals("""
            package p;
            import java.util.Map; // values
            import java.util.Set;
            class A { ArrayList<String> a; Map<String, String> m; Set<String> s; }
            """, applied("p/A.java", resolve("p/A.java", single(actionsAt("p/A.java", "Set<")))));

        source("p/B.java", """
            package p;
            import static java.util.Collections.emptyList;
            class B { ArrayList<String> a = new ArrayList<>(emptyList()); }
            """);
        assertEquals("""
            package p;
            import java.util.ArrayList;
            import static java.util.Collections.emptyList;
            class B { ArrayList<String> a = new ArrayList<>(emptyList()); }
            """, applied("p/B.java", resolve("p/B.java", single(actionsAt("p/B.java", "ArrayList<")))));

        source("C.java", """
            /** Documents C. */
            public class C { ArrayList<String> a; }
            """);
        assertEquals("""
            import java.util.ArrayList;

            /** Documents C. */
            public class C { ArrayList<String> a; }
            """, applied("C.java", resolve("C.java", single(actionsAt("C.java", "ArrayList<")))));
    }

    @Test
    public void keepsWindowsLineEndingsAndRemovesAFinalImportWithoutNewline() {
        source("p/A.java", "package p;\r\nimport java.util.Map;\r\nclass A { ArrayList<String> a; }\r\n");
        assertEquals("package p;\r\nimport java.util.ArrayList;\r\nimport java.util.Map;\r\n"
            + "class A { ArrayList<String> a; }\r\n",
            applied("p/A.java", resolve("p/A.java", single(actionsAt("p/A.java", "ArrayList<")))));
        assertEquals("package p;\r\nclass A { ArrayList<String> a; }\r\n",
            applied("p/A.java", resolve("p/A.java", single(actionsAt("p/A.java", "java.util.Map")))));

        source("p/B.java", "package p;\nimport java.util.Map;");
        assertEquals("package p;\n",
            applied("p/B.java", resolve("p/B.java", single(actionsAt("p/B.java", "java.util.Map")))));
    }

    @Test
    public void unknownOnDemandImportsAndHiddenJdkPackagesNeverYieldGuesses() {
        source("p/A.java", """
            package p;
            import missing.pkg.*;
            class A { ArrayList<String> a; }
            """);
        assertEquals(List.of(), actionsAt("p/A.java", "ArrayList<"));

        source("p/B.java", """
            package p;
            class B { Unsafe unsafe; }
            """);
        assertEquals("Import 'sun.misc.Unsafe'", single(actionsAt("p/B.java", "Unsafe unsafe")).title(),
            "jdk.internal.misc.Unsafe is not exported, so sun.misc.Unsafe is the only candidate");
    }

    @Test
    public void listsAtMostFourAmbiguousCandidates() {
        for (String owner : List.of("a", "b", "c", "d", "e")) {
            source(owner + "/Thing.java", "package " + owner + ";\npublic class Thing {}\n");
        }

        source("p/A.java", """
            package p;
            class A { Thing thing; }
            """);
        CodeAction action = single(actionsAt("p/A.java", "Thing thing"));
        assertEquals("'Thing' is ambiguous: a.Thing, b.Thing, c.Thing, d.Thing and 1 more",
            action.unavailableReason());
    }

    @Test
    public void anIndexedTypeMissingItsImportReportsAnErrorThatTheQuickFixClears() {
        source("q/Fluids.java", "package q; public class Fluids {}");
        source("p/Local.java", "package p; class Local {}");
        String file = "p/A.java";
        source(file, "package p; class A { Fluids fluid; q.Fluids qualified; Local local; }");
        List<TextEditorDiagnostic> errors = new JavaDiagnosticsProvider(null, null, services::capture)
            .compute(context(file)).value().stream()
            .filter(issue -> JavaSemanticRules.UNRESOLVED_TYPE.id().equals(issue.code()))
            .toList();
        assertEquals(1, errors.size(), errors::toString);
        TextEditorDiagnostic diagnostic = errors.getFirst();
        assertEquals(DiagnosticSeverity.ERROR, diagnostic.kind());
        assertEquals("Cannot resolve type 'Fluids'", diagnostic.message());
        CodeAction action = single(actions(file, new CodeActionRequest(new TextRange(0, 0), List.of(diagnostic))));
        assertEquals("Import 'q.Fluids'", action.title());
        overlay(file, applied(file, resolve(file, action)));
        assertFalse(new JavaDiagnosticsProvider(null, null, services::capture).compute(context(file)).value().stream()
            .anyMatch(issue -> JavaSemanticRules.UNRESOLVED_TYPE.id().equals(issue.code())));
    }

    @Test
    public void unresolvedTypeDiagnosticsOfferImportsAwayFromTheCaret() {
        source("p/A.java", """
            package p;
            class A {
                ArrayList<String> names;
            }
            """);
        TextDocumentSnapshot document = documents.get("p/A.java");
        int start = document.text().indexOf("ArrayList");
        TextEditorDiagnostic unresolved = diagnostic(document, start, start + "ArrayList<String>".length(),
            "SEM_UNRESOLVED_TYPE");
        CodeAction action = single(actions("p/A.java", new CodeActionRequest(new TextRange(0, 0),
            List.of(unresolved))));
        assertEquals("Import 'java.util.ArrayList'", action.title());
        assertEquals(List.of(unresolved), action.diagnostics());
    }

    @Test
    public void cancellationDuringAnalysisStopsDiscovery() {
        source("p/A.java", """
            package p;
            class A { ArrayList<String> names; }
            """);
        var cancellation = new CancellationTokenSource();
        var context = new FeatureRequestContext(store().capture(), documents.get("p/A.java"), cancellation.token(),
            Deadline.none());
        var actions = new JavaCodeActions(context, captured -> {
            cancellation.cancel();
            return services.capture(new FeatureRequestContext(captured.workspaceSnapshot(),
                captured.documentSnapshot(), CancellationToken.none(), Deadline.none()));
        });

        int offset = text("p/A.java").indexOf("ArrayList") + 1;
        assertThrows(CancellationException.class, () -> actions.discover(CodeActionRequest.at(offset)));
    }

    private List<CodeAction> actionsAt(String file, String marker) {
        int offset = text(file).indexOf(marker);
        assertTrue(offset >= 0, marker);
        return actions(file, CodeActionRequest.at(offset + 1));
    }

    private List<CodeAction> actions(String file, CodeActionRequest request) {
        return services.actions(context(file), request).value();
    }

    private CodeAction resolve(String file, CodeAction action) {
        return services.resolve(context(file), action).value();
    }

    private String applied(String file, CodeAction action) {
        assertNotNull(action.edit(), () -> String.valueOf(action.unavailableReason()));
        WorkspaceChange.TextEdit change = (WorkspaceChange.TextEdit) action.edit().changes().getFirst();
        assertEquals(1, action.edit().changes().size());
        assertSame(documents.get(file), change.expected());
        var builder = new StringBuilder(change.expected().text());
        change.replacements().stream()
            .sorted(Comparator.comparingInt((TextReplacement replacement) -> replacement.range().start).reversed())
            .forEach(replacement -> builder.replace(replacement.range().start, replacement.range().end,
                replacement.text()));
        return builder.toString();
    }

    private static TextEditorDiagnostic diagnostic(TextDocumentSnapshot snapshot, int start, int end, String code) {
        return new TextEditorDiagnostic(Location.TextLocation.from(snapshot, start, end), DiagnosticSeverity.WARNING,
            code, "message", "railroad:test", DiagnosticOrigin.INSPECTION, Set.of(), List.of(), null);
    }

    private FeatureRequestContext context(String file) {
        return new FeatureRequestContext(store().capture(), documents.get(file), CancellationToken.none(),
            Deadline.none());
    }

    private String text(String file) {
        return documents.get(file).text();
    }

    private List<String> unusedImportDiagnostics(String file) {
        return new JavaDiagnosticsProvider(null, null, services::capture).compute(context(file)).value().stream()
            .filter(diagnostic -> JavaCodeActions.UNUSED_IMPORT.equals(diagnostic.code()))
            .map(diagnostic -> text(file).substring(diagnostic.location().range().start,
                diagnostic.location().range().end))
            .toList();
    }

    private List<TextEditorDiagnostic> missingImplementations(String file) {
        return new JavaDiagnosticsProvider(null, null, services::capture).compute(context(file)).value().stream()
            .filter(diagnostic -> JavaSemanticRules.MISSING_METHOD_IMPLEMENTATIONS.id().equals(diagnostic.code()))
            .toList();
    }

    private void source(String file, String text) {
        var uri = DocumentUri.fromPath(directory.resolve(root + file));
        var document = new TextDocumentSnapshot(DocumentId.create(), uri, DocumentVersion.initial(), "java",
            DocumentOrigin.original(uri), text, StandardCharsets.UTF_8);
        documents.put(file, document);
        store().publishBacking(document);
    }

    private TextDocumentSnapshot overlay(String file, String text) {
        TextDocumentSnapshot saved = documents.get(file);
        var document = new TextDocumentSnapshot(saved.id(), saved.uri(), saved.version().next(), "java",
            saved.origin(), text, StandardCharsets.UTF_8);
        documents.put(file, document);
        store().publishOverlay(document);
        return document;
    }

    private DefaultDocumentStore store() {
        if (store == null) {
            var configuration = new WorkspaceConfigurationSnapshot(0, Set.of("main"),
                Map.of("module.main.sources", directory.resolve(root).toString()));
            store = new DefaultDocumentStore("code-actions", configuration);
        }

        return store;
    }
}
