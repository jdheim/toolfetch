/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import com.jdheim.toolfetch.step.archive.ArchiveSteps;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.compressors.CompressorInputStream;
import org.apache.commons.compress.utils.InputStreamStatistics;
import org.apache.commons.lang3.ArrayUtils;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/// Component Tests for [ArchiveWithCompressorInputStream]
class ArchiveWithCompressorInputStreamTest {

    private static final int GIB = 1024 * 1024 * 1024;

    private static final long MAX_TOTAL_SIZE = 10L * GIB;

    private static final String TOTAL_SIZE_MESSAGE = "Possible zip bomb: extracted archive exceeds 10 GB";

    private static final String NAME_TOO_LONG_MESSAGE = "Possible zip bomb: archive entry name exceeds 4096 bytes";

    private static final String NAME_TOO_DEEP_MESSAGE = "Possible zip bomb: archive entry name has more than 100 path segments";

    @TempDir
    Path tempDir;

    @Test
    void testCompressedUncompressedCount_Ais() throws IOException {
        try (ArchiveInputStream<ArchiveEntry> ais = mock(withSettings().extraInterfaces(InputStreamStatistics.class));
             ArchiveWithCompressorInputStream acis = new ArchiveWithCompressorInputStream(ais, null)) {
            InputStreamStatistics streamStatistics = (InputStreamStatistics) ais;
            when(streamStatistics.getCompressedCount()).thenReturn(2L * 1024 * 1024);
            when(streamStatistics.getUncompressedCount()).thenReturn(200L * 1024 * 1024);
            assertThat(acis.getCompressedCount()).isEqualTo(2L * 1024 * 1024);
            assertThat(acis.getUncompressedCount()).isEqualTo(200L * 1024 * 1024);
        }
    }

    @Test
    void testCompressedUncompressedCount_LastCis() throws IOException {
        try (ArchiveInputStream<ArchiveEntry> ais = mock();
             CompressorInputStream lastCis = mock(withSettings().extraInterfaces(InputStreamStatistics.class));
             ArchiveWithCompressorInputStream acis = new ArchiveWithCompressorInputStream(ais, lastCis)) {
            InputStreamStatistics streamStatistics = (InputStreamStatistics) lastCis;
            when(streamStatistics.getCompressedCount()).thenReturn(2L * 1024 * 1024);
            when(streamStatistics.getUncompressedCount()).thenReturn(200L * 1024 * 1024);
            assertThat(acis.getCompressedCount()).isEqualTo(2L * 1024 * 1024);
            assertThat(acis.getUncompressedCount()).isEqualTo(200L * 1024 * 1024);
        }
    }

    @Test
    void testCompressedUncompressedCount_NoInputStreamStatistics() throws IOException {
        try (ArchiveInputStream<ArchiveEntry> ais = mock();
             CompressorInputStream lastCis = mock();
             ArchiveWithCompressorInputStream acis = new ArchiveWithCompressorInputStream(ais, lastCis)) {
            assertThat(acis.getCompressedCount()).isZero();
            assertThat(acis.getUncompressedCount()).isZero();
        }
    }

    @Test
    void testGetNextEntry_AcceptsSkippedDataUpToTotalSize() throws IOException {
        try (ArchiveWithCompressorInputStream acis = archiveWithEntries(true, MAX_TOTAL_SIZE)) {
            assertThat(acis.getNextEntry()).isNotNull();
            assertThat(acis.getNextEntry()).isNull();
        }
    }

    @Test
    void testGetNextEntry_RejectsSkippedDataOfAllEntriesOverTotalSize() throws IOException {
        try (ArchiveWithCompressorInputStream acis = archiveWithEntries(true, MAX_TOTAL_SIZE, 1)) {
            acis.getNextEntry();
            acis.getNextEntry();

            assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(acis::getNextEntry)
                    .withMessage(TOTAL_SIZE_MESSAGE);
        }
    }

    @Test
    void testGetNextEntry_CountsReadAndSkippedDataTogether() throws IOException {
        try (ArchiveWithCompressorInputStream acis = archiveWithEntries(true, MAX_TOTAL_SIZE + 1)) {
            acis.getNextEntry();
            assertThat(acis.read(new byte[1])).isEqualTo(GIB);

            assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(acis::getNextEntry)
                    .withMessage(TOTAL_SIZE_MESSAGE);
        }
    }

    @Test
    void testGetNextEntry_DoesNotReadUnreadableEntries() throws IOException {
        try (ArchiveWithCompressorInputStream acis = archiveWithEntries(false, MAX_TOTAL_SIZE + 1)) {
            assertThat(acis.getNextEntry()).isNotNull();
            assertThat(acis.getNextEntry()).isNull();
        }
    }

    @Test
    void testRead_RejectsDataOfAllEntriesOverTotalSize() throws IOException {
        byte[] buffer = new byte[1];
        try (ArchiveWithCompressorInputStream acis = archiveWithEntries(true, MAX_TOTAL_SIZE, 1)) {
            acis.getNextEntry();
            for (long size = 0; size < MAX_TOTAL_SIZE; size += GIB) {
                assertThat(acis.read(buffer)).isEqualTo(GIB);
            }
            assertThat(acis.read(buffer)).isEqualTo(-1);
            acis.getNextEntry();

            assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> acis.read(buffer))
                    .withMessage(TOTAL_SIZE_MESSAGE);
        }
    }

    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testGetNextEntry_RejectsZipFolderDataOverCompressionRatio() throws IOException {
        Path archive = tempDir.resolve("tool.zip");
        try (ZipArchiveOutputStream out = new ZipArchiveOutputStream(Files.newOutputStream(archive))) {
            out.putArchiveEntry(new ZipArchiveEntry("tool/folder/"));
            out.write(ArchiveSteps.incompressibleBytes(1_060_000));
            ArchiveSteps.writeZeros(out, 130L * 1024 * 1024);
            out.closeArchiveEntry();
        }
        try (ArchiveWithCompressorInputStream acis = new ArchiveWithCompressorInputStream(
                new ZipArchiveInputStream(Files.newInputStream(archive)), null)) {
            assertThat(acis.getNextEntry().isDirectory()).isTrue();

            assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(acis::getNextEntry)
                    .withMessageMatching("Possible zip bomb: archive entry \"tool/folder/\" has an unsafe compression ratio "
                            + "\"100\\.0\\d\" \\(compressed size = 1 MB, extracted size = 1\\d\\d MB\\)");
        }
    }

    @Test
    void testGetNextEntry_RejectsTooLongFileName() throws IOException {
        testGetNextEntry_RejectsName(ArchiveSteps.entryNameWithBytes(4097), NAME_TOO_LONG_MESSAGE);
    }

    @Test
    void testGetNextEntry_RejectsTooDeepFileName() throws IOException {
        testGetNextEntry_RejectsName(ArchiveSteps.entryNameWithSegments(101), NAME_TOO_DEEP_MESSAGE);
    }

    @Test
    void testGetNextEntry_RejectsTooLongFolderName() throws IOException {
        testGetNextEntry_RejectsName("a".repeat(4096) + "/", NAME_TOO_LONG_MESSAGE);
    }

    @Test
    void testGetNextEntry_RejectsTooDeepFolderName() throws IOException {
        testGetNextEntry_RejectsName("a/".repeat(101), NAME_TOO_DEEP_MESSAGE);
    }

    private void testGetNextEntry_RejectsName(String name, String message) throws IOException {
        try (ArchiveWithCompressorInputStream zip = zipWithEntry(name);
             ArchiveWithCompressorInputStream tar = tarWithEntry(name)) {
            assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(zip::getNextEntry).withMessage(message);
            assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(tar::getNextEntry).withMessage(message);
        }
    }

    @Test
    void testGetNextEntry_AcceptsLongestFileName() throws IOException {
        testGetNextEntry_AcceptsName(ArchiveSteps.entryNameWithBytes(4096));
    }

    @Test
    void testGetNextEntry_AcceptsDeepestFileName() throws IOException {
        testGetNextEntry_AcceptsName(ArchiveSteps.entryNameWithSegments(100));
    }

    @Test
    void testGetNextEntry_AcceptsDeepestFolderName() throws IOException {
        testGetNextEntry_AcceptsName("a/".repeat(100));
    }

    private void testGetNextEntry_AcceptsName(String name) throws IOException {
        try (ArchiveWithCompressorInputStream zip = zipWithEntry(name);
             ArchiveWithCompressorInputStream tar = tarWithEntry(name)) {
            assertThat(zip.getNextEntry().getName()).isEqualTo(name);
            assertThat(tar.getNextEntry().getName()).isEqualTo(name);
        }
    }

    private ArchiveWithCompressorInputStream zipWithEntry(String name) {
        byte[] zip = ArchiveSteps.createZip(out -> ArchiveSteps.addZipEntryFile(out, name, ""));
        return new ArchiveWithCompressorInputStream(new ZipArchiveInputStream(new ByteArrayInputStream(zip)), null);
    }

    private ArchiveWithCompressorInputStream tarWithEntry(String name) throws IOException {
        Path archive = tempDir.resolve("tool.tar");
        ArchiveSteps.createTar(archive, out -> ArchiveSteps.addTarFile(out, name, ""));
        return new ArchiveWithCompressorInputStream(new TarArchiveInputStream(Files.newInputStream(archive)), null);
    }

    private ArchiveWithCompressorInputStream archiveWithEntries(boolean readable, long... entrySizes) {
        return new ArchiveWithCompressorInputStream(new HugeArchiveInputStream(readable, entrySizes), null);
    }

    /// Reports entry data in steps of 1 GiB without producing it
    private static final class HugeArchiveInputStream extends ArchiveInputStream<ArchiveEntry> {

        private final boolean readable;

        private final Iterator<Long> entrySizes;

        private long remaining;

        private HugeArchiveInputStream(boolean readable, long... entrySizes) {
            this.readable = readable;
            this.entrySizes = List.of(ArrayUtils.toObject(entrySizes)).iterator();
        }

        @Override
        public @Nullable ArchiveEntry getNextEntry() {
            if (!entrySizes.hasNext()) {
                return null;
            }
            remaining = entrySizes.next();
            return new TarArchiveEntry("tool");
        }

        @Override
        public boolean canReadEntryData(ArchiveEntry archiveEntry) {
            return readable;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
            if (remaining == 0) {
                return -1;
            }
            int bytesRead = (int) Math.min(remaining, GIB);
            remaining -= bytesRead;
            return bytesRead;
        }

    }

}
