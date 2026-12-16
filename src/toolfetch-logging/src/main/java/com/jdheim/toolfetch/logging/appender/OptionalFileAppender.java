/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.logging.appender;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import ch.qos.logback.core.FileAppender;

/// Writes the log file to the directory selected by [LogDirectory], or stays inactive if there is none or it has become unusable.
///
/// The reason is reported only as an INFO status, because Logback prints its internal status to the console
/// when it contains a warning or an error.
public final class OptionalFileAppender<E> extends FileAppender<E> {

    @Override
    public void start() {
        String directory = System.getProperty(LogDirectory.PROPERTY);
        if (directory == null) {
            addInfo("No log directory selected. Continuing without a log file");
            return;
        }
        try {
            setFile(LogDirectory.ensureWritableLogFile(Path.of(directory)).toString());
        } catch (IOException | InvalidPathException e) {
            addInfo("Cannot write the log file. Continuing without it", e);
            return;
        }
        super.start();
    }

}
