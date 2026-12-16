/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.logging.appender;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.Collections;
import java.util.Set;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.SystemUtils;
import org.jspecify.annotations.Nullable;

/// Selects the directory of the log file. Takes effect only before Logback is initialized.
public final class LogDirectory {

    /// Read by [OptionalFileAppender] instead of being referenced in logback.xml, because Logback would expand
    /// `:-` and `${...}` in the directory name
    static final String PROPERTY = "toolfetch.log.dir";

    private static final String HOME_LOG_DIRECTORY = ".toolfetch";

    private static final String LOG_FILE = "toolfetch.log";

    private static final Path CURRENT_PROCESS = Path.of("/proc/self");

    private static final Set<PosixFilePermission> WRITABLE_BY_OTHER_USERS = Set.of(PosixFilePermission.GROUP_WRITE,
            PosixFilePermission.OTHERS_WRITE);

    private LogDirectory() {
        throw new AssertionError();
    }

    /// Selects a directory that only the current user can write to, and creates it if it is missing
    ///
    /// @throws IllegalArgumentException with the reason if the directory cannot be used
    public static void use(Path directory) {
        // Files.createDirectories() ignores ".." after a missing directory, so the original path might not exist afterwards
        Path normalizedDirectory = directory.toAbsolutePath().normalize();
        select(normalizedDirectory, WRITABLE_BY_OTHER_USERS, ownerOnly(normalizedDirectory));
    }

    /// Selects the default directory in the home directory, and creates it if it is missing
    ///
    /// @throws IllegalArgumentException with the reason if the directory cannot be used
    public static void useHome(@Nullable String userHome) {
        select(homeLogDirectory(userHome), Set.of());
    }

    static Path ensureWritableLogFile(Path directory) throws IOException {
        Path logFile = directory.resolve(LOG_FILE);
        Files.newOutputStream(logFile, StandardOpenOption.CREATE, StandardOpenOption.APPEND).close();
        return logFile;
    }

    private static Path homeLogDirectory(@Nullable String userHome) {
        Path directory;
        try {
            directory = Path.of(StringUtils.defaultString(userHome), HOME_LOG_DIRECTORY);
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException(ToolFetchLogger.message("exception.log-dir.home-unknown"), e);
        }
        // The JDK sets user.home to "?" when the user has no home directory
        if (!directory.isAbsolute()) {
            throw new IllegalArgumentException(ToolFetchLogger.message("exception.log-dir.home-unknown"));
        }
        return directory;
    }

    private static void select(Path directory, Set<PosixFilePermission> refusedPermissions, FileAttribute<?>... creationAttributes) {
        try {
            // Links are resolved only once, so changing a link later has no effect
            Path realDirectory = Files.createDirectories(directory, creationAttributes).toRealPath();
            if (isPosix(realDirectory)) {
                PosixFileAttributes attributes = Files.readAttributes(realDirectory, PosixFileAttributes.class);
                requireCurrentUser(directory, attributes.owner());
                requireNoPermission(directory, attributes.permissions(), refusedPermissions);
            }
            requireRestorableFromString(realDirectory);
            ensureWritableLogFile(realDirectory);
            System.setProperty(PROPERTY, realDirectory.toString());
        } catch (FileAlreadyExistsException e) {
            throw new IllegalArgumentException(ToolFetchLogger.message("exception.log-dir.not-directory", directory), e);
        } catch (IOException e) {
            throw new IllegalArgumentException(
                    ToolFetchLogger.message("exception.log-dir.not-writable", directory.resolve(LOG_FILE)), e);
        }
    }

    /// The system property holds the directory as a string, which loses characters that the file name encoding cannot represent
    private static void requireRestorableFromString(Path directory) throws IOException {
        if (!isRestorableFromString(directory)) {
            throw new IOException("Path cannot be represented in the file name encoding: " + directory);
        }
    }

    private static boolean isRestorableFromString(Path directory) {
        try {
            return directory.getFileSystem().getPath(directory.toString()).equals(directory);
        } catch (InvalidPathException _) {
            return false;
        }
    }

    private static FileAttribute<?>[] ownerOnly(Path directory) {
        if (!isPosix(directory)) {
            return new FileAttribute<?>[0];
        }
        return new FileAttribute<?>[]{PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))};
    }

    private static boolean isPosix(Path path) {
        return path.getFileSystem().supportedFileAttributeViews().contains("posix");
    }

    private static void requireCurrentUser(Path directory, UserPrincipal owner) throws IOException {
        if (!owner.equals(currentUser(directory))) {
            throw new IllegalArgumentException(
                    ToolFetchLogger.message("exception.log-dir.another-owner", directory, owner.getName()));
        }
    }

    /// Prefers the owner of the current process, because a user without a passwd entry has no name to look up
    private static UserPrincipal currentUser(Path directory) throws IOException {
        if (Files.exists(CURRENT_PROCESS)) {
            return Files.getOwner(CURRENT_PROCESS);
        }
        return directory.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(SystemUtils.USER_NAME);
    }

    private static void requireNoPermission(Path directory, Set<PosixFilePermission> permissions,
                                            Set<PosixFilePermission> refusedPermissions) {
        if (!Collections.disjoint(permissions, refusedPermissions)) {
            throw new IllegalArgumentException(ToolFetchLogger.message("exception.log-dir.writable-by-others", directory));
        }
    }

}
