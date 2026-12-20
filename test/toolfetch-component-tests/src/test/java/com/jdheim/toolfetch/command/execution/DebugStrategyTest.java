/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.command.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import com.jdheim.toolfetch.logging.LogLevel;
import com.jdheim.toolfetch.service.info.JavaHome;
import com.jdheim.toolfetch.service.util.OperatingSystemPredicates;
import com.jdheim.toolfetch.step.log.TestLogListAppenderSteps;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.util.SetSystemProperty;
import org.mockito.MockedStatic;
import picocli.CommandLine;

/// Component Tests for [DebugStrategy]
class DebugStrategyTest {

    @TempDir
    Path tempDir;

    DebugStrategy strategy;

    @RegisterExtension
    final TestLogListAppenderSteps logs = new TestLogListAppenderSteps();

    @BeforeEach
    void setUp() {
        strategy = new DebugStrategy();
    }

    @Test
    void testExecutablePathFallbackLogsExceptionAtDebug() throws IOException {
        Path executable = spy(Files.createFile(tempDir.resolve("java")));
        doThrow(new IOException("Cannot resolve executable")).when(executable).toRealPath();
        ProcessHandle process = mock();
        ProcessHandle.Info info = mock();
        when(process.info()).thenReturn(info);
        String command = executable.toString();
        when(info.command()).thenReturn(Optional.of(command));
        CommandLine.ParseResult parseResult = mock();
        try (MockedStatic<ProcessHandle> processes = mockStatic();
             MockedStatic<Path> paths = mockStatic(CALLS_REAL_METHODS)) {
            processes.when(ProcessHandle::current).thenReturn(process);
            paths.when(() -> Path.of(command)).thenReturn(executable);

            assertThat(strategy.execute(parseResult)).isEqualTo(CommandLine.ExitCode.OK);

            logs.assertExceptionLogged(IOException.class);
            logs.assertNoErrorNoWarn();
        }
    }

    @Test
    void testOperatingSystemOtherThanLinux() {
        try (MockedStatic<OperatingSystemPredicates> operatingSystem = mockStatic(CALLS_REAL_METHODS)) {
            operatingSystem.when(OperatingSystemPredicates::isLinux).thenReturn(false);

            executeStrategy();
        }

        logs.assertAnyMatch(LogLevel.DEBUG.toString(), "User Home:");
        logs.assertNoMatch(LogLevel.DEBUG.toString(), "Distro");
    }

    @Test
    void testUnknownJavaHomeIsNotLogged() {
        try (MockedStatic<JavaHome> javaHome = mockStatic()) {
            javaHome.when(JavaHome::get).thenReturn(null);

            executeStrategy();
        }

        logs.assertAnyMatch(LogLevel.DEBUG.toString(), "User Home:");
        logs.assertNoMatch(LogLevel.DEBUG.toString(), "Java Home:");
    }

    @Test
    @SetSystemProperty(key = "org.graalvm.nativeimage.imagecode", value = "runtime")
    void testNativeImageRuntimeMode() {
        executeStrategy();

        logs.assertAnyMatch(LogLevel.DEBUG.toString(), "Runtime Mode:      Native Image");
    }

    @Test
    void testLogCompletion() {
        DebugStrategy.logCompletion(System.nanoTime(), CommandLine.ExitCode.SOFTWARE);

        logs.assertAnyMatch(LogLevel.DEBUG.toString(), "Command exit code: 1");
        logs.assertAnyMatch(LogLevel.INFO.toString(), "Command completed in ");
    }

    private void executeStrategy() {
        CommandLine.ParseResult parseResult = mock();

        assertThat(strategy.execute(parseResult)).isEqualTo(CommandLine.ExitCode.OK);
    }

}
