/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.download;

import java.nio.file.Path;
import com.jdheim.toolfetch.model.Configuration;
import com.jdheim.toolfetch.model.tool.Tool;
import com.jdheim.toolfetch.service.exception.UnsafeArchiveNameException;
import org.jspecify.annotations.Nullable;

public interface DownloadService {

    /// Downloads the archive into the tool folder. Returns `null` if the download fails.
    ///
    /// @throws UnsafeArchiveNameException if the server sends an unsafe archive name. Nothing is changed on disk then
    @Nullable Path download(Configuration configuration, Tool tool);

}
