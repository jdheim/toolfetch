/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.command.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;

import java.nio.file.Path;
import com.jdheim.toolfetch.command.ToolFetch;
import com.jdheim.toolfetch.logging.LogLevel;
import com.jdheim.toolfetch.logging.appender.LogDirectory;
import com.jdheim.toolfetch.step.log.TestLogListAppenderSteps;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.MockedStatic;
import picocli.CommandLine;

/// Component Tests for [LogDirectoryStrategy]
class LogDirectoryStrategyTest {

    private static final Path FOLDER = Path.of("logs");

    LogDirectoryStrategy strategy;

    MockedStatic<LogDirectory> logDirectory;

    @RegisterExtension
    final TestLogListAppenderSteps testLogListAppenderSteps = new TestLogListAppenderSteps();

    @BeforeEach
    void setUp() {
        strategy = new LogDirectoryStrategy();
        logDirectory = mockStatic();
    }

    @AfterEach
    void tearDown() {
        logDirectory.close();
    }

    @Test
    void testHomeByDefault() {
        assertThat(strategy.execute(parse("install"))).isEqualTo(CommandLine.ExitCode.OK);

        logDirectory.verify(() -> LogDirectory.useHome(System.getProperty("user.home")));
        logDirectory.verify(() -> LogDirectory.use(any()), never());
        assertThat(testLogListAppenderSteps.list).isEmpty();
    }

    @Test
    void testUnusableHomeIsReportedOnceAndCommandContinues() {
        logDirectory.when(() -> LogDirectory.useHome(any())).thenThrow(new IllegalArgumentException("Home directory is unknown"));

        assertThat(strategy.execute(parse("install"))).isEqualTo(CommandLine.ExitCode.OK);

        assertThat(testLogListAppenderSteps.logs()).containsExactly(
                "[%s] Home directory is unknown. Continuing without a log file. Use --log-dir <folder> to write it elsewhere"
                        .formatted(LogLevel.WARN));
    }

    @Test
    void testLogDirOptionReplacesHome() {
        assertThat(strategy.execute(parse("install", "--log-dir", FOLDER.toString()))).isEqualTo(CommandLine.ExitCode.OK);

        logDirectory.verify(() -> LogDirectory.use(FOLDER));
        logDirectory.verify(() -> LogDirectory.useHome(any()), never());
        assertThat(testLogListAppenderSteps.list).isEmpty();
    }

    @Test
    void testUnusableLogDirOptionIsUsageError() {
        logDirectory.when(() -> LogDirectory.use(FOLDER)).thenThrow(new IllegalArgumentException("reason"));
        CommandLine.ParseResult parseResult = parse("install", "--log-dir", FOLDER.toString());

        assertThatExceptionOfType(CommandLine.ParameterException.class).isThrownBy(() -> strategy.execute(parseResult))
                .withMessage("reason")
                .satisfies(exception -> assertThat(exception.getCommandLine().getCommandName()).isEqualTo("install"));

        logDirectory.verify(() -> LogDirectory.useHome(any()), never());
        assertThat(testLogListAppenderSteps.list).isEmpty();
    }

    private CommandLine.ParseResult parse(String... args) {
        return ToolFetch.commandLine().parseArgs(args);
    }

}
