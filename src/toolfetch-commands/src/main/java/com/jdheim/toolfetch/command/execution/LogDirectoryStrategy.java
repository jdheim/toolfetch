/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.command.execution;

import java.nio.file.Path;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.logging.appender.LogDirectory;
import org.apache.commons.lang3.SystemUtils;
import picocli.CommandLine;

/// Selects the directory of the log file. Must run before any strategy that initializes Logback.
public class LogDirectoryStrategy implements CommandLine.IExecutionStrategy {

    private static final String LOG_DIR_OPTION_NAME = "--log-dir";

    @Override
    public int execute(CommandLine.ParseResult parseResult) throws CommandLine.ExecutionException,
            CommandLine.ParameterException {
        CommandLine.ParseResult subcommand = parseResult.subcommands().getLast();
        Path directory = subcommand.matchedOptionValue(LOG_DIR_OPTION_NAME, null);
        if (directory == null) {
            useHome();
        } else {
            use(directory, subcommand.commandSpec().commandLine());
        }
        return CommandLine.ExitCode.OK;
    }

    private void useHome() {
        try {
            LogDirectory.useHome(SystemUtils.USER_HOME);
        } catch (IllegalArgumentException e) {
            ToolFetchLogger.getLogger(LogDirectoryStrategy.class).log("log-dir.home-unusable", e.getMessage());
        }
    }

    private void use(Path directory, CommandLine commandLine) {
        if (directory.toString().isEmpty()) {
            throw new CommandLine.ParameterException(commandLine, ToolFetchLogger.message("exception.log-dir.missing"));
        }
        try {
            LogDirectory.use(directory);
        } catch (IllegalArgumentException e) {
            throw new CommandLine.ParameterException(commandLine, e.getMessage(), e);
        }
    }

}
