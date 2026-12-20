/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.jdheim.toolfetch.builder.TestConfigurationBuilder.configuration;
import static com.jdheim.toolfetch.builder.TestToolBuilder.tool;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.addZipEntryFile;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.createZip;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Consumer;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.jdheim.toolfetch.command.subcommand.Install;
import com.jdheim.toolfetch.logging.LogLevel;
import com.jdheim.toolfetch.model.Configuration;
import com.jdheim.toolfetch.step.archive.ArchiveSteps;
import com.jdheim.toolfetch.step.config.ConfigurationSteps;
import com.jdheim.toolfetch.step.file.FileSteps;
import com.jdheim.toolfetch.step.wiremock.WireMockSteps;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.SystemUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import picocli.CommandLine;

/// E2E Tests for [Install]
@WireMockTest
class ToolFetchInstallUnhappyE2E extends ToolFetchTestBase {

    @TempDir
    Path tempDir;

    @ParameterizedTest
    @ValueSource(strings = {"-v", "--version"})
    void testVersionUnknownOption(String option) throws Exception {
        ExecResult execResult = execute("install", option);
        assertThat(execResult.exitCode()).isEqualTo(CommandLine.ExitCode.USAGE);
        assertAnyMatch(execResult, "Unknown option: '%s'".formatted(option));
        assertNoMatch(execResult, "Command exit code: " + CommandLine.ExitCode.USAGE);
        assertNoMatch(execResult, "[INFO] Command completed in ");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-c", "--config"})
    void testConfigUnknownOption(String option) throws Exception {
        Path toolfetchConfigPath = tempDir.resolve("toolfetch.yaml");
        Files.createFile(toolfetchConfigPath);
        ExecResult execResult = execute("install", option, toolfetchConfigPath.toString(), "-z");
        assertThat(execResult.exitCode()).isEqualTo(CommandLine.ExitCode.USAGE);
        assertAnyMatch(execResult, "Unknown option: '-z'");
        assertNoMatch(execResult, "Command exit code: " + CommandLine.ExitCode.USAGE);
        assertNoMatch(execResult, "[INFO] Command completed in ");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-c", "--config"})
    void testConfigUnmatchedArgument(String option) throws Exception {
        Path toolfetchConfigPath = tempDir.resolve("toolfetch.yaml");
        Files.createFile(toolfetchConfigPath);
        ExecResult execResult = execute("install", option, toolfetchConfigPath.toString(), "arg");
        assertThat(execResult.exitCode()).isEqualTo(CommandLine.ExitCode.USAGE);
        assertAnyMatch(execResult, "Unmatched argument at index 3: 'arg'");
        assertNoMatch(execResult, "Command exit code: " + CommandLine.ExitCode.USAGE);
        assertNoMatch(execResult, "[INFO] Command completed in ");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-c", "--config"})
    void testConfigMissingConfigPath(String option) throws Exception {
        ExecResult execResult = execute("install", option);
        assertMissingRequiredParameterConfigPath(execResult);
        assertNoMatch(execResult, "Command exit code: " + CommandLine.ExitCode.USAGE);
        assertNoMatch(execResult, "[INFO] Command completed in ");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-c", "--config"})
    void testConfigEmptyConfigPath(String option) throws Exception {
        ExecResult execResult = execute("install", option, StringUtils.EMPTY);
        assertMissingRequiredParameterConfigPath(execResult);
        assertNoMatch(execResult, "Command exit code: " + CommandLine.ExitCode.USAGE);
        assertNoMatch(execResult, "[INFO] Command completed in ");
    }

    private void assertMissingRequiredParameterConfigPath(ExecResult execResult) {
        assertThat(execResult.exitCode()).isEqualTo(CommandLine.ExitCode.USAGE);
        assertAnyMatch(execResult, "Missing required parameter for option '--config' (<configPath>)");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-c", "--config"})
    void testConfigParsingError(String option) throws Exception {
        Path toolfetchConfigPath = tempDir.resolve("toolfetch.yaml");
        if (!Files.exists(toolfetchConfigPath)) {
            Files.createFile(toolfetchConfigPath);
        }
        ExecResult execResult = execute("install", option, toolfetchConfigPath.toString());
        assertThat(execResult.exitCode()).isEqualTo(CommandLine.ExitCode.SOFTWARE);
        assertAnyMatch(execResult,
                "[%s] YAML configuration is empty. Add configuration settings".formatted(LogLevel.ERROR));
        if (runtimeModeNativeImage()) {
            assertOneMatch(execResult, "Command exit code: " + CommandLine.ExitCode.SOFTWARE);
            assertOneMatch(execResult, "[INFO] Command completed in ");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"-c", "--config"})
    void testConfigJsonSchemaError(String option) throws Exception {
        Path toolfetchConfigPath = tempDir.resolve("toolfetch.yaml");
        if (!Files.exists(toolfetchConfigPath)) {
            Files.writeString(toolfetchConfigPath, "destination: /tmp");
        }
        ExecResult execResult = execute("install", option, toolfetchConfigPath.toString());
        assertThat(execResult.exitCode()).isEqualTo(CommandLine.ExitCode.SOFTWARE);
        assertAnyMatch(execResult, "[%s] Configuration does not match the schema:".formatted(LogLevel.ERROR));
        assertAnyMatch(execResult, "[%s] - required property 'tools' not found".formatted(LogLevel.ERROR));
        if (runtimeModeNativeImage()) {
            assertOneMatch(execResult, "Command exit code: " + CommandLine.ExitCode.SOFTWARE);
            assertOneMatch(execResult, "[INFO] Command completed in ");
        }
    }

    @Test
    void testAutoDetectedConfigNotFound() throws Exception {
        ExecResult execResult = execute("install");
        assertThat(execResult.exitCode()).isEqualTo(CommandLine.ExitCode.USAGE);
        Path configPath = Path.of(SystemUtils.USER_DIR, "toolfetch.yaml");
        assertAnyMatch(execResult, "File \"%s\" does not exist".formatted(configPath));
        assertNoMatch(execResult, "Command exit code: " + CommandLine.ExitCode.USAGE);
        assertNoMatch(execResult, "[INFO] Command completed in ");
    }

    @Test
    void testUnsafeArchiveName(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        Path destination = Files.createDirectory(tempDir.resolve("tools"));
        Files.writeString(Files.createDirectory(destination.resolve("unsafe")).resolve("tool.txt"), "installed");
        Files.writeString(Files.createDirectory(destination.resolve("victim")).resolve("victim.zip"), "Victim");
        Map<String, String> expectedTree = FileSteps.readTree(destination);
        expectedTree.put("toolfetch", "directory");
        expectedTree.put("toolfetch/test1.txt", "Install Test 1");
        byte[] archiveBytes = createZip(zaos -> addZipEntryFile(zaos, "test1.txt", "Install Test 1"));
        stubFor(get("/download/unsafe.zip").willReturn(
                aResponse().withHeader("Content-Disposition", "attachment; filename=\"..%2Fvictim%2Fvictim.zip\"")
                        .withBody(archiveBytes)));
        WireMockSteps.stubFor(Path.of("toolfetch.zip"), archiveBytes);
        Configuration configuration = configuration().destination(destination.toString())
                .addTools(tool().id("unsafe").url(wmRuntimeInfo.getHttpBaseUrl() + "/download/unsafe.zip"),
                        tool().id("toolfetch").url(wmRuntimeInfo.getHttpBaseUrl() + "/download/toolfetch.zip"))
                .build();
        Path configPath = tempDir.resolve("toolfetch.yaml");
        ConfigurationSteps.saveToConfigFile(configuration, configPath);

        ExecResult execResult = execute("install", "--config", configPath.toString(), "--log-dir",
                tempDir.resolve("logs").toString());

        assertThat(execResult.exitCode()).isEqualTo(CommandLine.ExitCode.OK);
        assertThat(FileSteps.readTree(destination)).isEqualTo(expectedTree);
        assertOneMatch(execResult, "[%s] Unsafe archive name in the server response: ".formatted(LogLevel.WARN)
                + "only a plain file name without path separators or control characters is accepted. Skipping tool: unsafe");
        assertNoMatch(execResult, "victim");
    }

    @Test
    void testCredentialsInUrlsAreNotLogged(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        Path destination = tempDir.resolve("tools");
        stubFor(get("/download/toolfetch.zip?token=fake-secret").willReturn(
                aResponse().withBody(createZip(zaos -> addZipEntryFile(zaos, "test1.txt", "Install Test 1")))));
        String host = "localhost:" + wmRuntimeInfo.getHttpPort();
        Configuration configuration = configuration().destination(destination.toString())
                .addTools(tool().id("unusable").url("http://user:fake-secret@my_host/unusable.zip?token=fake-secret"),
                        tool().id("toolfetch")
                                .url("http://user:fake-secret@%s/download/toolfetch.zip?token=fake-secret".formatted(host)))
                .build();
        Path configPath = tempDir.resolve("toolfetch.yaml");
        ConfigurationSteps.saveToConfigFile(configuration, configPath);

        ExecResult execResult = execute("install", "--config", configPath.toString(), "--log-dir",
                tempDir.resolve("logs").toString());

        assertThat(execResult.exitCode()).isEqualTo(CommandLine.ExitCode.OK);
        assertThat(destination.resolve("toolfetch").resolve("test1.txt")).hasContent("Install Test 1");
        assertOneMatch(execResult, "[%s] Download failed: \"java.lang.IllegalArgumentException\". ".formatted(LogLevel.WARN)
                + "The tool URL, a redirect or the server response is invalid. "
                + "Details are hidden because they can contain credentials. Skipping tool: unusable");
        assertOneMatch(execResult, "Downloading http://%s/download/toolfetch.zip to ".formatted(host));
        assertNoMatch(execResult, "fake-secret");
        if (runtimeModeNativeImage()) {
            assertThat(tempDir.resolve("logs").resolve("toolfetch.log")).content()
                    .contains("Skipping tool: unusable")
                    .doesNotContain("fake-secret");
        }
    }

    @Test
    @Timeout(60)
    void testHostileArchiveDoesNotStopNextTool(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        stubTarGz("hostile.tar.gz", tar -> {
            ArchiveSteps.addTarMetadataChain(tar, TarConstants.LF_GNUTYPE_LONGNAME, 5000);
            ArchiveSteps.addTarFile(tar, "hostile/tool", "hostile");
        });
        stubTarGz("good.tar.gz", tar -> ArchiveSteps.addTarFile(tar, "good/tool", "good"));
        String url = "http://localhost:%d/download/".formatted(wmRuntimeInfo.getHttpPort());
        Configuration config = configuration().destination(tempDir.resolve("tools").toString())
                .addTool(tool().id("hostile").url(url + "hostile.tar.gz"))
                .addTool(tool().id("good").url(url + "good.tar.gz"))
                .build();
        Path configPath = tempDir.resolve("toolfetch.yaml");
        ConfigurationSteps.saveToConfigFile(config, configPath);

        ExecResult execResult = execute("install", "--config", configPath.toString());

        assertThat(execResult.exitCode()).isEqualTo(CommandLine.ExitCode.OK);
        assertNoError(execResult);
        assertOneMatch(execResult, ("[%s] Extraction failed: \"java.lang.UnsupportedOperationException: "
                + "Possible zip bomb: archive has more than 100 nested metadata entries\". Skipping tool: hostile").formatted(
                LogLevel.WARN));
        assertThat(tempDir.resolve("tools/hostile")).doesNotExist();
        assertThat(tempDir.resolve("tools/good/tool")).hasContent("good");
    }

    private void stubTarGz(String archiveName, Consumer<TarArchiveOutputStream> tarEntries) throws IOException {
        Path archive = tempDir.resolve(archiveName);
        ArchiveSteps.createTarGz(archive, tarEntries);
        WireMockSteps.stubFor(Path.of(archiveName), Files.readAllBytes(archive));
    }

}
