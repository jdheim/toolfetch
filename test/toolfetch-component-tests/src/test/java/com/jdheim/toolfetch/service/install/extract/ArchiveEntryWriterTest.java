/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.Path;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;
import com.jdheim.toolfetch.step.assertion.AssertionSteps;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// Component Tests for [ArchiveEntryWriter]
class ArchiveEntryWriterTest {

    @TempDir
    Path tempDir;

    @Test
    void testExtractEntry_MissingTargetParent_ZipSlip() throws IOException {
        Path target = Path.of("toolfetch.txt");
        try (ArchiveInputStream<ArchiveEntry> ais = mock();
             ArchiveWithCompressorInputStream acis = new ArchiveWithCompressorInputStream(ais, null)) {
            ArchiveEntry archiveEntry = mock();
            assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(
                            () -> ArchiveEntryWriter.extractEntry(acis, archiveEntry, target, 0))
                    .withMessage("Unsafe archive entry \"toolfetch.txt\" has no parent directory");
        }
    }

    @Test
    void testExtractEntry_TargetExists() throws IOException {
        Path target = tempDir.resolve("test1.txt");
        try (ArchiveInputStream<ArchiveEntry> ais = mock();
             ArchiveWithCompressorInputStream acis = new ArchiveWithCompressorInputStream(ais, null)) {
            ArchiveEntry archiveEntry = mock();
            ArchiveEntryWriter.extractEntry(acis, archiveEntry, target, 0);
            assertThat(target).isEmptyFile();
        }
    }

    @Test
    void testNotInstantiable() {
        AssertionSteps.assertNotInstantiable(ArchiveEntryWriter.class);
    }

}
