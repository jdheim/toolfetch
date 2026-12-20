/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.scan;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;
import com.jdheim.toolfetch.service.install.extract.uncompress.CompositeArchiveUncompressor;
import com.jdheim.toolfetch.service.install.extract.uncompress.Uncompressor;
import com.jdheim.toolfetch.service.install.extract.validation.ArchiveZipBombValidator;
import com.jdheim.toolfetch.service.log.LogHelper;
import com.jdheim.toolfetch.service.util.CharacterConstants;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.archivers.zip.ZipShort;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;

public class ArchiveScanner implements PathScanner {

    private static final ToolFetchLogger LOGGER = ToolFetchLogger.getLogger(ArchiveScanner.class);

    private static final int ZIP_SIGNATURE_SIZE = 4;

    private static final int OWNER_OR_GROUP_EXECUTE_MASK = 0_110;

    private static final ZipShort PKWARE_UNIX_EXTRA_FIELD_ID = new ZipShort(0x000d);

    private final Uncompressor uncompressor;

    public ArchiveScanner() {
        this(new CompositeArchiveUncompressor());
    }

    public ArchiveScanner(Uncompressor uncompressor) {
        this.uncompressor = uncompressor;
    }

    @Override
    public ScanResult scan(Path archivePath) throws IOException {
        LOGGER.log("archive-scan.started", archivePath);
        long startTime = System.nanoTime();
        try {
            if (isZipArchive(archivePath)) {
                try (ZipFile zip = ZipFile.builder().setPath(archivePath).get()) {
                    return scanZip(zip);
                }
            }
            try (ArchiveWithCompressorInputStream archiveStream = uncompressor.uncompress(archivePath)) {
                return scanStream(archiveStream);
            }
        } finally {
            String elapsedTime = LogHelper.elapsedTime(startTime);
            LOGGER.log("archive-scan.completed", elapsedTime);
        }
    }

    private boolean isZipArchive(Path archivePath) throws IOException {
        try (InputStream input = Files.newInputStream(archivePath)) {
            byte[] signature = input.readNBytes(ZIP_SIGNATURE_SIZE);
            return ZipArchiveInputStream.matches(signature, signature.length);
        }
    }

    private ScanResult scanZip(ZipFile zip) {
        Map<Long, Integer> modes = new LinkedHashMap<>();
        Path topLevelDir = null;
        boolean commonParentPossible = true;
        int totalArchiveEntries = 0;
        Enumeration<ZipArchiveEntry> entries = zip.getEntries();
        while (entries.hasMoreElements()) {
            ZipArchiveEntry entry = entries.nextElement();
            ArchiveZipBombValidator.validateEntryName(entry.getName());
            if (entry.isDirectory() || !zip.canReadEntryData(entry)) continue;
            int mode = entry.getUnixMode();
            if (requiresUnixMode(entry)) {
                modes.put(entry.getDataOffset(), mode);
            }
            ArchiveZipBombValidator.validateEntryCount(++totalArchiveEntries);
            if (commonParentPossible) {
                topLevelDir = ArchiveRootPaths.commonParent(entry, topLevelDir);
                commonParentPossible = topLevelDir != null;
            }
        }
        return new ScanResult(topLevelDirPath(topLevelDir), modes);
    }

    private boolean requiresUnixMode(ZipArchiveEntry entry) {
        boolean executable = (entry.getUnixMode() & OWNER_OR_GROUP_EXECUTE_MASK) != 0;
        return entry.isUnixSymlink() || executable || entry.getExtraField(PKWARE_UNIX_EXTRA_FIELD_ID) != null;
    }

    private ScanResult scanStream(ArchiveWithCompressorInputStream archiveStream) throws IOException {
        ArchiveEntry archiveEntry;
        Path topLevelDir = null;
        int totalArchiveEntries = 0;

        while ((archiveEntry = archiveStream.getNextEntry()) != null) {
            if (!archiveStream.canReadEntryData(archiveEntry) || archiveEntry.isDirectory()) continue;

            ArchiveZipBombValidator.validateEntryCount(++totalArchiveEntries);

            topLevelDir = ArchiveRootPaths.commonParent(archiveEntry, topLevelDir);
            if (topLevelDir == null) {
                return new ScanResult(StringUtils.EMPTY, Map.of());
            }
        }
        return new ScanResult(topLevelDirPath(topLevelDir), Map.of());
    }

    private String topLevelDirPath(@Nullable Path topLevelDir) {
        String topLevelDirPath = topLevelDir != null
                ? topLevelDir.toString().replace(topLevelDir.getFileSystem().getSeparator(), CharacterConstants.SLASH)
                : StringUtils.EMPTY;
        if (StringUtils.isNotEmpty(topLevelDirPath)) {
            LOGGER.log("archive-scan.top-level-dir-found", topLevelDirPath);
        }
        return topLevelDirPath;
    }

}
