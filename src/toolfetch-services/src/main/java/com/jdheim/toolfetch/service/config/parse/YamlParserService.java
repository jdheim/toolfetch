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
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import org.jspecify.annotations.Nullable;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;

public class YamlParserService implements ParserService {

    private static final ToolFetchLogger LOGGER = ToolFetchLogger.getLogger(YamlParserService.class);

    @Override
    public @Nullable Object parse(Path yamlConfigPath) {
        try (InputStream in = Files.newInputStream(yamlConfigPath)) {
            return loadFromInputStream(in);
        } catch (IOException | YamlEngineException e) {
            LOGGER.log(e, "configuration-parser.exception");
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

}
