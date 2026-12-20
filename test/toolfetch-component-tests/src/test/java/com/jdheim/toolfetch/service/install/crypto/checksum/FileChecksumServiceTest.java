/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.crypto.checksum;

import static com.jdheim.toolfetch.builder.TestChecksumsBuilder.checksums;
import static com.jdheim.toolfetch.builder.TestToolBuilder.tool;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import com.jdheim.toolfetch.logging.LogLevel;
import com.jdheim.toolfetch.model.tool.Tool;
import com.jdheim.toolfetch.model.tool.checksums.Checksums;
import com.jdheim.toolfetch.step.log.TestLogListAppenderSteps;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

/// Component Tests for [FileChecksumService]
class FileChecksumServiceTest {

    @TempDir
    Path tempDir;

    FileChecksumService checksumService;

    @RegisterExtension
    final TestLogListAppenderSteps testLogListAppenderSteps = new TestLogListAppenderSteps();

    @BeforeEach
    void setUp() {
        checksumService = new FileChecksumService();
    }

    @Test
    void testVerifyLogsExceptionAtDebugLevel() {
        Tool tool = tool().id("test").url("https://example.com/tool").checksums(checksums().sha256("abc")).build();
        Path missingFile = tempDir.resolve("missing");

        assertThat(checksumService.verify(tool, missingFile)).isFalse();

        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Checksum verification failed: \"java.io.UncheckedIOException: java.nio.file.NoSuchFileException: %s\"".formatted(missingFile));
        testLogListAppenderSteps.assertExceptionLogged(UncheckedIOException.class);
    }

    @Test
    void testVerify_EmptyChecksums() {
        testVerify_MissingChecksums(checksums().build());
    }

    @Test
    void testVerify_ChecksumsWithoutValues() {
        Checksums checksums = mock();
        when(checksums.values()).thenReturn(null);

        testVerify_MissingChecksums(checksums);
    }

    private void testVerify_MissingChecksums(Checksums checksums) {
        Tool tool = new Tool("test", "https://example.com/tool", null, null, checksums);

        assertThat(checksumService.verify(tool, tempDir.resolve("missing"))).isTrue();

        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "No checksums specified. Skipping checksum verification");
    }

}
