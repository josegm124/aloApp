package com.cead.prospect.infrastructure.export;

import com.cead.prospect.config.ExportProperties;
import com.cead.prospect.domain.export.ExportSubdirectory;
import com.cead.prospect.exception.FileExportException;
import com.cead.prospect.exception.ValidationException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.springframework.stereotype.Component;

/**
 * Resolves the configured export root and guarantees the target directory exists.
 *
 * <p>Its own class so that path handling — {@code ~} expansion, directory creation, the check that
 * a resolved path stays inside the export root — lives in one place instead of being repeated by
 * every exporter.
 */
@Component
public class ExportPathResolver {

    private final Path baseDirectory;

    public ExportPathResolver(ExportProperties properties) {
        this.baseDirectory = expand(properties.baseDirectory());
    }

    /** The export root, e.g. {@code ~/Downloads/prospect-automation}. */
    public Path baseDirectory() {
        return baseDirectory;
    }

    /** Returns the subdirectory, creating it (and any parent) if needed. */
    public Path directoryFor(ExportSubdirectory subdirectory) {
        return directoryFor(subdirectory, java.util.List.of());
    }

    /**
     * Returns the subdirectory nested under {@code extraSegments} (applied in order — e.g. a date,
     * then an audience name), creating every level if needed.
     *
     * <p>Each segment is sanitised only enough to stay a single, safe path component: a
     * {@code /} (or a {@code ..} traversal) in a Mailchimp audience name must not let it escape the
     * export root or split into extra levels nobody asked for. Beyond that, segments keep their
     * real spacing/accents/casing — unlike a file name, a folder name is not re-parsed later, so
     * there is no reason to make it less readable than the source data.
     */
    public Path directoryFor(ExportSubdirectory subdirectory, java.util.List<String> extraSegments) {
        Path target = baseDirectory.resolve(subdirectory.directoryName());
        for (String segment : extraSegments) {
            target = target.resolve(sanitizeSegment(segment));
        }
        try {
            Files.createDirectories(target);
        } catch (IOException e) {
            throw new FileExportException(
                    "Could not create the export directory. Check that the path is writable.",
                    "createDirectories failed for " + target,
                    e);
        }
        return target;
    }

    /**
     * Resolves a caller-supplied path to a file this application is allowed to read.
     *
     * <p>Reading a previously-exported Lusha file back in (for the file-upload workflow) is the one
     * place this application accepts a caller-supplied filesystem path, so this is also the one
     * place that must reject a path outside {@code subdirectory} — otherwise a request could read
     * any file the process has access to.
     *
     * @throws ValidationException if the path is malformed, escapes {@code subdirectory}, or does
     *     not name an existing regular file
     */
    public Path resolveExistingFile(ExportSubdirectory subdirectory, String requestedPath) {
        if (requestedPath == null || requestedPath.isBlank()) {
            throw new ValidationException("filePath is required.");
        }
        Path root = directoryFor(subdirectory);
        Path candidate;
        try {
            candidate = expand(requestedPath);
        } catch (InvalidPathException e) {
            throw new ValidationException(
                    "filePath is not a valid file path.", "InvalidPathException: " + e.getMessage());
        }
        if (!candidate.startsWith(root)) {
            throw new ValidationException(
                    "filePath must name a file under %s (this application's %s export directory)."
                            .formatted(root, subdirectory.directoryName()),
                    "requested path escapes the allowed directory: " + candidate);
        }
        if (!Files.isRegularFile(candidate)) {
            throw new ValidationException(
                    "No file was found at %s.".formatted(candidate),
                    "path does not exist or is not a regular file: " + candidate);
        }
        return candidate;
    }

    private String sanitizeSegment(String raw) {
        String cleaned =
                (raw == null ? "" : raw)
                        .replace('/', '-')
                        .replace('\\', '-')
                        .replaceAll("\\.{2,}", ".")
                        .strip();
        return cleaned.isEmpty() ? "sin-nombre" : cleaned;
    }

    /**
     * Expands a leading {@code ~} to the user's home directory.
     *
     * <p>Spring resolves {@code ${user.home}} on its own, but a hand-edited YAML with {@code ~/...}
     * would otherwise create a literal directory named "~" in the working directory — a confusing
     * failure that is trivial to prevent here.
     */
    private Path expand(String configured) {
        String raw = configured.trim();
        if (raw.equals("~")) {
            return Paths.get(System.getProperty("user.home"));
        }
        if (raw.startsWith("~/")) {
            return Paths.get(System.getProperty("user.home"), raw.substring(2));
        }
        return Paths.get(raw).toAbsolutePath().normalize();
    }
}
