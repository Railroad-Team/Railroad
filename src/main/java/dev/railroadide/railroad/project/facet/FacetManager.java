package dev.railroadide.railroad.project.facet;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.project.facet.data.FabricFacetData;
import dev.railroadide.railroad.project.facet.data.ForgeFacetData;
import dev.railroadide.railroad.project.facet.data.GradleFacetData;
import dev.railroadide.railroad.project.facet.data.JavaFacetData;
import dev.railroadide.railroad.project.facet.data.MavenFacetData;
import dev.railroadide.railroad.project.facet.data.NeoforgeFacetData;
import dev.railroadide.railroad.project.facet.detector.FabricFacetDetector;
import dev.railroadide.railroad.project.facet.detector.ForgeFacetDetector;
import dev.railroadide.railroad.project.facet.detector.GradleFacetDetector;
import dev.railroadide.railroad.project.facet.detector.JavaFacetDetector;
import dev.railroadide.railroad.project.facet.detector.MavenFacetDetector;
import dev.railroadide.railroad.project.facet.detector.NeoforgeFacetDetector;
import org.jetbrains.annotations.NotNull;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Utility class for managing project facets and their detection.
 * <p>
 * The FacetManager is responsible for registering facet types and detectors, scanning projects for applicable facets,
 * and providing access to all known facet types and detectors. It is not instantiable.
 * </p>
 */
public class FacetManager {
    private static final Map<String, FacetType<?>> TYPES = new ConcurrentHashMap<>();
    private static final List<FacetDetector<?>> DETECTORS = new CopyOnWriteArrayList<>();
    private static final ExecutorService SCAN_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        var thread = new Thread(runnable, "railroad-facet-scanner");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });

    /**
     * The facet type for Java language support.
     */
    public static final FacetType<JavaFacetData> JAVA = registerFacet(
        new FacetType.Builder<>("java", JavaFacetData.class)
            .name("Java")
            .description("Java programming language support")
            .build(),
        new JavaFacetDetector());
    /**
     * The facet type for Gradle build system support.
     */
    public static final FacetType<GradleFacetData> GRADLE = registerFacet(
        new FacetType.Builder<>("gradle", GradleFacetData.class)
            .name("Gradle")
            .description("Gradle build system support")
            .build(),
        new GradleFacetDetector());
    /**
     * The facet type for Maven build system support.
     */
    public static final FacetType<MavenFacetData> MAVEN = registerFacet(
        new FacetType.Builder<>("maven", MavenFacetData.class)
            .name("Maven")
            .description("Maven build system support")
            .build(),
        new MavenFacetDetector());
    /**
     * The facet type for Fabric modding platform support.
     */
    public static final FacetType<FabricFacetData> FABRIC = registerFacet(
        new FacetType.Builder<>("fabric", FabricFacetData.class)
            .name("Fabric")
            .description("Fabric modding platform support")
            .build(),
        new FabricFacetDetector());
    /**
     * The facet type for Minecraft Forge modding platform support.
     */
    public static final FacetType<ForgeFacetData> FORGE = registerFacet(
        new FacetType.Builder<>("forge", ForgeFacetData.class)
            .name("Forge")
            .description("Minecraft Forge modding platform support")
            .build(),
        new ForgeFacetDetector());
    /**
     * The facet type for NeoForge modding platform support.
     */
    public static final FacetType<NeoforgeFacetData> NEOFORGE = registerFacet(
        new FacetType.Builder<>("neoforge", NeoforgeFacetData.class)
            .name("NeoForge")
            .description("NeoForge modding platform support")
            .build(),
        new NeoforgeFacetDetector());

    private FacetManager() {
        throw new UnsupportedOperationException("FacetManager is a utility class and cannot be instantiated");
    }

    /**
     * Registers a new facet type.
     *
     * @param <D> the facet data type
     * @param type the facet type to register
     * @return the registered type
     * @throws IllegalArgumentException if the type or its ID is missing, or the ID is already registered
     */
    public static <D> FacetType<D> registerType(FacetType<D> type) {
        if (type == null || type.id() == null || type.id().isEmpty())
            throw new IllegalArgumentException("Facet type and its ID must not be null or empty");

        if (TYPES.containsKey(type.id()))
            throw new IllegalArgumentException("Facet type with ID '" + type.id() + "' is already registered");

        TYPES.put(type.id(), type);
        return type;
    }

    /**
     * Retrieves a facet type by its ID.
     *
     * @param id the ID of the facet type
     * @return the facet type, or null if not found
     */
    public static FacetType<?> getType(String id) {
        if (id == null || id.isEmpty())
            throw new IllegalArgumentException("Facet type ID must not be null or empty");

        return TYPES.get(id);
    }

    /**
     * Registers a new facet detector.
     *
     * @param detector the facet detector to register
     */
    public static void registerDetector(FacetDetector<?> detector) {
        if (detector == null)
            throw new IllegalArgumentException("Facet detector must not be null");

        DETECTORS.add(detector);
    }

    /**
     * Retrieves all registered facet detectors.
     *
     * @return a list of registered facet detectors
     */
    public static List<FacetDetector<?>> getDetectors() {
        return List.copyOf(DETECTORS);
    }

    /**
     * Retrieves all registered facet types.
     *
     * @return an immutable snapshot of the registered facet types
     */
    public static List<FacetType<?>> getTypes() {
        return List.copyOf(TYPES.values());
    }

    /**
     * Registers a facet type and the detector that supplies its data.
     *
     * @param <D> the facet data type
     * @param facetType the type to register
     * @param detector the detector to register after the type
     * @return the registered facet type
     * @throws IllegalArgumentException if either argument is null or the type cannot be registered
     */
    public static <D> FacetType<D> registerFacet(@NotNull FacetType<D> facetType, @NotNull FacetDetector<D> detector) {
        if (facetType == null)
            throw new IllegalArgumentException("Facet type must not be null");

        if (detector == null)
            throw new IllegalArgumentException("Facet detector must not be null");

        FacetType<D> registered = registerType(facetType);
        registerDetector(detector);

        return registered;
    }

    /**
     * Runs all registered detectors on the background scanner thread.
     * Detector failures are logged and do not prevent subsequent detectors from running.
     * If several detectors return the same type, the last result replaces the earlier data.
     *
     * @param project the project to inspect
     * @return a future containing an immutable collection of detected facets, one per type
     */
    public static CompletableFuture<Collection<Facet<?>>> scan(@NotNull Project project) {
        return CompletableFuture.supplyAsync(() -> {
            Map<FacetType<?>, Facet<?>> facets = new LinkedHashMap<>();
            for (FacetDetector<?> detector : DETECTORS) {
                try {
                    detector.detect(project).ifPresent(facet -> facets.put(facet.getType(), facet));
                } catch (Throwable error) {
                    Railroad.LOGGER.error(
                        "Facet detector {} failed for project at {}",
                        detector.getClass().getSimpleName(),
                        project.getPath(),
                        error);
                }
            }

            if (facets.isEmpty()) {
                Railroad.LOGGER.warn("No facets detected for project at {}", project.getPath());
            } else {
                Railroad.LOGGER.info("Detected {} facets for project at {}", facets.size(), project.getPath());
            }

            return List.copyOf(facets.values());
        }, SCAN_EXECUTOR);
    }
}
