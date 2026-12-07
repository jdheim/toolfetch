/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.info;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Properties;
import com.jdheim.toolfetch.command.info.ToolFetchVersionInfoProvider;
import com.jdheim.toolfetch.logging.LogLevel;
import com.jdheim.toolfetch.step.assertion.AssertionSteps;
import com.jdheim.toolfetch.step.log.TestLogListAppenderSteps;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

/// Component Tests for [ToolFetchVersionInfoProvider]
class ToolFetchVersionInfoProviderTest {

    static final String SEPARATOR_PATTERN = "^-+$";

    static final String GRAALVM_VERSION_PATTERN = "\\d{2}(\\.\\d+){1,3}";

    static final String TOOLFETCH_VERSION_PATTERN = "\\d+\\.\\d+\\.\\d+(-SNAPSHOT)?";

    static final String ISO_8601_UTC_PATTERN = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z";

    static final String GIT_REVISION_PATTERN = "[0-9a-f]{40}";

    ToolFetchVersionInfoProvider provider;

    @RegisterExtension
    final TestLogListAppenderSteps testLogListAppenderSteps = new TestLogListAppenderSteps();

    @BeforeEach
    void setUp() {
        provider = new ToolFetchVersionInfoProvider();
    }

    @AfterEach
    void tearDown() {
        ToolFetchInfo.LazyHolder.reloadTestHook("/version-info.properties");
    }

    @Test
    void testVersion() {
        String[] versionLines = provider.getVersion();
        int longestLineLength = getLongestLineLength(versionLines);
        String separator = ToolFetchVersionInfoProvider.separator(versionLines);
        assertThat(separator).matches(SEPARATOR_PATTERN).hasSize(longestLineLength);
        assertThat(versionLines).hasSize(7)
                .satisfiesExactly(row -> assertThat(row).isEqualTo(separator),
                        row -> assertThat(row).matches("ToolFetch %s by JDHeim.com".formatted(TOOLFETCH_VERSION_PATTERN)),
                        row -> assertThat(row).isEqualTo(separator),
                        row -> assertThat(row).matches("Build Time:\\s{5}" + ISO_8601_UTC_PATTERN),
                        row -> assertThat(row).matches("Build Revision:\\s(%s|unknown)".formatted(GIT_REVISION_PATTERN)),
                        row -> assertThat(row).matches("Build GraalVM:\\s{2}%s \\(.* %s.*\\)".formatted(GRAALVM_VERSION_PATTERN,
                                GRAALVM_VERSION_PATTERN)), row -> assertThat(row).isEqualTo(separator));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/version-info/version-info_no-filtering.properties", "/version-info/version-info_empty-filtering.properties",
            "/version-info/version-info_empty.properties"
    })
    void testVersion_Default(String versionInfoFilePath) {
        assertVersionWithVersionInfo(versionInfoFilePath);
        testLogListAppenderSteps.assertNoErrorNoWarn();
    }

    @Test
    void testVersion_ResourceNotFound() {
        assertVersionWithVersionInfo("/version-info/version-info_not-found.properties");
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Resource not found: \"/version-info/version-info_not-found.properties\"");
    }

    @Test
    void testVersion_FailedToLoadResource() throws IOException {
        Properties propertiesMock = mock();
        doThrow(new IOException("I/O error occurred")).when(propertiesMock).load(any(InputStream.class));
        try (MockedStatic<ToolFetchInfo.LazyHolder> lazyHolder = mockStatic(CALLS_REAL_METHODS)) {
            lazyHolder.when(ToolFetchInfo.LazyHolder::getProperties).thenReturn(propertiesMock);
            assertVersionWithVersionInfo("/version-info.properties");
            lazyHolder.verify(ToolFetchInfo.LazyHolder::getProperties, times(1));
            verify(propertiesMock).load(any(InputStream.class));
            testLogListAppenderSteps.assertAnyMatch(LogLevel.DEBUG.toString(),
                    "Cannot load resource: \"java.io.IOException: I/O error occurred\". Resource: \"/version-info.properties\"");
            testLogListAppenderSteps.assertExceptionLogged(IOException.class);
            testLogListAppenderSteps.assertNoErrorNoWarn();
        }
    }

    void assertVersionWithVersionInfo(String versionInfoFilePath) {
        ToolFetchInfo.LazyHolder.reloadTestHook(versionInfoFilePath);
        String[] versionLines = provider.getVersion();
        int longestLineLength = getLongestLineLength(versionLines);
        String separator = ToolFetchVersionInfoProvider.separator(versionLines);
        assertThat(separator).matches(SEPARATOR_PATTERN).hasSize(longestLineLength);
        assertThat(versionLines).hasSize(7)
                .satisfiesExactly(row -> assertThat(row).isEqualTo(separator),
                        row -> assertThat(row).matches("ToolFetch X.X.X-DEV by JDHeim.com"),
                        row -> assertThat(row).isEqualTo(separator), row -> assertThat(row).matches("Build Time:\\s{5}unknown"),
                        row -> assertThat(row).matches("Build Revision:\\sunknown"),
                        row -> assertThat(row).matches("Build GraalVM:\\s{2}unknown"), row -> assertThat(row).isEqualTo(separator));
    }

    private int getLongestLineLength(String[] versionLines) {
        int longestLineLength = Arrays.stream(versionLines)
                .filter(StringUtils::isNotBlank)
                .mapToInt(String::length)
                .max()
                .orElse(0);
        assertThat(longestLineLength).isGreaterThan(0);
        return longestLineLength;
    }

    @Test
    void testLazyHolderNotInstantiable() {
        AssertionSteps.assertNotInstantiable(ToolFetchInfo.LazyHolder.class);
    }

}
