/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.command;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import picocli.CommandLine;

/// Component Tests for [ToolFetch]
class ToolFetchTest {

    @Test
    void testExecute_Version() {
        testExecute("--version", CommandLine.ExitCode.OK);
    }

    @Test
    void testExecute_UnknownOption() {
        testExecute("--unknown", CommandLine.ExitCode.USAGE);
    }

    private void testExecute(String option, int expectedExitCode) {
        int exitCode = ToolFetch.execute(new String[]{option});

        assertThat(exitCode).isEqualTo(expectedExitCode);
    }

}
