/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.resolve;

import java.io.InputStream;
import java.net.URLDecoder;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.service.util.CharacterConstants;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;

public class ArchiveNameResolver implements FileNameResolver {

    private static final ToolFetchLogger LOGGER = ToolFetchLogger.getLogger(ArchiveNameResolver.class);

    private static final String CONTENT_DISPOSITION_HEADER = "Content-Disposition";

    private static final String CONTENT_DISPOSITION_HEADER_PREFIX = "attachment";

    private static final int CONTENT_DISPOSITION_HEADER_MAX_LENGTH = 8192;

    private static final Pattern FILENAME_RFC5987_PATTERN = Pattern.compile("filename\\*\\s?=\\s?([^']*+)'([^']*+)'([^;]++)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern FILENAME_PATTERN = Pattern.compile("filename\\s?=\\s?\"?([^\";]++)\"?",
            Pattern.CASE_INSENSITIVE);

    private static String escapePlusBeforeUrlDecode(String fileName) {
        return fileName.replace("+", "%2B");
    }

    @Override
    public String resolve(HttpResponse<InputStream> httpResponse) {
        return httpResponse.headers()
                .firstValue(CONTENT_DISPOSITION_HEADER)
                .filter(contentDisposition -> Strings.CI.startsWith(contentDisposition, CONTENT_DISPOSITION_HEADER_PREFIX))
                .map(this::resolveFromHeader)
                .filter(StringUtils::isNotEmpty)
                .orElseGet(() -> resolveFromUri(httpResponse));
    }

    String resolveFromHeader(String contentDisposition) {
        if (contentDisposition.length() > CONTENT_DISPOSITION_HEADER_MAX_LENGTH) {
            LOGGER.log("archive-name.header-failed", CONTENT_DISPOSITION_HEADER, CONTENT_DISPOSITION_HEADER_MAX_LENGTH);
            return StringUtils.EMPTY;
        }
        String archiveName = resolveFromFilenameRfc5987Pattern(contentDisposition);
        if (StringUtils.isEmpty(archiveName)) {
            archiveName = resolveFromFilenamePattern(contentDisposition);
        }
        return archiveName;
    }

    String resolveFromFilenameRfc5987Pattern(String contentDisposition) {
        Matcher matcher = FILENAME_RFC5987_PATTERN.matcher(contentDisposition);
        if (matcher.find()) {
            Charset charset = resolveCharset(matcher.group(1).trim());
            return decodeHeaderFileName(matcher.group(3).trim(), charset);
        }
        return StringUtils.EMPTY;
    }

    private Charset resolveCharset(String charsetName) {
        if (charsetName.isEmpty()) {
            return StandardCharsets.UTF_8;
        }
        Charset charset = Charset.forName(charsetName, null);
        if (charset == null) {
            LOGGER.log("archive-name.header-unsupported-charset", CONTENT_DISPOSITION_HEADER, charsetName);
            return StandardCharsets.UTF_8;
        }
        return charset;
    }

    String resolveFromFilenamePattern(String contentDisposition) {
        Matcher matcher = FILENAME_PATTERN.matcher(contentDisposition);
        if (matcher.find()) {
            return decodeHeaderFileName(matcher.group(1).trim(), StandardCharsets.UTF_8);
        }
        return StringUtils.EMPTY;
    }

    private String decodeHeaderFileName(String fileName, Charset charset) {
        try {
            return URLDecoder.decode(escapePlusBeforeUrlDecode(fileName), charset);
        } catch (IllegalArgumentException _) {
            LOGGER.log("archive-name.header-invalid-percent-encoding", CONTENT_DISPOSITION_HEADER);
            return fileName;
        }
    }

    String resolveFromUri(HttpResponse<InputStream> httpResponse) {
        String path = httpResponse.uri().getRawPath();
        if (path == null || path.endsWith(CharacterConstants.SLASH)) {
            return StringUtils.EMPTY;
        }
        String fileName = path.substring(path.lastIndexOf('/') + 1).trim();
        return URLDecoder.decode(escapePlusBeforeUrlDecode(fileName), StandardCharsets.UTF_8);
    }

}
