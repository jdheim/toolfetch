/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.uncompress;

import static com.jdheim.toolfetch.step.archive.ArchiveSteps.paxRecord;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import com.jdheim.toolfetch.service.exception.SkippedArchiveException;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;
import com.jdheim.toolfetch.step.archive.ArchiveSteps;
import com.jdheim.toolfetch.step.log.TestLogListAppenderSteps;
import org.apache.commons.compress.archivers.ArchiveException;
import org.apache.commons.compress.archivers.ArchiveStreamFactory;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

/// Component Tests for [AutoDetectArchiveUncompressor]
class AutoDetectArchiveUncompressorTest {

    private static final String SPARSE_SIZE = String.valueOf(16 * 1024 * 1024);

    @RegisterExtension
    final TestLogListAppenderSteps logs = new TestLogListAppenderSteps();

    AutoDetectArchiveUncompressor uncompressor;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        uncompressor = new AutoDetectArchiveUncompressor();
    }

    @Test
    void testBinaryDetectionLogsOriginalExceptionAtDebug() throws IOException {
        Path binary = Files.createFile(tempDir.resolve("tool.bin"));

        assertThatExceptionOfType(SkippedArchiveException.class).isThrownBy(() -> uncompressor.uncompress(binary));

        logs.assertExceptionLogged(ArchiveException.class);
        logs.assertNoErrorNoWarn();
    }

    @Test
    void testUncompress_ArchiveException() throws IOException {
        Path archivePath = Files.createFile(tempDir.resolve("toolfetch.archive"));
        try (MockedStatic<ArchiveStreamFactory> archiveStreamFactory = mockStatic(ArchiveStreamFactory.class)) {
            archiveStreamFactory.when(() -> ArchiveStreamFactory.detect(any()))
                    .thenThrow(new ArchiveException("Archive detection failed"));

            assertThatExceptionOfType(ArchiveException.class).isThrownBy(() -> {
                try (ArchiveWithCompressorInputStream _ = uncompressor.uncompress(archivePath)) {
                    throw new AssertionError("ArchiveException is expected");
                }
            }).withMessage("Archive detection failed");
        }
    }

    @ParameterizedTest
    @ValueSource(bytes = {
            TarConstants.LF_GNUTYPE_LONGNAME, TarConstants.LF_GNUTYPE_LONGLINK, TarConstants.LF_PAX_EXTENDED_HEADER_LC,
            TarConstants.LF_PAX_GLOBAL_EXTENDED_HEADER
    })
    void testUncompress_GlobalStarSparseHeadersDoNotExpandMetadata(byte metadataType) throws IOException {
        testUncompress_GlobalSparseHeadersDoNotExpandMetadata(
                paxRecord("SCHILY.filetype", "sparse") + paxRecord("SCHILY.realsize", SPARSE_SIZE)
                        + paxRecord("GNU.sparse.map", SPARSE_SIZE + ",0"), metadataType);
    }

    @ParameterizedTest
    @ValueSource(bytes = {
            TarConstants.LF_GNUTYPE_LONGNAME, TarConstants.LF_GNUTYPE_LONGLINK, TarConstants.LF_PAX_EXTENDED_HEADER_LC,
            TarConstants.LF_PAX_GLOBAL_EXTENDED_HEADER
    })
    void testUncompress_GlobalGnuSparse0HeadersDoNotExpandMetadata(byte metadataType) throws IOException {
        testUncompress_GlobalSparseHeadersDoNotExpandMetadata(
                paxRecord("GNU.sparse.size", SPARSE_SIZE) + paxRecord("GNU.sparse.offset", SPARSE_SIZE)
                        + paxRecord("GNU.sparse.numbytes", "0"), metadataType);
    }

    /// After a PAX header, the reader expects the sparse map of this format in the data of the entry, so only names are possible.
    @ParameterizedTest
    @ValueSource(bytes = {TarConstants.LF_GNUTYPE_LONGNAME, TarConstants.LF_GNUTYPE_LONGLINK})
    void testUncompress_GlobalGnuSparse1HeadersDoNotExpandMetadata(byte metadataType) throws IOException {
        testUncompress_GlobalSparseHeadersDoNotExpandMetadata(
                paxRecord("GNU.sparse.major", "1") + paxRecord("GNU.sparse.minor", "0")
                        + paxRecord("GNU.sparse.realsize", SPARSE_SIZE), metadataType);
    }

    private void testUncompress_GlobalSparseHeadersDoNotExpandMetadata(String globalSparseHeaders, byte metadataType) throws
            IOException {
        String text = "n".repeat(700);
        boolean longName = metadataType == TarConstants.LF_GNUTYPE_LONGNAME;
        boolean longLink = metadataType == TarConstants.LF_GNUTYPE_LONGLINK;
        String metadata = longName || longLink ? text : paxRecord("comment", text);
        Path archive = tempDir.resolve("tool.tar");
        ArchiveSteps.createTar(archive, tar -> {
            ArchiveSteps.addTarPaxHeader(tar, TarConstants.LF_PAX_GLOBAL_EXTENDED_HEADER, globalSparseHeaders);
            ArchiveSteps.addTarEntry(tar, "metadata", metadataType, metadata.getBytes(StandardCharsets.UTF_8));
            ArchiveSteps.addTarDir(tar, "folder/");
        });

        try (ArchiveWithCompressorInputStream archiveStream = uncompressor.uncompress(archive)) {
            TarArchiveEntry entry = (TarArchiveEntry) archiveStream.getNextEntry();

            assertThat(entry.getName()).isEqualTo(longName ? text + "/" : "folder/");
            assertThat(entry.getLinkName()).isEqualTo(longLink ? text : "");
            assertThat(entry.getExtraPaxHeader("comment")).isEqualTo(longName || longLink ? null : text);
            assertThat(archiveStream.getNextEntry()).isNull();
        }
    }

    /// The TAR reader calls itself for every sparse part that a single read covers, so a large read could overflow the stack.
    @Test
    void testUncompress_LimitsSizeOfSparseRead() throws IOException {
        int parts = 4990;
        Path archive = tempDir.resolve("tool.tar");
        ArchiveSteps.createTar(archive, tar -> ArchiveSteps.addSparseTarFile(tar, "tool/sparse", parts, 1, 1));

        try (ArchiveWithCompressorInputStream archiveStream = uncompressor.uncompress(archive)) {
            archiveStream.getNextEntry();
            byte[] buffer = new byte[8192];
            int bytesRead = archiveStream.read(buffer);
            assertThat(bytesRead).isEqualTo(1024);

            ByteArrayOutputStream content = new ByteArrayOutputStream();
            while (bytesRead >= 0) {
                content.write(buffer, 0, bytesRead);
                bytesRead = archiveStream.read(buffer);
            }
            assertThat(content.toByteArray()).isEqualTo(ArchiveSteps.sparseFileContent(parts, 1, 1));
        }
    }

}
