/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.config;

import java.nio.file.Path;
import com.jdheim.toolfetch.model.Configuration;
import org.jspecify.annotations.Nullable;

public interface ConfigurationService {

    @Nullable Configuration parse(Path configPath);

}
