/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

/// Component Tests for [ArchiveLinks]
class ArchiveLinksTest {

    @TempDir
    Path destination;

    ArchiveLinks links;

    @BeforeEach
    void setUp() {
        links = new ArchiveLinks(destination, "");
    }

    @Test
    void unrelatedEntriesDoNotProbePendingTargets() throws IOException {
        Path alias = destination.resolve("alias");
        links.addHardLink(alias, "missing");
        links.resolveHardLinksAfterEntry(alias);

        try (MockedStatic<Files> files = mockStatic(CALLS_REAL_METHODS)) {
            links.resolveHardLinksAfterEntry(destination.resolve("unrelated"));
            files.verifyNoInteractions();
        }
    }

    @Test
    void replacingLastPendingLinkCancelsItsOldTarget() throws IOException {
        Path alias = destination.resolve("alias");
        links.addHardLink(alias, "missing");
        links.discardPendingLink(alias);
        Path file = Files.createFile(destination.resolve("data"));
        links.addHardLink(alias, "data");
        links.resolveHardLinksAfterEntry(alias);
        links.finish();

        assertThat(Files.isSameFile(file, alias)).isTrue();
    }

    @Test
    void rejectsDirectoryTargetAsSoonAsItsChildIsWritten() throws IOException {
        links.addHardLink(destination.resolve("alias"), "directory");
        Path directory = Files.createDirectory(destination.resolve("directory"));
        Path child = Files.createFile(directory.resolve("child"));

        assertThatIOException().isThrownBy(() -> links.resolveHardLinksAfterEntry(child))
                .withMessage("Hard link target is not a regular file: %s", directory);
    }

    @Test
    void writingAChildDoesNotResolveAPendingLinkAtItsParent() throws IOException {
        Path parent = destination.resolve("directory");
        links.addHardLink(destination.resolve("alias"), "directory");
        links.addHardLink(parent, "missing");
        Path child = Files.createFile(Files.createDirectory(parent).resolve("child"));

        assertThatNoException().isThrownBy(() -> links.resolveHardLinksAfterEntry(child));
    }

    @Test
    void rejectsPendingTargetThatBecomesADirectory() throws IOException {
        Path alias = destination.resolve("alias");
        links.addHardLink(alias, "directory");
        links.resolveHardLinksAfterEntry(alias);
        Path directory = Files.createDirectory(destination.resolve("directory"));

        assertThatIOException().isThrownBy(links::finish).withMessage("Hard link target is not a regular file: %s", directory);
    }

    @Test
    void resolvesTargetWrittenThroughAnotherDirectoryName() throws IOException {
        Path directory = Files.createDirectory(destination.resolve("directory"));
        Files.createSymbolicLink(destination.resolve("alternate"), directory);
        Path alias = destination.resolve("alias");
        links.addHardLink(alias, "alternate/file");
        links.resolveHardLinksAfterEntry(alias);

        Path file = Files.createFile(directory.resolve("file"));
        links.resolveHardLinksAfterEntry(file);
        links.finish();

        assertThat(Files.isSameFile(alias, file)).isTrue();
    }

}
