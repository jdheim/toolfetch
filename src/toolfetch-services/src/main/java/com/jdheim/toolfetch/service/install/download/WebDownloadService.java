/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.download;

import static com.jdheim.toolfetch.service.info.ToolFetchInfo.TITLE;
import static com.jdheim.toolfetch.service.info.ToolFetchInfo.VERSION;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.ProtocolException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.model.Configuration;
import com.jdheim.toolfetch.model.http.Http;
import com.jdheim.toolfetch.model.tool.Tool;
import com.jdheim.toolfetch.service.exception.UnsafeArchiveNameException;
import com.jdheim.toolfetch.service.install.download.http.ToolFetchHttpClient;
import com.jdheim.toolfetch.service.install.resolve.ArchiveNameResolver;
import com.jdheim.toolfetch.service.install.resolve.DestinationResolver;
import com.jdheim.toolfetch.service.install.resolve.FileNameResolver;
import com.jdheim.toolfetch.service.install.resolve.ToolDestinationResolver;
import com.jdheim.toolfetch.service.install.resolve.ToolUriTransformer;
import com.jdheim.toolfetch.service.install.resolve.UriTransformer;
import com.jdheim.toolfetch.service.log.LogHelper;
import com.jdheim.toolfetch.service.util.PathHelper;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.jspecify.annotations.Nullable;

public class WebDownloadService implements DownloadService {

    private static final ToolFetchLogger LOGGER = ToolFetchLogger.getLogger(WebDownloadService.class);

    private static final String USER_AGENT_HEADER = "User-Agent";

    private static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofMinutes(15);

    private final FileNameResolver fileNameResolver;

    private final DestinationResolver destinationResolver;

    private final UriTransformer uriTransformer;

    public WebDownloadService() {
        fileNameResolver = new ArchiveNameResolver();
        destinationResolver = new ToolDestinationResolver();
        uriTransformer = new ToolUriTransformer();
    }

    @Override
    public @Nullable Path download(Configuration configuration, Tool tool) {
        LOGGER.log("download.install-tool", tool.id());
        URI toolUri = uriTransformer.transform(tool);
        if (toolUri == null) {
            LOGGER.log("download.uri-not-resolved", tool.id());
            return null;
        }
        Path destinationPath = destinationResolver.resolve(configuration, tool);
        boolean isUpdateMode = Files.exists(destinationPath);
        HttpClient httpClient = createHttpClient(configuration, tool);
        if (httpClient == null) {
            cleanup(configuration, tool, isUpdateMode);
            return null;
        }
        try {
            return download(httpClient, configuration, tool, toolUri);
        } catch (UnsafeArchiveNameException e) {
            throw e;
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            logException(e, tool);
            cleanup(configuration, tool, isUpdateMode);
            return null;
        }
    }

    /// Always logs the failure details, unlike [#logException]: the tool URL is not used yet,
    /// and the details say what is wrong in the HTTP configuration
    private @Nullable HttpClient createHttpClient(Configuration configuration, Tool tool) {
        try {
            return ToolFetchHttpClient.getInstance(configuration);
        } catch (Exception e) {
            LOGGER.log(e, "download.exception", tool.id());
            return null;
        }
    }

    private @Nullable Path download(HttpClient httpClient, Configuration configuration, Tool tool, URI toolUri) throws
            IOException, InterruptedException {
        HttpResponse<InputStream> httpResponse = httpClient.send(buildHttpRequest(configuration, toolUri),
                HttpResponse.BodyHandlers.ofInputStream());
        int statusCode = httpResponse.statusCode();
        if (isNotOK(statusCode)) {
            LOGGER.log("download.response-failed", statusCode, tool.id());
            return null;
        }
        String archiveName = fileNameResolver.resolve(httpResponse);
        if (StringUtils.isEmpty(archiveName)) {
            LOGGER.log("download.archive-name-failed", tool.id());
            return null;
        }
        Path destinationPath = destinationResolver.resolve(configuration, tool);
        Path archivePath = resolveArchivePath(destinationPath, archiveName);
        createDirectories(destinationPath);
        downloadFromResponseBody(httpResponse, toolUri, archivePath);
        return archivePath;
    }

    private HttpRequest buildHttpRequest(Configuration configuration, URI toolUri) {
        return HttpRequest.newBuilder(toolUri)
                .timeout(requestTimeout(configuration))
                .header(USER_AGENT_HEADER, "%s/%s".formatted(TITLE.value(), VERSION.value()))
                .GET()
                .build();
    }

    private Duration requestTimeout(Configuration configuration) {
        Http http = configuration.http();
        if (http != null) {
            Integer requestTimeout = http.requestTimeout();
            if (requestTimeout != null) {
                return Duration.ofSeconds(requestTimeout);
            }
        }
        return DEFAULT_REQUEST_TIMEOUT;
    }

    private boolean isNotOK(int statusCode) {
        return statusCode != HttpURLConnection.HTTP_OK;
    }

    Path resolveArchivePath(Path destinationPath, String archiveName) {
        Path archivePath;
        try {
            archivePath = destinationPath.resolve(archiveName);
        } catch (InvalidPathException e) {
            throw new UnsafeArchiveNameException(e);
        }
        Path parentPath = archivePath.toAbsolutePath().normalize().getParent();
        if (!destinationPath.toAbsolutePath().normalize().equals(parentPath)) {
            throw new UnsafeArchiveNameException();
        }
        return archivePath;
    }

    void createDirectories(Path destinationPath) throws IOException {
        if (Files.exists(destinationPath)) {
            Path backupPath = destinationPath.resolveSibling(destinationPath.getFileName() + ".bak");
            if (Files.exists(backupPath)) {
                LOGGER.log("download.backup-exists", backupPath);
                PathHelper.deleteQuietly(backupPath);
            }
            LOGGER.log("download.destination-exists", destinationPath, backupPath);
            Files.move(destinationPath, backupPath, StandardCopyOption.ATOMIC_MOVE);
        }
        LOGGER.log("path.create", destinationPath);
        Files.createDirectories(destinationPath);
    }

    private void downloadFromResponseBody(HttpResponse<InputStream> httpResponse, URI toolUri, Path archivePath) throws
            IOException {
        LOGGER.log("download.started", withoutCredentials(toolUri), archivePath);
        long startTime = System.nanoTime();
        try (InputStream inputStream = httpResponse.body()) {
            Files.copy(inputStream, archivePath, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            String elapsedTime = LogHelper.elapsedTime(startTime);
            LOGGER.log("download.completed", elapsedTime);
        }
    }

    private String withoutCredentials(URI uri) {
        String authority = uri.getRawAuthority();
        String hostAndPort = authority.substring(authority.lastIndexOf('@') + 1);
        return "%s://%s%s".formatted(uri.getScheme(), hostAndPort, uri.getRawPath());
    }

    private void logException(Exception exception, Tool tool) {
        List<Throwable> chain = ExceptionUtils.getThrowableList(exception);
        if (chain.stream().anyMatch(this::canQuoteUrl)) {
            LOGGER.log("download.exception-details-hidden", chain.getLast().getClass().getName(), tool.id());
        } else {
            LOGGER.log(exception, "download.exception", tool.id());
        }
    }

    /// The JDK client quotes URLs and response headers, which can contain credentials, in the messages of these exception types.
    /// Without a message there is nothing to hide: an unknown host is an [IllegalArgumentException] with no message.
    private boolean canQuoteUrl(Throwable throwable) {
        return throwable.getMessage() != null
                && (throwable instanceof IllegalArgumentException || throwable instanceof ProtocolException);
    }

    private void cleanup(Configuration configuration, Tool tool, boolean isUpdateMode) {
        Path destinationPath = destinationResolver.resolve(configuration, tool);
        Path backupPath = destinationPath.resolveSibling(destinationPath.getFileName() + ".bak");
        boolean isInstallMode = !isUpdateMode;
        if (isInstallMode || Files.exists(backupPath)) {
            LOGGER.log("path.remove", destinationPath);
            PathHelper.deleteQuietly(destinationPath);
        }
    }

}
