/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.uncompress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.Deflater;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;
import com.jdheim.toolfetch.step.archive.ArchiveSteps;
import org.apache.commons.compress.compressors.CompressorException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/// Component Tests for [Pack200ArchiveUncompressor]
class Pack200ArchiveUncompressorTest {

    Pack200ArchiveUncompressor uncompressor;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        uncompressor = new Pack200ArchiveUncompressor();
    }

    @Test
    void testUncompressPackGz_NullInputStream() throws IOException {
        try (BufferedInputStream bis = new BufferedInputStream(InputStream.nullInputStream())) {
            assertThatExceptionOfType(CompressorException.class).isThrownBy(() -> uncompressor.createCompressorInputStream(bis,
                    tempDir.resolve("toolfetch.pack.gz"))).withMessage("No Compressor found for the stream signature.");
        }
    }

    @Test
    void testUncompressPackXz_Unsupported() throws IOException {
        try (BufferedInputStream bis = new BufferedInputStream(InputStream.nullInputStream())) {
            BufferedInputStream bufferedCis = uncompressor.createCompressorInputStream(bis, tempDir.resolve("toolfetch.pack.xz"))
                    .getLeft();
            assertThat(bufferedCis).isEqualTo(bis);
        }
    }

    /// The unpacker copies a JAR that is not packed. Its data is stored uncompressed here, so that only the gzip layer is over
    /// the ratio. The unpacker unwraps every `FilterInputStream`, which must not bypass the limit.
    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testUncompressPackGz_RejectsGzipLayerOverCompressionRatio() throws IOException {
        Path archive = tempDir.resolve("toolfetch.jar.pack.gz");
        try (ZipOutputStream jar = new ZipOutputStream(new GZIPOutputStream(Files.newOutputStream(archive)))) {
            jar.setLevel(Deflater.NO_COMPRESSION);
            jar.putNextEntry(new ZipEntry("tool"));
            jar.write(ArchiveSteps.incompressibleBytes(1_060_000));
            ArchiveSteps.writeZeros(jar, 130L * 1024 * 1024);
            jar.closeEntry();
        }

        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> {
            try (ArchiveWithCompressorInputStream _ = uncompressor.uncompress(archive)) {
                throw new AssertionError("UnsupportedOperationException is expected");
            }
        }).withMessageMatching("Possible zip bomb: archive has an unsafe compression ratio "
                + "\"100\\.0\\d\" \\(compressed size = 1 MB, extracted size = 1\\d\\d MB\\)");
    }

}
