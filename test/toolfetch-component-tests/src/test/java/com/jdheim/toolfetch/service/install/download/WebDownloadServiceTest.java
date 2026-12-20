/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.download;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.jdheim.toolfetch.builder.TestConfigurationBuilder.configuration;
import static com.jdheim.toolfetch.builder.TestHttpBuilder.http;
import static com.jdheim.toolfetch.builder.TestToolBuilder.tool;
import static com.jdheim.toolfetch.builder.TestTrustStoreBuilder.trustStore;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.addZipEntryFile;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.createZip;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentCaptor.captor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ProtocolException;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.net.ssl.SSLException;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import com.github.tomakehurst.wiremock.common.ContentTypes;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.jdheim.toolfetch.builder.TestHttpBuilder;
import com.jdheim.toolfetch.logging.LogLevel;
import com.jdheim.toolfetch.logging.LogMarker;
import com.jdheim.toolfetch.model.Configuration;
import com.jdheim.toolfetch.model.http.ssl.truststore.TrustStore;
import com.jdheim.toolfetch.model.tool.Tool;
import com.jdheim.toolfetch.service.exception.UnsafeArchiveNameException;
import com.jdheim.toolfetch.service.install.download.http.ToolFetchHttpClient;
import com.jdheim.toolfetch.step.file.FileSteps;
import com.jdheim.toolfetch.step.log.TestLogListAppenderSteps;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

/// Component Tests for [WebDownloadService]
@WireMockTest
class WebDownloadServiceTest {

    private static final String CONTENT_DISPOSITION_HEADER = "Content-Disposition";

    private static final String FAKE_SECRET = "fake-secret";

    private static final String URL_WITH_FAKE_SECRET = "https://user:fake-secret@example.com/toolfetch.zip?token=fake-secret";

    WebDownloadService webDownloadService;

    @RegisterExtension
    final TestLogListAppenderSteps testLogListAppenderSteps = new TestLogListAppenderSteps();

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        webDownloadService = new WebDownloadService();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/download/toolfetch.zip", "/download/v${version}/toolfetch.zip"})
    void testDownload(String mockUrl, WireMockRuntimeInfo wmRuntimeInfo) {
        String version = mockUrl.contains("${version}") ? "1.0.0" : null;
        Configuration configuration = buildConfiguration("http", mockUrl, version, wmRuntimeInfo.getHttpPort());
        Tool tool = configuration.tools().getFirst();
        String expectedUrl = tool.url();
        if (mockUrl.contains("${version}")) {
            String toolVersion = tool.version();
            assertThat(toolVersion).isNotNull();
            mockUrl = mockUrl.replace("${version}", toolVersion);
            expectedUrl = expectedUrl.replace("${version}", toolVersion);
        }
        stubWireMockToServeZip(mockUrl);

        Path path = webDownloadService.download(configuration, tool);

        assertThat(getAllServeEvents()).hasSize(1);
        verify(1, getRequestedFor(urlEqualTo(mockUrl)));
        Path parentPath = tempDir.resolve(tool.id());
        assertThat(path).isEqualTo(parentPath.resolve("toolfetch.zip")).isRegularFile();
        testLogListAppenderSteps.assertAnyMatch(LogMarker.STEP.toString(), "=== Installing " + tool.id() + " ===");
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Creating " + parentPath);
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                "Downloading %s to %s".formatted(expectedUrl, parentPath));
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(), "Download completed in ");
    }

    @Test
    void testDownload_ForbiddenScheme(WireMockRuntimeInfo wmRuntimeInfo) {
        String mockUrl = "/download/toolfetch.zip";
        Configuration configuration = buildConfiguration("ftp", mockUrl, wmRuntimeInfo.getHttpPort());
        Tool tool = configuration.tools().getFirst();
        stubWireMockToServeZip(mockUrl);

        Path path = webDownloadService.download(configuration, tool);

        assertThat(getAllServeEvents()).isEmpty();
        assertThat(path).isNull();
        assertThat(tempDir.resolve(tool.id())).doesNotExist();
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(), "Unsupported URL scheme. Use http or https");
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(), "Cannot determine the download URL. Skipping tool: " + tool.id());
    }

    @Test
    void testDownload_MissingVersion(WireMockRuntimeInfo wmRuntimeInfo) {
        String mockUrl = "/download/v${version}/toolfetch.zip";
        Configuration configuration = buildConfiguration("http", mockUrl, wmRuntimeInfo.getHttpPort());
        Tool tool = configuration.tools().getFirst();
        mockUrl = mockUrl.replace("${version}", "1.0.0");
        stubWireMockToServeZip(mockUrl);

        Path path = webDownloadService.download(configuration, tool);

        assertThat(getAllServeEvents()).isEmpty();
        assertThat(path).isNull();
        assertThat(tempDir.resolve(tool.id())).doesNotExist();
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(), "Tool URL contains ${version}, but no version is configured. Set the version for this tool");
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(), "Cannot determine the download URL. Skipping tool: " + tool.id());
    }

    @Test
    void testDownload_InvalidUrl(WireMockRuntimeInfo wmRuntimeInfo) {
        Configuration configuration = buildConfiguration("http", "/download/tool%zz.zip", wmRuntimeInfo.getHttpPort());
        Tool tool = configuration.tools().getFirst();

        Path path = webDownloadService.download(configuration, tool);

        assertThat(getAllServeEvents()).isEmpty();
        assertThat(path).isNull();
        assertThat(tempDir.resolve(tool.id())).doesNotExist();
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(), "Cannot determine the download URL. Skipping tool: " + tool.id());
    }

    @Test
    void testDownload_Non200Response(WireMockRuntimeInfo wmRuntimeInfo) {
        String mockUrl = "/download/toolfetch.zip";
        Configuration configuration = buildConfiguration("http", mockUrl, wmRuntimeInfo.getHttpPort());
        Tool tool = configuration.tools().getFirst();
        stubWireMockToServe404Response(mockUrl);

        Path path = webDownloadService.download(configuration, tool);

        assertThat(getAllServeEvents()).hasSize(1);
        verify(1, getRequestedFor(urlEqualTo(mockUrl)));
        assertThat(path).isNull();
        assertThat(tempDir.resolve(tool.id())).doesNotExist();
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Download failed: server returned HTTP 404 response. Skipping tool: " + tool.id());
    }

    @Test
    void testDownload_UnknownArchiveName(WireMockRuntimeInfo wmRuntimeInfo) {
        String mockUrl = "/download/";
        Configuration configuration = buildConfiguration("http", mockUrl, wmRuntimeInfo.getHttpPort());
        Tool tool = configuration.tools().getFirst();
        stubWireMockToServeZip(mockUrl, "attachment");

        Path path = webDownloadService.download(configuration, tool);

        assertThat(getAllServeEvents()).hasSize(1);
        verify(1, getRequestedFor(urlEqualTo(mockUrl)));
        assertThat(path).isNull();
        assertThat(tempDir.resolve(tool.id())).doesNotExist();
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Cannot determine the archive name. Skipping tool: " + tool.id());
    }

    @Test
    void testDownload_InvalidPercentEncodingInArchiveName(WireMockRuntimeInfo wmRuntimeInfo) {
        String mockUrl = "/download/toolfetch.zip";
        Configuration configuration = buildConfiguration("http", mockUrl, wmRuntimeInfo.getHttpPort());
        Tool tool = configuration.tools().getFirst();
        stubWireMockToServeZip(mockUrl, "attachment; filename=tool%zz.zip");

        Path path = webDownloadService.download(configuration, tool);

        assertThat(getAllServeEvents()).hasSize(1);
        verify(1, getRequestedFor(urlEqualTo(mockUrl)));
        assertThat(path).isEqualTo(tempDir.resolve(tool.id()).resolve("tool%zz.zip")).isRegularFile();
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Content-Disposition header contains invalid percent-encoding. Using the file name without decoding it");
    }

    @ParameterizedTest
    @ValueSource(strings = {"tool{}.zip", "tool{}%zz.zip"})
    void testDownload_PlaceholderInArchiveName(String archiveName, WireMockRuntimeInfo wmRuntimeInfo) {
        String mockUrl = "/download/toolfetch.zip";
        Configuration configuration = buildConfiguration("http", mockUrl, wmRuntimeInfo.getHttpPort());
        Tool tool = configuration.tools().getFirst();
        stubWireMockToServeZip(mockUrl, "attachment; filename=" + archiveName);

        Path path = webDownloadService.download(configuration, tool);

        assertThat(getAllServeEvents()).hasSize(1);
        verify(1, getRequestedFor(urlEqualTo(mockUrl)));
        Path archivePath = tempDir.resolve(tool.id()).resolve(archiveName);
        assertThat(path).isEqualTo(archivePath).isRegularFile();
        testLogListAppenderSteps.assertAnyMatch(LogLevel.INFO.toString(),
                "Downloading %s to %s".formatted(tool.url(), archivePath));
    }

    /// WireMock answers a path with %2F with HTTP 400, so the JDK server serves this redirect
    @Test
    void testDownload_UnsafeArchiveNameAfterRedirect() throws IOException {
        String redirectUrl = "/mirror/..%2F..%2Foutside.zip";
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/download", exchange -> {
            exchange.getResponseHeaders().add("Location", redirectUrl);
            respond(exchange, 302);
        });
        server.createContext("/mirror", exchange -> respond(exchange, 200));
        server.start();
        try {
            Configuration configuration = configuration().destination(tempDir.resolve("tools").toString())
                    .addTool(tool().url("http://localhost:%d/download/toolfetch.zip".formatted(server.getAddress().getPort())))
                    .build();
            Tool tool = configuration.tools().getFirst();

            assertThatThrownBy(() -> webDownloadService.download(configuration, tool)).isInstanceOf(
                    UnsafeArchiveNameException.class);
        } finally {
            server.stop(0);
        }

        assertThat(tempDir).isEmptyDirectory();
    }

    /// The JDK server sends each header character as one byte, so the name travels as raw UTF-8. The archive path is stubbed
    /// because a non-ASCII path is invalid on a JVM with an ASCII path encoding
    @Test
    void testDownload_RawUtf8ArchiveName() throws IOException {
        String archiveName = "工具.zip";
        String rawUtf8ArchiveName = new String(archiveName.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/download", exchange -> {
            exchange.getResponseHeaders()
                    .add(CONTENT_DISPOSITION_HEADER, "attachment; filename=\"%s\"".formatted(rawUtf8ArchiveName));
            respond(exchange, 200);
        });
        server.start();
        try {
            Configuration configuration = buildConfiguration("http", "/download/toolfetch.zip", server.getAddress().getPort());
            Tool tool = configuration.tools().getFirst();
            Path destinationPath = tempDir.resolve(tool.id());
            Path archivePath = destinationPath.resolve("resolved.zip");
            webDownloadService = spy(webDownloadService);
            doReturn(archivePath).when(webDownloadService).resolveArchivePath(destinationPath, archiveName);

            Path path = webDownloadService.download(configuration, tool);

            assertThat(path).isEqualTo(archivePath).isRegularFile();
        } finally {
            server.stop(0);
        }
    }

    private void respond(HttpExchange exchange, int statusCode) throws IOException {
        try (exchange) {
            exchange.sendResponseHeaders(statusCode, -1);
        }
    }

    /// CESU-8 can encode a lone surrogate. It is not a control character, but no path can contain it
    @Test
    void testDownload_ArchiveNameIsNotValidPath(WireMockRuntimeInfo wmRuntimeInfo) throws IOException {
        String mockUrl = "/download/toolfetch.zip";
        Configuration configuration = buildConfiguration("http", mockUrl, wmRuntimeInfo.getHttpPort());
        Tool tool = configuration.tools().getFirst();
        stubWireMockToServeZip(mockUrl, "attachment; filename*=CESU-8''%ED%A0%80.zip");
        Files.writeString(Files.createDirectory(tempDir.resolve(tool.id())).resolve("tool.txt"), "installed");
        Files.writeString(Files.createDirectory(tempDir.resolve(tool.id() + ".bak")).resolve("tool.txt"), "backup");
        Map<String, String> initialTree = FileSteps.readTree(tempDir);

        assertThatThrownBy(() -> webDownloadService.download(configuration, tool)).isInstanceOf(UnsafeArchiveNameException.class);

        assertThat(FileSteps.readTree(tempDir)).isEqualTo(initialTree);
    }

    @ParameterizedTest
    @ValueSource(strings = {"../x.zip", "/abs.zip", "a/b", "a/../../x.zip", ".", "..", ""})
    void testResolveArchivePath_RejectsPathOutsideDestination(String archiveName) {
        Path destinationPath = tempDir.resolve("toolfetch");

        assertThatThrownBy(() -> webDownloadService.resolveArchivePath(destinationPath, archiveName)).isInstanceOf(
                UnsafeArchiveNameException.class);
    }

    @Test
    void testResolveArchivePath_RejectsInvalidPath() {
        assertThatThrownBy(() -> webDownloadService.resolveArchivePath(tempDir, "\uD800")).isInstanceOf(
                UnsafeArchiveNameException.class).hasCauseInstanceOf(InvalidPathException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"toolfetch.zip", "a..b.zip", "..tool.zip", "tool fetch+{}.zip"})
    void testResolveArchivePath_AcceptsPlainName(String archiveName) {
        Path parentTraversal = tempDir.resolve("other", "..", "toolfetch");

        for (Path destinationPath : List.of(tempDir.resolve("toolfetch"), parentTraversal, Path.of("toolfetch"), Path.of(""),
                Path.of("..", "toolfetch"))) {
            Path archivePath = webDownloadService.resolveArchivePath(destinationPath, archiveName);

            assertThat(archivePath).isEqualTo(destinationPath.resolve(archiveName));
        }
        assertThat(tempDir).isEmptyDirectory();
    }

    @Test
    void testDownload_IOException(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        String mockUrl = "/download/toolfetch.zip";
        Configuration configuration = buildConfiguration("http", mockUrl, wmRuntimeInfo.getHttpPort());
        Tool tool = configuration.tools().getFirst();
        stubWireMockToServeZip(mockUrl);
        webDownloadService = spy(webDownloadService);
        doThrow(new IOException("I/O error occurred")).when(webDownloadService).createDirectories(tempDir.resolve(tool.id()));

        Path path = webDownloadService.download(configuration, tool);

        assertThat(getAllServeEvents()).hasSize(1);
        verify(1, getRequestedFor(urlEqualTo(mockUrl)));
        assertThat(path).isNull();
        assertThat(tempDir.resolve(tool.id())).doesNotExist();
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Download failed: \"java.io.IOException: I/O error occurred\". Skipping tool: " + tool.id());
        testLogListAppenderSteps.assertExceptionLogged(IOException.class);
    }

    @Test
    void testDownload_IOExceptionFromResponseBody() throws Exception {
        Configuration configuration = buildConfiguration("http", "/download/toolfetch.zip", 8080);
        Tool tool = configuration.tools().getFirst();
        webDownloadService = spy(webDownloadService);
        HttpClient mockHttpClient = mock();
        HttpResponse<Object> mockHttpResponse = mock();
        HttpHeaders mockHttpHeaders = mock();
        when(mockHttpClient.send(any(), any())).thenReturn(mockHttpResponse);
        when(mockHttpResponse.statusCode()).thenReturn(200);
        when(mockHttpResponse.headers()).thenReturn(mockHttpHeaders);
        when(mockHttpHeaders.firstValue(CONTENT_DISPOSITION_HEADER)).thenReturn(
                Optional.of("attachment; filename=toolfetch.zip"));
        when(mockHttpResponse.body()).thenReturn(new IOExceptionInputStream());

        Path path;
        try (MockedStatic<ToolFetchHttpClient> toolfetchHttpClient = mockStatic()) {
            toolfetchHttpClient.when(() -> ToolFetchHttpClient.getInstance(any(Configuration.class))).thenReturn(mockHttpClient);
            path = webDownloadService.download(configuration, tool);
        }

        assertThat(getAllServeEvents()).isEmpty();
        assertThat(path).isNull();
        assertThat(tempDir.resolve(tool.id())).doesNotExist();
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Download failed: \"java.io.IOException: Boom\". Skipping tool: " + tool.id());
    }

    @Test
    void testDownload_InterruptedException(WireMockRuntimeInfo wmRuntimeInfo) throws Exception {
        String mockUrl = "/download/toolfetch.zip";
        Configuration configuration = buildConfiguration("http", mockUrl, wmRuntimeInfo.getHttpPort());
        Tool tool = configuration.tools().getFirst();
        stubWireMockToServeZip(mockUrl);
        webDownloadService = spy(webDownloadService);
        HttpClient mockHttpClient = mock();
        when(mockHttpClient.send(any(), any())).thenThrow(new InterruptedException("Interrupted error occurred"));

        Path path;
        try (MockedStatic<ToolFetchHttpClient> toolfetchHttpClient = mockStatic()) {
            toolfetchHttpClient.when(() -> ToolFetchHttpClient.getInstance(any(Configuration.class))).thenReturn(mockHttpClient);
            path = webDownloadService.download(configuration, tool);
        }

        assertThat(getAllServeEvents()).isEmpty();
        assertThat(path).isNull();
        assertThat(tempDir.resolve(tool.id())).doesNotExist();
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "Download failed: \"java.lang.InterruptedException: Interrupted error occurred\". Skipping tool: "
                        + tool.id());
    }

    @Test
    void testDownload_CustomRequestTimeout() throws Exception {
        testDownload_RequestTimeout(http().requestTimeout(30), Duration.ofSeconds(30));
    }

    @Test
    void testDownload_DefaultRequestTimeout() throws Exception {
        testDownload_RequestTimeout(http(), Duration.ofMinutes(15));
    }

    private void testDownload_RequestTimeout(TestHttpBuilder http, Duration expectedRequestTimeout) throws Exception {
        Configuration configuration = configuration().destination(tempDir.toString()).addTool(tool()).http(http).build();
        HttpClient mockHttpClient = mock();
        HttpResponse<Object> mockHttpResponse = mock();
        ArgumentCaptor<HttpRequest> httpRequest = captor();
        when(mockHttpClient.send(httpRequest.capture(), any())).thenReturn(mockHttpResponse);
        when(mockHttpResponse.statusCode()).thenReturn(404);

        try (MockedStatic<ToolFetchHttpClient> toolfetchHttpClient = mockStatic()) {
            toolfetchHttpClient.when(() -> ToolFetchHttpClient.getInstance(configuration)).thenReturn(mockHttpClient);
            webDownloadService.download(configuration, configuration.tools().getFirst());
        }

        assertThat(httpRequest.getValue().timeout()).hasValue(expectedRequestTimeout);
    }

    @Test
    void testDownload_CredentialsInUrl(WireMockRuntimeInfo wmRuntimeInfo) {
        String mockUrl = "/download/toolfetch.zip?token=fake-secret&os=linux";
        int httpPort = wmRuntimeInfo.getHttpPort();
        Configuration configuration = buildConfiguration(
                "http://user:fake-secret@localhost:%d%s#fake-secret".formatted(httpPort, mockUrl));
        stubWireMockToServeZip(mockUrl);

        Path path = webDownloadService.download(configuration, configuration.tools().getFirst());

        verify(1, getRequestedFor(urlEqualTo(mockUrl)));
        assertThat(path).isRegularFile();
        assertThat(testLogListAppenderSteps.messages()).contains(
                "Downloading http://localhost:%d/download/toolfetch.zip to %s".formatted(httpPort, path));
        testLogListAppenderSteps.assertNotLogged(FAKE_SECRET);
    }

    @ParameterizedTest
    @CsvSource({
            "https://example.com/toolfetch.zip, https://example.com/toolfetch.zip",
            "https://example.com/toolfetch.zip?token=fake-secret, https://example.com/toolfetch.zip",
            "https://example.com/toolfetch.zip#fake-secret, https://example.com/toolfetch.zip",
            "https://fake-secret@example.com:8443/toolfetch.zip, https://example.com:8443/toolfetch.zip",
            "https://user:fake-secret%40@[::1]:8443/a%2Fb@c/toolfetch.zip, https://[::1]:8443/a%2Fb@c/toolfetch.zip",
            "https://user:fake-secret@example.com?token=fake-secret, https://example.com"
    })
    void testDownload_LogsUrlWithoutCredentials(String url, String expectedUrl) throws Exception {
        Configuration configuration = buildConfiguration(url);
        HttpClient mockHttpClient = mock();
        HttpResponse<Object> mockHttpResponse = mock();
        when(mockHttpClient.send(any(), any())).thenReturn(mockHttpResponse);
        when(mockHttpResponse.statusCode()).thenReturn(200);
        when(mockHttpResponse.headers()).thenReturn(HttpHeaders.of(
                Map.of(CONTENT_DISPOSITION_HEADER, List.of("attachment; filename=toolfetch.zip")), (_, _) -> true));
        when(mockHttpResponse.body()).thenReturn(InputStream.nullInputStream());

        Path path = downloadWithMockClient(configuration, mockHttpClient);

        assertThat(path).isRegularFile();
        assertThat(testLogListAppenderSteps.messages()).contains("Downloading %s to %s".formatted(expectedUrl, path));
        testLogListAppenderSteps.assertNotLogged(FAKE_SECRET);
    }

    /// Uses the real JDK client and expects no exception type, so it fails if a JDK update quotes the URL in another one
    @ParameterizedTest
    @ValueSource(strings = {
            "http://%41/toolfetch.zip?token=fake-secret",
            "http:///toolfetch.zip?token=fake-secret",
            "http://user:fake-secret@my_host/toolfetch.zip",
            "http://user:fake-secret@localhost:99999999999/toolfetch.zip",
            "http://user:p@fake-secret@localhost/toolfetch.zip",
            "http://user:fake-secret?@localhost/toolfetch.zip"
    })
    void testDownload_UnusableHostDoesNotLogCredentials(String url) {
        Configuration configuration = buildConfiguration(url);

        assertFailedWithoutCredentials(configuration);
    }

    /// Uses the real JDK client and expects no exception type, so it fails if a JDK update quotes the URL in another one
    @ParameterizedTest
    @ValueSource(strings = {
            "http://user:fake-secret@localhost/tool fetch.zip",
            "http://localhost/%zz?token=fake-secret",
            "http://localhost/\u001B[31m?token=fake-secret",
            "http://localhost/\u009B31m?token=fake-secret",
            "http://user:fake-secret@my_host/toolfetch.zip",
            "http:///toolfetch.zip?token=fake-secret"
    })
    void testDownload_BrokenRedirectDoesNotLogCredentials(String location) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/download", exchange -> {
            exchange.getResponseHeaders().add("Location", location);
            respond(exchange, 302);
        });
        server.start();
        try {
            assertFailedWithoutCredentials(
                    buildConfiguration("http", "/download/toolfetch.zip", server.getAddress().getPort()));
        } finally {
            server.stop(0);
        }
    }

    private void assertFailedWithoutCredentials(Configuration configuration) {
        Tool tool = configuration.tools().getFirst();

        Path path = webDownloadService.download(configuration, tool);

        assertThat(path).isNull();
        assertThat(tempDir.resolve(tool.id())).doesNotExist();
        assertThat(testLogListAppenderSteps.messages()).filteredOn(message -> message.startsWith("Download failed: "))
                .singleElement().asString().endsWith("Skipping tool: " + tool.id());
        testLogListAppenderSteps.assertNotLogged(FAKE_SECRET);
    }

    @Test
    void testDownload_RedirectTargetIsNotLogged(WireMockRuntimeInfo wmRuntimeInfo) {
        String redirectUrl = "/mirror/toolfetch.zip?token=fake-secret";
        Configuration configuration = buildConfiguration("http", "/download/toolfetch.zip", wmRuntimeInfo.getHttpPort());
        stubFor(get("/download/toolfetch.zip").willReturn(aResponse().withStatus(302).withHeader("Location", redirectUrl)));
        stubWireMockToServeZip(redirectUrl);

        Path path = webDownloadService.download(configuration, configuration.tools().getFirst());

        verify(1, getRequestedFor(urlEqualTo(redirectUrl)));
        assertThat(path).isRegularFile();
        testLogListAppenderSteps.assertNotLogged(FAKE_SECRET);
    }

    @Test
    void testDownload_HidesIllegalArgumentException() throws Exception {
        testDownload_HidesExceptionDetails(new IllegalArgumentException("unsupported URI " + URL_WITH_FAKE_SECRET),
                "java.lang.IllegalArgumentException");
    }

    @Test
    void testDownload_HidesProtocolException() throws Exception {
        testDownload_HidesExceptionDetails(new ProtocolException("Invalid status line: " + URL_WITH_FAKE_SECRET),
                "java.net.ProtocolException");
    }

    @Test
    void testDownload_HidesCauseWithUrl() throws Exception {
        URISyntaxException rootCause = new URISyntaxException(URL_WITH_FAKE_SECRET, "Illegal character in path");
        IllegalArgumentException cause = new IllegalArgumentException(rootCause.getMessage(), rootCause);
        testDownload_HidesExceptionDetails(new IOException(cause.getMessage(), cause), "java.net.URISyntaxException");
    }

    private void testDownload_HidesExceptionDetails(Exception exception, String expectedType) throws Exception {
        Configuration configuration = buildConfiguration(URL_WITH_FAKE_SECRET);

        assertThat(downloadWithMockClient(configuration, failingHttpClient(exception))).isNull();

        assertOnlyWarning("Download failed: \"%s\". The tool URL, a redirect or the server response is invalid. "
                .formatted(expectedType)
                + "Details are hidden because they can contain credentials. Skipping tool: toolfetch");
        testLogListAppenderSteps.assertNoExceptionLogged();
        testLogListAppenderSteps.assertNotLogged(FAKE_SECRET);
    }

    @Test
    void testDownload_ConnectionRefusedKeepsDetails() throws IOException {
        Configuration configuration = buildConfiguration("http", "/toolfetch.zip?token=fake-secret", closedPort());

        assertThat(webDownloadService.download(configuration, configuration.tools().getFirst())).isNull();

        assertDetailsLogged(ConnectException.class, "");
    }

    /// The server must be started: stopping one that never ran leaves its port open
    private int closedPort() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
        server.stop(0);
        return server.getAddress().getPort();
    }

    @Test
    void testDownload_TlsToPlainPortKeepsDetails(WireMockRuntimeInfo wmRuntimeInfo) {
        Configuration configuration = buildConfiguration("https", "/toolfetch.zip?token=fake-secret",
                wmRuntimeInfo.getHttpPort());

        assertThat(webDownloadService.download(configuration, configuration.tools().getFirst())).isNull();

        assertDetailsLogged(SSLException.class, "Unrecognized SSL message, plaintext connection?");
    }

    /// The JDK client reports an unknown host with an [UnresolvedAddressException]: an [IllegalArgumentException] without a message
    @Test
    void testDownload_UnknownHostKeepsDetails() throws Exception {
        ConnectException exception = new ConnectException();
        exception.initCause(new UnresolvedAddressException());

        assertThat(downloadWithMockClient(buildConfiguration(URL_WITH_FAKE_SECRET), failingHttpClient(exception))).isNull();

        assertDetailsLogged(ConnectException.class, "");
    }

    @Test
    void testDownload_TimeoutKeepsDetails() throws Exception {
        HttpTimeoutException exception = new HttpTimeoutException("request timed out");

        assertThat(downloadWithMockClient(buildConfiguration(URL_WITH_FAKE_SECRET), failingHttpClient(exception))).isNull();

        assertDetailsLogged(HttpTimeoutException.class, "request timed out");
    }

    @Test
    void testDownload_HttpClientCreationFailureKeepsDetails() {
        testDownload_HttpClientCreationFailure();

        assertThat(testLogListAppenderSteps.messages()).contains("Removing " + tempDir.resolve("toolfetch"));
        assertThat(tempDir).isEmptyDirectory();
    }

    @Test
    void testDownload_HttpClientCreationFailureKeepsInstalledTool() throws IOException {
        Files.writeString(Files.createDirectory(tempDir.resolve("toolfetch")).resolve("tool.txt"), "installed");
        Map<String, String> initialTree = FileSteps.readTree(tempDir);

        testDownload_HttpClientCreationFailure();

        assertThat(FileSteps.readTree(tempDir)).isEqualTo(initialTree);
    }

    /// The client is mocked because other tests can already have created the singleton, which ignores a new TrustStore path.
    /// The exception is the real one
    private void testDownload_HttpClientCreationFailure() {
        TrustStore trustStore = trustStore().path("${TOOLFETCH_TEST_UNSET}/cacerts").build();
        Configuration configuration = buildConfiguration(URL_WITH_FAKE_SECRET);

        Path path;
        try (MockedStatic<ToolFetchHttpClient> toolfetchHttpClient = mockStatic()) {
            toolfetchHttpClient.when(() -> ToolFetchHttpClient.getInstance(configuration))
                    .thenAnswer(_ -> trustStore.resolvedPath());
            path = webDownloadService.download(configuration, configuration.tools().getFirst());
        }

        assertThat(path).isNull();
        assertDetailsLogged(IllegalArgumentException.class,
                "Environment variable \"TOOLFETCH_TEST_UNSET\" is not set (referenced in \"${TOOLFETCH_TEST_UNSET}/cacerts\")");
    }

    private void assertDetailsLogged(Class<? extends Exception> exceptionType, String exceptionMessage) {
        assertOnlyWarning("Download failed: \"%s: %s\". Skipping tool: toolfetch".formatted(exceptionType.getName(),
                exceptionMessage));
        testLogListAppenderSteps.assertExceptionLogged(exceptionType);
        testLogListAppenderSteps.assertNotLogged(FAKE_SECRET);
    }

    private void assertOnlyWarning(String message) {
        assertThat(testLogListAppenderSteps.list).filteredOn(event -> event.getLevel() == Level.WARN)
                .extracting(ILoggingEvent::getFormattedMessage)
                .containsExactly(message);
    }

    private HttpClient failingHttpClient(Exception exception) throws Exception {
        HttpClient mockHttpClient = mock();
        when(mockHttpClient.send(any(), any())).thenThrow(exception);
        return mockHttpClient;
    }

    private @Nullable Path downloadWithMockClient(Configuration configuration, HttpClient mockHttpClient) {
        try (MockedStatic<ToolFetchHttpClient> toolfetchHttpClient = mockStatic()) {
            toolfetchHttpClient.when(() -> ToolFetchHttpClient.getInstance(configuration)).thenReturn(mockHttpClient);
            return webDownloadService.download(configuration, configuration.tools().getFirst());
        }
    }

    private Configuration buildConfiguration(String url) {
        return configuration().destination(tempDir.toString()).addTool(tool().url(url)).build();
    }

    private Configuration buildConfiguration(String scheme, String mockUrl, int httpPort) {
        return buildConfiguration(scheme, mockUrl, null, httpPort);
    }

    private Configuration buildConfiguration(String scheme, String mockUrl, @Nullable String version, int httpPort) {
        String id = "toolfetch";
        String url = scheme + "://localhost:" + httpPort + mockUrl;
        return configuration().destination(tempDir.toString())
                .addTool(tool().id(id).url(url).version(version))
                .build();
    }

    private void stubWireMockToServeZip(String mockUrl) {
        stubWireMockToServeZip(mockUrl, "attachment; filename=toolfetch.zip");
    }

    private void stubWireMockToServeZip(String mockUrl, String contentDisposition) {
        byte[] archiveBytes = createZip(zaos -> addZipEntryFile(zaos, "test1.txt", "Install Test 1"));
        stubFor(get(mockUrl).willReturn(aResponse().withStatus(200)
                .withHeader(ContentTypes.CONTENT_TYPE, ContentTypes.OCTET_STREAM)
                .withHeader(ContentTypes.CONTENT_LENGTH, String.valueOf(archiveBytes.length))
                .withHeader("Content-Disposition", contentDisposition)
                .withBody(archiveBytes)));
    }

    private void stubWireMockToServe404Response(String mockUrl) {
        stubFor(get(mockUrl).willReturn(aResponse().withStatus(404)));
    }

    static class IOExceptionInputStream extends InputStream {

        @Override
        public int read() throws IOException {
            return read(new byte[0], 0, 0);
        }

        @Override
        public int read(byte @NonNull [] b, int off, int len) throws IOException {
            throw new IOException("Boom");
        }

    }

}
