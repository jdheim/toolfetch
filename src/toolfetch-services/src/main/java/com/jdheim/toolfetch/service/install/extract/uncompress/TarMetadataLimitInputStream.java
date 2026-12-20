/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.uncompress;

import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.service.install.extract.validation.ArchiveZipBombValidator;

/// Limits the TAR metadata read between [#startEntry()] and [#finishEntry()]. Everything else read is entry data.
final class TarMetadataLimitInputStream extends FilterInputStream {

    private boolean readingMetadata;

    private long entryMetadataSize;

    private long totalMetadataSize;

    TarMetadataLimitInputStream(InputStream inputStream) {
        super(inputStream);
    }

    void startEntry() {
        readingMetadata = true;
        entryMetadataSize = 0;
    }

    void finishEntry() {
        readingMetadata = false;
    }

    @Override
    public int read() throws IOException {
        int value = super.read();
        if (value >= 0) {
            count(1);
        }
        return value;
    }

    /// Fails at the end of the input inside entry data, because the TAR reader would otherwise call itself for every remaining
    /// part of a sparse file.
    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        int bytesRead = super.read(buffer, offset, length);
        if (bytesRead >= 0) {
            count(bytesRead);
        } else if (!readingMetadata) {
            throw new EOFException(ToolFetchLogger.message("exception.archive-extract.truncated-tar"));
        }
        return bytesRead;
    }

    private void count(int bytesRead) {
        if (readingMetadata) {
            entryMetadataSize += bytesRead;
            ArchiveZipBombValidator.validateEntryMetadataSize(entryMetadataSize);
            charge(bytesRead);
        }
    }

    /// Adds to the total metadata size of the archive only, also for metadata that is processed again without being read again.
    void charge(long size) {
        totalMetadataSize += size;
        ArchiveZipBombValidator.validateTotalMetadataSize(totalMetadataSize);
    }

}
