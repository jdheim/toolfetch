/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.model.Configuration;
import com.jdheim.toolfetch.model.tool.Tool;
import com.jdheim.toolfetch.service.exception.UnsafeArchiveNameException;
import com.jdheim.toolfetch.service.install.crypto.checksum.ChecksumService;
import com.jdheim.toolfetch.service.install.crypto.checksum.FileChecksumService;
import com.jdheim.toolfetch.service.install.download.DownloadService;
import com.jdheim.toolfetch.service.install.download.WebDownloadService;
import com.jdheim.toolfetch.service.install.extract.ArchiveExtractService;
import com.jdheim.toolfetch.service.install.extract.ExtractService;
import com.jdheim.toolfetch.service.install.resolve.DestinationResolver;
import com.jdheim.toolfetch.service.install.resolve.ToolDestinationResolver;
import com.jdheim.toolfetch.service.util.PathHelper;

public class ArchiveInstallationService implements InstallationService {

    private static final ToolFetchLogger LOGGER = ToolFetchLogger.getLogger(ArchiveInstallationService.class);

    private final DownloadService downloadService;

    private final ChecksumService checksumService;

    private final ExtractService extractService;

    private final DestinationResolver destinationResolver;

    public ArchiveInstallationService() {
        downloadService = new WebDownloadService();
        checksumService = new FileChecksumService();
        extractService = new ArchiveExtractService();
        destinationResolver = new ToolDestinationResolver();
    }

    @Override
    public void install(Configuration configuration) {
        List<Tool> tools = configuration.tools();
        tools.forEach(tool -> {
            try {
                install(configuration, tool);
            } catch (UnsafeArchiveNameException e) {
                // No cleanup: nothing was changed on disk, and it could delete an existing backup
                LOGGER.log("archive-install.unsafe-archive-name", tool.id());
                LOGGER.log(e);
            }
        });
    }

    private void install(Configuration configuration, Tool tool) {
        Path archivePath = downloadService().download(configuration, tool);
        if (archivePath != null) {
            if (checksumService().verify(tool, archivePath)) {
                extractService().extract(tool, archivePath, destinationResolver().resolve(configuration, tool));
            } else {
                LOGGER.log("archive-install.checksum-failed", tool.id());
            }
        }
        cleanup(configuration, tool);
    }

    void cleanup(Configuration configuration, Tool tool) {
        Path destinationPath = destinationResolver().resolve(configuration, tool);
        Path backupPath = destinationPath.resolveSibling(destinationPath.getFileName() + ".bak");
        if (Files.exists(destinationPath) && Files.exists(backupPath)) {
            LOGGER.log("path.remove", backupPath);
            PathHelper.deleteQuietly(backupPath);
        } else if (!Files.exists(destinationPath) && Files.exists(backupPath)) {
            LOGGER.log("path.revert", backupPath, destinationPath);
            try {
                Files.move(backupPath, destinationPath, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                LOGGER.log(e, "path.revert-exception");
            }
        }
    }

    DownloadService downloadService() {
        return downloadService;
    }

    ChecksumService checksumService() {
        return checksumService;
    }

    ExtractService extractService() {
        return extractService;
    }

    DestinationResolver destinationResolver() {
        return destinationResolver;
    }

}
