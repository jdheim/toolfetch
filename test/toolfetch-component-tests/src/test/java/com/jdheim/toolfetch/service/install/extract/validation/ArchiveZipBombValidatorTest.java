/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.validation;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.io.IOException;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;
import com.jdheim.toolfetch.step.archive.ArchiveSteps;
import com.jdheim.toolfetch.step.assertion.AssertionSteps;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.compressors.CompressorInputStream;
import org.apache.commons.compress.utils.InputStreamStatistics;
import org.junit.jupiter.api.Test;

/// Component Tests for [ArchiveZipBombValidator]
class ArchiveZipBombValidatorTest {

    private static final long MIB = 1024 * 1024;

    private static final String NAME_TOO_LONG_MESSAGE = "Possible zip bomb: archive entry name exceeds 4096 bytes";

    private static final String NAME_TOO_DEEP_MESSAGE = "Possible zip bomb: archive entry name has more than 100 path segments";

    @Test
    void testValidateEntryCount_Valid() {
        assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateEntryCount(10_000));
    }

    @Test
    void testValidateEntryCount_Invalid() {
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(
                        () -> ArchiveZipBombValidator.validateEntryCount(10_001))
                .withMessage("Possible zip bomb: archive contains more than 10000 entries");
    }

    @Test
    void testValidateTotalSize_Valid() {
        assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateTotalSize(10L * 1024 * 1024 * 1024));
    }

    @Test
    void testValidateTotalSize_Invalid() {
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(
                        () -> ArchiveZipBombValidator.validateTotalSize(10L * 1024 * 1024 * 1024 + 1))
                .withMessage("Possible zip bomb: extracted archive exceeds 10 GB");
    }

    @Test
    void testValidateCompressionRatio_Ais_Zero() throws IOException {
        try (ArchiveInputStream<ArchiveEntry> ais = mock(withSettings().extraInterfaces(InputStreamStatistics.class));
             ArchiveWithCompressorInputStream acis = new ArchiveWithCompressorInputStream(ais, null)) {
            InputStreamStatistics streamStatistics = (InputStreamStatistics) ais;
            when(streamStatistics.getCompressedCount()).thenReturn(0L);
            when(streamStatistics.getUncompressedCount()).thenReturn(0L);
            ZipArchiveEntry archiveEntry = mock();
            when(archiveEntry.toString()).thenReturn("test/test.txt");
            assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateCompressionRatio(acis, archiveEntry));
        }
    }

    @Test
    void testValidateCompressionRatio_Ais_Valid() throws IOException {
        try (ArchiveInputStream<ArchiveEntry> ais = mock(withSettings().extraInterfaces(InputStreamStatistics.class));
             ArchiveWithCompressorInputStream acis = new ArchiveWithCompressorInputStream(ais, null)) {
            InputStreamStatistics streamStatistics = (InputStreamStatistics) ais;
            when(streamStatistics.getCompressedCount()).thenReturn(2L * 1024 * 1024);
            when(streamStatistics.getUncompressedCount()).thenReturn(200L * 1024 * 1024);
            ZipArchiveEntry archiveEntry = mock();
            when(archiveEntry.toString()).thenReturn("test/test.txt");
            assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateCompressionRatio(acis, archiveEntry));
        }
    }

    @Test
    void testValidateCompressionRatio_Ais_Invalid() throws IOException {
        try (ArchiveInputStream<ArchiveEntry> ais = mock(withSettings().extraInterfaces(InputStreamStatistics.class));
             ArchiveWithCompressorInputStream acis = new ArchiveWithCompressorInputStream(ais, null)) {
            InputStreamStatistics streamStatistics = (InputStreamStatistics) ais;
            when(streamStatistics.getCompressedCount()).thenReturn(2L * 1024 * 1024);
            when(streamStatistics.getUncompressedCount()).thenReturn(200L * 1024 * 1024 + 1);
            ZipArchiveEntry archiveEntry = mock();
            when(archiveEntry.toString()).thenReturn("test/test.txt");
            assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(
                            () -> ArchiveZipBombValidator.validateCompressionRatio(acis, archiveEntry))
                    .withMessage(
                            "Possible zip bomb: archive entry \"test/test.txt\" has an unsafe compression ratio \"100.00\" (compressed size = 2 MB, extracted size = 200 MB)");
        }
    }

    @Test
    void testValidateCompressionRatio_LastCis_Zero() throws IOException {
        try (ArchiveInputStream<ArchiveEntry> ais = mock();
             CompressorInputStream lastCis = mock(withSettings().extraInterfaces(InputStreamStatistics.class));
             ArchiveWithCompressorInputStream acis = new ArchiveWithCompressorInputStream(ais, lastCis)) {
            InputStreamStatistics streamStatistics = (InputStreamStatistics) lastCis;
            when(streamStatistics.getCompressedCount()).thenReturn(0L);
            when(streamStatistics.getUncompressedCount()).thenReturn(0L);
            ZipArchiveEntry archiveEntry = mock();
            when(archiveEntry.toString()).thenReturn("test/test.txt");
            assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateCompressionRatio(acis, archiveEntry));
        }
    }

    @Test
    void testValidateCompressionRatio_LastCis_Valid() throws IOException {
        try (ArchiveInputStream<ArchiveEntry> ais = mock();
             CompressorInputStream lastCis = mock(withSettings().extraInterfaces(InputStreamStatistics.class));
             ArchiveWithCompressorInputStream acis = new ArchiveWithCompressorInputStream(ais, lastCis)) {
            InputStreamStatistics streamStatistics = (InputStreamStatistics) lastCis;
            when(streamStatistics.getCompressedCount()).thenReturn(2L * 1024 * 1024);
            when(streamStatistics.getUncompressedCount()).thenReturn(200L * 1024 * 1024);
            ZipArchiveEntry archiveEntry = mock();
            when(archiveEntry.toString()).thenReturn("test/test.txt");
            assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateCompressionRatio(acis, archiveEntry));
        }
    }

    @Test
    void testValidateCompressionRatio_LastCis_Invalid() throws IOException {
        try (ArchiveInputStream<ArchiveEntry> ais = mock();
             CompressorInputStream lastCis = mock(withSettings().extraInterfaces(InputStreamStatistics.class));
             ArchiveWithCompressorInputStream acis = new ArchiveWithCompressorInputStream(ais, lastCis)) {
            InputStreamStatistics streamStatistics = (InputStreamStatistics) lastCis;
            when(streamStatistics.getCompressedCount()).thenReturn(2L * 1024 * 1024);
            when(streamStatistics.getUncompressedCount()).thenReturn(200L * 1024 * 1024 + 1);
            ZipArchiveEntry archiveEntry = mock();
            when(archiveEntry.toString()).thenReturn("test/test.txt");
            assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(
                            () -> ArchiveZipBombValidator.validateCompressionRatio(acis, archiveEntry))
                    .withMessage(
                            "Possible zip bomb: archive entry \"test/test.txt\" has an unsafe compression ratio \"100.00\" (compressed size = 2 MB, extracted size = 200 MB)");
        }
    }

    @Test
    void testValidateCompressionRatio_NoInputStreamStatistics() throws IOException {
        try (ArchiveInputStream<ArchiveEntry> ais = mock();
             CompressorInputStream lastCis = mock();
             ArchiveWithCompressorInputStream acis = new ArchiveWithCompressorInputStream(ais, lastCis)) {
            ZipArchiveEntry archiveEntry = mock();
            when(archiveEntry.toString()).thenReturn("test/test.txt");
            assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateCompressionRatio(acis, archiveEntry));
        }
    }

    @Test
    void testValidateStreamCompressionRatio_SmallCompressedSize_Valid() {
        assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateCompressionRatio(MIB, Long.MAX_VALUE));
    }

    @Test
    void testValidateStreamCompressionRatio_Valid() {
        assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateCompressionRatio(2 * MIB, 200 * MIB));
    }

    @Test
    void testValidateStreamCompressionRatio_Invalid() {
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(
                        () -> ArchiveZipBombValidator.validateCompressionRatio(2 * MIB, 200 * MIB + 1))
                .withMessage(
                        "Possible zip bomb: archive has an unsafe compression ratio \"100.00\" (compressed size = 2 MB, extracted size = 200 MB)");
    }

    @Test
    void testValidateEntryMetadataSize_Valid() {
        assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateEntryMetadataSize(MIB));
    }

    @Test
    void testValidateEntryMetadataSize_Invalid() {
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(
                        () -> ArchiveZipBombValidator.validateEntryMetadataSize(MIB + 1))
                .withMessage("Possible zip bomb: archive metadata exceeds 1 MB");
    }

    @Test
    void testValidateTotalMetadataSize_Valid() {
        assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateTotalMetadataSize(32 * MIB));
    }

    @Test
    void testValidateTotalMetadataSize_Invalid() {
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(
                        () -> ArchiveZipBombValidator.validateTotalMetadataSize(32 * MIB + 1))
                .withMessage("Possible zip bomb: archive metadata exceeds 32 MB");
    }

    @Test
    void testValidateAttributeCount_Valid() {
        assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateAttributeCount(5000));
    }

    @Test
    void testValidateAttributeCount_Invalid() {
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(
                        () -> ArchiveZipBombValidator.validateAttributeCount(5001))
                .withMessage("Possible zip bomb: archive entry has more than 5000 headers or sparse parts");
    }

    @Test
    void testValidateMetadataDepth_Valid() {
        assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateMetadataDepth(100));
    }

    @Test
    void testValidateMetadataDepth_Invalid() {
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(
                        () -> ArchiveZipBombValidator.validateMetadataDepth(101))
                .withMessage("Possible zip bomb: archive has more than 100 nested metadata entries");
    }

    @Test
    void testValidateEntryName_Length_Valid() {
        testValidateEntryName_Valid(ArchiveSteps.entryNameWithBytes(4096));
    }

    @Test
    void testValidateEntryName_Length_Invalid() {
        testValidateEntryName_Invalid(ArchiveSteps.entryNameWithBytes(4097), NAME_TOO_LONG_MESSAGE);
    }

    @Test
    void testValidateEntryName_MultiByteLength_Valid() {
        testValidateEntryName_Valid("\u00e9".repeat(2048));
    }

    @Test
    void testValidateEntryName_MultiByteLength_Invalid() {
        testValidateEntryName_Invalid("\u00e9".repeat(2048) + "a", NAME_TOO_LONG_MESSAGE);
    }

    @Test
    void testValidateEntryName_Segments_Valid() {
        testValidateEntryName_Valid(ArchiveSteps.entryNameWithSegments(100));
    }

    @Test
    void testValidateEntryName_Segments_Invalid() {
        testValidateEntryName_Invalid(ArchiveSteps.entryNameWithSegments(101), NAME_TOO_DEEP_MESSAGE);
    }

    @Test
    void testValidateEntryName_FolderSegments_Valid() {
        testValidateEntryName_Valid("a/".repeat(100));
    }

    @Test
    void testValidateEntryName_FolderSegments_Invalid() {
        testValidateEntryName_Invalid("a/".repeat(101), NAME_TOO_DEEP_MESSAGE);
    }

    private void testValidateEntryName_Valid(String entryName) {
        assertThatNoException().isThrownBy(() -> ArchiveZipBombValidator.validateEntryName(entryName));
    }

    private void testValidateEntryName_Invalid(String entryName, String message) {
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(
                () -> ArchiveZipBombValidator.validateEntryName(entryName)).withMessage(message);
    }

    @Test
    void testNotInstantiable() {
        AssertionSteps.assertNotInstantiable(ArchiveZipBombValidator.class);
    }

}
