/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.step.file;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

public final class FileSteps {

    private FileSteps() {
        throw new AssertionError();
    }

    public static void setExecutable(Path path) {
        try {
            if (Files.getFileAttributeView(path, PosixFileAttributeView.class) != null) {
                Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(path);
                permissions.add(PosixFilePermission.OWNER_EXECUTE);
                Files.setPosixFilePermissions(path, permissions);
            }
        } catch (Exception e) {
            throw new AssertionError("Failed to set executable permission on " + path, e);
        }
    }

    /// Creates a directory, accessible only to its owner, whose name is the byte 0xFF. The byte is neither ASCII nor UTF-8,
    /// so in these locales the path cannot be converted to text and back. For the same reason only the shell can create it.
    public static Path createDirectoryWithUndecodableName(Path parent) throws IOException, InterruptedException {
        int exitCode = new ProcessBuilder("sh", "-c", "mkdir -m 700 \"$(printf '\\377')\"").directory(parent.toFile())
                .start()
                .waitFor();
        assumeTrue(exitCode == 0, "The file system accepts only valid UTF-8 names");
        try (Stream<Path> entries = Files.list(parent)) {
            return entries.toList().getFirst();
        }
    }

    /// Reads every file below the directory, by relative path. Directories have the content "directory", so two trees are equal
    /// only if they have the same directories, files and file contents
    public static Map<String, String> readTree(Path directory) throws IOException {
        Map<String, String> tree = new TreeMap<>();
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.filter(path -> !path.equals(directory)).toList()) {
                String content = Files.isDirectory(path) ? "directory" : Files.readString(path, StandardCharsets.ISO_8859_1);
                tree.put(directory.relativize(path).toString(), content);
            }
        }
        return tree;
    }

}
