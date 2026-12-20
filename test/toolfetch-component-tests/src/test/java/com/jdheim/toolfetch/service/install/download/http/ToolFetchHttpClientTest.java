/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.download.http;

import static com.jdheim.toolfetch.builder.TestConfigurationBuilder.configuration;
import static com.jdheim.toolfetch.builder.TestHttpBuilder.http;
import static com.jdheim.toolfetch.builder.TestTrustStoreBuilder.trustStore;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mockStatic;

import java.io.IOException;
import java.io.OutputStream;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import javax.net.ssl.SSLContext;
import com.jdheim.toolfetch.builder.TestTrustStoreBuilder;
import com.jdheim.toolfetch.logging.LogLevel;
import com.jdheim.toolfetch.model.Configuration;
import com.jdheim.toolfetch.service.info.JavaHome;
import com.jdheim.toolfetch.step.log.TestLogListAppenderSteps;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

/// Component Tests for [ToolFetchHttpClient]
class ToolFetchHttpClientTest {

    @TempDir
    Path tempDir;

    @RegisterExtension
    final TestLogListAppenderSteps testLogListAppenderSteps = new TestLogListAppenderSteps();

    @BeforeEach
    void setUp() {
        ToolFetchHttpClient.reset();
    }

    @AfterEach
    void tearDown() {
        ToolFetchHttpClient.reset();
    }

    @Test
    void testHttpClient_FromJavaHome() throws GeneralSecurityException, IOException {
        Path javaHomePath = tempDir.resolve("jdk");
        Path javaCacerts = createCacerts(javaHomePath.resolve("lib", "security", "cacerts"));
        Configuration configuration = configuration().build();
        try (MockedStatic<JavaHome> javaHome = mockStatic()) {
            javaHome.when(JavaHome::get).thenReturn(javaHomePath);
            testHttpClient(configuration);
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Using TrustStore from %s".formatted(javaCacerts));
        }
    }

    @Test
    void testHttpClient_FromJdk8JavaHome() throws GeneralSecurityException, IOException {
        Path javaHomePath = tempDir.resolve("jdk");
        Path jdk8Cacerts = createCacerts(javaHomePath.resolve("jre", "lib", "security", "cacerts"));
        Configuration configuration = configuration().build();
        try (MockedStatic<JavaHome> javaHome = mockStatic()) {
            javaHome.when(JavaHome::get).thenReturn(javaHomePath);
            testHttpClient(configuration);
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Using TrustStore from %s".formatted(jdk8Cacerts));
        }
    }

    @Test
    void testHttpClient_FromConfiguration() throws GeneralSecurityException, IOException {
        Path cacerts = createCacerts(tempDir.resolve("custom", "cacerts"));
        testHttpClient_FromConfiguration(trustStore().path(cacerts.toString()), cacerts);
    }

    @Test
    void testHttpClient_FromConfigurationWithType() throws GeneralSecurityException, IOException {
        Path cacerts = createCacerts(tempDir.resolve("custom", "cacerts"));
        testHttpClient_FromConfiguration(trustStore().path(cacerts.toString()).type("PKCS12"), cacerts);
    }

    private void testHttpClient_FromConfiguration(TestTrustStoreBuilder trustStore, Path cacerts) {
        Configuration configuration = configuration().http(http().trustStore(trustStore)).build();
        try (MockedStatic<JavaHome> javaHome = mockStatic()) {
            testHttpClient(configuration);
            javaHome.verifyNoInteractions();
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Using TrustStore from %s".formatted(cacerts));
        }
    }

    @Test
    void testHttpClient_WithoutJavaHome() {
        Configuration configuration = configuration().build();
        try (MockedStatic<JavaHome> javaHome = mockStatic()) {
            javaHome.when(JavaHome::get).thenReturn(null);
            testHttpClient(configuration, "Default");
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Using bundled default TrustStore");
        }
    }

    @Test
    void testHttpClient_JavaHomeWithoutCacerts() {
        Configuration configuration = configuration().build();
        try (MockedStatic<JavaHome> javaHome = mockStatic()) {
            javaHome.when(JavaHome::get).thenReturn(tempDir);
            testHttpClient(configuration, "Default");
            testLogListAppenderSteps.assertAnyMatch(LogLevel.DEBUG.toString(),
                    "%s does not exist. Falling back to the bundled default TrustStore".formatted(
                            tempDir.resolve("lib", "security", "cacerts")));
            testLogListAppenderSteps.assertNoErrorNoWarn();
        }
    }

    @Test
    void testHttpClient_InvalidCustomTrustStore() {
        Configuration configuration = configuration().http(http().trustStore(trustStore().path(tempDir.resolve("missing").toString())))
                .build();
        try (MockedStatic<JavaHome> javaHome = mockStatic()) {
            javaHome.when(JavaHome::get).thenReturn(null);
            testHttpClient(configuration, "Default");
            testLogListAppenderSteps.assertAnyMatch(LogLevel.DEBUG.toString(), (
                    "Cannot initialize TLS: \"java.lang.IllegalArgumentException: File does not exist or it does not refer to a normal file: %s\". TrustStore: \"%s\". "
                            + "Falling back to the next available TrustStore").formatted(tempDir.resolve("missing"),
                    tempDir.resolve("missing")));
            testLogListAppenderSteps.assertExceptionLogged(IllegalArgumentException.class);
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Using bundled default TrustStore");
            testLogListAppenderSteps.assertNoErrorNoWarn();
        }
    }

    @Test
    void testHttpClient_CustomTrustStoreWithIncorrectPassword() throws GeneralSecurityException, IOException {
        Path cacerts = createCacerts(tempDir.resolve("custom", "cacerts"));
        Configuration configuration = configuration().http(
                http().trustStore(trustStore().path(cacerts.toString()).type("PKCS12"))).build();
        try (MockedStatic<ToolFetchHttpClient> toolfetchHttpClient = mockStatic(Mockito.CALLS_REAL_METHODS);
             MockedStatic<JavaHome> javaHome = mockStatic()) {
            toolfetchHttpClient.when(() -> ToolFetchHttpClient.trustStorePasswordOrDefault(any(), nullable(char[].class)))
                    .thenReturn("incorrect".toCharArray());
            javaHome.when(JavaHome::get).thenReturn(null);

            testHttpClient(configuration, "Default");

            testLogListAppenderSteps.assertAnyMatch(LogLevel.DEBUG.toString(), (
                    "Cannot initialize TLS: \"java.io.IOException: Integrity check failed: java.security.UnrecoverableKeyException: Failed PKCS12 integrity checking\". "
                            + "TrustStore: \"%s\". Falling back to the next available TrustStore").formatted(cacerts));
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Using bundled default TrustStore");
            testLogListAppenderSteps.assertNoErrorNoWarn();
        }
    }

    @Test
    void testHttpClient_CustomTrustStoreWithUnknownType() throws GeneralSecurityException, IOException {
        Path cacerts = createCacerts(tempDir.resolve("custom", "cacerts"));
        Configuration configuration = configuration().http(
                http().trustStore(trustStore().path(cacerts.toString()).type("unknown"))).build();
        try (MockedStatic<JavaHome> javaHome = mockStatic()) {
            javaHome.when(JavaHome::get).thenReturn(null);

            testHttpClient(configuration, "Default");

            testLogListAppenderSteps.assertAnyMatch(LogLevel.DEBUG.toString(), (
                    "Cannot initialize TLS: \"java.security.KeyStoreException: unknown not found\". "
                            + "TrustStore: \"%s\". Falling back to the next available TrustStore").formatted(cacerts));
            testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Using bundled default TrustStore");
            testLogListAppenderSteps.assertNoErrorNoWarn();
        }
    }

    private void testHttpClient(Configuration configuration) {
        testHttpClient(configuration, "TLS");
    }

    private void testHttpClient(Configuration configuration, String protocol) {
        HttpClient httpClient = ToolFetchHttpClient.getInstance(configuration);
        assertThat(httpClient).isNotNull();
        assertThat(httpClient.version()).isEqualTo(HttpClient.Version.HTTP_2);
        assertThat(httpClient.followRedirects()).isEqualTo(HttpClient.Redirect.NORMAL);
        SSLContext sslContext = httpClient.sslContext();
        assertThat(sslContext).isNotNull();
        assertThat(sslContext.getProtocol()).isEqualTo(protocol);
    }

    private Path createCacerts(Path cacerts) throws GeneralSecurityException, IOException {
        Files.createDirectories(Objects.requireNonNull(cacerts.getParent()));
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, javaCacertsDefaultPassword());
        try (OutputStream outputStream = Files.newOutputStream(cacerts)) {
            keyStore.store(outputStream, javaCacertsDefaultPassword());
        }
        return cacerts;
    }

    private char[] javaCacertsDefaultPassword() {
        return "changeit".toCharArray();
    }

    @Test
    void testHttpClient_DefaultConnectTimeout() {
        Configuration configuration = configuration().build();
        testHttpClient_ConnectTimeout(configuration, 10);
    }

    @Test
    void testHttpClient_CustomConnectTimeout() {
        Configuration configuration = configuration().http(http().connectTimeout(30)).build();
        testHttpClient_ConnectTimeout(configuration, 30);
    }

    private void testHttpClient_ConnectTimeout(Configuration configuration, int expectedConnectTimeout) {
        HttpClient httpClient = ToolFetchHttpClient.getInstance(configuration);
        assertThat(httpClient).isNotNull();
        assertThat(httpClient.connectTimeout()).hasValue(Duration.ofSeconds(expectedConnectTimeout));
    }

    @Test
    void testHttpClient_FromJavaHome_SingletonThreadSafety() {
        Configuration configuration = configuration().build();
        testHttpClient_SingletonThreadSafety(configuration);
    }

    @Test
    void testHttpClient_FromConfiguration_SingletonThreadSafety() throws GeneralSecurityException, IOException {
        Path cacerts = createCacerts(tempDir.resolve("custom", "cacerts"));
        Configuration configuration = configuration().http(http().trustStore(trustStore().path(cacerts.toString()))).build();
        testHttpClient_SingletonThreadSafety(configuration);
    }

    private void testHttpClient_SingletonThreadSafety(Configuration configuration) {
        List<Object> instances = Collections.synchronizedList(new ArrayList<>());

        IntStream.range(0, 100).parallel().forEach(i -> instances.add(ToolFetchHttpClient.getInstance(configuration)));

        assertThat(new HashSet<>(instances)).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"test123,", ",test456", "test123,test456", ","})
    void testTrustStorePassword(String customPassword, String defaultPassword) {
        char[] password = ToolFetchHttpClient.trustStorePasswordOrDefault(() -> customPassword,
                defaultPassword != null ? defaultPassword.toCharArray() : null);
        if (customPassword == null && defaultPassword == null) {
            assertThat(password).isNull();
        } else {
            assertThat(password).isEqualTo(StringUtils.firstNonBlank(customPassword, defaultPassword).toCharArray());
        }
    }

}
