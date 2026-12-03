/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract;

import static com.jdheim.toolfetch.service.install.extract.ArchiveEntryPaths.deleteRegularFile;
import static com.jdheim.toolfetch.service.install.extract.ArchiveEntryPaths.requireParent;
import static com.jdheim.toolfetch.service.install.extract.ArchiveEntryPaths.resolveEntryPath;
import static com.jdheim.toolfetch.service.install.extract.ArchiveEntryPaths.resolveSecureTargetPath;
import static com.jdheim.toolfetch.service.install.extract.ArchiveEntryPaths.validateExistingTargetPath;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import com.jdheim.toolfetch.logging.ToolFetchLogger;

/// Tracks links for one extraction, resolving hard links as soon as their targets become available.
final class ArchiveLinks {

    private final Path destinationPath;

    private final String topLevelDir;

    private final Map<Path, Set<Path>> linksByTarget = new LinkedHashMap<>();

    private final Map<Path, Path> hardLinks = new LinkedHashMap<>();

    private final Map<Path, Path> symbolicLinks = new LinkedHashMap<>();

    ArchiveLinks(Path destinationPath, String topLevelDir) {
        this.destinationPath = destinationPath;
        this.topLevelDir = topLevelDir;
    }

    void discardPendingLink(Path target) {
        symbolicLinks.remove(target);
        Path previousTarget = hardLinks.remove(target);
        if (previousTarget != null) {
            Set<Path> waiting = Objects.requireNonNull(linksByTarget.get(previousTarget));
            waiting.remove(target);
            if (waiting.isEmpty()) {
                linksByTarget.remove(previousTarget);
            }
        }
    }

    void addHardLink(Path target, String linkTarget) throws IOException {
        Path lexicalTarget = resolveSecureTargetPath(destinationPath, stripHardLinkTarget(linkTarget).toString());
        Path resolvedTarget = resolveEntryPath(destinationPath, lexicalTarget);
        hardLinks.put(target, resolvedTarget);
        linksByTarget.computeIfAbsent(resolvedTarget, ignored -> new LinkedHashSet<>()).add(target);
    }

    void addSymbolicLink(Path target, String linkTarget) {
        symbolicLinks.put(target, Path.of(linkTarget));
    }

    void resolveHardLinksAfterEntry(Path entry) throws IOException {
        if (!hardLinks.containsKey(entry) && !symbolicLinks.containsKey(entry)) {
            rejectPendingDirectoryTargets(entry);
        }
        Path target = hardLinks.getOrDefault(entry, entry);
        if (!linksByTarget.containsKey(target) || hardLinks.containsKey(target)) {
            return;
        }
        validateHardLinkTarget(target);
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }

        Deque<Path> available = new ArrayDeque<>();
        available.add(target);
        while (!available.isEmpty()) {
            Path source = available.removeFirst();
            for (Path link : linksByTarget.getOrDefault(source, Set.of())) {
                createHardLink(link, source);
                rejectPendingDirectoryTargets(link);
                hardLinks.remove(link);
                available.addLast(link);
            }
            linksByTarget.remove(source);
        }
    }

    /// Writing a file may also have created directories that a pending link expects to be a file.
    private void rejectPendingDirectoryTargets(Path entry) throws IOException {
        for (Path parent = entry.getParent(); parent != null; parent = parent.getParent()) {
            if (linksByTarget.containsKey(parent) && !hardLinks.containsKey(parent)) {
                throw hardLinkTargetNotFile(parent);
            }
        }
    }

    void finish() throws IOException {
        validateRemainingHardLinks();
        createSymbolicLinks();
    }

    private Path stripHardLinkTarget(String linkTarget) {
        Path normalizedTarget = Path.of(linkTarget).normalize();
        if (!topLevelDir.isEmpty()) {
            Path normalizedRoot = Path.of(topLevelDir).normalize();
            if (normalizedTarget.startsWith(normalizedRoot)) {
                return normalizedRoot.relativize(normalizedTarget);
            }
        }
        return normalizedTarget;
    }

    private void validateHardLinkTarget(Path linkTarget) throws IOException {
        if (symbolicLinks.containsKey(linkTarget) || Files.isSymbolicLink(linkTarget)) {
            validateExistingTargetPath(destinationPath, linkTarget);
            throw hardLinkTargetNotFile(linkTarget);
        }
    }

    private void createHardLink(Path link, Path linkTarget) throws IOException {
        validateHardLinkLocation(linkTarget);
        if (!Files.isRegularFile(linkTarget, LinkOption.NOFOLLOW_LINKS)) {
            throw hardLinkTargetNotFile(linkTarget);
        }
        Files.createDirectories(requireParent(link));
        deleteRegularFile(link);
        Files.createLink(link, linkTarget);
    }

    private void validateHardLinkLocation(Path linkTarget) throws IOException {
        resolveSecureTargetPath(destinationPath.toRealPath(), linkTarget.toRealPath().toString());
    }

    private IOException hardLinkTargetNotFile(Path linkTarget) {
        return new IOException(ToolFetchLogger.message("exception.archive-extract.hard-link-target-not-file", linkTarget));
    }

    private void validateRemainingHardLinks() throws IOException {
        for (Path linkTarget : hardLinks.values()) {
            if (!hardLinks.containsKey(linkTarget)) {
                validateHardLinkLocation(linkTarget);
                throw hardLinkTargetNotFile(linkTarget);
            }
        }
        if (!hardLinks.isEmpty()) {
            throw new IOException(ToolFetchLogger.message("exception.archive-extract.hard-link-cycle", hardLinks));
        }
    }

    private void createSymbolicLinks() throws IOException {
        for (Path link : symbolicLinks.keySet()) {
            Files.createDirectories(requireParent(link));
        }
        for (Map.Entry<Path, Path> link : symbolicLinks.entrySet()) {
            Path parent = requireParent(link.getKey());
            Path linkTarget = link.getValue();
            resolveSecureTargetPath(destinationPath, parent.resolve(linkTarget).toString());
            deleteRegularFile(link.getKey());
            Files.createSymbolicLink(link.getKey(), linkTarget);
        }
        for (Path link : symbolicLinks.keySet()) {
            validateExistingTargetPath(destinationPath, link);
        }
    }

}
