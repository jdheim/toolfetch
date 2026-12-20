/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.uncompress;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import com.jdheim.toolfetch.service.install.extract.validation.ArchiveZipBombValidator;
import org.apache.commons.compress.compressors.CompressorInputStream;
import org.apache.commons.compress.utils.InputStreamStatistics;

/// Limits the output of one decompression layer.
///
/// Must not extend [FilterInputStream]: the Pack200 unpacker unwraps such streams and would bypass the limits.
final class DecompressionLimitInputStream extends InputStream {

    private final CompressorInputStream compressorStream;

    private long decompressedSize;

    DecompressionLimitInputStream(CompressorInputStream compressorStream) {
        this.compressorStream = compressorStream;
    }

    @Override
    public int read() throws IOException {
        int value = compressorStream.read();
        if (value >= 0) {
            count(1);
        }
        return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        int bytesRead = compressorStream.read(buffer, offset, length);
        if (bytesRead > 0) {
            count(bytesRead);
        }
        return bytesRead;
    }

    private void count(int bytesRead) {
        decompressedSize += bytesRead;
        ArchiveZipBombValidator.validateTotalSize(decompressedSize);
        if (compressorStream instanceof InputStreamStatistics statistics) {
            ArchiveZipBombValidator.validateCompressionRatio(statistics.getCompressedCount(),
                    statistics.getUncompressedCount());
        }
    }

    @Override
    public int available() throws IOException {
        return compressorStream.available();
    }

    @Override
    public void close() throws IOException {
        compressorStream.close();
    }

}
