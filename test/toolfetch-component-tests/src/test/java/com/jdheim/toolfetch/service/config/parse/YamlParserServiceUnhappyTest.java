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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.snakeyaml.engine.v2.exceptions.ReaderException;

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

    @Test
    void testParseUnclosedQuoteLogsOnlyReasonAndPositions() throws IOException {
        testParseSyntaxError("""
                tools:
                  - id: demo
                    url: "https://user:fake-secret@example.com/demo.zip?token=fake-secret
                """, "while scanning a quoted scalar (line 3, column 10): found unexpected end of stream (line 4, column 1)");
    }

    @Test
    void testParseRepeatedUrlLogsOnlyReasonAndPositions() throws IOException {
        testParseSyntaxError("""
                tools:
                  - id: demo
                    url: "https://user:fake-secret@example.com/demo.zip"
                    url: "https://user:fake-secret@example.com/demo.zip"
                """, "while constructing a mapping (line 2, column 5): found duplicate key url (line 4, column 5)");
    }

    @Test
    void testParseSyntaxErrorWithoutContextLogsOnlyProblem() throws IOException {
        testParseSyntaxError("""
                tools:
                  - id: demo
                    url: https://example.com/?token=fake-secret: y
                """, "mapping values are not allowed here (line 3, column 48)");
    }

    /// The YAML library quotes the characters after the escape code in the problem text
    @ParameterizedTest
    @CsvSource({
            "\\Usecret12, secret12",
            "\\U12345678, 12345678",
            "\\xqzsecret, qz"
    })
    void testParseInvalidEscapeDoesNotLogQuotedCharacters(String escape, String quotedCharacters) throws IOException {
        testParseSyntaxError("""
                tools:
                  - id: demo
                    url: "https://user:pa<escape>@example.com/demo.zip"
                """.replace("<escape>", escape),
                "while scanning a double-quoted scalar (line 3, column 10): invalid escape sequence (line 3, column 28)",
                quotedCharacters);
    }

    @Test
    void testParseEscapeOutOfRangeDoesNotLogQuotedCharacters() throws IOException {
        testParseSyntaxError("""
                tools:
                  - id: demo
                    url: "https://user:pa\\Udeadbeef@example.com/demo.zip"
                """, "invalid value or escape sequence", "deadbeef");
    }

    @Test
    void testParseUrlTaggedAsNumberDoesNotLogUrl() throws IOException {
        testParseSyntaxError("""
                tools:
                  - id: demo
                    url: !!float https://user:fake-secret@example.com/demo.zip?token=fake-secret
                """, "invalid value or escape sequence");
    }

    /// The JDK quotes an invalid UUID only if it has at most 36 characters, so the URL is short
    @Test
    void testParseUrlTaggedAsUuidDoesNotLogUrl() throws IOException {
        testParseSyntaxError("""
                tools:
                  - id: demo
                    url: !!java.util.UUID https://u:fake-secret@h.com/a
                """, "invalid value or escape sequence");
    }

    private void testParseSyntaxError(String content, String expectedReason) throws IOException {
        testParseSyntaxError(content, expectedReason, "fake-secret");
    }

    private void testParseSyntaxError(String content, String expectedReason, String secret) throws IOException {
        Path toolfetchConfigPath = Files.writeString(tempDir.resolve("toolfetch.yaml"), content);

        assertThat(parserService.parse(toolfetchConfigPath)).isNull();

        String expectedMessage = "Cannot parse YAML configuration: " + expectedReason;
        assertThat(testLogListAppenderSteps.messages()).containsExactly(expectedMessage);
        testLogListAppenderSteps.assertAnyMatch(LogLevel.ERROR.toString(), expectedMessage);
        testLogListAppenderSteps.assertNoExceptionLogged();
        testLogListAppenderSteps.assertNotLogged(secret);
    }

    @Test
    void testParseForbiddenCharacterKeepsDetails() throws IOException {
        Path toolfetchConfigPath = Files.writeString(tempDir.resolve("toolfetch.yaml"), "destination: \u0001");

        assertThat(parserService.parse(toolfetchConfigPath)).isNull();

        testLogListAppenderSteps.assertAnyMatch(LogLevel.ERROR.toString(),
                "Cannot parse YAML configuration: \"%s: special characters are not allowed".formatted(
                        ReaderException.class.getName()));
        testLogListAppenderSteps.assertExceptionLogged(ReaderException.class);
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
