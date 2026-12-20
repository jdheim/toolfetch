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
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import com.github.tomakehurst.wiremock.common.ContentTypes;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.jdheim.toolfetch.builder.TestHttpBuilder;
import com.jdheim.toolfetch.logging.LogLevel;
import com.jdheim.toolfetch.logging.LogMarker;
import com.jdheim.toolfetch.model.Configuration;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

/// Component Tests for [WebDownloadService]
@WireMockTest
class WebDownloadServiceTest {

    private static final String CONTENT_DISPOSITION_HEADER = "Content-Disposition";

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
