/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.jdheim.toolfetch.builder.TestChecksumsBuilder.checksums;
import static com.jdheim.toolfetch.builder.TestConfigurationBuilder.configuration;
import static com.jdheim.toolfetch.builder.TestToolBuilder.tool;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.addZipEntryDir;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.addZipEntryFile;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.createZip;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
import com.github.tomakehurst.wiremock.common.ContentTypes;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.jdheim.toolfetch.logging.LogLevel;
import com.jdheim.toolfetch.model.Configuration;
import com.jdheim.toolfetch.service.exception.UnsafeArchiveNameException;
import com.jdheim.toolfetch.service.install.download.WebDownloadService;
import com.jdheim.toolfetch.service.install.download.http.ToolFetchHttpClient;
import com.jdheim.toolfetch.step.archive.ArchiveSteps;
import com.jdheim.toolfetch.step.file.FileSteps;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

/// Component Tests for [ArchiveInstallationService]
@WireMockTest
class ZipArchiveInstallationServiceUnhappyTest extends TestCommonArchiveInstallationService {

    static Stream<Arguments> zipTestCases_ZipSlip() {
        return Stream.of(oneDirWithOneFile_ZipSlip(), oneDirWithOneFile_DirAsEntry_ZipSlip());
    }

    static Arguments oneDirWithOneFile_ZipSlip() {
        return Arguments.of("One Dir with One File - Zip Slip", (Consumer<ZipArchiveOutputStream>) zaos -> {
                    addZipEntryFile(zaos, "test1/test1.txt", "Install Test 1");
                    addZipEntryFile(zaos, "../test2.txt", "Install Test 2");
                }, (Consumer<Path>) ZipArchiveInstallationServiceUnhappyTest::pathAsserts_OneDirWithOneFile,
                new String[]{"toolfetch", "../test2.txt", "toolfetch/../test2.txt"});
    }

    static Arguments oneDirWithOneFile_DirAsEntry_ZipSlip() {
        return Arguments.of("One Dir with One File - Dir as Entry - ZipSlip", (Consumer<ZipArchiveOutputStream>) zaos -> {
                    addZipEntryDir(zaos, "test1/");
                    addZipEntryFile(zaos, "test1/test1.txt", "Install Test 1");
                    addZipEntryDir(zaos, "../");
                    addZipEntryFile(zaos, "../test2.txt", "Install Test 2");
                }, (Consumer<Path>) ZipArchiveInstallationServiceUnhappyTest::pathAsserts_OneDirWithOneFile,
                new String[]{"toolfetch", "../test2.txt", "toolfetch/../test2.txt"});
    }

    private static void pathAsserts_OneDirWithOneFile(Path destinationPath) {
        assertThat(destinationPath).doesNotExist();
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("zipTestCases_ZipSlip")
    void testInstall_ZipSlip(String testCase, Consumer<ZipArchiveOutputStream> zipEntries, Consumer<Path> assertions,
            String[] logArgs, WireMockRuntimeInfo wmRuntimeInfo) {
        testInstall(wmRuntimeInfo, zipEntries, assertions);
        assertThat(logArgs).hasSize(3);
        Path destinationPath = tempDir.resolve(logArgs[0]);
        Path archivePath = destinationPath.resolve("toolfetch.zip");
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                "Extracting %s to %s".formatted(archivePath, destinationPath));
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Extraction completed in ");
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Extraction failed: \"java.lang.UnsupportedOperationException: Unsafe archive path: destination \"%s\", entry \"%s\" resolves outside the destination to \"%s\"\"".formatted(
                        destinationPath, logArgs[1], tempDir.resolve(logArgs[2]).normalize()));
    }

    /// Password-protected ZIP file with password: "toolfetch"
    @Test
    void testInstall_FilesAtRoot_PasswordProtected(WireMockRuntimeInfo wmRuntimeInfo) {
        String id = "toolfetch";

        List<String> files = List.of("test1.txt", "test2.txt", "test3.txt");
        testInstall_PasswordProtected(1, files, wmRuntimeInfo);

        Path destinationPath = tempDir.resolve(id);
        assertThat(destinationPath).doesNotExist();
    }

    /// Password-protected ZIP file with password: "toolfetch"
    @Test
    void testInstall_Strip_PasswordProtected(WireMockRuntimeInfo wmRuntimeInfo) {
        String id = "toolfetch";

        List<String> files = List.of("test1/test11/test111/test1111/test11111/test11111.txt",
                "test1/test11/test111/test1111/test11111/test111111/test111111.txt", "test1/test11/test222/test222.txt",
                "test1/test11/test333/test3333/test3333-1.txt", "test1/test11/test333/test3333/test3333-2.txt",
                "test1/test11/test333/test3333/test3333-3.txt");
        testInstall_PasswordProtected(2, files, wmRuntimeInfo);

        Path destinationPath = tempDir.resolve(id);
        assertThat(destinationPath).doesNotExist();
    }

    /// Password-protected ZIP file with password: "toolfetch"
    @Test
    void testInstall_FileAtRootNoStrip_PasswordProtected(WireMockRuntimeInfo wmRuntimeInfo) {
        String id = "toolfetch";

        List<String> files = List.of("test1/test11/test111/test1111/test11111/test11111.txt",
                "test1/test11/test111/test1111/test11111/test111111/test111111.txt", "test1/test11/test222/test222.txt",
                "test1/test11/test333/test3333/test3333-1.txt", "test1/test11/test333/test3333/test3333-2.txt",
                "test1/test11/test333/test3333/test3333-3.txt", "test4.txt");
        testInstall_PasswordProtected(3, files, wmRuntimeInfo);

        Path destinationPath = tempDir.resolve(id);
        assertThat(destinationPath).doesNotExist();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testInstall_Cleanup_ZipSlip(boolean backupPathExists, WireMockRuntimeInfo wmRuntimeInfo) throws IOException {
        String id = "toolfetch";
        fillDestinationPath(id);
        if (backupPathExists) {
            fillBackupPath(id);
        }
        Consumer<ZipArchiveOutputStream> zipEntries = zaos -> {
            addZipEntryFile(zaos, "test1/test1.txt", "Install Test 1");
            addZipEntryFile(zaos, "../test2.txt", "Install Test 2");
        };

        testInstall(wmRuntimeInfo, zipEntries, destinationPath -> {
            assertThat(destinationPath).isNotEmptyDirectory();
            Path cleanupTest = Path.of("cleanupTest.txt");
            assertThat(destinationPath.resolve(cleanupTest)).isRegularFile().hasContent("Cleanup Test");
            Path backupPath = tempDir.resolve(id + ".bak");
            assertThat(backupPath).doesNotExist();
            if (backupPathExists) {
                testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                        "Backup already exists: %s. Removing".formatted(backupPath));
            }
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                    "Destination already exists: %s. Moving to %s".formatted(destinationPath, backupPath));
            Path archivePath = destinationPath.resolve("toolfetch.zip");
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                    "Extracting %s to %s".formatted(archivePath, destinationPath));
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Extraction completed in ");
            testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                    "Extraction failed: \"java.lang.UnsupportedOperationException: Unsafe archive path: destination \"%s\", entry \"../test2.txt\" resolves outside the destination to \"%s\"\"".formatted(
                            destinationPath, tempDir.resolve(id + "/../test2.txt").normalize()));
            testLogListAppenderSteps.assertNoMatch(LogLevel.INFO.toString(), "Removing " + destinationPath);
            testLogListAppenderSteps.assertNoMatch(LogLevel.INFO.toString(), "Removing " + backupPath);
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                    "Restoring %s to %s".formatted(backupPath, destinationPath));
        });
    }

    @Test
    void testInstall_Cleanup_PlaceholderInUnsafeEntry(WireMockRuntimeInfo wmRuntimeInfo) throws IOException {
        String id = "toolfetch";
        fillDestinationPath(id);
        Consumer<ZipArchiveOutputStream> zipEntries = zaos -> {
            addZipEntryFile(zaos, "test1/test1.txt", "Install Test 1");
            addZipEntryFile(zaos, "../x{}.txt", "Install Test 2");
        };

        testInstall(wmRuntimeInfo, zipEntries, destinationPath -> {
            assertThat(destinationPath.resolve("cleanupTest.txt")).isRegularFile().hasContent("Cleanup Test");
            Path backupPath = tempDir.resolve(id + ".bak");
            assertThat(backupPath).doesNotExist();
            Path unsafePath = tempDir.resolve("x{}.txt");
            assertThat(unsafePath).doesNotExist();
            testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                    "Extraction failed: \"java.lang.UnsupportedOperationException: Unsafe archive path: destination \"%s\", entry \"../x{}.txt\" resolves outside the destination to \"%s\"\". Skipping tool: %s".formatted(
                            destinationPath, unsafePath, id));
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                    "Restoring %s to %s".formatted(backupPath, destinationPath));
        });
    }

    /// Password-protected ZIP file with password: "toolfetch"
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testInstall_Cleanup_PasswordProtected(boolean backupPathExists, WireMockRuntimeInfo wmRuntimeInfo) throws IOException {
        String id = "toolfetch";
        fillDestinationPath(id);
        if (backupPathExists) {
            fillBackupPath(id);
        }

        List<String> files = List.of("test1.txt", "test2.txt", "test3.txt");
        testInstall_PasswordProtected(1, files, wmRuntimeInfo);

        Path destinationPath = tempDir.resolve(id);
        assertThat(destinationPath).isNotEmptyDirectory();
        Path cleanupTest = Path.of("cleanupTest.txt");
        assertThat(destinationPath.resolve(cleanupTest)).isRegularFile().hasContent("Cleanup Test");
        Path backupPath = tempDir.resolve(id + ".bak");
        assertThat(backupPath).doesNotExist();
        if (backupPathExists) {
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                    "Backup already exists: %s. Removing".formatted(backupPath));
        }
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                "Destination already exists: %s. Moving to %s".formatted(destinationPath, backupPath));
        testLogListAppenderSteps.assertNoMatch(LogLevel.INFO.toString(), "Removing " + backupPath);
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                "Restoring %s to %s".formatted(backupPath, destinationPath));
    }

    private void testInstall_PasswordProtected(int index, List<String> files, WireMockRuntimeInfo wmRuntimeInfo) {
        byte[] archiveBytes = ArchiveSteps.readTestFile("/archive/zip/sample%d-password.zip".formatted(index));
        Path archivePath = tempDir.resolve("toolfetch/toolfetch.zip");

        testInstall(wmRuntimeInfo, archiveBytes, destinationPath -> {
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                    "Extracting %s to %s".formatted(archivePath, destinationPath));
            files.forEach(file -> testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                    "Cannot read archive entry \"%s\". Skipping".formatted(file)));
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Extraction completed in ");
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Removing " + archivePath);
            testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                    "No files were extracted. Removing " + tempDir.resolve("toolfetch"));
        });
    }

    @Test
    void testInstall_Cleanup_RevertFailed(WireMockRuntimeInfo wmRuntimeInfo) throws IOException {
        String id = "toolfetch";
        String mockUrl = "/download/%s.zip".formatted(id);
        Configuration configuration = buildConfiguration(wmRuntimeInfo, id, mockUrl);
        fillBackupPath(id);

        Path destinationPath = tempDir.resolve(id);
        Path backupPath = tempDir.resolve(id + ".bak");
        try (MockedStatic<Files> files = mockStatic(Files.class)) {
            files.when(() -> Files.move(any(), any(), any())).thenThrow(new IOException("Boom"));
            files.when(() -> Files.exists(destinationPath)).thenReturn(false);
            files.when(() -> Files.exists(backupPath)).thenReturn(true);
            ArchiveInstallationService installationService = new ArchiveInstallationService();

            installationService.cleanup(configuration, configuration.tools().getFirst());
        }

        assertThat(destinationPath).doesNotExist();
        assertThat(backupPath).isNotEmptyDirectory();
        Path backupTest = Path.of("backupTest.txt");
        assertThat(backupPath.resolve(backupTest)).isRegularFile().hasContent("Backup Test");
        testLogListAppenderSteps.assertNoMatch(LogLevel.INFO.toString(), "Removing " + backupPath);
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                "Restoring %s to %s".formatted(backupPath, destinationPath));
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Cannot restore the backup: \"java.io.IOException: Boom\"");
    }

    @Test
    void testInstall_Cleanup_InterruptedException(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        String id = "toolfetch";
        String mockUrl = "/download/%s.zip".formatted(id);
        Configuration configuration = buildConfiguration(wmRuntimeInfo, id, mockUrl);
        stubWireMockToServeZip(mockUrl);
        HttpClient mockHttpClient = mock();
        when(mockHttpClient.send(any(), any())).thenThrow(new InterruptedException("Interrupted error occurred"));
        WebDownloadService webDownloadService = new WebDownloadService();
        fillDestinationPath(id);

        ArchiveInstallationService installationService = spy(new ArchiveInstallationService());
        doReturn(webDownloadService).when(installationService).downloadService();

        try (MockedStatic<ToolFetchHttpClient> toolfetchHttpClient = mockStatic()) {
            toolfetchHttpClient.when(() -> ToolFetchHttpClient.getInstance(any(Configuration.class))).thenReturn(mockHttpClient);
            installationService.install(configuration);
        }

        Path destinationPath = tempDir.resolve(id);
        assertThat(destinationPath).isNotEmptyDirectory();
        Path cleanupTest = Path.of("cleanupTest.txt");
        assertThat(destinationPath.resolve(cleanupTest)).isRegularFile().hasContent("Cleanup Test");
        Path backupPath = tempDir.resolve(id + ".bak");
        assertThat(backupPath).doesNotExist();
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Download failed: \"java.lang.InterruptedException: Interrupted error occurred\". Skipping tool: "
                        + id);
        testLogListAppenderSteps.assertNoMatch(LogLevel.INFO.toString(), "Removing " + destinationPath);
        testLogListAppenderSteps.assertNoMatch(LogLevel.INFO.toString(), "Removing " + backupPath);
        testLogListAppenderSteps.assertNoMatch(LogLevel.INFO.toString(),
                "Restoring %s to %s".formatted(backupPath, destinationPath));
    }

    @Test
    void testInstall_Cleanup_DownloadFailure(WireMockRuntimeInfo wmRuntimeInfo) throws IOException {
        String id = "toolfetch";
        String mockUrl = "/download/%s.zip".formatted(id);
        Configuration configuration = buildConfiguration(wmRuntimeInfo, id, mockUrl);
        stubWireMockToServe404Response(mockUrl);
        fillDestinationPath(id);

        installationService = new ArchiveInstallationService();

        installationService.install(configuration);

        Path destinationPath = tempDir.resolve(id);
        assertThat(destinationPath).isNotEmptyDirectory();
        Path cleanupTest = Path.of("cleanupTest.txt");
        assertThat(destinationPath.resolve(cleanupTest)).isRegularFile().hasContent("Cleanup Test");
        Path backupPath = tempDir.resolve(id + ".bak");
        assertThat(backupPath).doesNotExist();
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Download failed: server returned HTTP 404 response. Skipping tool: " + id);
        testLogListAppenderSteps.assertNoMatch(LogLevel.INFO.toString(), "Removing " + destinationPath);
        testLogListAppenderSteps.assertNoMatch(LogLevel.INFO.toString(), "Removing " + backupPath);
        testLogListAppenderSteps.assertNoMatch(LogLevel.INFO.toString(),
                "Restoring %s to %s".formatted(backupPath, destinationPath));
    }

    @Test
    void testInstall_ChecksumMismatch(WireMockRuntimeInfo wmRuntimeInfo) {
        String id = "toolfetch";
        String mockUrl = "/download/%s.zip".formatted(id);
        Configuration configuration = configuration().destination(tempDir.toString())
                .addTool(tool().id(id).url(wmRuntimeInfo.getHttpBaseUrl() + mockUrl).checksums(checksums().sha256("0".repeat(64))))
                .build();
        stubWireMockToServeZip(mockUrl);
        installationService = new ArchiveInstallationService();

        installationService.install(configuration);

        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(), "Checksum verification failed. Skipping tool: " + id);
        testLogListAppenderSteps.assertNoMatch(LogLevel.INFO.toString(), "Extracting ");
    }

    @Test
    void testInstall_DownloadFailureDoesNotStopNextTool(WireMockRuntimeInfo wmRuntimeInfo) {
        String failingMockUrl = "/download/failing.zip";
        String mockUrl = "/download/toolfetch.zip";
        Configuration configuration = configuration().destination(tempDir.toString())
                .addTools(tool().id("failing").url(wmRuntimeInfo.getHttpBaseUrl() + failingMockUrl),
                        tool().id("toolfetch").url(wmRuntimeInfo.getHttpBaseUrl() + mockUrl))
                .build();
        stubWireMockToServe404Response(failingMockUrl);
        stubWireMockToServeZip(mockUrl);
        installationService = new ArchiveInstallationService();

        installationService.install(configuration);

        assertThat(tempDir.resolve("failing")).doesNotExist();
        assertThat(tempDir.resolve("toolfetch/test1.txt")).isRegularFile().hasContent("Install Test 1");
    }

    @Test
    void testInstall_InvalidUrlDoesNotStopNextTool(WireMockRuntimeInfo wmRuntimeInfo) throws IOException {
        String mockUrl = "/download/toolfetch.zip";
        Configuration configuration = configuration().destination(tempDir.toString())
                .addTools(tool().id("invalid").url(wmRuntimeInfo.getHttpBaseUrl() + "/download/invalid%zz.zip"),
                        tool().id("toolfetch").url(wmRuntimeInfo.getHttpBaseUrl() + mockUrl))
                .build();
        fillDestinationPath("invalid");
        stubWireMockToServeZip(mockUrl);
        installationService = new ArchiveInstallationService();

        installationService.install(configuration);

        assertThat(tempDir.resolve("invalid/cleanupTest.txt")).isRegularFile().hasContent("Cleanup Test");
        assertThat(tempDir.resolve("invalid.bak")).doesNotExist();
        assertThat(tempDir.resolve("toolfetch/test1.txt")).isRegularFile().hasContent("Install Test 1");
    }

    @ParameterizedTest
    @CsvSource({"true, false", "false, true", "true, true", "false, false"})
    void testInstall_UnsafeArchiveNameKeepsFiles(boolean destinationPathExists, boolean backupPathExists,
            WireMockRuntimeInfo wmRuntimeInfo) throws IOException {
        if (destinationPathExists) {
            fillDestinationPath("unsafe");
        }
        if (backupPathExists) {
            fillBackupPath("unsafe");
        }

        testInstall_UnsafeArchiveName("../victim/victim.zip", wmRuntimeInfo);
    }

    @Test
    void testInstall_AbsoluteArchiveName(WireMockRuntimeInfo wmRuntimeInfo) throws IOException {
        fillDestinationPath("unsafe");

        testInstall_UnsafeArchiveName(tempDir.resolve("victim/victim.zip").toString(), wmRuntimeInfo);
    }

    @Test
    void testInstall_ControlCharactersInArchiveName(WireMockRuntimeInfo wmRuntimeInfo) throws IOException {
        fillDestinationPath("unsafe");

        testInstall_UnsafeArchiveName("x\r\n[INFO] Forged\u001B[2K.zip", wmRuntimeInfo);
    }

    private void testInstall_UnsafeArchiveName(String archiveName, WireMockRuntimeInfo wmRuntimeInfo) throws IOException {
        Files.writeString(Files.createDirectory(tempDir.resolve("victim")).resolve("victim.zip"), "Victim");
        Map<String, String> expectedTree = FileSteps.readTree(tempDir);
        expectedTree.put("toolfetch", "directory");
        expectedTree.put("toolfetch/test1.txt", "Install Test 1");
        String unsafeMockUrl = "/download/unsafe.zip";
        String mockUrl = "/download/toolfetch.zip";
        Configuration configuration = configuration().destination(tempDir.toString())
                .addTools(tool().id("unsafe").url(wmRuntimeInfo.getHttpBaseUrl() + unsafeMockUrl),
                        tool().id("toolfetch").url(wmRuntimeInfo.getHttpBaseUrl() + mockUrl))
                .build();
        stubWireMockToServeZip(unsafeMockUrl, URLEncoder.encode(archiveName, StandardCharsets.UTF_8).replace("+", "%20"));
        stubWireMockToServeZip(mockUrl);
        installationService = new ArchiveInstallationService();

        installationService.install(configuration);

        assertThat(FileSteps.readTree(tempDir)).isEqualTo(expectedTree);
        assertThat(testLogListAppenderSteps.logs()).filteredOn(line -> line.contains("[WARN]"))
                .containsExactly("[WARN] Unsafe archive name in the server response: only a plain file name without path "
                        + "separators or control characters is accepted. Skipping tool: unsafe",
                        "[WARN] No checksums specified. Skipping checksum verification");
        assertThat(testLogListAppenderSteps.messages()).noneMatch(message -> message.contains(archiveName))
                .noneMatch(message -> message.chars().anyMatch(Character::isISOControl))
                .noneMatch(message -> message.matches("(Removing|Restoring|Creating|Backup|Destination) .*unsafe.*"));
        testLogListAppenderSteps.assertExceptionLogged(UnsafeArchiveNameException.class);
    }

    @Test
    void testInstall_Cleanup_TooLongArchiveName(WireMockRuntimeInfo wmRuntimeInfo) throws IOException {
        String id = "toolfetch";
        String mockUrl = "/download/toolfetch.zip";
        Configuration configuration = buildConfiguration(wmRuntimeInfo, id, mockUrl);
        stubWireMockToServeZip(mockUrl, "a".repeat(1000) + ".zip");
        fillDestinationPath(id);
        Map<String, String> initialTree = FileSteps.readTree(tempDir);
        installationService = new ArchiveInstallationService();

        installationService.install(configuration);

        assertThat(FileSteps.readTree(tempDir)).isEqualTo(initialTree);
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(), "Download failed: ");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testInstall_Cleanup_IOExceptionFromResponseBody(boolean backupPathExists, WireMockRuntimeInfo wmRuntimeInfo) throws
            Exception {
        String id = "toolfetch";
        String mockUrl = "/download/%s.zip".formatted(id);
        Configuration configuration = buildConfiguration(wmRuntimeInfo, id, mockUrl);
        stubWireMockToServeZip(mockUrl);
        HttpClient mockHttpClient = mock();
        HttpResponse<Object> mockHttpResponse = mock();
        HttpHeaders mockHttpHeaders = mock();
        when(mockHttpClient.send(any(), any())).thenReturn(mockHttpResponse);
        when(mockHttpResponse.statusCode()).thenReturn(200);
        when(mockHttpResponse.headers()).thenReturn(mockHttpHeaders);
        when(mockHttpHeaders.firstValue("Content-Disposition")).thenReturn(Optional.of("attachment; filename=toolfetch.zip"));
        when(mockHttpResponse.body()).thenReturn(new IOExceptionInputStream());
        WebDownloadService webDownloadService = new WebDownloadService();
        fillDestinationPath(id);
        if (backupPathExists) {
            fillBackupPath(id);
        }

        ArchiveInstallationService installationService = spy(new ArchiveInstallationService());
        doReturn(webDownloadService).when(installationService).downloadService();

        try (MockedStatic<ToolFetchHttpClient> toolfetchHttpClient = mockStatic()) {
            toolfetchHttpClient.when(() -> ToolFetchHttpClient.getInstance(any(Configuration.class))).thenReturn(mockHttpClient);
            installationService.install(configuration);
        }

        Path destinationPath = tempDir.resolve(id);
        assertThat(destinationPath).isNotEmptyDirectory();
        Path cleanupTest = Path.of("cleanupTest.txt");
        assertThat(destinationPath.resolve(cleanupTest)).isRegularFile().hasContent("Cleanup Test");
        Path backupPath = tempDir.resolve(id + ".bak");
        assertThat(backupPath).doesNotExist();
        if (backupPathExists) {
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                    "Backup already exists: %s. Removing".formatted(backupPath));
        }
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                "Destination already exists: %s. Moving to %s".formatted(destinationPath, backupPath));
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Creating " + destinationPath);
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                "Downloading http://localhost:%s%s to %s".formatted(wmRuntimeInfo.getHttpPort(), mockUrl,
                        destinationPath.resolve(id + ".zip")));
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Download completed in ");
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Download failed: \"java.io.IOException: Boom\". Skipping tool: " + id);
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Removing " + destinationPath);
        testLogListAppenderSteps.assertNoMatch(LogLevel.INFO.toString(), "Removing " + backupPath);
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                "Restoring %s to %s".formatted(backupPath, destinationPath));
    }

    private Configuration buildConfiguration(WireMockRuntimeInfo wmRuntimeInfo, String id, String mockUrl) {
        String url = "http" + "://localhost:" + wmRuntimeInfo.getHttpPort() + mockUrl;
        return configuration().destination(tempDir.toString())
                .addTool(tool().id(id).url(url))
                .build();
    }

    private void stubWireMockToServe404Response(String mockUrl) {
        stubFor(get(mockUrl).willReturn(aResponse().withStatus(404)));
    }

    private void stubWireMockToServeZip(String mockUrl) {
        stubWireMockToServeZip(mockUrl, "toolfetch.zip");
    }

    private void stubWireMockToServeZip(String mockUrl, String archiveName) {
        byte[] archiveBytes = createZip(zaos -> addZipEntryFile(zaos, "test1.txt", "Install Test 1"));
        stubFor(get(mockUrl).willReturn(aResponse().withStatus(200)
                .withHeader(ContentTypes.CONTENT_TYPE, ContentTypes.OCTET_STREAM)
                .withHeader(ContentTypes.CONTENT_LENGTH, String.valueOf(archiveBytes.length))
                .withHeader("Content-Disposition", "attachment; filename=" + archiveName)
                .withBody(archiveBytes)));
    }

    static class IOExceptionInputStream extends InputStream {

        @Override
        public int read() throws IOException {
            return read(new byte[0], 0, 0);
        }

        @Override
        public int read(byte @NonNull [] b, int off, int len) throws IOException {
            throw new IOException("Boom");
        }

    }

}
