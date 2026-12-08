package dev.railroadide.railroad.project.facet.detector;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.gradle.model.GradleBuildModel;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.project.facet.data.MinecraftModFacetData;
import dev.railroadide.railroad.utility.ProjectPathIdentityUtils;
import dev.railroadide.railroadplugin.dto.RailroadModule;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A directory of a project that may contain a mod, with the dependencies Gradle resolved for it.
 *
 * @param directory the module directory
 * @param model the imported Gradle module, or null before the project is imported
 * @param properties the values of the {@code gradle.properties} files that apply to the module, with the Minecraft
 *            version of the version catalog as a default
 * @param declared the Minecraft and mod loader dependencies written in the build script of the module
 */
public record ModModule(
    Path directory,
    @Nullable RailroadModule model,
    Properties properties,
    List<Dependency> declared
) {
    private static final String MINECRAFT_VERSION = "minecraft_version";
    private static final Pattern CATALOG_VERSION = Pattern.compile("(?m)^\\s*minecraft\\s*=\\s*\"([^\"]+)\"");
    private static final List<String> RESOURCE_DIRECTORIES = List.of("src/main/resources", "src/main/templates");
    private static final List<String> ASSET_DIRECTORIES = List.of(
        "src/main/resources", "src/client/resources", "src/main/generated", "src/generated/resources");
    private static final Pattern PLACEHOLDER = Pattern.compile(
        "\\$\\{(?:(?:project|rootProject)\\.)?(\\w+)}");
    private static final Pattern COMMENT = Pattern.compile("(?ms)^\\s*//.*?$|/\\*.*?\\*/");
    private static final Pattern COORDINATES = Pattern.compile(
        "[\"'](com\\.mojang|net\\.minecraftforge|net\\.neoforged):(minecraft|forge|neoforge):([\\w.+-]+)[\"':@]");
    private static final Pattern LOOM_MAPPINGS = Pattern.compile("-[a-z]\\w*\\.[a-z].*");
    private static final Pattern TABLE_START = Pattern.compile("(?m)^(?=[ \\t]*\\[)");
    private static final Pattern TOML_STRING = Pattern.compile(
        "(?ms)^[ \\t]*(\\w+)[ \\t]*=[ \\t]*('''|\"\"\"|'|\")(.*?)\\2");

    /**
     * Lists the modules of a project, starting with the root. Before the project is imported, these are its root and
     * the directories directly inside it.
     *
     * @param project the project to inspect
     * @return modules in detection order
     * @throws IOException if the project directory cannot be listed
     */
    public static List<ModModule> of(Project project) throws IOException {
        Path root = project.getPath();
        Optional<GradleBuildModel> imported = project.getGradleManager().isGradleProject()
            ? project.getGradleManager().getGradleModelService().getCachedModel()
            : Optional.empty();
        List<ModModule> modules = new ArrayList<>();
        if (imported.isPresent() && imported.get().project() != null) {
            for (RailroadModule module : imported.get().project().getModules()) {
                modules.add(create(root, module.getProjectDir(), module));
            }

            return modules;
        }

        modules.add(create(root, root, null));
        try (Stream<Path> children = Files.list(root)) {
            for (Path child : children.filter(Files::isDirectory).sorted().toList()) {
                modules.add(create(root, child, null));
            }
        }

        return modules;
    }

    private static ModModule create(Path root, Path directory, @Nullable RailroadModule model) {
        Properties properties = new Properties();
        loadCatalogVersion(root, properties);
        loadProperties(root, properties);
        if (!directory.equals(root)) {
            loadProperties(directory, properties);
        }

        return new ModModule(directory, model, properties, declaredDependencies(directory, properties));
    }

    private static void loadCatalogVersion(Path root, Properties properties) {
        Path catalog = root.resolve("gradle").resolve("libs.versions.toml");
        if (!Files.isRegularFile(catalog))
            return;

        try {
            CATALOG_VERSION.matcher(Files.readString(catalog)).results().findFirst()
                .ifPresent(match -> properties.setProperty(MINECRAFT_VERSION, match.group(1)));
        } catch (IOException exception) {
            Railroad.LOGGER.warn("Failed to read {}", catalog, exception);
        }
    }

    private static void loadProperties(Path directory, Properties properties) {
        Path file = directory.resolve("gradle.properties");
        if (!Files.isRegularFile(file))
            return;

        try (Reader reader = Files.newBufferedReader(file)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException exception) {
            Railroad.LOGGER.warn("Failed to read {}", file, exception);
        }
    }

    private static List<Dependency> declaredDependencies(Path directory, Properties properties) {
        List<Dependency> dependencies = new ArrayList<>();
        for (String name : GradleFacetDetector.BUILD_FILES) {
            Path file = directory.resolve(name);
            if (!Files.isRegularFile(file))
                continue;

            try {
                COORDINATES.matcher(expand(COMMENT.matcher(Files.readString(file)).replaceAll(""), properties))
                    .results()
                    .forEach(match -> dependencies.add(
                        new Dependency(match.group(1), match.group(2), match.group(3))));
            } catch (IOException exception) {
                Railroad.LOGGER.warn("Failed to read {}", file, exception);
            }
        }

        return dependencies;
    }

    /**
     * Finds the Minecraft version that a file of a project targets, which can differ between modules.
     *
     * @param project the project containing the file
     * @param file the file
     * @return the version of the innermost module that has one, or the version that every other module agrees on
     * @throws IOException if the project directory cannot be listed
     */
    public static Optional<String> minecraftVersion(Project project, Path file) throws IOException {
        Path target = ProjectPathIdentityUtils.normalize(file);
        List<ModModule> modules = of(project);
        List<ModModule> containing = modules.stream()
            .filter(module -> target.startsWith(ProjectPathIdentityUtils.normalize(module.directory())))
            .sorted(Comparator.comparingInt((ModModule module) -> module.directory().getNameCount()).reversed())
            .toList();
        Optional<String> resolved = containing.stream().map(ModModule::dependencyMinecraftVersion)
            .filter(Objects::nonNull).findFirst();
        if (resolved.isPresent())
            return resolved;

        List<String> versions = modules.stream().map(ModModule::dependencyMinecraftVersion)
            .filter(Objects::nonNull).distinct().toList();
        if (versions.size() == 1)
            return Optional.of(versions.getFirst());

        return containing.stream().map(ModModule::minecraftVersion).filter(Objects::nonNull).findFirst();
    }

    /**
     * Finds a main resource of the module.
     *
     * @param path path below the resource directory
     * @return the existing file, if any
     */
    public Optional<Path> resource(String path) {
        Stream<Path> imported = model == null
            ? Stream.empty()
            : model.getContentRoots().stream().filter(root -> "main".equals(root.getSourceSetName()))
                .flatMap(root -> root.getResourceDirectories().stream())
                .filter(resources -> !resources.isGenerated())
                .map(resources -> resources.getDirectory().toPath());
        return Stream.concat(RESOURCE_DIRECTORIES.stream().map(directory::resolve), imported)
            .map(resources -> resources.resolve(path))
            .filter(Files::isRegularFile).findFirst();
    }

    /**
     * Lists the resource directories of the module that contain assets, including generated ones. Before the project is
     * imported, these are the usual directories of the mod loaders.
     *
     * @return existing directories, each with an {@code assets} directory inside
     */
    public List<Path> assetDirectories() {
        Stream<Path> imported = model == null
            ? Stream.empty()
            : model.getContentRoots().stream()
                .flatMap(root -> root.getResourceDirectories().stream())
                .map(resources -> resources.getDirectory().toPath());
        return Stream.concat(ASSET_DIRECTORIES.stream().map(directory::resolve), imported)
            .filter(resources -> Files.isDirectory(resources.resolve("assets")))
            .distinct().toList();
    }

    /**
     * Finds the version of a dependency that Gradle resolved, or that the build script declares if Gradle has not
     * resolved it.
     *
     * @param group group of the dependency
     * @param name selects the dependency by name
     * @return the version of the first match, or null if there is none
     */
    public @Nullable String dependencyVersion(String group, Predicate<String> name) {
        Stream<Dependency> resolved = model == null
            ? Stream.empty()
            : model.getConfigurations().stream()
                .flatMap(configuration -> configuration.getDependencies().stream())
                .filter(dependency -> dependency.getVersion() != null)
                .map(dependency -> new Dependency(dependency.getGroup(), dependency.getName(),
                    dependency.getVersion()));
        return Stream.concat(resolved, declared.stream())
            .filter(dependency -> group.equals(dependency.group()) && name.test(dependency.name()))
            .map(Dependency::version)
            .findFirst().orElse(null);
    }

    /**
     * Returns the version of Minecraft the module is built against.
     *
     * @return the version of its dependencies, the {@code minecraft_version} Gradle property that the mod templates of
     *         every loader declare, the {@code minecraft} version of the version catalog, or null if none is known
     */
    public @Nullable String minecraftVersion() {
        String resolved = dependencyMinecraftVersion();
        if (resolved != null)
            return resolved;

        String declaredVersion = properties.getProperty(MINECRAFT_VERSION);
        return declaredVersion == null || declaredVersion.isBlank() ? null : declaredVersion.strip();
    }

    private @Nullable String dependencyMinecraftVersion() {
        // Loom publishes the game it processed with the mappings appended to its version.
        String loom = dependencyVersion("net.minecraft", name -> name.startsWith("minecraft-"));
        if (loom != null)
            return LOOM_MAPPINGS.matcher(loom).replaceFirst("");

        String vanilla = dependencyVersion("com.mojang", "minecraft"::equals);
        if (vanilla != null)
            return vanilla;

        String neoforge = NeoforgeFacetDetector.neoforgeVersion(this);
        String neoforgeGame = neoforge == null ? null : NeoforgeFacetDetector.minecraftVersion(neoforge);
        if (neoforgeGame != null)
            return neoforgeGame;

        String forge = dependencyVersion("net.minecraftforge", "forge"::equals);
        if (forge != null && forge.contains("-"))
            return forge.substring(0, forge.indexOf('-'));

        String neoform = dependencyVersion("net.neoforged", "neoform"::equals);
        return neoform != null && neoform.contains("-") ? neoform.substring(0, neoform.lastIndexOf('-')) : null;
    }

    /**
     * Replaces <code>${name}</code> placeholders with Gradle properties, keeping those without a value.
     *
     * @param text text of a resource that the build expands
     * @return expanded text
     */
    public String expand(String text) {
        return expand(text, properties);
    }

    private static String expand(String text, Properties properties) {
        return PLACEHOLDER.matcher(text).replaceAll(match -> Matcher.quoteReplacement(
            properties.getProperty(match.group(1), match.group())));
    }

    /**
     * Copies the metadata of the first mod declared in a {@code mods.toml} file.
     *
     * @param toml content of the file
     * @param data receives the metadata
     */
    public void readModsToml(String toml, MinecraftModFacetData data) {
        Map<String, String> values = new HashMap<>();
        boolean modFound = false;
        for (String table : TABLE_START.split(toml)) {
            boolean mod = table.stripLeading().startsWith("[[mods]]");
            if (table.stripLeading().startsWith("[") && (!mod || modFound))
                continue;

            modFound |= mod;
            TOML_STRING.matcher(table).results()
                .forEach(match -> values.putIfAbsent(match.group(1), expand(match.group(3).strip())));
        }

        data.setModId(values.getOrDefault("modId", ""));
        data.setVersion(values.getOrDefault("version", ""));
        data.setDisplayName(values.getOrDefault("displayName", data.getModId()));
        data.setDescription(values.getOrDefault("description", ""));
        data.setAuthors(values.getOrDefault("authors", ""));
        data.setContributors(values.getOrDefault("credits", ""));
        data.setLicense(values.getOrDefault("license", ""));
        data.setLogoPath(values.getOrDefault("logoFile", ""));
        data.setWebsiteUrl(values.getOrDefault("displayURL", ""));
        data.setIssuesUrl(values.getOrDefault("issueTrackerURL", ""));
    }

    /**
     * A dependency on an external module.
     *
     * @param group group of the dependency
     * @param name name of the dependency
     * @param version version of the dependency
     */
    public record Dependency(String group, String name, String version) {
    }
}
