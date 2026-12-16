/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.command.subcommand;

import static com.jdheim.toolfetch.builder.TestConfigurationBuilder.configuration;
import static com.jdheim.toolfetch.builder.TestHttpBuilder.http;
import static com.jdheim.toolfetch.builder.TestToolBuilder.tool;
import static com.jdheim.toolfetch.builder.TestTrustStoreBuilder.trustStore;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentCaptor.captor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import com.jdheim.toolfetch.command.ToolFetch;
import com.jdheim.toolfetch.logging.LogLevel;
import com.jdheim.toolfetch.logging.appender.LogDirectory;
import com.jdheim.toolfetch.model.Configuration;
import com.jdheim.toolfetch.model.tool.Tool;
import com.jdheim.toolfetch.service.install.ArchiveInstallationService;
import com.jdheim.toolfetch.step.config.ConfigurationSteps;
import com.jdheim.toolfetch.step.log.TestLogListAppenderSteps;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import picocli.CommandLine;

/// Component Tests for [Install]
class InstallTest {

    private static final String LOG_DIRECTORY_PROPERTY = "toolfetch.log.dir";

    @TempDir
    Path tempDir;

    Path configPath;

    CommandLine commandLine;

    StringWriter output;

    StringWriter error;

    MockedStatic<LogDirectory> logDirectory;

    @RegisterExtension
    final TestLogListAppenderSteps testLogListAppenderSteps = new TestLogListAppenderSteps();

    @BeforeEach
    void setUp() throws IOException {
        commandLine = ToolFetch.commandLine();

        output = new StringWriter();
        error = new StringWriter();
        commandLine.setOut(new PrintWriter(output, true)).setErr(new PrintWriter(error, true));
        configPath = tempDir.resolve("toolfetch.yaml");
        Configuration configuration = configuration().addTools(
                        tool().id("toolfetch").url("https://example.com/toolfetch.zip"),
                        tool().id("firefox").url("https://example.com/firefox.zip"),
                        tool().id("dbeaver").url("https://example.com/dbeaver.zip"))
                .http(http().trustStore(trustStore().path("custom/cacerts").type("PKCS12")))
                .build();
        ConfigurationSteps.saveToConfigFile(configuration, configPath);

        logDirectory = mockStatic(CALLS_REAL_METHODS);
        // Keeps the log of the user who runs the tests out of reach
        logDirectory.when(() -> LogDirectory.useHome(any())).thenAnswer(_ -> null);
    }

    @AfterEach
    void tearDown() {
        logDirectory.close();
        System.clearProperty(LOG_DIRECTORY_PROPERTY);
    }

    @Test
    void testInstallAllByDefault() {
        assertThat(installedConfiguration().tools()).extracting(Tool::id).containsExactly("toolfetch", "firefox", "dbeaver");
    }

    @Test
    void testOnlySelectedTool() {
        assertThat(installedConfiguration("--only", "firefox").tools()).extracting(Tool::id).containsExactly("firefox");
    }

    @Test
    void testOnlyPreservesYamlOrder() {
        assertThat(installedConfiguration("--only", "firefox", "--only", "toolfetch").tools()).extracting(Tool::id)
                .containsExactly("toolfetch", "firefox");
    }

    @Test
    void testSkipSelectedTool() {
        assertThat(installedConfiguration("--skip", "firefox").tools()).extracting(Tool::id)
                .containsExactly("toolfetch", "dbeaver");
    }

    @Test
    void testRepeatedSkip() {
        assertThat(installedConfiguration("--skip", "firefox", "--skip", "toolfetch").tools()).extracting(Tool::id)
                .containsExactly("dbeaver");
    }

    @ParameterizedTest
    @ValueSource(strings = {"--only", "--skip"})
    void testDuplicateIdsAreIgnored(String option) {
        Configuration once = installedConfiguration(option, "firefox");
        assertThat(installedConfiguration(option, "firefox", option, "firefox")).isEqualTo(once);
    }

    @Test
    void testPreservesConfigurationSettings() {
        Configuration configuration = installedConfiguration("--only", "firefox");
        assertThat(configuration.destination()).isEqualTo("/tmp");
        assertThat(configuration.http()).isEqualTo(http().trustStore(trustStore().path("custom/cacerts").type("PKCS12")).build());
    }

    @ParameterizedTest
    @ValueSource(strings = {"--only", "--skip"})
    void testUnknownIdPreventsInstallation(String option) {
        assertUsageError(option, "firefox", option, "unknown");
        assertThat(error.toString()).contains("Unknown tool ID: 'unknown'");
    }

    @Test
    void testCaseSensitiveIds() {
        assertUsageError("--only", "Firefox");
        assertThat(error.toString()).contains("Unknown tool ID: 'Firefox'");
    }

    @Test
    void testMutuallyExclusiveOptions() {
        assertUsageError("--only", "firefox", "--skip", "dbeaver");
        assertThat(error.toString()).contains("Error: --only=<id>, --skip=<id> are mutually exclusive (specify only one)");
    }

    @ParameterizedTest
    @ValueSource(strings = {"--only", "--skip"})
    void testMissingId(String option) {
        assertUsageError(option);
        assertThat(error.toString()).contains("Missing required parameter for option '%s' (<id>)".formatted(option));
    }

    @ParameterizedTest
    @ValueSource(strings = {"--only", "--skip"})
    void testEmptyId(String option) {
        assertUsageError(option, "");
        assertThat(error.toString()).contains("Unknown tool ID: ''");
    }

    @Test
    void testSkippingAllToolsPreventsInstallation() {
        assertUsageError("--skip", "firefox", "--skip", "toolfetch", "--skip", "dbeaver");
        assertThat(error.toString()).contains("No tools selected");
    }

    @Test
    void testInvalidConfigurationPreventsInstallation() throws IOException {
        Files.writeString(configPath, "tools: invalid");
        assertUsageError(CommandLine.ExitCode.SOFTWARE, "--only", "firefox");
        testLogListAppenderSteps.assertAnyMatch(LogLevel.ERROR.toString(), "Configuration does not match the schema:");
    }

    @Test
    void testInvalidDownloadDestinationIsLoggedAtDebug() throws IOException {
        Configuration configuration = configuration().destination("invalid\0path")
                .addTool(tool().url("https://example.com/toolfetch.zip"))
                .build();
        ConfigurationSteps.saveToConfigFile(configuration, configPath);

        assertThat(commandLine.execute("install", "--config", configPath.toString())).isEqualTo(CommandLine.ExitCode.SOFTWARE);

        testLogListAppenderSteps.assertExceptionLogged(InvalidPathException.class);
        assertThat(error.toString()).isEmpty();
    }

    @Test
    void testLogDir() throws IOException {
        Path folder = tempDir.resolve("logs");

        assertThat(installedConfiguration("--log-dir", folder.toString()).tools()).hasSize(3);

        assertThat(System.getProperty(LOG_DIRECTORY_PROPERTY)).isEqualTo(folder.toRealPath().toString());
        testLogListAppenderSteps.assertNoErrorNoWarn();
    }

    @Test
    void testUnusableLogDirPreventsInstallation() throws IOException {
        Path file = Files.createFile(tempDir.resolve("logs"));

        assertUsageError("--log-dir", file.toString());

        assertThat(error.toString()).contains("Log folder \"%s\" is not a directory".formatted(file), "Usage: toolfetch install");
        assertThat(testLogListAppenderSteps.list).isEmpty();
    }

    @Test
    void testMissingLogDir() {
        assertUsageError("--log-dir");
        assertMissingLogDir();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " "})
    void testEmptyLogDir(String folder) {
        assertUsageError("--log-dir", folder);
        assertMissingLogDir();
    }

    private void assertMissingLogDir() {
        assertThat(error.toString()).contains("Missing required parameter for option '--log-dir' (<folder>)");
    }

    @Test
    void testHelpDescribesLogDir() {
        assertThat(commandLine.execute("install", "--help")).isEqualTo(CommandLine.ExitCode.OK);
        assertThat(output.toString()).contains("--log-dir=<folder>");
    }

    private Configuration installedConfiguration(String... options) {
        try (MockedConstruction<ArchiveInstallationService> installation = mockConstruction(ArchiveInstallationService.class)) {
            assertThat(commandLine.execute(arguments(options))).isEqualTo(CommandLine.ExitCode.OK);
            assertThat(installation.constructed()).hasSize(1);
            ArgumentCaptor<Configuration> configuration = captor();
            verify(installation.constructed().getFirst()).install(configuration.capture());
            return configuration.getValue();
        }
    }

    private void assertUsageError(String... options) {
        assertUsageError(CommandLine.ExitCode.USAGE, options);
    }

    private void assertUsageError(int expectedExitCode, String... options) {
        try (MockedConstruction<ArchiveInstallationService> installation = mockConstruction(ArchiveInstallationService.class)) {
            assertThat(commandLine.execute(arguments(options))).isEqualTo(expectedExitCode);
            assertThat(installation.constructed()).isEmpty();
        }
    }

    private String[] arguments(String... options) {
        List<String> args = new ArrayList<>(List.of("install", "--config", configPath.toString()));
        args.addAll(List.of(options));
        return args.toArray(String[]::new);
    }

}
