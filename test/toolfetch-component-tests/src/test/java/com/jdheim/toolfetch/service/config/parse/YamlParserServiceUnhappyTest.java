/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.config.parse;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;
import com.jdheim.toolfetch.logging.LogLevel;
import com.jdheim.toolfetch.step.log.TestLogListAppenderSteps;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/// Component Tests for [YamlParserService]
class YamlParserServiceUnhappyTest {

    YamlParserService parserService;

    @RegisterExtension
    final TestLogListAppenderSteps testLogListAppenderSteps = new TestLogListAppenderSteps();

    @TempDir
    Path tempDir;

    private static final String NOT_MAP_MESSAGE =
            "YAML configuration must use 'key: value' entries, such as 'destination: /path/to/tools'";

    static Stream<Arguments> validateConfigTestCases() {
        return Stream.of(Arguments.of(true, Map.of("testKey", "testValue"), null),
                Arguments.of(false, "Not a Map", NOT_MAP_MESSAGE));
    }

    @BeforeEach
    void setUp() {
        parserService = new YamlParserService();
    }

    @Test
    void testParseLogsExceptionAtDebugLevel() {
        Path toolfetchConfigPath = tempDir.resolve("missing.yaml");
        assertThat(parserService.parse(toolfetchConfigPath)).isNull();
        testLogListAppenderSteps.assertAnyMatch(LogLevel.ERROR.toString(),
                "Cannot parse YAML configuration: \"java.nio.file.NoSuchFileException: %s\"".formatted(toolfetchConfigPath));
        testLogListAppenderSteps.assertExceptionLogged(NoSuchFileException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "# Only a comment"})
    void testParseEmptyConfigLogsOnlyEmpty(String content) throws IOException {
        Path toolfetchConfigPath = Files.writeString(tempDir.resolve("toolfetch.yaml"), content);
        assertThat(parserService.parse(toolfetchConfigPath)).isNull();
        assertThat(testLogListAppenderSteps.messages()).containsExactly("YAML configuration is empty. Add configuration settings");
    }

    @Test
    void testParseNotMapLogsOnlyNotMap() throws IOException {
        Path toolfetchConfigPath = Files.writeString(tempDir.resolve("toolfetch.yaml"), "- toolfetch");
        assertThat(parserService.parse(toolfetchConfigPath)).isNull();
        assertThat(testLogListAppenderSteps.messages()).containsExactly(NOT_MAP_MESSAGE);
    }

    @ParameterizedTest
    @MethodSource("validateConfigTestCases")
    void testValidateConfig(boolean expectedValid, Object rawConfiguration, String message) {
        boolean valid = parserService.validateConfig(rawConfiguration);
        assertThat(valid).isEqualTo(expectedValid);
        if (!expectedValid) {
            testLogListAppenderSteps.assertAnyMatch(LogLevel.ERROR.toString(), message);
        }
    }

}
