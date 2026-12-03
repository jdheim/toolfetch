/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract;

import com.jdheim.toolfetch.step.assertion.AssertionSteps;
import org.junit.jupiter.api.Test;

/// Component Tests for [ArchiveStreamExtractor]
class ArchiveStreamExtractorTest {

    @Test
    void testNotInstantiable() {
        AssertionSteps.assertNotInstantiable(ArchiveStreamExtractor.class);
    }

}
