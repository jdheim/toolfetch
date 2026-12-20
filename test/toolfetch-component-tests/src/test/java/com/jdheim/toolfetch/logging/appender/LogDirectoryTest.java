/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.logging.appender;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.UserPrincipalNotFoundException;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import com.jdheim.toolfetch.step.assertion.AssertionSteps;
import com.jdheim.toolfetch.step.file.FileSteps;
import com.jdheim.toolfetch.step.file.WorkingDirectorySteps;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

/// Component Tests for [LogDirectory]
class LogDirectoryTest {

    private static final String HOME_LOG_DIRECTORY = ".toolfetch";

    private static final String LOG_FILE = "toolfetch.log";

    private static final String OWNER_ONLY = "rwx------";

    private static final Path CURRENT_PROCESS = Path.of("/proc/self");

    private static final String RELATIVE_HOME = "relative-home";

    @TempDir
    Path tempDir;

    @RegisterExtension
    final WorkingDirectorySteps workingDirectorySteps = new WorkingDirectorySteps("?", " ", RELATIVE_HOME, HOME_LOG_DIRECTORY);

    @AfterEach
    void tearDown() {
        System.clearProperty(LogDirectory.PROPERTY);
    }

    @Test
    void testNotInstantiable() {
        AssertionSteps.assertNotInstantiable(LogDirectory.class);
    }

    @Test
    void testUse_MissingFoldersAreCreatedForOwnerOnly() throws IOException {
        assumePosix();
        Path parent = tempDir.resolve("parent");
        Path folder = parent.resolve("logs");

        LogDirectory.use(folder);

        assertLogDirectory(folder);
        assertPermissions(parent, OWNER_ONLY);
        assertPermissions(folder, OWNER_ONLY);
    }

    @ParameterizedTest
    @ValueSource(strings = {OWNER_ONLY, "rwxr-xr-x"})
    void testUse_ExistingFolderKeepsItsPermissions(String permissions) throws IOException {
        Path folder = createFolder("logs", permissions);

        LogDirectory.use(folder);

        assertLogDirectory(folder);
        assertPermissions(folder, permissions);
    }

    @ParameterizedTest
    @ValueSource(strings = {"rwx-w----", "rwx----w-", "rwxrwxrwx"})
    void testUse_FolderWritableByOtherUsers(String permissions) throws IOException {
        Path folder = createFolder("logs", permissions);

        assertUseFails(folder, writableByOtherUsers(folder));

        assertThat(folder).isEmptyDirectory();
    }

    @Test
    void testUse_LinkToFolderWritableByOtherUsers() throws IOException {
        Path folder = createFolder("shared", "rwxrwxrwx");
        Path link = Files.createSymbolicLink(tempDir.resolve("logs"), folder);

        assertThatIllegalArgumentException().isThrownBy(() -> LogDirectory.use(link))
                .withMessageContaining("is writable by other users");

        assertNoLogDirectory();
        assertThat(folder).isEmptyDirectory();
    }

    @Test
    void testUse_ParentReferenceAfterMissingFolder() throws IOException {
        Path missing = tempDir.resolve("missing");

        LogDirectory.use(missing.resolve("..", "logs"));

        assertLogDirectory(tempDir.resolve("logs"));
        assertThat(missing).doesNotExist();
    }

    @Test
    void testUse_LinkIsReplacedByItsTarget() throws IOException {
        Path folder = createFolder("target", OWNER_ONLY);
        Path link = Files.createSymbolicLink(tempDir.resolve("logs"), folder);

        LogDirectory.use(link);

        assertLogDirectory(folder);
    }

    @Test
    void testUse_LinkToFolderWithUndecodableName() throws Exception {
        Path folder = FileSteps.createDirectoryWithUndecodableName(Files.createDirectory(tempDir.resolve("parent")));
        Path link = Files.createSymbolicLink(tempDir.resolve("logs"), folder);

        assertUseFails(link, cannotWriteLogFile(link));

        assertThat(folder).isEmptyDirectory();
    }

    @Test
    void testUse_FolderWithNameRejectedByItsFileSystem() throws IOException {
        try (FileSystem zip = FileSystems.newFileSystem(createZipWithFolder("logs\0"));
             Stream<Path> entries = Files.list(zip.getPath("/"))) {
            Path folder = entries.toList().getFirst();

            assertUseFails(folder, cannotWriteLogFile(folder));

            assertThat(Files.exists(folder.resolve(LOG_FILE))).isFalse();
        }
    }

    @Test
    void testUse_FolderOfAnotherUser() throws IOException {
        Path folder = folderOfAnotherUser("", "rwxr-xr-x");

        assertUseFails(folder, belongsToAnotherUser(folder));
    }

    @Test
    void testUse_OwnerIsCheckedBeforePermissions() throws IOException {
        Path folder = folderOfAnotherUser("tmp", "rwxrwxrwx");

        assertUseFails(folder, belongsToAnotherUser(folder));
    }

    @Test
    void testUse_OwnFolderWithoutProcessDirectory() throws IOException {
        assumeCurrentUserHasName();
        Path folder = createFolder("logs", OWNER_ONLY);

        useWithoutProcessDirectory(folder);

        assertLogDirectory(folder);
    }

    @Test
    void testUse_FolderOfAnotherUserWithoutProcessDirectory() throws IOException {
        assumeCurrentUserHasName();
        Path folder = folderOfAnotherUser("", "rwxr-xr-x");

        assertThatIllegalArgumentException().isThrownBy(() -> useWithoutProcessDirectory(folder))
                .withMessage(belongsToAnotherUser(folder));

        assertNoLogDirectory();
    }

    @Test
    void testUse_FileInPlaceOfFolder() throws IOException {
        Path file = Files.createFile(tempDir.resolve("logs"));

        assertUseFails(file, notDirectory(file));
    }

    @Test
    void testUse_RelativePathIsReportedAsAbsolute() {
        Path file = Path.of("pom.xml");

        assertUseFails(file, notDirectory(file.toAbsolutePath()));
    }

    @Test
    void testUse_FolderCannotBeCreated() throws IOException {
        Path folder = Files.createFile(tempDir.resolve("file")).resolve("logs");

        assertUseFails(folder, cannotWriteLogFile(folder));
    }

    @Test
    void testUse_DirectoryInPlaceOfLogFile() throws IOException {
        Path folder = createFolder("logs", OWNER_ONLY);
        Files.createDirectory(folder.resolve(LOG_FILE));

        assertUseFails(folder, cannotWriteLogFile(folder));
    }

    @Test
    void testUse_PreviousLogIsKept() throws IOException {
        Path folder = createFolder("logs", OWNER_ONLY);
        Path logFile = Files.writeString(folder.resolve(LOG_FILE), "previous run");

        LogDirectory.use(folder);

        assertThat(logFile).hasContent("previous run");
    }

    @Test
    void testUse_FileSystemWithoutOwnersAndPermissions() throws IOException {
        try (FileSystem zip = FileSystems.newFileSystem(tempDir.resolve("logs.zip"), Map.of("create", "true"))) {
            LogDirectory.use(zip.getPath("/logs"));

            assertThat(Files.isRegularFile(zip.getPath("/logs", LOG_FILE))).isTrue();
        }
    }

    @Test
    void testUseHome() throws IOException {
        LogDirectory.useHome(tempDir.toString());

        assertLogDirectory(tempDir.resolve(HOME_LOG_DIRECTORY));
    }

    @Test
    void testUseHome_FolderWritableByGroupIsAccepted() throws IOException {
        Path folder = createFolder(HOME_LOG_DIRECTORY, "rwxrwxr-x");

        LogDirectory.useHome(tempDir.toString());

        assertLogDirectory(folder);
    }

    @Test
    void testUseHome_PreviousLogIsKept() throws IOException {
        Path folder = Files.createDirectory(tempDir.resolve(HOME_LOG_DIRECTORY));
        Path logFile = Files.writeString(folder.resolve(LOG_FILE), "previous run");

        LogDirectory.useHome(tempDir.toString());

        assertThat(logFile).hasContent("previous run");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "?", RELATIVE_HOME, "/toolfetch\0home"})
    void testUseHome_UnknownHome(@Nullable String unknownHome) throws IOException {
        assertUseHomeFails(unknownHome, "Home directory is unknown");

        workingDirectorySteps.assertUnchanged();
    }

    @Test
    void testUseHome_LinkIsReplacedByItsTarget() throws IOException {
        Path folder = createFolder("target", OWNER_ONLY);
        Files.createSymbolicLink(tempDir.resolve(HOME_LOG_DIRECTORY), folder);

        LogDirectory.useHome(tempDir.toString());

        assertLogDirectory(folder);
    }

    @Test
    void testUseHome_FolderOfAnotherUser() throws IOException {
        Path folder = folderOfAnotherUser("", "rwxr-xr-x");
        Files.createSymbolicLink(tempDir.resolve(HOME_LOG_DIRECTORY), folder);

        assertThatIllegalArgumentException().isThrownBy(() -> LogDirectory.useHome(tempDir.toString()))
                .withMessageEndingWith("belongs to another user: " + Files.getOwner(folder).getName());

        assertNoLogDirectory();
    }

    @Test
    void testUseHome_FileInPlaceOfFolder() throws IOException {
        Path file = Files.createFile(tempDir.resolve(HOME_LOG_DIRECTORY));

        assertUseHomeFails(tempDir.toString(), notDirectory(file));
    }

    @Test
    void testUseHome_FolderCannotBeCreated() throws IOException {
        Path home = Files.createFile(tempDir.resolve("home"));

        assertUseHomeFails(home.toString(), cannotWriteLogFile(home.resolve(HOME_LOG_DIRECTORY)));
    }

    @Test
    void testUseHome_DirectoryInPlaceOfLogFile() throws IOException {
        Path folder = tempDir.resolve(HOME_LOG_DIRECTORY);
        Files.createDirectories(folder.resolve(LOG_FILE));

        assertUseHomeFails(tempDir.toString(), cannotWriteLogFile(folder));
    }

    private Path createFolder(String name, String permissions) throws IOException {
        assumePosix();
        // Permissions are set after the creation, because the umask restricts the ones given to it
        return Files.setPosixFilePermissions(Files.createDirectory(tempDir.resolve(name)),
                PosixFilePermissions.fromString(permissions));
    }

    /// The zip file system lists a folder with a NUL character in its name, but cannot create its path from text
    private Path createZipWithFolder(String name) throws IOException {
        Path zip = tempDir.resolve("logs.zip");
        try (ZipOutputStream zipOutputStream = new ZipOutputStream(Files.newOutputStream(zip))) {
            zipOutputStream.putNextEntry(new ZipEntry(name + "/"));
        }
        return zip;
    }

    /// Only root can give a folder away, so any other user gets a system folder, which belongs to root
    private Path folderOfAnotherUser(String systemFolderName, String permissions) throws IOException {
        assumePosix();
        UserPrincipal currentUser = Files.getOwner(tempDir);
        Path systemFolder = Objects.requireNonNull(tempDir.getRoot()).resolve(systemFolderName);
        if (!Files.getOwner(systemFolder).equals(currentUser)) {
            return systemFolder;
        }
        UserPrincipal anotherUser = tempDir.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName("nobody");
        return Files.setOwner(createFolder("another-user", permissions), anotherUser);
    }

    private void assumeCurrentUserHasName() throws IOException {
        assumePosix();
        try {
            tempDir.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(System.getProperty("user.name"));
        } catch (UserPrincipalNotFoundException _) {
            abort("The current user has no passwd entry");
        }
    }

    private void assumePosix() {
        assumeTrue(tempDir.getFileSystem().supportedFileAttributeViews().contains("posix"));
    }

    /// macOS has no /proc
    private static void useWithoutProcessDirectory(Path folder) {
        try (MockedStatic<Files> files = mockStatic(CALLS_REAL_METHODS)) {
            files.when(() -> Files.exists(CURRENT_PROCESS)).thenReturn(false);

            LogDirectory.use(folder);
        }
    }

    private static String writableByOtherUsers(Path folder) {
        return "Log folder \"%s\" is writable by other users. Choose a folder that only you can write to".formatted(folder);
    }

    private static String belongsToAnotherUser(Path folder) throws IOException {
        return "Log folder \"%s\" belongs to another user: %s".formatted(folder, Files.getOwner(folder).getName());
    }

    private static String notDirectory(Path folder) {
        return "Log folder \"%s\" is not a directory".formatted(folder);
    }

    private static String cannotWriteLogFile(Path folder) {
        return "Cannot write log file \"%s\"".formatted(folder.resolve(LOG_FILE));
    }

    private static void assertUseFails(Path folder, String reason) {
        assertThatIllegalArgumentException().isThrownBy(() -> LogDirectory.use(folder)).withMessage(reason);
        assertNoLogDirectory();
    }

    private static void assertUseHomeFails(@Nullable String home, String reason) {
        assertThatIllegalArgumentException().isThrownBy(() -> LogDirectory.useHome(home)).withMessage(reason);
        assertNoLogDirectory();
    }

    private static void assertLogDirectory(Path folder) throws IOException {
        assertThat(System.getProperty(LogDirectory.PROPERTY)).isEqualTo(folder.toRealPath().toString());
        assertThat(folder.resolve(LOG_FILE)).isRegularFile();
    }

    private static void assertNoLogDirectory() {
        assertThat(System.getProperty(LogDirectory.PROPERTY)).isNull();
    }

    private static void assertPermissions(Path folder, String permissions) throws IOException {
        assertThat(Files.getPosixFilePermissions(folder)).isEqualTo(PosixFilePermissions.fromString(permissions));
    }

}
