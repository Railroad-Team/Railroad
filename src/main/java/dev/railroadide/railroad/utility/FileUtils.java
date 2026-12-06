package dev.railroadide.railroad.utility;

import com.kodedu.terminalfx.Terminal;
import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.Services;
import dev.railroadide.railroad.ide.ui.setup.TerminalFactory;
import dev.railroadide.railroad.ui.id.UIIds;
import javafx.scene.Node;
import javafx.scene.control.Tab;
import org.kordamp.ikonli.fontawesome6.FontAwesomeRegular;
import org.kordamp.ikonli.javafx.FontIcon;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.CopyOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Utility class for file operations.
 */
public final class FileUtils {
    private FileUtils() {
        throw new UnsupportedOperationException("Instantiated utility class");
    }

    /**
     * Gets the file extension from a given path.
     *
     * @param path the path to the file
     * @return the file extension, or null if there is no extension
     */
    public static String getExtension(Path path) {
        return getExtension(path.toString());
    }

    /**
     * Gets the file extension from a given path as a string.
     *
     * @param path the path to the file as a string
     * @return the file extension, or null if there is no extension
     */
    public static String getExtension(String path) {
        int lastDotIndex = path.lastIndexOf('.');
        return lastDotIndex > 0 ? path.substring(lastDotIndex + 1) : null;
    }

    /**
     * Copies the content of a URL to a file.
     *
     * @param url the URL to copy from
     * @param path the path to the file to copy to
     * @throws RuntimeException if an error occurs during copying
     */
    public static void copyUrlToFile(String url, Path path) throws RuntimeException {
        try (InputStream in = new URI(url).toURL().openStream()) {
            Files.copy(in, path, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | URISyntaxException exception) {
            throw new RuntimeException("Failed to copy URL to file", exception);
        }
    }

    /**
     * Updates a key-value pair in a properties file.
     *
     * @param key the key to update
     * @param value the new value for the key
     * @param file the properties file to update
     * @throws IOException if an error occurs during file operations
     */
    public static void updateKeyValuePair(String key, String value, Path file) throws IOException {
        var stringBuilder = new StringBuilder();

        boolean found = false;
        List<String> lines = Files.readAllLines(file);
        for (String line : lines) {
            if (line.startsWith(key + "=")) {
                found = true;
                line = key + "=" + value;
            }

            stringBuilder.append(line).append("\n");
        }

        if (!found) {
            stringBuilder.append(key).append("=").append(value).append("\n");
        }

        Files.writeString(file, stringBuilder.toString());
    }

    /**
     * Unzips a ZIP file to a specified directory.
     *
     * @param fileZip the path to the ZIP file
     * @param dstDir the destination directory where the contents will be extracted
     * @throws IOException if an error occurs during unzipping
     */
    public static void unzipFile(Path fileZip, Path dstDir) throws IOException {
        try (var zipInputStream = new ZipInputStream(Files.newInputStream(fileZip))) {
            ZipEntry zipEntry = zipInputStream.getNextEntry();
            while (zipEntry != null) {
                Path newFile = resolveZipEntryPath(dstDir, zipEntry);
                if (zipEntry.isDirectory()) {
                    Files.createDirectories(newFile);
                    if (!Files.isDirectory(newFile))
                        throw new IOException("Failed to create directory " + newFile);
                } else {
                    Path parent = newFile.getParent();
                    Files.createDirectories(parent);
                    if (!Files.isDirectory(parent))
                        throw new IOException("Failed to create directory " + parent);

                    Files.copy(zipInputStream, newFile, StandardCopyOption.REPLACE_EXISTING);
                }

                zipEntry = zipInputStream.getNextEntry();
            }

            zipInputStream.closeEntry();
        }
    }

    /**
     * Resolves the path for a ZIP entry to ensure it does not escape the destination directory.
     *
     * @param destinationDir the destination directory
     * @param zipEntry the ZIP entry to resolve
     * @return the resolved path for the ZIP entry
     * @throws IOException if the resolved path is outside the destination directory
     */
    public static Path resolveZipEntryPath(Path destinationDir, ZipEntry zipEntry) throws IOException {
        Path destFile = Path.of(destinationDir.toString(), zipEntry.getName());

        if (!destFile.normalize().startsWith(destinationDir))
            throw new IOException("Bad zip entry: " + zipEntry.getName());

        return destFile;
    }

    /**
     * Copies a folder from source to destination.
     *
     * @param src the source folder path
     * @param dst the destination folder path
     * @throws RuntimeException if an error occurs during copying
     */
    public static void copyFolder(Path src, Path dst) throws RuntimeException {
        try (Stream<Path> files = Files.walk(src)) {
            files.forEach(source -> {
                try {
                    Path destination = dst.resolve(src.relativize(source));
                    if (Files.isDirectory(source)) {
                        Files.createDirectories(destination);
                    } else {
                        Files.copy(source, destination, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException exception) {
                    throw new RuntimeException("Failed to copy folder", exception);
                }
            });
        } catch (IOException exception) {
            throw new RuntimeException("Failed to copy folder", exception);
        }
    }

    /**
     * Deletes a folder and all its contents.
     *
     * @param folder the folder to delete
     * @throws RuntimeException if an error occurs during deletion
     */
    public static void deleteFolder(Path folder) throws RuntimeException {
        if (Files.notExists(folder))
            return;

        if (!Files.isDirectory(folder)) {
            try {
                Files.deleteIfExists(folder);
            } catch (IOException exception) {
                throw new RuntimeException("Failed to delete file", exception);
            }

            return;
        }

        try (Stream<Path> paths = Files.walk(folder)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException exception) {
                    throw new RuntimeException("Failed to delete folder", exception);
                }
            });
        } catch (IOException exception) {
            throw new RuntimeException("Failed to delete folder", exception);
        }
    }

    /**
     * Checks if a directory is empty, including its subdirectories.
     *
     * @param directory the directory to check
     * @param onEmpty action to perform if the directory is empty
     * @param onNotEmpty action to perform if the directory is not empty
     * @return true if the directory is empty, false otherwise
     */
    public static boolean isDirectoryEmpty(Path directory, Runnable onEmpty, Runnable onNotEmpty) {
        try {
            if (Files.notExists(directory)) {
                if (directory.toFile().mkdirs()) { // We use IO instead of NIO so that we block the thread until it's
                                                   // created
                    onEmpty.run();
                    return true;
                }

                onNotEmpty.run();
                return false;
            }

            try (Stream<Path> paths = Files.list(directory)) {
                List<Path> pathList = paths.toList();
                if (pathList.isEmpty()) {
                    onEmpty.run();
                    return true;
                } else {
                    for (Path path : pathList) {
                        if (Files.isDirectory(path)) {
                            if (!isDirectoryEmpty(path)) {
                                onNotEmpty.run();
                                return false;
                            }
                        } else {
                            onNotEmpty.run();
                            return false;
                        }
                    }
                }
            }

            onEmpty.run();
            return true;
        } catch (IOException exception) {
            return false; // If we can't read the directory, we assume it's not empty
        }
    }

    /**
     * Checks if a directory is empty, including its subdirectories.
     *
     * @param directory the directory to check
     * @param onEmpty action to perform if the directory is empty
     * @return true if the directory is empty, false otherwise
     */
    public static boolean isDirectoryEmpty(Path directory, Runnable onEmpty) {
        return isDirectoryEmpty(directory, onEmpty, () -> {
        });
    }

    /**
     * Checks if a directory is empty, including its subdirectories.
     *
     * @param directory the directory to check
     * @return true if the directory is empty, false otherwise
     */
    public static boolean isDirectoryEmpty(Path directory) {
        return isDirectoryEmpty(directory, () -> {
        });
    }

    /**
     * Gets an icon representing the file type based on its path.
     *
     * @param path the path to the file or directory
     * @return a Node representing the icon for the file type
     */
    public static Node getIcon(Path path) {
        if (Files.isDirectory(path))
            return new FontIcon(FontAwesomeRegular.FOLDER);

        String extension = getExtension(path.toString());
        if (extension == null)
            return new FontIcon(FontAwesomeRegular.FILE);

        extension = extension.toLowerCase(Locale.ROOT);

        return switch (extension) {
            case "png", "jpg", "jpeg", "gif", "bmp", "webp" -> new FontIcon(FontAwesomeRegular.FILE_IMAGE);
            case "mp4", "webm", "avi", "mov", "flv", "wmv", "mkv" -> new FontIcon(FontAwesomeRegular.FILE_VIDEO);
            case "mp3", "wav", "flac", "ogg", "m4a", "wma", "aac" -> new FontIcon(FontAwesomeRegular.FILE_AUDIO);
            case "zip", "rar", "7z", "tar", "gz", "xz", "bz2" -> new FontIcon(FontAwesomeRegular.FILE_ARCHIVE);
            case "csv", "tsv", "xls", "xlsx", "ods", "dbf", "sql", "json", "xml", "yaml", "yml" ->
                new FontIcon(FontAwesomeRegular.FILE_EXCEL);
            case "pdf" -> new FontIcon(FontAwesomeRegular.FILE_PDF);
            case "doc", "docx", "odt", "rtf", "txt", "md" -> new FontIcon(FontAwesomeRegular.FILE_WORD);
            case "ppt", "pptx", "odp" -> new FontIcon(FontAwesomeRegular.FILE_POWERPOINT);
            case "html", "htm", "css", "js", "ts", "java", "py", "c", "cpp", "h", "hpp", "cs", "php", "rb", "go", "rs",
                "kt", "swift", "dart", "groovy", "gradle", "kts", "sh", "bat", "cmd", "ps1" ->
                new FontIcon(FontAwesomeRegular.FILE_CODE);
            default -> new FontIcon(FontAwesomeRegular.FILE_ALT);
        };
    }

    /**
     * Checks if a file is a binary file.
     *
     * @param path the path to the file
     * @return true if the file is binary, false otherwise
     * @throws RuntimeException if an error occurs during file operations
     */
    public static boolean isBinaryFile(Path path) throws RuntimeException {
        try (var stream = Files.newInputStream(path)) {
            byte[] buffer = new byte[1024];
            return isBinaryContent(buffer, stream.read(buffer));
        } catch (IOException exception) {
            throw new RuntimeException("Failed to check if file is binary", exception);
        }
    }

    /**
     * Checks whether file content is binary using the same rule as {@link #isBinaryFile(Path)}: a NUL byte within
     * its first 1024 bytes.
     *
     * @param content file content
     * @param length number of valid bytes at the start of {@code content}; negative for none
     * @return true if the content is binary, false otherwise
     */
    public static boolean isBinaryContent(byte[] content, int length) {
        int limit = Math.min(Math.min(length, content.length), 1024);
        for (int i = 0; i < limit; i++) {
            if (content[i] == 0)
                return true;
        }

        return false;
    }

    /**
     * Checks if a file is an image file based on its extension.
     *
     * @param path the path to the file
     * @return true if the file is an image, false otherwise
     */
    public static boolean isImageFile(Path path) {
        String extension = getExtension(path.toString());
        return extension != null && switch (extension) {
            case "png", "jpg", "jpeg", "gif", "bmp", "webp" -> true;
            default -> false;
        };
    }

    /**
     * Opens a file or directory in the system's file explorer.
     *
     * @param path the path to the file or directory
     * @throws RuntimeException if an error occurs while opening the file or directory
     */
    public static void openInExplorer(Path path) throws RuntimeException {
        openInDefaultApplication(Files.isDirectory(path) ? path : path.getParent());
    }

    /**
     * Opens a file or directory in the default application associated with its type.
     *
     * @param path the path to the file or directory
     * @throws RuntimeException if an error occurs while opening the file or directory
     */
    public static void openInDefaultApplication(Path path) throws RuntimeException {
        Objects.requireNonNull(path, "Path cannot be null");
        Railroad.getHostServicess().showDocument(path.toAbsolutePath().normalize().toUri().toString());
    }

    /**
     * Gets the size of a file or directory.
     *
     * @param path the path to the file or directory
     * @return the size in bytes
     * @throws IOException if an error occurs while reading the file or directory
     */
    public static long getSize(Path path) throws IOException {
        return Files.size(path);
    }

    /**
     * Gets a human-readable representation of the size of a file or directory.
     *
     * @param path the path to the file or directory
     * @return a string representing the size in a human-readable format
     */
    public static String humanReadableByteCount(Path path) {
        try {
            return humanReadableByteCount(getSize(path));
        } catch (IOException exception) {
            return "0 B";
        }
    }

    /**
     * Converts a size in bytes to a human-readable format.
     *
     * @param size the size in bytes
     * @return a string representing the size in a human-readable format
     */
    private static String humanReadableByteCount(long size) {
        if (size <= 0)
            return "0 B";

        int unit = 1024;
        if (size < unit)
            return size + " B";

        int exp = (int) (Math.log(size) / Math.log(unit));
        String prefixes = "KMGTPE";
        exp = Math.min(exp, prefixes.length());
        char pre = prefixes.charAt(exp - 1);
        return String.format("%.1f %sB", size / Math.pow(unit, exp), pre);
    }

    /**
     * Copies the contents of a directory to another directory.
     *
     * @param src the source directory
     * @param dst the destination directory
     * @param options options specifying how the copy should be done
     * @throws RuntimeException if an error occurs during copying
     */
    public static void copyDirectoryContents(Path src, Path dst, CopyOption... options) {
        try (Stream<Path> files = Files.walk(src)) {
            files.forEach(source -> {
                try {
                    Path destination = dst.resolve(src.relativize(source));
                    if (Files.isDirectory(source)) {
                        Files.createDirectories(destination);
                    } else {
                        Files.copy(source, destination, options);
                    }
                } catch (IOException exception) {
                    throw new RuntimeException("Failed to copy directory contents", exception);
                }
            });
        } catch (IOException exception) {
            throw new RuntimeException("Failed to copy directory contents", exception);
        }
    }

    /**
     * Normalizes a collection of paths by converting them to absolute paths and removing duplicates.
     *
     * @param paths the collection of paths to normalize
     * @return a list of normalized paths
     */
    public static List<Path> normalizePaths(Collection<Path> paths) {
        if (paths == null || paths.isEmpty())
            return Collections.emptyList();

        Set<Path> normalized = new LinkedHashSet<>();
        for (Path path : paths) {
            normalized.add(normalizePath(path));
        }

        return new ArrayList<>(normalized);
    }

    /**
     * Normalizes a path by converting it to an absolute path.
     *
     * @param path the path to normalize
     * @return the normalized path
     */
    public static Path normalizePath(Path path) {
        if (path == null)
            return null;

        return path.toAbsolutePath().normalize();
    }

    /**
     * Opens a terminal in the specified path.
     *
     * @param path the path to open the terminal in
     */
    public static void openInTerminal(Path path) {
        Services.UI_MANAGER.lookup(UIIds.IDE.IDE_BOTTOM_DOCK).ifPresent(pane -> {
            Terminal terminal = TerminalFactory.create(Files.isDirectory(path) ? path : path.getParent());
            if (!Files.isDirectory(path)) {
                terminal.onTerminalFxReady(() -> terminal.command(path.getFileName().toString()));
            }

            Tab terminalTab = pane.addTab("Terminal (" +
                pane.getTabs()
                    .stream()
                    .filter(tab -> tab.getContent() instanceof Terminal)
                    .count()
                + ")", terminal);

            pane.getSelectionModel().select(terminalTab);
        });
    }

    /**
     * Checks for the two-byte gzip signature at the stream's current position. A stream that supports marking
     * is reset after the header is read. Other streams may advance due to buffering.
     *
     * @param stream stream to inspect
     * @return true if the next two bytes match the gzip signature
     * @throws RuntimeException if reading or resetting the stream fails
     */
    public static boolean isGzipFile(InputStream stream) {
        if (!stream.markSupported()) {
            stream = new BufferedInputStream(stream);
        }

        stream.mark(2);

        int magic = 0;
        try {
            magic = stream.read() & 0xFF | ((stream.read() << 8) & 0xFF00);
            stream.reset();
        } catch (IOException exception) {
            throw new RuntimeException("Failed to check if stream is GZIP", exception);
        }

        return magic == GZIPInputStream.GZIP_MAGIC;
    }

    /**
     * Checks the next two bytes for a recognized zlib header. A stream that supports marking is reset after
     * reading. Other streams may advance due to buffering.
     *
     * @param stream stream to inspect
     * @return true for the headers {@code 78 01}, {@code 78 9C}, or {@code 78 DA} (hexadecimal)
     * @throws RuntimeException if reading or resetting the stream fails
     */
    public static boolean isZlibFile(InputStream stream) {
        if (!stream.markSupported()) {
            stream = new BufferedInputStream(stream);
        }

        stream.mark(2);

        int magic = 0;
        try {
            magic = stream.read() & 0xFF | ((stream.read() << 8) & 0xFF00);
            stream.reset();
        } catch (IOException exception) {
            throw new RuntimeException("Failed to check if stream is ZLIB", exception);
        }

        return magic == 0xDA78 || magic == 0x9C78 || magic == 0x0178;
    }

    /**
     * Checks a file's header for the gzip signature.
     *
     * @param path file to inspect
     * @return true if the file begins with the gzip signature
     * @throws RuntimeException if the file cannot be opened or read
     */
    public static boolean isGzipFile(Path path) {
        try (var stream = Files.newInputStream(path)) {
            return isGzipFile(stream);
        } catch (IOException exception) {
            throw new RuntimeException("Failed to check if file is GZIP", exception);
        }
    }

    /**
     * Checks a file's header for one of the zlib signatures recognized by {@link #isZlibFile(InputStream)}.
     *
     * @param path file to inspect
     * @return true if the file begins with a recognized zlib signature
     * @throws RuntimeException if the file cannot be opened or read
     */
    public static boolean isZlibFile(Path path) {
        try (var stream = Files.newInputStream(path)) {
            return isZlibFile(stream);
        } catch (IOException exception) {
            throw new RuntimeException("Failed to check if file is ZLIB", exception);
        }
    }
}
