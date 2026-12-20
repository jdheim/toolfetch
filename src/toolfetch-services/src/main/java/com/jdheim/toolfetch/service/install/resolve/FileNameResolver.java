/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.resolve;

import java.io.InputStream;
import java.net.http.HttpResponse;
import com.jdheim.toolfetch.service.exception.UnsafeArchiveNameException;

public interface FileNameResolver {

    /// Returns the archive name sent by the server, or an empty string if there is none.
    ///
    /// @throws UnsafeArchiveNameException if the name is not a plain file name
    String resolve(HttpResponse<InputStream> httpResponse);

}
