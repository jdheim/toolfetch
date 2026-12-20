/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.model.tool.checksums;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;

/// Component Tests for [Checksums]
class ChecksumsTest {

    @ParameterizedTest
    @NullAndEmptySource
    void testNoChecksums(Map<String, String> rawValues) {
        Checksums checksums = new Checksums(rawValues);

        assertThat(checksums.values()).isEmpty();
        assertThat(checksums.rawValues()).isEmpty();
    }

    @Test
    void testUnknownAlgorithm() {
        Map<String, String> rawValues = Map.of("md5", "abc");

        assertThatIllegalArgumentException().isThrownBy(() -> new Checksums(rawValues))
                .withMessage("Unknown checksum algorithm: md5");
    }

}
