/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch;

import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.jdheim.toolfetch.builder.TestChecksumsBuilder.checksums;
import static com.jdheim.toolfetch.builder.TestConfigurationBuilder.configuration;
import static com.jdheim.toolfetch.builder.TestToolBuilder.tool;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.jdheim.toolfetch.logging.LogLevel;
import com.jdheim.toolfetch.model.Configuration;
import com.jdheim.toolfetch.step.archive.ArchiveSteps;
import com.jdheim.toolfetch.step.config.ConfigurationSteps;
import com.jdheim.toolfetch.step.file.FileSteps;
import com.jdheim.toolfetch.step.wiremock.WireMockSteps;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.apache.commons.codec.digest.MessageDigestAlgorithms;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import picocli.CommandLine;

/// E2E Tests for the location of the log file.
///
/// ToolFetch runs in its own process with the shipped logback.xml, a temporary home and a temporary working directory,
/// so the log of the user who runs the tests is never touched.
@WireMockTest
class ToolFetchLogDirectoryE2E extends ToolFetchTestBase {

    private static final String LOG_FILE = "toolfetch.log";

    private static final String PREVIOUS_RUN = "previous run";

    private static final String TOOL_FILE = "toolfetch.AppImage";

    @TempDir
    Path tempDir;

    Path home;

    Path workingDirectory;

    Path destination;

    @BeforeEach
    void setUp(WireMockRuntimeInfo wmRuntimeInfo) throws IOException {
        home = Files.createDirectory(tempDir.resolve("home"));
        workingDirectory = Files.createDirectory(tempDir.resolve("work"));
        destination = tempDir.resolve("tools");
        byte[] toolBytes = "Hello ToolFetch!".getBytes(StandardCharsets.UTF_8);
        WireMockSteps.stubFor(Path.of(TOOL_FILE), toolBytes);
        Configuration configuration = configuration().destination(destination.toString())
                .addTool(tool().id("toolfetch")
                        .url("http://localhost:%d/download/%s".formatted(wmRuntimeInfo.getHttpPort(), TOOL_FILE))
                        .checksums(checksums().sha256(
                                ArchiveSteps.computeMessageDigest(toolBytes, MessageDigestAlgorithms.SHA_256))))
                .build();
        ConfigurationSteps.saveToConfigFile(configuration, workingDirectory.resolve("toolfetch.yaml"));
    }

    @Test
    void testHome() throws Exception {
        ProcessResult result = run(home.toString(), "install");

        assertInstalled(result);
        assertThat(result.output()).doesNotContain("[%s]".formatted(LogLevel.WARN));
        assertLogOfThisRun(home.resolve(".toolfetch", LOG_FILE));
        assertWorkingDirectoryContainsOnly("toolfetch.yaml");
    }

    @Test
    void testUnknownHome() throws Exception {
        ProcessResult result = run("?", "install");

        assertInstalled(result);
        assertOnlyWarning(result, "Home directory is unknown");
        assertWorkingDirectoryContainsOnly("toolfetch.yaml");
    }

    @Test
    void testLogDir_RelativeFolderWithLiteralName() throws Exception {
        String folderName = "a:-b ${user.home}";
        Path logFile = workingDirectory.resolve(folderName, LOG_FILE);
        assertInstalled(run(home.toString(), "install", "--log-dir", folderName));
        Files.writeString(logFile, PREVIOUS_RUN);

        ProcessResult result = run(home.toString(), "install", "--log-dir", folderName);

        assertInstalled(result);
        assertThat(result.output()).doesNotContain("[%s]".formatted(LogLevel.WARN));
        assertLogOfThisRun(logFile);
        assertThat(home).isEmptyDirectory();
        assertWorkingDirectoryContainsOnly("toolfetch.yaml", folderName);
    }

    /// The JDK sets user.name to "?" when the user has no passwd entry, as with `docker run --user 12345`
    @Test
    void testLogDir_UserWithoutName() throws Exception {
        assumeTrue(Files.exists(Path.of("/proc/self")));

        ProcessResult result = run(List.of("-Duser.name=?", "-Duser.home=" + home), "install", "--log-dir", "logs");

        assertInstalled(result);
        assertLogOfThisRun(workingDirectory.resolve("logs", LOG_FILE));
    }

    @Test
    void testLogDir_UnusableFolder() throws Exception {
        Path file = Files.createFile(workingDirectory.resolve("logs"));

        ProcessResult result = runWithPreviousLog("install", "--log-dir", "logs");

        assertThat(result.exitCode()).isEqualTo(CommandLine.ExitCode.USAGE);
        assertThat(result.error()).containsPattern("Log folder \".*logs\" is not a directory").contains("Usage: toolfetch install");
        assertThat(result.output()).isEmpty();
        assertThat(getAllServeEvents()).isEmpty();
        assertThat(destination).doesNotExist();
        assertThat(home).isEmptyDirectory();
        assertThat(file).isEmptyFile();
    }

    @ParameterizedTest
    @ValueSource(strings = {"C", "C.UTF-8"})
    void testHome_LinkToFolderWithUndecodableName(String locale) throws Exception {
        Path folder = FileSteps.createDirectoryWithUndecodableName(Files.createDirectory(tempDir.resolve("parent")));
        Path linkedHome = Files.createSymbolicLink(tempDir.resolve("linked-home"), folder);

        ProcessResult result = run(Map.of("LC_ALL", locale), List.of("-Duser.home=" + linkedHome), "install");

        assertInstalled(result);
        assertOnlyWarning(result, "Cannot write log file \"%s\"".formatted(linkedHome.resolve(".toolfetch", LOG_FILE)));
        assertThat(folder.resolve(".toolfetch", LOG_FILE)).doesNotExist();
        assertWorkingDirectoryContainsOnly("toolfetch.yaml");
    }

    @ParameterizedTest
    @ValueSource(strings = {"C", "C.UTF-8"})
    void testLogDir_LinkToFolderWithUndecodableName(String locale) throws Exception {
        Path folder = FileSteps.createDirectoryWithUndecodableName(Files.createDirectory(tempDir.resolve("parent")));
        Path link = Files.createSymbolicLink(tempDir.resolve("logs"), folder);

        ProcessResult result = run(Map.of("LC_ALL", locale), List.of("-Duser.home=" + home), "install", "--log-dir",
                link.toString());

        assertThat(result.exitCode()).isEqualTo(CommandLine.ExitCode.USAGE);
        assertThat(result.error()).contains("Cannot write log file \"%s\"".formatted(link.resolve(LOG_FILE)),
                "Usage: toolfetch install");
        assertThat(result.output()).isEmpty();
        assertThat(getAllServeEvents()).isEmpty();
        assertThat(folder).isEmptyDirectory();
    }

    @ParameterizedTest
    @ValueSource(strings = {"--help", "--version", "install --help"})
    void testHelpAndVersionKeepPreviousLog(String arguments) throws Exception {
        assertThat(runWithPreviousLog(arguments.split(" ")).exitCode()).isEqualTo(CommandLine.ExitCode.OK);
    }

    @ParameterizedTest
    @ValueSource(strings = {"--unknown", "install --unknown", "install --config missing.yaml", "install --log-dir"})
    void testUsageErrorsKeepPreviousLog(String arguments) throws Exception {
        assertThat(runWithPreviousLog(arguments.split(" ")).exitCode()).isEqualTo(CommandLine.ExitCode.USAGE);
    }

    /// Points Logback at a previous log from the start. Logback overwrites it as soon as it is initialized,
    /// so an unchanged log proves that Logback was not initialized at all.
    private ProcessResult runWithPreviousLog(String... args) throws IOException, InterruptedException {
        Path folder = Files.createDirectory(tempDir.resolve("previous"));
        Path previousLog = Files.writeString(folder.resolve(LOG_FILE), PREVIOUS_RUN);

        ProcessResult result = run(List.of("-D%s=%s".formatted(LOG_DIRECTORY_PROPERTY, folder), "-Duser.home=" + home), args);

        assertThat(previousLog).hasContent(PREVIOUS_RUN);
        return result;
    }

    private ProcessResult run(String userHome, String... args) throws IOException, InterruptedException {
        return run(List.of("-Duser.home=" + userHome), args);
    }

    private ProcessResult run(List<String> systemProperties, String... args) throws IOException, InterruptedException {
        return run(Map.of(), systemProperties, args);
    }

    @SuppressFBWarnings(value = "COMMAND_INJECTION",
            justification = "Test-only code. Arguments are constructed internally for controlled E2E Tests and are not influenced by external or user input")
    private ProcessResult run(Map<String, String> environment, List<String> systemProperties, String... args)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(executable());
        command.addAll(1, systemProperties);
        command.addAll(List.of(args));
        Path output = tempDir.resolve("stdout.txt");
        Path error = tempDir.resolve("stderr.txt");
        ProcessBuilder processBuilder = new ProcessBuilder(command).directory(workingDirectory.toFile())
                .redirectOutput(output.toFile())
                .redirectError(error.toFile());
        processBuilder.environment().putAll(environment);
        int exitCode = processBuilder.start().waitFor();
        return new ProcessResult(exitCode, Files.readString(output), Files.readString(error));
    }

    private List<String> executable() {
        if (IS_FORCE_NATIVE_MODE_ENABLED || runtimeModeNativeImage()) {
            return List.of(NATIVE_IMAGE_EXEC.toAbsolutePath().toString());
        }
        // The shipped logback.xml is selected explicitly, because logback-test.xml takes precedence on the test class path
        return List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "--enable-native-access=ALL-UNNAMED",
                "-Dlogback.configurationFile=logback.xml", "-cp", System.getProperty("java.class.path"), Main.class.getName());
    }

    private void assertInstalled(ProcessResult result) {
        assertThat(result.exitCode()).isEqualTo(CommandLine.ExitCode.OK);
        assertThat(result.output()).contains("[%s] Command completed in ".formatted(LogLevel.INFO)).doesNotContain("logback");
        assertThat(result.error()).isEmpty();
        assertThat(destination.resolve("toolfetch", TOOL_FILE)).isRegularFile();
    }

    private void assertOnlyWarning(ProcessResult result, String reason) {
        assertThat(result.output().lines()).filteredOn(line -> line.contains("[%s]".formatted(LogLevel.WARN)))
                .containsExactly("[%s] %s. Continuing without a log file. Use --log-dir <folder> to write it elsewhere"
                        .formatted(LogLevel.WARN, reason));
    }

    private void assertLogOfThisRun(Path logFile) {
        assertThat(logFile).content()
                .contains("Command exit code: " + CommandLine.ExitCode.OK)
                .doesNotContain(PREVIOUS_RUN);
    }

    private void assertWorkingDirectoryContainsOnly(String... names) {
        assertThat(workingDirectory.toFile().list()).containsExactlyInAnyOrder(names);
    }

    record ProcessResult(int exitCode, String output, String error) {}

}
