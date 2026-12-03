/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract;

import java.io.IOException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.service.util.CharacterConstants;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;

final class ArchiveEntryPaths {

    private static final int MAX_SYMBOLIC_LINK_DEPTH = 40;

    private ArchiveEntryPaths() {
        throw new AssertionError();
    }

    /// Checks existing ancestors as well as the lexical path, including for targets that do not exist yet.
    static void validateExistingTargetPath(Path destinationPath, Path target) throws IOException {
        Path resolved = resolveExistingPath(target, MAX_SYMBOLIC_LINK_DEPTH);
        resolveSecureTargetPath(destinationPath.toRealPath(), resolved.toString());
    }

    private static Path resolveExistingPath(Path target, int remainingLinks) throws IOException {
        Path absoluteTarget = target.toAbsolutePath();
        Path resolved = Objects.requireNonNull(absoluteTarget.getRoot());
        Deque<Path> components = new ArrayDeque<>();
        absoluteTarget.forEach(components::addLast);
        while (!components.isEmpty()) {
            resolved = resolved.resolve(components.removeFirst()).normalize();
            if (Files.isSymbolicLink(resolved)) {
                if (remainingLinks-- == 0) {
                    throw new FileSystemLoopException(resolved.toString());
                }
                Path linkTarget = Files.readSymbolicLink(resolved);
                resolved = linkTarget.isAbsolute() ? Objects.requireNonNull(linkTarget.getRoot()) : requireParent(resolved);
                for (int i = linkTarget.getNameCount() - 1; i >= 0; i--) {
                    components.addFirst(linkTarget.getName(i));
                }
            } else if (Files.exists(resolved, LinkOption.NOFOLLOW_LINKS)) {
                resolved = resolved.toRealPath();
            }
        }
        return resolved;
    }

    /// Gives entries below an existing directory symlink the same key as entries below its real directory.
    static Path resolveEntryPath(Path destinationPath, Path entry) throws IOException {
        Path parent = resolveExistingPath(requireParent(entry), MAX_SYMBOLIC_LINK_DEPTH);
        Path realEntry = parent.resolve(entry.getFileName());
        Path realDestination = destinationPath.toRealPath();
        resolveSecureTargetPath(realDestination, realEntry.toString());
        if (Files.isSymbolicLink(realEntry)) {
            validateExistingTargetPath(destinationPath, realEntry);
        }
        return destinationPath.toAbsolutePath().normalize().resolve(realDestination.relativize(realEntry));
    }

    static String stripEntryName(ArchiveEntry archiveEntry, String topLevelDir) {
        String entryName = archiveEntry.getName();
        if (!topLevelDir.isEmpty()) {
            if (archiveEntry.isDirectory() && topLevelDir.startsWith(normalize(entryName))) {
                return StringUtils.EMPTY;
            }
            entryName = Strings.CS.removeStart(entryName, topLevelDir);
        }
        return entryName;
    }

    static String normalize(String entryName) {
        if (StringUtils.isNotEmpty(entryName) && !entryName.endsWith(CharacterConstants.SLASH)) {
            entryName += CharacterConstants.SLASH;
        }
        return entryName;
    }

    /// See [Zip Slip vulnerability](https://security.snyk.io/research/zip-slip-vulnerability)
    static Path resolveSecureTargetPath(Path destinationPath, String entryName) {
        Path normalizedDestination = destinationPath.toAbsolutePath().normalize();
        Path normalizedTarget = normalizedDestination.resolve(entryName).normalize();
        if (!normalizedTarget.startsWith(normalizedDestination)) {
            throw new UnsupportedOperationException(
                    ToolFetchLogger.message("exception.archive-extract.zip-slip", normalizedDestination, entryName,
                            normalizedTarget));
        }
        return normalizedTarget;
    }

    static void deleteRegularFile(Path target) throws IOException {
        if (Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            Files.delete(target);
        }
    }

    static Path requireParent(Path target) {
        Path parent = target.getParent();
        if (parent == null) {
            throw new UnsupportedOperationException(ToolFetchLogger.message("exception.archive-extract.missing-parent", target));
        }
        return parent;
    }

}
