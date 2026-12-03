/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.scan;

import java.nio.file.Path;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.jspecify.annotations.Nullable;

final class ArchiveRootPaths {

    private ArchiveRootPaths() {
        throw new AssertionError();
    }

    static @Nullable Path commonParent(ArchiveEntry archiveEntry, @Nullable Path topLevelDir) {
        Path archiveEntryParent = getParent(archiveEntry);
        if (archiveEntryParent == null) {
            return null;
        }
        if (topLevelDir == null) {
            topLevelDir = archiveEntryParent;
        } else if (!isWithinTopLevelDir(topLevelDir, archiveEntryParent)) {
            topLevelDir = getCommonParent(topLevelDir, archiveEntryParent);
        }
        return topLevelDir;
    }

    private static @Nullable Path getParent(ArchiveEntry archiveEntry) {
        String entryName = archiveEntry.getName();
        return Path.of(entryName).getParent();
    }

    static boolean isWithinTopLevelDir(Path topLevelDir, Path archiveEntryParent) {
        return topLevelDir.equals(archiveEntryParent) || archiveEntryParent.startsWith(topLevelDir);
    }

    static @Nullable Path getCommonParent(Path topLevelDir, @Nullable Path archiveEntryParent) {
        if (archiveEntryParent == null) {
            return null;
        }
        if (isAncestorOfTopLevelDir(topLevelDir, archiveEntryParent)) {
            return archiveEntryParent;
        }
        if (matchesFirstSegmentOfTopLevelDir(topLevelDir, archiveEntryParent)) {
            return getCommonParent(topLevelDir, archiveEntryParent.getParent());
        }
        return null;
    }

    static boolean isAncestorOfTopLevelDir(Path topLevelDir, Path archiveEntryParent) {
        return topLevelDir.startsWith(archiveEntryParent);
    }

    static boolean matchesFirstSegmentOfTopLevelDir(Path topLevelDir, Path archiveEntryParent) {
        return topLevelDir.getNameCount() > 0 && archiveEntryParent.getNameCount() > 0 && topLevelDir.getName(0)
                .equals(archiveEntryParent.getName(0));
    }

}
