/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.config.parse;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.jspecify.annotations.Nullable;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.exceptions.Mark;
import org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;

public class YamlParserService implements ParserService {

    private static final ToolFetchLogger LOGGER = ToolFetchLogger.getLogger(YamlParserService.class);

    private static final String DOUBLE_QUOTED_SCALAR_CONTEXT = "while scanning a double-quoted scalar";

    @Override
    public @Nullable Object parse(Path yamlConfigPath) {
        try (InputStream in = Files.newInputStream(yamlConfigPath)) {
            return loadFromInputStream(in);
        } catch (MarkedYamlEngineException e) {
            LOGGER.log("configuration-parser.syntax-error", syntaxErrorReason(e));
            return null;
        } catch (IOException | YamlEngineException | NumberFormatException e) {
            logException(e);
            return null;
        }
    }

    private @Nullable Object loadFromInputStream(InputStream in) {
        LoadSettings loadSettings = LoadSettings.builder().build();
        Load load = new Load(loadSettings);
        Object rawConfiguration = load.loadFromInputStream(in);
        if (rawConfiguration == null) {
            LOGGER.log("configuration-parser.empty");
            return null;
        }
        return validateConfig(rawConfiguration) ? rawConfiguration : null;
    }

    boolean validateConfig(Object rawConfiguration) {
        if (!(rawConfiguration instanceof Map)) {
            LOGGER.log("configuration-parser.not-map");
            return false;
        }
        return true;
    }

    /// The YAML library reports a value that does not fit its tag, or an escape code out of range, with an
    /// [IllegalArgumentException] in the chain. Its message can quote the value, which can contain credentials in a URL
    private void logException(Exception exception) {
        if (ExceptionUtils.indexOfType(exception, IllegalArgumentException.class) >= 0) {
            LOGGER.log("configuration-parser.syntax-error", "invalid value or escape sequence");
        } else {
            LOGGER.log(exception, "configuration-parser.exception");
        }
    }

    /// Leaves out the exception message and stack trace: they quote the source line, which can contain credentials in a URL
    private String syntaxErrorReason(MarkedYamlEngineException exception) {
        return Stream.of(describe(exception.getContext(), exception.getContextMark()),
                        describe(problem(exception), exception.getProblemMark()))
                .filter(description -> !description.isEmpty())
                .collect(Collectors.joining(": "));
    }

    /// In a double-quoted scalar, the library's problem text quotes the characters after an invalid escape code,
    /// which can be part of a password
    private @Nullable String problem(MarkedYamlEngineException exception) {
        return DOUBLE_QUOTED_SCALAR_CONTEXT.equals(exception.getContext()) ? "invalid escape sequence" : exception.getProblem();
    }

    private String describe(@Nullable String text, Optional<Mark> mark) {
        if (text == null) {
            return "";
        }
        return text + mark.map(this::position).orElse("");
    }

    private String position(Mark mark) {
        return " (line %d, column %d)".formatted(mark.getLine() + 1, mark.getColumn() + 1);
    }

}
