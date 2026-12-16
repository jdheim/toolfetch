/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.config;

import java.nio.file.Path;
import com.jdheim.toolfetch.model.Configuration;
import com.jdheim.toolfetch.service.config.parse.ParserService;
import com.jdheim.toolfetch.service.config.parse.YamlParserService;
import com.jdheim.toolfetch.service.config.validation.JsonSchemaValidationService;
import com.jdheim.toolfetch.service.config.validation.ValidationService;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.ObjectMapper;

public class YamlConfigurationService implements ConfigurationService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ParserService parserService;

    private final ValidationService validationService;

    public YamlConfigurationService() {
        parserService = new YamlParserService();
        validationService = new JsonSchemaValidationService();
    }

    @Override
    public @Nullable Configuration parse(Path configPath) {
        Object rawConfiguration = parserService.parse(configPath);
        if (rawConfiguration == null || !validationService.validateJsonSchema(rawConfiguration)) {
            return null;
        }
        return MAPPER.convertValue(rawConfiguration, Configuration.class);
    }

}
