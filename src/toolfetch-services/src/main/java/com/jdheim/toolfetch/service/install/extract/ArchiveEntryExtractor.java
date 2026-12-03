/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract;

import static com.jdheim.toolfetch.service.install.extract.ArchiveEntryPaths.stripEntryName;
import static com.jdheim.toolfetch.service.install.extract.ArchiveEntryPermissions.applyUnixPermissions;
import static com.jdheim.toolfetch.service.install.extract.ArchiveEntryPermissions.readUnixPermissions;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;
import com.jdheim.toolfetch.service.install.extract.scan.ScanResult;
import com.jdheim.toolfetch.service.install.extract.validation.ArchiveZipBombValidator;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.zip.UnixStat;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipExtraField;
import org.apache.commons.compress.archivers.zip.ZipShort;
import org.jspecify.annotations.Nullable;

/// Extracts entries from one archive, retaining its metadata, pending links, and aggregate byte count.
final class ArchiveEntryExtractor {

    private static final int MAX_LINK_TARGET_SIZE = 4096;

    private static final ZipShort PKWARE_UNIX_EXTRA_FIELD_ID = new ZipShort(0x000d);

    private static final int PKWARE_UNIX_TARGET_OFFSET = 12;

    private final ArchiveWithCompressorInputStream archiveStream;

    private final ScanResult scanResult;

    private final ArchiveLinks links;

    private long totalExtractedArchiveSize;

    ArchiveEntryExtractor(ArchiveWithCompressorInputStream archiveStream, ScanResult scanResult, ArchiveLinks links) {
        this.archiveStream = archiveStream;
        this.scanResult = scanResult;
        this.links = links;
    }

    void extract(ArchiveEntry archiveEntry, Path target) throws IOException {
        links.discardPendingLink(target);
        if (archiveEntry instanceof TarArchiveEntry tarEntry && (tarEntry.isSymbolicLink() || tarEntry.isLink())) {
            String linkTarget = tarEntry.getLinkName();
            validateLinkTargetSize(linkTarget.getBytes(StandardCharsets.UTF_8).length, archiveEntry);
            if (tarEntry.isLink()) {
                links.addHardLink(target, linkTarget);
            } else {
                links.addSymbolicLink(target, linkTarget);
            }
            readLinkPayload(archiveEntry);
            return;
        }

        if (archiveEntry instanceof ZipArchiveEntry zipEntry) {
            extractZipEntry(zipEntry, target);
            return;
        }
        extractRegularEntry(archiveEntry, target);
    }

    private void extractZipEntry(ZipArchiveEntry zipEntry, Path target) throws IOException {
        zipEntry.setUnixMode(scanResult.zipMode(zipEntry.getDataOffset()));
        String extraFieldTarget = readZipLinkTarget(zipEntry);
        if (extraFieldTarget != null) {
            if (zipEntry.isUnixSymlink()) {
                links.addSymbolicLink(target, extraFieldTarget);
            } else {
                links.addHardLink(target, extraFieldTarget);
            }
            readLinkPayload(zipEntry);
            return;
        }
        if (zipEntry.isUnixSymlink()) {
            byte[] linkTarget = readLinkPayload(zipEntry);
            validateLinkTargetSize(linkTarget.length, zipEntry);
            links.addSymbolicLink(target, StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(linkTarget)).toString());
            return;
        }
        extractRegularEntry(zipEntry, target);
    }

    private @Nullable String readZipLinkTarget(ZipArchiveEntry zipEntry) throws IOException {
        ZipExtraField unixField = zipEntry.getExtraField(PKWARE_UNIX_EXTRA_FIELD_ID);
        if (unixField != null && (zipEntry.isUnixSymlink()
                || (zipEntry.getUnixMode() & UnixStat.FILE_TYPE_FLAG) == UnixStat.FILE_FLAG)) {
            byte[] unixData = unixField.getLocalFileDataData();
            if (unixData.length > PKWARE_UNIX_TARGET_OFFSET) {
                int targetSize = unixData.length - PKWARE_UNIX_TARGET_OFFSET;
                validateLinkTargetSize(targetSize, zipEntry);
                return StandardCharsets.UTF_8.newDecoder()
                        .decode(ByteBuffer.wrap(unixData, PKWARE_UNIX_TARGET_OFFSET, targetSize))
                        .toString();
            }
        }
        return null;
    }

    private void extractRegularEntry(ArchiveEntry archiveEntry, Path target) throws IOException {
        totalExtractedArchiveSize = ArchiveEntryWriter.extractEntry(archiveStream, archiveEntry, target,
                totalExtractedArchiveSize);
        Integer unixPermissions = readUnixPermissions(archiveEntry);
        if (unixPermissions != null) {
            applyUnixPermissions(target, unixPermissions);
        }
    }

    private byte[] readLinkPayload(ArchiveEntry archiveEntry) throws IOException {
        ByteArrayOutputStream linkTarget = new ByteArrayOutputStream();
        byte[] buffer = new byte[MAX_LINK_TARGET_SIZE + 1];
        int bytesRead;
        while ((bytesRead = archiveStream.read(buffer)) > 0) {
            int linkTargetSize = linkTarget.size() + bytesRead;
            ArchiveZipBombValidator.validateCompressionRatio(archiveStream, archiveEntry);
            ArchiveZipBombValidator.validateTotalSize(totalExtractedArchiveSize + linkTargetSize);
            validateLinkTargetSize(linkTargetSize, archiveEntry);
            linkTarget.write(buffer, 0, bytesRead);
        }
        totalExtractedArchiveSize += linkTarget.size();
        return linkTarget.toByteArray();
    }

    private void validateLinkTargetSize(int size, ArchiveEntry archiveEntry) {
        if (size == 0) {
            throw new UnsupportedOperationException(ToolFetchLogger.message("exception.archive-extract.link-target-empty",
                    stripEntryName(archiveEntry, scanResult.topLevelDir())));
        }
        if (size > MAX_LINK_TARGET_SIZE) {
            throw new UnsupportedOperationException(ToolFetchLogger.message("exception.archive-extract.link-target-too-large",
                    stripEntryName(archiveEntry, scanResult.topLevelDir()), MAX_LINK_TARGET_SIZE));
        }
    }

}
