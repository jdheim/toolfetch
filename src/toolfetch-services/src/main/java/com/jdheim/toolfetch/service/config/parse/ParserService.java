/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.config.parse;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

public interface ParserService {

    @Nullable Object parse(Path configPath);

}
