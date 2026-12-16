/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.step.file;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/// Detects directories that a test creates by mistake in the working directory, and deletes them before and after each test
public class WorkingDirectorySteps implements BeforeEachCallback, AfterEachCallback {

    private static final Path WORKING_DIRECTORY = Path.of("").toAbsolutePath();

    private final Set<String> strayDirectories;

    private List<Path> initialEntries = List.of();

    public WorkingDirectorySteps(String... strayDirectories) {
        this.strayDirectories = Set.of(strayDirectories);
    }

    @Override
    public void beforeEach(ExtensionContext context) throws IOException {
        deleteStrayDirectories();
        initialEntries = entries();
    }

    @Override
    public void afterEach(ExtensionContext context) throws IOException {
        deleteStrayDirectories();
    }

    public void assertUnchanged() throws IOException {
        assertThat(entries()).containsExactlyInAnyOrderElementsOf(initialEntries);
    }

    private void deleteStrayDirectories() throws IOException {
        // A stray .toolfetch directory must never be mistaken for the one in the real home directory
        assertThat(WORKING_DIRECTORY).isNotEqualTo(Path.of(System.getProperty("user.home")));
        for (Path entry : entries()) {
            if (strayDirectories.contains(entry.toFile().getName())) {
                deleteRecursively(entry);
            }
        }
    }

    private static void deleteRecursively(Path directory) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }

    private static List<Path> entries() throws IOException {
        try (Stream<Path> entries = Files.list(WORKING_DIRECTORY)) {
            return entries.toList();
        }
    }

}
