/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.validation;

import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.io.FileUtils;

public final class ArchiveZipBombValidator {

    private static final int MAX_ENTRY_COUNT = 10_000;

    private static final long MIN_RATIO_CHECK_SIZE = 1024L * 1024; // 1 MB

    private static final long MAX_EXTRACTED_SIZE = 10L * 1024 * 1024 * 1024; // 10 GB

    private static final double MAX_COMPRESSION_RATIO = 100.0;

    private ArchiveZipBombValidator() {
        throw new AssertionError();
    }

    public static void validateEntryCount(int totalArchiveEntries) {
        if (totalArchiveEntries > MAX_ENTRY_COUNT) {
            throw new UnsupportedOperationException(
                    ToolFetchLogger.message("exception.archive-extract.too-many-entries", MAX_ENTRY_COUNT));
        }
    }

    public static void validateTotalSize(long totalExtractedArchiveSize) {
        if (totalExtractedArchiveSize > MAX_EXTRACTED_SIZE) {
            throw new UnsupportedOperationException(ToolFetchLogger.message("exception.archive-extract.too-large",
                    FileUtils.byteCountToDisplaySize(MAX_EXTRACTED_SIZE)));
        }
    }

    public static void validateCompressionRatio(ArchiveWithCompressorInputStream archiveStream, ArchiveEntry archiveEntry) {
        if (!archiveStream.hasInputStreamStatistics()) {
            return;
        }
        long compressedSize = archiveStream.getCompressedCount();
        if (compressedSize <= MIN_RATIO_CHECK_SIZE) {
            return;
        }
        long extractedSize = archiveStream.getUncompressedCount();
        double compressionRatio = (double) extractedSize / compressedSize;
        if (compressionRatio > MAX_COMPRESSION_RATIO) {
            throw new UnsupportedOperationException(
                    ToolFetchLogger.message("exception.archive-extract.compression-ratio", archiveEntry,
                            "%.2f".formatted(compressionRatio), FileUtils.byteCountToDisplaySize(compressedSize),
                            FileUtils.byteCountToDisplaySize(extractedSize)));
        }
    }

}
