/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.scan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;
import com.jdheim.toolfetch.service.install.extract.uncompress.Uncompressor;
import com.jdheim.toolfetch.step.archive.ArchiveSteps;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.zip.UnixStat;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;

/// Component Tests for [ArchiveScanner]
class ArchiveScannerTest {

    ArchiveScanner archiveScanner;

    Uncompressor uncompressor;

    ArchiveScanner streamScanner;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        archiveScanner = new ArchiveScanner();
        uncompressor = mock();
        streamScanner = new ArchiveScanner(uncompressor);
    }

    @Test
    void testScan_IgnoresUnreadableStreamEntryWhenDeterminingRoot() throws IOException {
        Path archive = Files.createFile(tempDir.resolve("tool.tar"));
        ArchiveWithCompressorInputStream stream = mock();
        TarArchiveEntry unreadable = new TarArchiveEntry("unreadable");
        TarArchiveEntry readable = new TarArchiveEntry("pkg/tool");
        when(uncompressor.uncompress(archive)).thenReturn(stream);
        when(stream.getNextEntry()).thenReturn(unreadable, readable, null);
        when(stream.canReadEntryData(readable)).thenReturn(true);

        assertThat(streamScanner.scan(archive).topLevelDir()).isEqualTo("pkg/");
    }

    @Test
    void testScan_CollectsZipModesAfterRootEntry() throws IOException {
        Path archive = Files.write(tempDir.resolve("sample1.zip"), ArchiveSteps.readTestFile("/archive/zip/sample1.zip"));

        ScanResult result = archiveScanner.scan(archive);

        assertThat(result.zipModes()).hasSize(1)
                .containsValue(UnixStat.LINK_FLAG | UnixStat.DEFAULT_LINK_PERM);
    }

    @Test
    void testScan_UsesArchiveSeparatorsForWindowsParentPath() throws IOException {
        Path archive = tempDir.resolve("tool.zip");
        try (ZipArchiveOutputStream out = new ZipArchiveOutputStream(Files.newOutputStream(archive))) {
            out.putArchiveEntry(new ZipArchiveEntry("pkg/bin/tool"));
            out.write(1);
            out.closeArchiveEntry();
        }
        Path entryPath = mock();
        Path parent = mock();
        FileSystem fileSystem = mock();
        when(entryPath.getParent()).thenReturn(parent);
        when(parent.toString()).thenReturn("pkg\\bin");
        when(parent.getFileSystem()).thenReturn(fileSystem);
        when(fileSystem.getSeparator()).thenReturn("\\");
        try (MockedStatic<Path> paths = mockStatic(CALLS_REAL_METHODS)) {
            paths.when(() -> Path.of("pkg/bin/tool")).thenReturn(entryPath);

            ScanResult result = archiveScanner.scan(archive);

            assertThat(result.topLevelDir()).isEqualTo("pkg/bin/");
        }
    }

    @ParameterizedTest
    @CsvSource({"755, true", "654, true", "644, false", "444, false", "645, false", "0, false"})
    void testScan_RetainsOnlyExecutableZipFileModes(String octalPermissions, boolean executable) throws IOException {
        Path archive = tempDir.resolve("tool.zip");
        int mode = UnixStat.FILE_FLAG | Integer.parseInt(octalPermissions, 8);
        try (ZipArchiveOutputStream out = new ZipArchiveOutputStream(Files.newOutputStream(archive))) {
            ZipArchiveEntry entry = new ZipArchiveEntry("tool");
            entry.setUnixMode(mode);
            out.putArchiveEntry(entry);
            out.write(1);
            out.closeArchiveEntry();
        }

        ScanResult result = archiveScanner.scan(archive);

        if (executable) {
            assertThat(result.zipModes()).containsValue(mode);
        } else {
            assertThat(result.zipModes()).isEmpty();
        }
    }

}
