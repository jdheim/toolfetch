/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.jspecify.annotations.Nullable;

final class ArchiveEntryPermissions {

    private static final ToolFetchLogger LOGGER = ToolFetchLogger.getLogger(ArchiveEntryPermissions.class);

    private ArchiveEntryPermissions() {
        throw new AssertionError();
    }

    static @Nullable Integer readUnixPermissions(ArchiveEntry archiveEntry) {
        if (archiveEntry instanceof TarArchiveEntry tarEntry) {
            return tarEntry.getMode();
        }
        if (archiveEntry instanceof ZipArchiveEntry zipEntry) {
            int mode = zipEntry.getUnixMode();
            return mode != 0 ? mode : null;
        }
        return null;
    }

    static void applyUnixPermissions(Path target, int unixPermissions) throws IOException {
        int perms = unixPermissions & 0_770;

        try {
            Set<PosixFilePermission> posixPermissions = Files.getPosixFilePermissions(target);

            posixPermissions.remove(PosixFilePermission.OWNER_READ);
            posixPermissions.remove(PosixFilePermission.OWNER_WRITE);
            posixPermissions.remove(PosixFilePermission.OWNER_EXECUTE);
            posixPermissions.remove(PosixFilePermission.GROUP_READ);
            posixPermissions.remove(PosixFilePermission.GROUP_WRITE);
            posixPermissions.remove(PosixFilePermission.GROUP_EXECUTE);

            if ((perms & 0_400) != 0) posixPermissions.add(PosixFilePermission.OWNER_READ);
            if ((perms & 0_200) != 0) posixPermissions.add(PosixFilePermission.OWNER_WRITE);
            if ((perms & 0_100) != 0) posixPermissions.add(PosixFilePermission.OWNER_EXECUTE);

            if ((perms & 0_040) != 0) posixPermissions.add(PosixFilePermission.GROUP_READ);
            if ((perms & 0_020) != 0) posixPermissions.add(PosixFilePermission.GROUP_WRITE);
            if ((perms & 0_010) != 0) posixPermissions.add(PosixFilePermission.GROUP_EXECUTE);

            Files.setPosixFilePermissions(target, posixPermissions);
        } catch (UnsupportedOperationException e) {
            // Non-POSIX filesystem (e.g. Windows)
            LOGGER.log(e);
        }
    }

}
