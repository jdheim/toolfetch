/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract;

import static com.jdheim.toolfetch.service.install.extract.ArchiveEntryPaths.resolveEntryPath;
import static com.jdheim.toolfetch.service.install.extract.ArchiveEntryPaths.resolveSecureTargetPath;
import static com.jdheim.toolfetch.service.install.extract.ArchiveEntryPaths.stripEntryName;

import java.io.IOException;
import java.nio.file.Path;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;
import com.jdheim.toolfetch.service.install.extract.scan.ScanResult;
import com.jdheim.toolfetch.service.install.extract.validation.ArchiveZipBombValidator;
import org.apache.commons.compress.archivers.ArchiveEntry;

final class ArchiveStreamExtractor {

    private static final ToolFetchLogger LOGGER = ToolFetchLogger.getLogger(ArchiveStreamExtractor.class);

    private ArchiveStreamExtractor() {
        throw new AssertionError();
    }

    static void extractStream(ArchiveWithCompressorInputStream archiveStream, Path destinationPath, ScanResult scanResult) throws
            IOException {
        ArchiveEntry archiveEntry;
        int totalArchiveEntries = 0;
        ArchiveLinks links = new ArchiveLinks(destinationPath, scanResult.topLevelDir());
        ArchiveEntryExtractor entryExtractor = new ArchiveEntryExtractor(archiveStream, scanResult, links);

        while ((archiveEntry = archiveStream.getNextEntry()) != null) {
            boolean canReadEntryData = archiveStream.canReadEntryData(archiveEntry);
            if (!canReadEntryData || archiveEntry.isDirectory()) {
                if (!canReadEntryData) {
                    LOGGER.log("archive-extract.entry-failed", archiveEntry);
                }
                continue;
            }

            ArchiveZipBombValidator.validateEntryCount(++totalArchiveEntries);

            String entryName = stripEntryName(archiveEntry, scanResult.topLevelDir());
            Path entryPath = resolveSecureTargetPath(destinationPath, entryName);
            Path target = resolveEntryPath(destinationPath, entryPath);

            entryExtractor.extract(archiveEntry, target);
            links.resolveHardLinksAfterEntry(target);
        }
        links.finish();
    }

}
