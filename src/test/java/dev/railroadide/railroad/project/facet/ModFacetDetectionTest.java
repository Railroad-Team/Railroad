package dev.railroadide.railroad.project.facet;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.gradle.model.GradleBuildModel;
import dev.railroadide.railroad.gradle.model.GradleModelListener;
import dev.railroadide.railroad.gradle.project.GradleManager;
import dev.railroadide.railroad.gradle.service.GradleModelService;
import dev.railroadide.railroad.plugin.spi.event.EventListener;
import dev.railroadide.railroad.project.FacetDetectedEvent;
import dev.railroadide.railroad.project.RailroadProject;
import dev.railroadide.railroad.project.facet.data.FabricFacetData;
import dev.railroadide.railroad.project.facet.data.ForgeFacetData;
import dev.railroadide.railroad.project.facet.data.NeoforgeFacetData;
import dev.railroadide.railroad.project.facet.detector.FabricFacetDetector;
import dev.railroadide.railroad.project.facet.detector.ForgeFacetDetector;
import dev.railroadide.railroad.project.facet.detector.NeoforgeFacetDetector;
import dev.railroadide.railroad.project.facet.detector.ModModule;
import dev.railroadide.railroadplugin.dto.RailroadContentRoot;
import dev.railroadide.railroadplugin.dto.RailroadDependency;
import dev.railroadide.railroadplugin.dto.RailroadModule;
import dev.railroadide.railroadplugin.dto.RailroadSourceDirectory;
import dev.railroadide.railroadplugin.dto.impl.BasicRailroadConfiguration;
import dev.railroadide.railroadplugin.dto.impl.BasicRailroadDependency;
import dev.railroadide.railroadplugin.dto.impl.BasicRailroadModule;
import dev.railroadide.railroadplugin.dto.impl.BasicRailroadProject;
import javafx.application.Platform;
import javafx.scene.image.WritableImage;
import org.gradle.tooling.model.internal.ImmutableDomainObjectSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

public class ModFacetDetectionTest {
    private static final String FORGE_TOML = """
        modLoader="javafml" #mandatory
        license="${mod_license}"
        [[dependencies.example]]
        modId="forge"
        [[mods]] #mandatory
        modId="${mod_id}" #mandatory
        authors="First, Second"
        description='''
        Two
        lines'''
        [[mods]]
        modId="second"
        """;

    private static final String NEOFORGE_TOML = FORGE_TOML.replace("\"forge\"", "\"neoforge\"");

    @TempDir
    public Path directory;

    private final FakeModels models = new FakeModels();
    private RailroadProject project;

    @BeforeAll
    public static void startJavaFx() throws Exception {
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyStarted) {
            Platform.runLater(started::countDown);
        }

        assertTrue(started.await(10, TimeUnit.SECONDS));
    }

    @BeforeEach
    public void createProject() throws Exception {
        write("build.gradle", "");
        write("gradle.properties", "minecraft_version=1.0\nmod_id=example\nmod_license=MIT\n");
        project = new RailroadProject(directory, "Mod", new WritableImage(1, 1));
        Field service = GradleManager.class.getDeclaredField("modelService");
        service.setAccessible(true);
        service.set(project.getGradleManager(), models);
    }

    @Test
    public void readsTheGameVersionLoomResolved() throws Exception {
        write("src/main/resources/fabric.mod.json", "{\"id\":\"example\",\"version\":\"1\"}");
        for (Map.Entry<String, String> version : Map.of(
            "1.21-net.fabricmc.yarn.1_21.1.21+build.2-v2", "1.21",
            "1.20.6-loom.mappings.1_20_6.layered+hash.2198-v2", "1.20.6",
            "1.21.5-pre1-net.fabricmc.yarn.1_21_5_pre1.1.21.5-pre1+build.1-v2", "1.21.5-pre1",
            "26.1-snapshot-3", "26.1-snapshot-3",
            "26.3", "26.3").entrySet()) {
            models.cached = model(module("", "net.fabricmc:fabric-loader:0.19.5",
                "net.minecraft:minecraft-common-9eb25c6385:" + version.getKey()));
            FabricFacetData data = fabric();
            assertEquals(version.getValue(), data.getMinecraftVersion());
            assertEquals("0.19.5", data.getLoaderVersion());
        }
    }

    @Test
    public void readsFabricMetadataWithSeveralAuthors() throws Exception {
        write("src/main/resources/fabric.mod.json", """
            {"id":"${mod_id}","version":"${version}","authors":["First",{"name":"Second"}],"license":["MIT","ISC"],
            "icon":{"16":"small.png"},"contact":{"homepage":"https://example.com"}}""");
        FabricFacetData data = fabric();
        assertEquals("example", data.getModId());
        assertEquals("example", data.getDisplayName());
        assertEquals("${version}", data.getVersion());
        assertEquals("First, Second", data.getAuthors());
        assertEquals("MIT, ISC", data.getLicense());
        assertEquals("small.png", data.getIconPath());
        assertEquals("https://example.com", data.getWebsiteUrl());
    }

    @Test
    public void readsTheGameVersionFromForge() throws Exception {
        write("src/main/resources/META-INF/mods.toml", FORGE_TOML);
        assertEquals("1.0", forge().getMinecraftVersion());

        models.cached = model(
            module("", "net.minecraftforge:forge:1.20.1-47.1.3_mapped_parchment_2023.07.16-1.20.1"));
        ForgeFacetData data = forge();
        assertEquals("1.20.1", data.getMinecraftVersion());
        assertEquals("47.1.3", data.getLoaderVersion());
        assertEquals("example", data.getModId());
        assertEquals("MIT", data.getLicense());
        assertEquals("First, Second", data.getAuthors());
        assertEquals("Two\nlines", data.getDescription());
        assertTrue(new NeoforgeFacetDetector().detect(project).isEmpty());
    }

    @Test
    public void derivesTheGameVersionFromNeoforge() {
        assertEquals("1.20.1", NeoforgeFacetDetector.minecraftVersion("1.20.1-47.1.106"));
        assertEquals("1.20.2", NeoforgeFacetDetector.minecraftVersion("20.2.3-beta"));
        assertEquals("1.21", NeoforgeFacetDetector.minecraftVersion("21.0.0-beta"));
        assertEquals("1.21.11", NeoforgeFacetDetector.minecraftVersion("21.11.48"));
        assertEquals("25w14craftmine", NeoforgeFacetDetector.minecraftVersion("0.25w14craftmine.3-beta"));
        assertEquals("26.1", NeoforgeFacetDetector.minecraftVersion("26.1.0.1-beta"));
        assertEquals("26.1.2", NeoforgeFacetDetector.minecraftVersion("26.1.2.130"));
        assertEquals("26.1-snapshot-6", NeoforgeFacetDetector.minecraftVersion("26.1.0.0-alpha.10+snapshot-6"));
        assertNull(NeoforgeFacetDetector.minecraftVersion("unknown"));
    }

    @Test
    public void tellsNeoforgeFromForgeWhenBothUseModsToml() throws Exception {
        write("src/main/resources/META-INF/mods.toml", NEOFORGE_TOML);
        assertEquals("1.0", neoforge().getMinecraftVersion());
        assertTrue(new ForgeFacetDetector().detect(project).isEmpty());

        write("src/main/resources/META-INF/mods.toml", FORGE_TOML);
        models.cached = model(module("", "net.neoforged:forge:1.20.1-47.1.106"));
        assertEquals("1.20.1", neoforge().getMinecraftVersion());
        assertTrue(new ForgeFacetDetector().detect(project).isEmpty());
    }

    @Test
    public void findsTheLoadersOfAMultiloaderProjectBeforeAndAfterItsImport() throws Exception {
        write("fabric/src/main/resources/fabric.mod.json", "{\"id\":\"example\",\"version\":\"1\"}");
        write("neoforge/src/main/templates/META-INF/neoforge.mods.toml", NEOFORGE_TOML);
        write("neoforge/gradle.properties", "minecraft_version=1.1\n");
        assertEquals("1.0", fabric().getMinecraftVersion());
        assertEquals("1.1", neoforge().getMinecraftVersion());

        models.cached = model(module(""), module("common"),
            module("fabric", "net.minecraft:minecraft-common-9eb25c6385:26.3"),
            module("neoforge", "net.neoforged:neoforge:26.3.0.76"));
        assertEquals("26.3", fabric().getMinecraftVersion());
        assertEquals("26.3", neoforge().getMinecraftVersion());
        assertEquals("26.3.0.76", neoforge().getLoaderVersion());
    }

    @Test
    public void readsVersionsFromTheBuildScriptWhenGradleCannotImportIt() throws Exception {
        write("src/main/resources/META-INF/mods.toml", FORGE_TOML);
        write("build.gradle", """
            // minecraft 'net.minecraftforge:forge:1.1-1.0'
            /* minecraft 'net.minecraftforge:forge:1.2-1.0' */
            minecraft 'net.minecraftforge:forge:1.15.2-31.2.47'
            """);
        assertEquals("1.15.2", forge().getMinecraftVersion());
        assertEquals("31.2.47", forge().getLoaderVersion());

        write("gradle.properties", "minecraft_version=1.20.4\nforge_version=49.0.19\n");
        write("build.gradle", "minecraft \"net.minecraftforge:forge:${project.minecraft_version}-${forge_version}\"");
        assertEquals("1.20.4", forge().getMinecraftVersion());
        assertEquals("49.0.19", forge().getLoaderVersion());

        write("build.gradle", "minecraft \"net.minecraftforge:forge:${unknown}\"");
        assertEquals("1.20.4", forge().getMinecraftVersion());
        assertNull(forge().getLoaderVersion());
    }

    @Test
    public void readsTheGameVersionOfAVersionCatalog() throws Exception {
        write("src/main/resources/fabric.mod.json", "{\"id\":\"example\",\"version\":\"1\"}");
        write("gradle.properties", "");
        assertNull(fabric().getMinecraftVersion());

        write("gradle/libs.versions.toml", """
            [versions]
            minecraft = "26.2"
            [libraries]
            minecraft = { module = "com.mojang:minecraft", version.ref = "minecraft" }
            """);
        assertEquals("26.2", fabric().getMinecraftVersion());
    }

    @Test
    public void findsTheGameVersionOfEachModule() throws Exception {
        models.cached = model(module(""), module("common", "net.neoforged:neoform:26.1.2-1"),
            module("fabric", "net.minecraft:minecraft-merged-a26c9a9f3c:26.1"),
            module("neoforge", "net.neoforged:neoforge:26.1.2.65-beta"));
        assertEquals("26.1.2", versionOf("common/src/main/resources/a.snbt"));
        assertEquals("26.1", versionOf("fabric/src/main/resources/a.snbt"));
        assertEquals("26.1.2", versionOf("neoforge/a.snbt"));
        assertEquals("1.0", versionOf("a.snbt"));

        models.cached = model(module(""), module("docs"), module("neoforge", "net.neoforged:neoforge:26.3.0.76"));
        assertEquals("26.3", versionOf("docs/a.snbt"));
        assertEquals("26.3", versionOf("a.snbt"));
    }

    @Test
    public void skipsUnreadableFabricMetadataAndUsesCustomResourceDirectories() throws Exception {
        write("broken/src/main/resources/fabric.mod.json", "{\"id\":");
        write("custom/assets/fabric.mod.json", "{\"id\":\"custom\",\"version\":\"1\"}");
        models.cached = model(module(""), module("broken"),
            module("custom", List.of(resources("testmod", "other"), resources("main", "custom/assets"))));
        assertEquals("custom", fabric().getModId());
    }

    @Test
    public void listsTheResourceDirectoriesThatContainAssets() throws Exception {
        write("src/main/resources/assets/mod/a.json", "{}");
        write("src/main/generated/assets/mod/a.json", "{}");
        write("src/client/resources/fabric.mod.json", "{}");
        write("other/src/generated/resources/assets/mod/a.json", "{}");
        assertEquals(List.of("src/main/resources", "src/main/generated", "other/src/generated/resources"),
            assetDirectories());

        write("custom/assets/mod/a.json", "{}");
        write("empty/a.json", "{}");
        models.cached = model(module("", List.of(resources("main", "src/main/resources"), resources("main", "custom"),
            resources("main", "empty"))));
        assertEquals(List.of("src/main/resources", "src/main/generated", "custom"), assetDirectories());
    }

    private List<String> assetDirectories() throws Exception {
        List<String> paths = new ArrayList<>();
        for (ModModule module : ModModule.of(project)) {
            for (Path path : module.assetDirectories()) {
                paths.add(directory.toRealPath().relativize(path.toRealPath()).toString().replace('\\', '/'));
            }
        }

        return paths;
    }

    @Test
    public void updatesOnlyTheChangedFacetsAfterAnImport() throws Exception {
        write("src/main/resources/META-INF/neoforge.mods.toml", NEOFORGE_TOML);
        List<String> detected = new CopyOnWriteArrayList<>();
        EventListener<FacetDetectedEvent> listener = event -> {
            if (event.project() == project) {
                detected.add(event.facet().getType().id());
            }
        };

        Railroad.EVENT_BUS.subscribe(FacetDetectedEvent.class, listener);
        try {
            Method discover = RailroadProject.class.getDeclaredMethod("discoverFacets");
            discover.setAccessible(true);
            discover.invoke(project);
            project.awaitFacetDiscovery();
            assertEquals("1.0", project.getFacet(FacetManager.NEOFORGE).orElseThrow().getData().getMinecraftVersion());
            assertTrue(detected.containsAll(List.of("gradle", "neoforge")));
            detected.clear();

            models.publish(model(module("", "net.neoforged:neoforge:21.5.101")));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (detected.isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }

            assertEquals(List.of("neoforge"), detected);
            assertEquals("1.21.5",
                project.getFacet(FacetManager.NEOFORGE).orElseThrow().getData().getMinecraftVersion());
            assertTrue(project.hasFacet(FacetManager.GRADLE));
            assertEquals(1, models.listeners.size());
        } finally {
            Railroad.EVENT_BUS.unsubscribe(FacetDetectedEvent.class, listener);
        }
    }

    private FabricFacetData fabric() {
        return new FabricFacetDetector().detect(project).orElseThrow().getData();
    }

    private ForgeFacetData forge() {
        return new ForgeFacetDetector().detect(project).orElseThrow().getData();
    }

    private NeoforgeFacetData neoforge() {
        return new NeoforgeFacetDetector().detect(project).orElseThrow().getData();
    }

    private void write(String path, String content) throws Exception {
        Path file = directory.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private GradleBuildModel model(RailroadModule... modules) {
        return new GradleBuildModel("9.7.0", directory, null,
            new BasicRailroadProject("mod", null, null, List.of(modules), null));
    }

    private String versionOf(String file) throws Exception {
        write(file, "{}");
        return ModModule.minecraftVersion(project, directory.resolve(file)).orElseThrow();
    }

    private RailroadContentRoot resources(String sourceSet, String path) {
        RailroadSourceDirectory resources = proxy(RailroadSourceDirectory.class,
            Map.of("isGenerated", false, "getDirectory", directory.resolve(path).toFile()));
        return proxy(RailroadContentRoot.class, Map.of("getSourceSetName", sourceSet, "getResourceDirectories",
            ImmutableDomainObjectSet.of(List.of(resources))));
    }

    private static <T> T proxy(Class<T> type, Map<String, Object> values) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
            (proxy, method, arguments) -> switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == arguments[0];
                default -> values.get(method.getName());
            }));
    }

    private RailroadModule module(String path, String... dependencies) {
        return module(path, List.of(), dependencies);
    }

    private RailroadModule module(String path, List<RailroadContentRoot> roots, String... dependencies) {
        List<RailroadDependency> resolved = Arrays.stream(dependencies).map(dependency -> dependency.split(":", 3))
            .<RailroadDependency>map(
                parts -> new BasicRailroadDependency(null, parts[0], parts[1], parts[2], null, null, List.of()))
            .toList();
        var classpath = new BasicRailroadConfiguration("compileClasspath", null, true, false, true, true, List.of(),
            Map.of(), null, resolved, List.of());
        return new BasicRailroadModule(path, null, ":" + path, directory.resolve(path).toFile(), null, null, null,
            roots, List.of(), List.of(), List.of(), List.of(classpath), List.of(), null, null, List.of());
    }

    private static final class FakeModels implements GradleModelService {
        private final List<GradleModelListener> listeners = new CopyOnWriteArrayList<>();
        private volatile GradleBuildModel cached;

        private void publish(GradleBuildModel model) {
            cached = model;
            listeners.forEach(listener -> listener.modelReloadSucceeded(model));
        }

        @Override
        public CompletableFuture<GradleBuildModel> refreshModel(boolean force) {
            return CompletableFuture.completedFuture(cached);
        }

        @Override
        public Optional<GradleBuildModel> getCachedModel() {
            return Optional.ofNullable(cached);
        }

        @Override
        public void addListener(GradleModelListener listener) {
            listeners.add(listener);
        }

        @Override
        public void removeListener(GradleModelListener listener) {
            listeners.remove(listener);
        }
    }
}
