/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract;

import static org.assertj.core.api.Assertions.assertThat;

import com.jdheim.toolfetch.step.assertion.AssertionSteps;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/// Component Tests for [ArchiveEntryPaths]
class ArchiveEntryPathsTest {

    @ParameterizedTest
    @CsvSource({
            "test, '', test", "test/a/, 'test/a/b/', ''", "test/a/b/, 'test/a/', 'b/'", "test/a/b/c/d/e/, 'test/a/', 'b/c/d/e/'",
            "test/a/b/c/d/e/, 'a/b/', 'test/a/b/c/d/e/'"
    })
    void testStripEntryName(String actualEntryName, String topLevelDir, String expectedEntryName) {
        ArchiveEntry archiveEntry = new ZipArchiveEntry(actualEntryName);
        String strippedEntryName = ArchiveEntryPaths.stripEntryName(archiveEntry, topLevelDir);
        assertThat(strippedEntryName).isEqualTo(expectedEntryName);
    }

    @ParameterizedTest
    @CsvSource({
            ", ", "'', ''", "test, test/", "test/, test/"
    })
    void testNormalize(String actualEntryName, String expectedEntryName) {
        String normalizedEntryName = ArchiveEntryPaths.normalize(actualEntryName);
        assertThat(normalizedEntryName).isEqualTo(expectedEntryName);
    }

    @Test
    void testNotInstantiable() {
        AssertionSteps.assertNotInstantiable(ArchiveEntryPaths.class);
    }

}
