/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.validation;

import java.nio.charset.StandardCharsets;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;
import com.jdheim.toolfetch.service.util.CharacterConstants;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;

public final class ArchiveZipBombValidator {

    private static final int MAX_ENTRY_COUNT = 10_000;

    private static final long MIN_RATIO_CHECK_SIZE = 1024L * 1024; // 1 MB

    private static final long MAX_EXTRACTED_SIZE = 10L * 1024 * 1024 * 1024; // 10 GB

    private static final double MAX_COMPRESSION_RATIO = 100.0;

    private static final long MAX_ENTRY_METADATA_SIZE = 1024L * 1024; // 1 MB

    private static final long MAX_TOTAL_METADATA_SIZE = 32L * 1024 * 1024; // 32 MB

    private static final int MAX_ATTRIBUTE_COUNT = 5_000;

    private static final int MAX_METADATA_DEPTH = 100;

    private static final int MAX_ENTRY_NAME_SIZE = 4096; // Linux path limit

    private static final int MAX_ENTRY_NAME_SEGMENTS = 100;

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
        long extractedSize = archiveStream.getUncompressedCount();
        if (isCompressionRatioUnsafe(compressedSize, extractedSize)) {
            throw new UnsupportedOperationException(
                    ToolFetchLogger.message("exception.archive-extract.compression-ratio", archiveEntry,
                            "%.2f".formatted(compressionRatio(compressedSize, extractedSize)),
                            FileUtils.byteCountToDisplaySize(compressedSize), FileUtils.byteCountToDisplaySize(extractedSize)));
        }
    }

    public static void validateCompressionRatio(long compressedSize, long extractedSize) {
        if (isCompressionRatioUnsafe(compressedSize, extractedSize)) {
            throw new UnsupportedOperationException(
                    ToolFetchLogger.message("exception.archive-extract.stream-compression-ratio",
                            "%.2f".formatted(compressionRatio(compressedSize, extractedSize)),
                            FileUtils.byteCountToDisplaySize(compressedSize), FileUtils.byteCountToDisplaySize(extractedSize)));
        }
    }

    private static boolean isCompressionRatioUnsafe(long compressedSize, long extractedSize) {
        return compressedSize > MIN_RATIO_CHECK_SIZE
                && compressionRatio(compressedSize, extractedSize) > MAX_COMPRESSION_RATIO;
    }

    private static double compressionRatio(long compressedSize, long extractedSize) {
        return (double) extractedSize / compressedSize;
    }

    public static void validateEntryMetadataSize(long entryMetadataSize) {
        validateMetadataSize(entryMetadataSize, MAX_ENTRY_METADATA_SIZE);
    }

    public static void validateTotalMetadataSize(long totalMetadataSize) {
        validateMetadataSize(totalMetadataSize, MAX_TOTAL_METADATA_SIZE);
    }

    private static void validateMetadataSize(long metadataSize, long maxMetadataSize) {
        if (metadataSize > maxMetadataSize) {
            throw new UnsupportedOperationException(ToolFetchLogger.message("exception.archive-extract.metadata-too-large",
                    FileUtils.byteCountToDisplaySize(maxMetadataSize)));
        }
    }

    public static void validateAttributeCount(int attributeCount) {
        if (attributeCount > MAX_ATTRIBUTE_COUNT) {
            throw new UnsupportedOperationException(
                    ToolFetchLogger.message("exception.archive-extract.too-many-attributes", MAX_ATTRIBUTE_COUNT));
        }
    }

    public static void validateMetadataDepth(int metadataDepth) {
        if (metadataDepth > MAX_METADATA_DEPTH) {
            throw new UnsupportedOperationException(
                    ToolFetchLogger.message("exception.archive-extract.metadata-too-deep", MAX_METADATA_DEPTH));
        }
    }

    /// Call it before any path work, which can be recursive or quadratic for long and deep names.
    public static void validateEntryName(String entryName) {
        if (entryName.getBytes(StandardCharsets.UTF_8).length > MAX_ENTRY_NAME_SIZE) {
            throw new UnsupportedOperationException(
                    ToolFetchLogger.message("exception.archive-extract.name-too-long", MAX_ENTRY_NAME_SIZE));
        }
        if (countSegments(entryName) > MAX_ENTRY_NAME_SEGMENTS) {
            throw new UnsupportedOperationException(
                    ToolFetchLogger.message("exception.archive-extract.name-too-deep", MAX_ENTRY_NAME_SEGMENTS));
        }
    }

    /// Leading, trailing and repeated slashes don't add segments, as in a path.
    private static int countSegments(String entryName) {
        return StringUtils.split(entryName, CharacterConstants.SLASH).length;
    }

}
