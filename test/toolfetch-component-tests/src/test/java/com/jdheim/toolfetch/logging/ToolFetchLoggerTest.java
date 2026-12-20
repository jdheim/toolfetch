/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.IOException;
import java.util.ResourceBundle;
import java.util.function.Supplier;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.jdheim.toolfetch.step.log.TestLogListAppenderSteps;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.slf4j.LoggerFactory;

/// Component Tests for [ToolFetchLogger]
class ToolFetchLoggerTest {

    ToolFetchLogger logger;

    @RegisterExtension
    final TestLogListAppenderSteps testLogListAppenderSteps = new TestLogListAppenderSteps();

    @BeforeEach
    void setUp() {
        logger = ToolFetchLogger.getLogger(ToolFetchLoggerTest.class);
    }

    @Test
    void testLogWithoutArgument() {
        assertThatIllegalArgumentException().isThrownBy(() -> logger.log("info"))
                .withMessage("Log message requires an argument: info,{}");
    }

    @Test
    void testLogWithoutArguments() {
        try (MockedStatic<ToolFetchLogger> _ = mockMessages("info", "info,This is 1st arg={}, this is 2nd arg={}")) {
            assertThatIllegalArgumentException().isThrownBy(() -> logger.log("info"))
                    .withMessage("Log message requires an argument: info,This is 1st arg={}, this is 2nd arg={}");
        }
    }

    @Test
    void testLogWithOneArgument() {
        try (MockedStatic<ToolFetchLogger> _ = mockMessages("info", "info,This is 1st arg={}, this is 2nd arg={}")) {
            assertThatIllegalArgumentException().isThrownBy(() -> logger.log("info", "ABC"))
                    .withMessage("Log message requires an argument: info,This is 1st arg=ABC, this is 2nd arg={}");
        }
    }

    @Test
    void testLogWithOneArgumentContainingPlaceholder() {
        try (MockedStatic<ToolFetchLogger> _ = mockMessages("info", "info,This is 1st arg={}, this is 2nd arg={}")) {
            assertThatIllegalArgumentException().isThrownBy(() -> logger.log("info", "tool{}.zip"))
                    .withMessage("Log message requires an argument: info,This is 1st arg=tool{}.zip, this is 2nd arg={}");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "tool{}.zip", "{}{}", "\\{}", "C:\\tools\\{}", "\\\\{}", "error,{}"})
    void testLogWithArgumentContainingPlaceholder(String argument) {
        logger.log("info", argument);

        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), argument);
        assertThat(testLogListAppenderSteps.messages()).containsExactly(argument);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "  tool.zip  "})
    void testLogWithBlankOrPaddedArgument(String argument) {
        logger.log("info", argument);

        assertThat(testLogListAppenderSteps.messages()).containsExactly(argument);
    }

    @Test
    void testLogWithArgumentsContainingPlaceholder() {
        logger.log("archive-extract.started", "tool{}.zip", "\\{}");

        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Extracting tool{}.zip to \\{}");
        assertThat(testLogListAppenderSteps.messages()).containsExactly("Extracting tool{}.zip to \\{}");
    }

    @Test
    void testLogWithArgument() {
        logger.log("info", "info message");

        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "info message");
    }

    @Test
    void testLogIgnoredException() {
        logger.log(new IOException("Ignored failure"));

        testLogListAppenderSteps.assertAnyMatch(LogLevel.DEBUG.toString(), "Exception stack trace:");
        testLogListAppenderSteps.assertExceptionLogged(IOException.class);
        testLogListAppenderSteps.assertNoErrorNoWarn();
    }

    @Test
    void testLogException() {
        RuntimeException exception = new RuntimeException("exception message");

        logger.log(exception, "checksum.exception");

        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Checksum verification failed: \"java.lang.RuntimeException: exception message\"");
        testLogListAppenderSteps.assertExceptionLogged(RuntimeException.class);
    }

    @Test
    void testLogExceptionWithArguments() {
        logger.log(new IllegalStateException("failed"), "download.exception", "toolfetch");

        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Download failed: \"java.lang.IllegalStateException: failed\". Skipping tool: toolfetch");
        testLogListAppenderSteps.assertExceptionLogged(IllegalStateException.class);
    }

    @Test
    void testLogExceptionWithPlaceholderInMessageAndArgument() {
        logger.log(new IllegalStateException("failed x{}.txt"), "download.exception", "tool{}");

        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Download failed: \"java.lang.IllegalStateException: failed x{}.txt\". Skipping tool: tool{}");
        testLogListAppenderSteps.assertExceptionLogged(IllegalStateException.class);
    }

    @Test
    void testLogExceptionTrimsMessage() {
        logger.log(new IllegalStateException("  failed  "), "checksum.exception");

        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Checksum verification failed: \"java.lang.IllegalStateException: failed\"");
        testLogListAppenderSteps.assertExceptionLogged(IllegalStateException.class);
    }

    @Test
    void testLogExceptionWithoutMessage() {
        logger.log(new IllegalStateException(), "checksum.exception");

        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Checksum verification failed: \"java.lang.IllegalStateException: \"");
        testLogListAppenderSteps.assertExceptionLogged(IllegalStateException.class);
    }

    @Test
    void testLogExceptionWithNullArgument() {
        String nullArg = null;
        logger.log(new IllegalStateException("failed"), "download.exception", nullArg);

        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Download failed: \"java.lang.IllegalStateException: failed\". Skipping tool: null");
        testLogListAppenderSteps.assertExceptionLogged(IllegalStateException.class);
    }

    @Test
    void testLogWithNullArgument() {
        String nullArg = null;
        logger.log("info", nullArg);

        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "null");
    }

    @Test
    void testLogError() {
        logger.log("error", "error message");

        testLogListAppenderSteps.assertAnyMatch(LogLevel.ERROR.toString(), "error message");
    }

    @Test
    void testLogWarn() {
        logger.log("warn", "warn message");

        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(), "warn message");
    }

    @Test
    void testLogStep() {
        logger.log("step", "step message");

        testLogListAppenderSteps.assertAnyMatch(LogMarker.STEP.toString(), "=== step message ===");
    }

    @Test
    void testLogDebug() {
        logger.log("debug", "debug message");

        testLogListAppenderSteps.assertAnyMatch(LogLevel.DEBUG.toString(), "debug message");
    }

    @Test
    void testLogTrace() {
        try (MockedStatic<ToolFetchLogger> _ = mockMessages("trace", "trace,{}")) {
            assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> logger.log("trace", "trace message"))
                    .withMessage("Trace logging must use ToolFetchLogger.trace() with a message supplier");
        }
    }

    @Test
    void testTraceWhenDisabled() {
        Supplier<String> messageSupplier = mock();

        logger.trace(messageSupplier);

        verifyNoInteractions(messageSupplier);
        assertThat(testLogListAppenderSteps.list).isEmpty();
    }

    @Test
    void testTraceWhenEnabled() {
        Logger delegate = (Logger) LoggerFactory.getLogger(ToolFetchLoggerTest.class);
        Level originalLevel = delegate.getLevel();
        delegate.setLevel(Level.TRACE);
        try {
            logger.trace(() -> "trace message");

            testLogListAppenderSteps.assertAnyMatch(LogLevel.TRACE.toString(), "trace message");
        } finally {
            delegate.setLevel(originalLevel);
        }
    }

    @Test
    void testLogMessageWithoutDelimiter() {
        try (MockedStatic<ToolFetchLogger> _ = mockMessages("invalid", "invalid message")) {
            assertThatIllegalArgumentException().isThrownBy(() -> logger.log("invalid"))
                    .withMessage("Invalid log message 'invalid message'. Expected format: <level>,<message>");
        }
    }

    @Test
    void testLogMessageWithoutText() {
        try (MockedStatic<ToolFetchLogger> _ = mockMessages("invalid", "info, ")) {
            assertThatIllegalArgumentException().isThrownBy(() -> logger.log("invalid"))
                    .withMessage("Log message must not be empty: 'info, '");
        }
    }

    @Test
    void testLogMessageWithUnsupportedLevel() {
        try (MockedStatic<ToolFetchLogger> _ = mockMessages("invalid", "invalid,invalid message")) {
            assertThatIllegalArgumentException().isThrownBy(() -> logger.log("invalid"))
                    .withMessage("Unsupported log level 'invalid' in message 'invalid,invalid message'");
        }
    }

    private MockedStatic<ToolFetchLogger> mockMessages(String key, String fullMessage) {
        ResourceBundle messages = spy(ToolFetchLogger.messages());
        doReturn(fullMessage).when(messages).getString(key);
        MockedStatic<ToolFetchLogger> toolFetchLogger = mockStatic(ToolFetchLogger.class, CALLS_REAL_METHODS);
        toolFetchLogger.when(ToolFetchLogger::messages).thenReturn(messages);
        return toolFetchLogger;
    }

}
