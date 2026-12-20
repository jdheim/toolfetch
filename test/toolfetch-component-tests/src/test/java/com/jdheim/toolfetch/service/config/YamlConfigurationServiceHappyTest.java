/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.config;

import static com.jdheim.toolfetch.builder.TestToolBuilder.tool;
import static com.jdheim.toolfetch.builder.TestTrustStoreBuilder.trustStore;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import com.jdheim.toolfetch.model.Configuration;
import com.jdheim.toolfetch.model.http.Http;
import com.jdheim.toolfetch.model.http.ssl.truststore.TrustStore;
import com.jdheim.toolfetch.model.tool.Tool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/// Component Tests for [YamlConfigurationService]
class YamlConfigurationServiceHappyTest {

    static final String OOC_CLASS_PATH = YamlConfigurationServiceHappyTest.class.getProtectionDomain()
            .getCodeSource()
            .getLocation()
            .getPath();

    static final String HAPPY_PATH = "config/happy";

    ConfigurationService configurationService;

    @BeforeEach
    void setUp() {
        configurationService = new YamlConfigurationService();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "toolfetch_latest-version.yaml", "toolfetch_only-mandatory-fields.yaml",
            "toolfetch_tool-destination-optional-field.yaml", "toolfetch_trustStore.yaml"
    })
    void testConfigPath(String configPath) {
        Path testConfigPath = Path.of(OOC_CLASS_PATH, HAPPY_PATH, configPath);
        Configuration configuration = Objects.requireNonNull(configurationService.parse(testConfigPath));
        assertThat(configuration.destination()).isEqualTo("/tmp");

        if (configPath.contains("_trustStore")) {
            TrustStore expectedTrustStore = trustStore().path("custom/cacerts").type("PKCS12").build();
            assertThat(configuration.trustStore()).isEqualTo(expectedTrustStore);
        }

        List<Tool> tools = configuration.tools();
        int expectedSize = configPath.contains("latest-version") ? 1 : 2;
        assertThat(tools).hasSize(expectedSize);

        assertFirstTool(configPath, tools.getFirst());
        if (!configPath.contains("latest-version")) {
            assertSecondTool(tools.get(1));
        }
    }

    @Test
    void testHttpTimeoutsWithoutSsl() {
        Path testConfigPath = Path.of(OOC_CLASS_PATH, HAPPY_PATH, "toolfetch_http-timeouts.yaml");

        Configuration configuration = Objects.requireNonNull(configurationService.parse(testConfigPath));

        assertThat(configuration.http()).isEqualTo(new Http(30, 300, null));
        assertThat(configuration.trustStore()).isNull();
    }

    private void assertFirstTool(String configPath, Tool firstTool) {
        String expectedDestination = null;
        if (configPath.contains("destination-optional-field")) {
            expectedDestination = "/tmp/test";
        }
        Tool expectedFirstTool;
        if (configPath.contains("latest-version")) {
            expectedFirstTool = tool().id("dbeaver").url("https://dbeaver.io/files/dbeaver-ce-latest-linux.gtk.x86_64.tar.gz")
                    .destination(expectedDestination).build();
        } else {
            expectedFirstTool = tool().withDefaultUrlVersion().version("0.0.3").destination(expectedDestination).build();
        }
        assertThat(firstTool).isNotNull().isEqualTo(expectedFirstTool);
    }

    private void assertSecondTool(Tool secondTool) {
        Tool expectedSecondTool = tool().id("firefox")
                .url("https://ftp.mozilla.org/pub/firefox/releases/${version}/linux-x86_64/en-US/firefox-${version}.tar.xz")
                .version("146.0.1").build();
        assertThat(secondTool).isNotNull().isEqualTo(expectedSecondTool);
    }

}
