/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.exception;

/// Thrown when the archive name sent by the server is not a plain file name, before any file is touched.
/// The message never contains the name, because the server controls it.
public class UnsafeArchiveNameException extends RuntimeException {

    public UnsafeArchiveNameException() {}

    public UnsafeArchiveNameException(Throwable cause) {
        super(null, cause);
    }

}
