/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.logging.appender;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.joran.spi.JoranException;
import ch.qos.logback.core.status.Status;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.step.file.WorkingDirectorySteps;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/// Component Tests for [OptionalFileAppender], configured by the logback.xml shipped with ToolFetch
class OptionalFileAppenderTest {

    private static final String LOG_FILE = "toolfetch.log";

    @TempDir
    Path tempDir;

    @RegisterExtension
    final WorkingDirectorySteps workingDirectorySteps = new WorkingDirectorySteps("null", LOG_FILE,
            LogDirectory.PROPERTY + "_IS_UNDEFINED");

    LoggerContext context;

    @BeforeEach
    void setUp() {
        context = new LoggerContext();
        context.setMDCAdapter(new LogbackMDCAdapter());
    }

    @AfterEach
    void tearDown() {
        context.stop();
        System.clearProperty(LogDirectory.PROPERTY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"logs", "a:-b", "${user.home}"})
    void testAppend_FolderNameIsTakenLiterally(String folderName) throws Exception {
        Path folder = Files.createDirectory(tempDir.resolve(folderName));
        configureLogback(folder);

        logMessage("log message");

        assertFileAppenderStarted(true);
        assertNoWarnNoErrorStatus();
        assertThat(folder.resolve(LOG_FILE)).content().contains("log message");
    }

    @Test
    void testAppend_OverwritesPreviousLog() throws Exception {
        Path logFile = Files.writeString(tempDir.resolve(LOG_FILE), "previous run");
        configureLogback(tempDir);

        logMessage("log message");

        assertThat(logFile).content().contains("log message").doesNotContain("previous run");
    }

    @Test
    void testStart_NoFolder() throws Exception {
        configureLogback();

        assertFileAppenderStarted(false);
        assertNoWarnNoErrorStatus();
        logMessage("log message");
        workingDirectorySteps.assertUnchanged();
    }

    @Test
    void testStart_InvalidPath() throws Exception {
        System.setProperty(LogDirectory.PROPERTY, "/toolfetch\0logs");

        configureLogback();

        assertFileAppenderStarted(false);
        assertNoWarnNoErrorStatus();
    }

    @Test
    void testStart_FileInPlaceOfFolder() throws Exception {
        configureLogback(Files.createFile(tempDir.resolve("logs")));

        assertFileAppenderStarted(false);
        assertNoWarnNoErrorStatus();
    }

    @Test
    void testStart_DirectoryInPlaceOfLogFile() throws Exception {
        Files.createDirectory(tempDir.resolve(LOG_FILE));

        configureLogback(tempDir);

        assertFileAppenderStarted(false);
        assertNoWarnNoErrorStatus();
    }

    private void configureLogback(Path logDirectory) throws JoranException {
        System.setProperty(LogDirectory.PROPERTY, logDirectory.toString());
        configureLogback();
    }

    private void configureLogback() throws JoranException {
        URL shippedConfiguration = Objects.requireNonNull(ToolFetchLogger.class.getResource("/logback.xml"));
        JoranConfigurator configurator = new JoranConfigurator();
        configurator.setContext(context);
        configurator.doConfigure(shippedConfiguration);
    }

    private void logMessage(String message) {
        // DEBUG events go only to the log file, not to the console
        context.getLogger(OptionalFileAppenderTest.class).debug(message);
    }

    private void assertFileAppenderStarted(boolean started) {
        Appender<ILoggingEvent> fileAppender = context.getLogger(Logger.ROOT_LOGGER_NAME).getAppender("FILE");
        assertThat(fileAppender).isNotNull();
        assertThat(fileAppender.isStarted()).isEqualTo(started);
    }

    /// Logback prints its internal status to the console if it contains a warning or an error after the configuration
    private void assertNoWarnNoErrorStatus() {
        assertThat(context.getStatusManager().getCopyOfStatusList())
                .filteredOn(status -> status.getEffectiveLevel() >= Status.WARN)
                .isEmpty();
    }

}
