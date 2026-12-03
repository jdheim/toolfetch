/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.model.Configuration;
import com.jdheim.toolfetch.model.tool.Tool;
import com.jdheim.toolfetch.service.exception.SkippedArchiveException;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;
import com.jdheim.toolfetch.service.install.extract.scan.ArchiveScanner;
import com.jdheim.toolfetch.service.install.extract.scan.PathScanner;
import com.jdheim.toolfetch.service.install.extract.scan.ScanResult;
import com.jdheim.toolfetch.service.install.extract.uncompress.CompositeArchiveUncompressor;
import com.jdheim.toolfetch.service.install.extract.uncompress.Uncompressor;
import com.jdheim.toolfetch.service.log.LogHelper;
import com.jdheim.toolfetch.service.util.PathHelper;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;

public class ArchiveExtractService implements ExtractService {

    private static final ToolFetchLogger LOGGER = ToolFetchLogger.getLogger(ArchiveExtractService.class);

    private final PathScanner pathScanner;

    private final Uncompressor uncompressor;

    public ArchiveExtractService() {
        this(new CompositeArchiveUncompressor());
    }

    private ArchiveExtractService(Uncompressor uncompressor) {
        this(new ArchiveScanner(uncompressor), uncompressor);
    }

    ArchiveExtractService(PathScanner pathScanner, Uncompressor uncompressor) {
        this.pathScanner = pathScanner;
        this.uncompressor = uncompressor;
    }

    @Override
    public void extract(Configuration configuration, Tool tool, Path archivePath) {
        Path destinationPath = archivePath.getParent();
        if (destinationPath == null) {
            LOGGER.log("archive-extract.destination-not-found", tool.id());
            return;
        }
        try {
            extract(archivePath, destinationPath);
            cleanup(archivePath, destinationPath);
        } catch (SkippedArchiveException e) {
            LOGGER.log(e);
            LOGGER.log("archive-extract.binary-file-found");
            tryRenameAndSetExecutable(archivePath, tool);
        } catch (Exception e) {
            LOGGER.log(e, "archive-extract.exception", tool.id());
            PathHelper.deleteQuietly(destinationPath);
        }
    }

    private void extract(Path archivePath, Path destinationPath) throws IOException {
        ScanResult scanResult = pathScanner.scan(archivePath);
        LOGGER.log("archive-extract.started", archivePath, destinationPath);
        long startTime = System.nanoTime();
        try (ArchiveWithCompressorInputStream archiveStream = uncompressor.uncompress(archivePath)) {
            ArchiveStreamExtractor.extractStream(archiveStream, destinationPath, scanResult);
        } finally {
            String elapsedTime = LogHelper.elapsedTime(startTime);
            LOGGER.log("archive-extract.completed", elapsedTime);
        }
    }

    private void cleanup(Path archivePath, Path destinationPath) throws IOException {
        LOGGER.log("path.remove", archivePath);
        PathHelper.deleteQuietly(archivePath);
        if (FileUtils.isEmptyDirectory(destinationPath.toFile())) {
            LOGGER.log("archive-extract.path-remove", destinationPath);
            PathHelper.deleteQuietly(destinationPath);
        }
    }

    private void tryRenameAndSetExecutable(Path sourcePath, Tool tool) {
        try {
            ArchiveEntryPermissions.applyUnixPermissions(sourcePath, 0_770);
            LOGGER.log("archive-extract.set-executable", sourcePath);
            Path targetPath = sourcePath.resolveSibling(tool.id() + getFileSuffix(sourcePath));
            if (!sourcePath.equals(targetPath)) {
                Files.move(sourcePath, targetPath, StandardCopyOption.ATOMIC_MOVE);
                LOGGER.log("path.rename", sourcePath, targetPath);
            }
        } catch (IOException e) {
            LOGGER.log(e);
        }
    }

    private String getFileSuffix(Path path) {
        Path fileName = path.getFileName();
        if (fileName == null) {
            return StringUtils.EMPTY;
        }
        String filename = fileName.toString();
        int dot = filename.lastIndexOf('.');
        if (dot == -1 || dot == filename.length() - 1) {
            return StringUtils.EMPTY;
        }
        return filename.substring(dot);
    }

}
