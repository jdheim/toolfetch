/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import com.jdheim.toolfetch.step.assertion.AssertionSteps;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.apache.commons.compress.archivers.ar.ArArchiveEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// Component Tests for [ArchiveEntryPermissions]
class ArchiveEntryPermissionsTest {

    private static final int OWNER_AND_GROUP_EXECUTE_PERMISSIONS = 0_110;

    @TempDir
    Path tempDir;

    @Test
    void testReadUnixPermissions_ArEntryHasNoSupportedMode() {
        assertThat(ArchiveEntryPermissions.readUnixPermissions(new ArArchiveEntry("tool", 0))).isNull();
    }

    @Test
    @SuppressFBWarnings(value = "OVERLY_PERMISSIVE_FILE_PERMISSION",
            justification = "An empty file in the JUnit temporary directory uses group write and others read to verify which bits are cleared or preserved")
    void testApplyUnixPermissions_ClearsOwnerAndGroupReadWriteBits() throws IOException {
        assumeTrue(Files.getFileAttributeView(tempDir, PosixFileAttributeView.class) != null);
        Path file = Files.createFile(tempDir.resolve("tool"));
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-rw-r--"));

        ArchiveEntryPermissions.applyUnixPermissions(file, OWNER_AND_GROUP_EXECUTE_PERMISSIONS);

        assertThat(Files.getPosixFilePermissions(file)).isEqualTo(PosixFilePermissions.fromString("--x--xr--"));
    }

    @Test
    void testNotInstantiable() {
        AssertionSteps.assertNotInstantiable(ArchiveEntryPermissions.class);
    }

}
