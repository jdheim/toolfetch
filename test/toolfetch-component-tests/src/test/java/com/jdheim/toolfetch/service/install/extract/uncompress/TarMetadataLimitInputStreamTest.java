/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.uncompress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// Component Tests for [TarMetadataLimitInputStream]
class TarMetadataLimitInputStreamTest {

    private static final int MIB = 1024 * 1024;

    private static final String ENTRY_METADATA_MESSAGE = "Possible zip bomb: archive metadata exceeds 1 MB";

    private static final String TOTAL_METADATA_MESSAGE = "Possible zip bomb: archive metadata exceeds 32 MB";

    TarMetadataLimitInputStream limitedStream;

    @BeforeEach
    void setUp() {
        limitedStream = new TarMetadataLimitInputStream(new EndlessInputStream());
    }

    @Test
    void testRead_RejectsMetadataOverEntryLimit() throws IOException {
        limitedStream.startEntry();
        readData(MIB);

        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> readData(1))
                .withMessage(ENTRY_METADATA_MESSAGE);
    }

    @Test
    void testRead_RejectsSingleByteOverEntryLimit() throws IOException {
        limitedStream.startEntry();
        readData(MIB - 1);
        assertThat(limitedStream.read()).isZero();

        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> limitedStream.read())
                .withMessage(ENTRY_METADATA_MESSAGE);
    }

    @Test
    void testRead_DoesNotCountDataOutsideMetadata() throws IOException {
        readData(33 * MIB);
        limitedStream.startEntry();
        readData(MIB);
        limitedStream.finishEntry();

        assertThatCode(() -> {
            readData(33 * MIB);
            limitedStream.read();
        }).doesNotThrowAnyException();
    }

    @Test
    void testRead_RejectsMetadataOfAllEntriesOverTotalLimit() throws IOException {
        for (int i = 0; i < 32; i++) {
            limitedStream.startEntry();
            readData(MIB);
            limitedStream.finishEntry();
        }
        limitedStream.startEntry();

        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> readData(1))
                .withMessage(TOTAL_METADATA_MESSAGE);
    }

    @Test
    void testCharge_CountsOnlyTowardsTotalLimit() throws IOException {
        limitedStream.startEntry();
        limitedStream.charge(31L * MIB);
        readData(MIB);

        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> limitedStream.charge(1))
                .withMessage(TOTAL_METADATA_MESSAGE);
    }

    @Test
    void testRead_EndOfInputInsideMetadata() throws IOException {
        limitedStream = new TarMetadataLimitInputStream(InputStream.nullInputStream());
        limitedStream.startEntry();

        assertThat(limitedStream.read()).isEqualTo(-1);
        assertThat(limitedStream.read(new byte[1])).isEqualTo(-1);
    }

    @Test
    void testRead_EndOfInputInsideEntryData() {
        limitedStream = new TarMetadataLimitInputStream(InputStream.nullInputStream());
        limitedStream.startEntry();
        limitedStream.finishEntry();

        assertThatExceptionOfType(EOFException.class).isThrownBy(() -> limitedStream.readNBytes(new byte[1], 0, 1))
                .withMessage("Truncated TAR archive");
    }

    @Test
    void testMarkReset() throws IOException {
        limitedStream = new TarMetadataLimitInputStream(new ByteArrayInputStream(new byte[]{1, 2, 3}));
        limitedStream.startEntry();
        assertThat(limitedStream.markSupported()).isTrue();
        limitedStream.read();

        limitedStream.mark(2);
        assertThat(limitedStream.read()).isEqualTo(2);
        limitedStream.reset();

        assertThat(limitedStream.readAllBytes()).containsExactly(2, 3);
    }

    private void readData(int size) throws IOException {
        byte[] buffer = new byte[8192];
        int remaining = size;
        while (remaining > 0) {
            remaining -= limitedStream.read(buffer, 0, Math.min(remaining, buffer.length));
        }
    }

    private static final class EndlessInputStream extends InputStream {

        @Override
        public int read() {
            return 0;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
            return length;
        }

    }

}
