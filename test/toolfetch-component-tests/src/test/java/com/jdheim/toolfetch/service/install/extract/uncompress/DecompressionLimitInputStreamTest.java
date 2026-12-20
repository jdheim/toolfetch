/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.uncompress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import org.apache.commons.compress.compressors.CompressorInputStream;
import org.apache.commons.compress.utils.InputStreamStatistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// Component Tests for [DecompressionLimitInputStream]
class DecompressionLimitInputStreamTest {

    private static final int MIB = 1024 * 1024;

    private static final int GIB = 1024 * MIB;

    private static final String TOTAL_SIZE_MESSAGE = "Possible zip bomb: extracted archive exceeds 10 GB";

    CompressorInputStream compressorStream;

    DecompressionLimitInputStream limitedStream;

    byte[] buffer;

    @BeforeEach
    void setUp() {
        compressorStream = mock(withSettings().extraInterfaces(InputStreamStatistics.class));
        limitedStream = new DecompressionLimitInputStream(compressorStream);
        buffer = new byte[16];
    }

    @Test
    void testRead_RejectsOutputOverTotalSize() throws IOException {
        readMaxTotalSize();

        when(compressorStream.read(any(), anyInt(), anyInt())).thenReturn(1);
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> limitedStream.readNBytes(buffer, 0, 1))
                .withMessage(TOTAL_SIZE_MESSAGE);
    }

    @Test
    void testRead_RejectsSingleByteOverTotalSize() throws IOException {
        readMaxTotalSize();

        when(compressorStream.read()).thenReturn(1);
        when(compressorStream.read(any(), anyInt(), anyInt())).thenReturn(1);
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> limitedStream.read())
                .withMessage(TOTAL_SIZE_MESSAGE);
    }

    @Test
    void testRead_DoesNotCountEndOfStream() throws IOException {
        readMaxTotalSize();

        when(compressorStream.read()).thenReturn(-1);
        when(compressorStream.read(any(), anyInt(), anyInt())).thenReturn(-1);
        assertThat(limitedStream.read(buffer)).isEqualTo(-1);
        assertThat(limitedStream.read()).isEqualTo(-1);
    }

    private void readMaxTotalSize() throws IOException {
        when(compressorStream.read(any(), anyInt(), anyInt())).thenReturn(GIB);
        for (int i = 0; i < 10; i++) {
            assertThat(limitedStream.read(buffer)).isEqualTo(GIB);
        }
    }

    @Test
    void testRead_RejectsOutputOverCompressionRatio() throws IOException {
        InputStreamStatistics statistics = (InputStreamStatistics) compressorStream;
        when(statistics.getCompressedCount()).thenReturn(2L * MIB);
        when(statistics.getUncompressedCount()).thenReturn(200L * MIB);
        when(compressorStream.read(any(), anyInt(), anyInt())).thenReturn(200 * MIB);
        assertThat(limitedStream.read(buffer)).isEqualTo(200 * MIB);

        when(statistics.getUncompressedCount()).thenReturn(200L * MIB + 1);
        when(compressorStream.read(any(), anyInt(), anyInt())).thenReturn(1);
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> limitedStream.readNBytes(buffer, 0, 1))
                .withMessage(
                        "Possible zip bomb: archive has an unsafe compression ratio \"100.00\" (compressed size = 2 MB, extracted size = 200 MB)");
    }

    @Test
    void testRead_RejectsOutputOverTotalSizeWithoutStatistics() throws IOException {
        compressorStream = mock();
        limitedStream = new DecompressionLimitInputStream(compressorStream);
        readMaxTotalSize();

        when(compressorStream.read(any(), anyInt(), anyInt())).thenReturn(1);
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> limitedStream.readNBytes(buffer, 0, 1))
                .withMessage(TOTAL_SIZE_MESSAGE);
    }

    @Test
    void testRead_ReturnsDecompressedData() throws IOException {
        ByteArrayInputStream content = new ByteArrayInputStream(new byte[]{-1, 2, 3});
        when(compressorStream.read()).thenAnswer(_ -> content.read());
        when(compressorStream.read(any(), anyInt(), anyInt())).thenAnswer(
                call -> content.read(call.getArgument(0), call.getArgument(1), call.getArgument(2)));

        assertThat(limitedStream.read()).isEqualTo(255);
        assertThat(limitedStream.readAllBytes()).containsExactly(2, 3);
        assertThat(limitedStream.read()).isEqualTo(-1);
    }

    @Test
    void testAvailable() throws IOException {
        when(compressorStream.available()).thenReturn(5);

        assertThat(limitedStream.available()).isEqualTo(5);
    }

    @Test
    void testClose() throws IOException {
        limitedStream.close();

        verify(compressorStream).close();
    }

}
