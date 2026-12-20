/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.logging;

import java.util.Locale;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.slf4j.helpers.MessageFormatter;

record LogMessage(LogLevel level, String message) {

    private static final char COMMA_CHAR = ',';

    private static final String PLACEHOLDER = "{}";

    /// Validates only the template: argument text comes from outside, so it can contain anything, including placeholders.
    static LogMessage parse(String template, @Nullable Object... args) {
        int delimiterIndex = requireDelimiterIndex(template);
        String messageTemplate = template.substring(delimiterIndex + 1).trim();
        validateNotEmpty(messageTemplate, template);
        validateArguments(template, args);
        String rawLevel = template.substring(0, delimiterIndex).trim();
        LogLevel level = parseLevel(rawLevel, template);
        return new LogMessage(level, format(messageTemplate, args));
    }

    private static int requireDelimiterIndex(String template) {
        int delimiterIndex = template.indexOf(COMMA_CHAR);
        if (delimiterIndex <= 0) {
            throw new IllegalArgumentException(ToolFetchLogger.message("exception.log-message.invalid-format", template));
        }
        return delimiterIndex;
    }

    private static void validateNotEmpty(String messageTemplate, String template) {
        if (messageTemplate.isEmpty()) {
            throw new IllegalArgumentException(ToolFetchLogger.message("exception.log-message.empty", template));
        }
    }

    private static void validateArguments(String template, @Nullable Object... args) {
        if (StringUtils.countMatches(template, PLACEHOLDER) > args.length) {
            throw new IllegalArgumentException(
                    ToolFetchLogger.message("exception.log-message.missing-argument", format(template, args)));
        }
    }

    private static LogLevel parseLevel(String rawLevel, String template) {
        LogLevel level;
        try {
            level = LogLevel.valueOf(rawLevel.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    ToolFetchLogger.message("exception.log-message.unsupported-level", rawLevel, template), e);
        }
        return level;
    }

    private static String format(String template, @Nullable Object... args) {
        return MessageFormatter.arrayFormat(template, args).getMessage();
    }

}
