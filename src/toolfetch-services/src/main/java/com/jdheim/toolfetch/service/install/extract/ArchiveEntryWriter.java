/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract;

import static com.jdheim.toolfetch.service.install.extract.ArchiveEntryPaths.deleteRegularFile;
import static com.jdheim.toolfetch.service.install.extract.ArchiveEntryPaths.requireParent;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;

final class ArchiveEntryWriter {

    private static final int EXTRACT_BUFFER_SIZE = 8192;

    private ArchiveEntryWriter() {
        throw new AssertionError();
    }

    static void extractEntry(ArchiveWithCompressorInputStream archiveStream, Path target) throws IOException {
        Path parent = requireParent(target);
        if (!Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        byte[] extractBuffer = new byte[EXTRACT_BUFFER_SIZE];

        deleteRegularFile(target);
        try (OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            int bytesRead;
            while ((bytesRead = archiveStream.read(extractBuffer)) > 0) {
                out.write(extractBuffer, 0, bytesRead);
            }
        }
    }

}
