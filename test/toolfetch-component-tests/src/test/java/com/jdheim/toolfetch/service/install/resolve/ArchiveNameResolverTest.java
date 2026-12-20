/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.resolve;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import com.jdheim.toolfetch.logging.LogLevel;
import com.jdheim.toolfetch.service.exception.UnsafeArchiveNameException;
import com.jdheim.toolfetch.step.log.TestLogListAppenderSteps;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/// Component Tests for [ArchiveNameResolver]
class ArchiveNameResolverTest {

    private static final String CONTENT_DISPOSITION_HEADER = "Content-Disposition";

    private static final String INVALID_PERCENT_ENCODING_WARNING = CONTENT_DISPOSITION_HEADER
            + " header contains invalid percent-encoding. Using the file name without decoding it";

    ArchiveNameResolver archiveNameResolver;

    @RegisterExtension
    final TestLogListAppenderSteps testLogListAppenderSteps = new TestLogListAppenderSteps();

    @BeforeEach
    void setUp() {
        archiveNameResolver = spy(new ArchiveNameResolver());
    }

    @ParameterizedTest
    @CsvSource({
            "ATTACHMENT, ''", "attachment, ''", "attachment; filename*=''toolfetch.zip, toolfetch.zip",
            "ATTACHMENT; FILENAME*=''toolfetch.zip, toolfetch.zip", "attachment; filename*='en'toolfetch.zip, toolfetch.zip",
            "attachment;filename=toolfetch.zip, toolfetch.zip", "attachment;filename=\"tool fetch.zip\", 'tool fetch.zip'",
            "attachment;filename*=UTF-8''toolfetch.zip, toolfetch.zip",
            "attachment;filename*=UTF-8''tool%20fetch.zip, 'tool fetch.zip'",
            "attachment;filename*=UTF-8'en'toolfetch.zip, toolfetch.zip",
            "attachment;filename*=UTF-8'en'tool%20fetch.zip, 'tool fetch.zip'",
            "attachment;filename=toolfetch.zip;filename*=UTF-8'en'toolfetch.zip, 'toolfetch.zip'",
            "attachment;filename=\"tool fetch.zip\";filename*=UTF-8'en'tool%20fetch.zip, 'tool fetch.zip'",
            "attachment;filename*=UTF-8'en'toolfetch.zip;filename=toolfetch.zip;, 'toolfetch.zip'",
            "attachment;filename*=UTF-8'en'tool%20fetch.zip;filename=\"tool fetch.zip\", 'tool fetch.zip'",
            "attachment; filename = toolfetch.zip, toolfetch.zip", "attachment; filename=toolfetch.zip, toolfetch.zip",
            "attachment; filename=\"tool fetch.zip\", 'tool fetch.zip'",
            "attachment; filename* = UTF-8''toolfetch.zip, toolfetch.zip",
            "attachment; filename*=UTF-8''toolfetch.zip, toolfetch.zip",
            "attachment; filename*=  ISO-8859-1 ''caf%E9.zip, café.zip",
            "attachment; filename*=utf-8''toolfetch.zip, toolfetch.zip",
            "attachment; filename*=UTF-8''tool%20fetch.zip, 'tool fetch.zip'",
            "attachment; filename*=UTF-8'en'toolfetch.zip, toolfetch.zip",
            "attachment; filename*=UTF-8'en'tool%20fetch.zip, 'tool fetch.zip'",
            "attachment; filename=toolfetch.zip; filename*=UTF-8'en'toolfetch.zip, 'toolfetch.zip'",
            "attachment; filename=\"tool fetch.zip\"; filename*=UTF-8'en'tool%20fetch.zip, 'tool fetch.zip'",
            "attachment; filename*=UTF-8'en'toolfetch.zip; filename=toolfetch.zip;, 'toolfetch.zip'",
            "attachment; filename*=UTF-8'en'tool%20fetch.zip; filename=\"tool fetch.zip\", 'tool fetch.zip'",
            "attachment; filename=this%20is%20tool%20fetch.zip, 'this is tool fetch.zip'",
            "attachment; filename*=UTF-8''this%20is%20tool%20fetch.zip, 'this is tool fetch.zip'",
            "attachment; filename=tool%20fetch(1).zip, 'tool fetch(1).zip'",
            "attachment; filename*=UTF-8''tool%20fetch(1).zip, 'tool fetch(1).zip'",
            "attachment; filename=tool%2Bfetch.zip, tool+fetch.zip",
            "attachment; filename*=UTF-8''tool%2Bfetch.zip, tool+fetch.zip",
            "attachment; filename=100%25.zip, 100%.zip",
            "attachment; filename=%C5%BC%C3%B3%C5%82%C4%87.zip, żółć.zip",
            "attachment; filename*=UTF-8''%C5%BC%C3%B3%C5%82%C4%87.zip, żółć.zip",
            "attachment; filename=tool+fetch.zip, tool+fetch.zip", "attachment; filename*=UTF-8''tool+fetch.zip, tool+fetch.zip",
            "ATTACHMENT; FILENAME=toolfetch.zip, toolfetch.zip", "ATTACHMENT; FILENAME*=UTF-8''toolfetch.zip, toolfetch.zip",
            "ATTACHMENT; FILENAME=toolfetch.zip; FILENAME*=UTF-8'en'toolfetch.zip, 'toolfetch.zip'",
            "ATTACHMENT; FILENAME*=UTF-8'en'toolfetch.zip; FILENAME=toolfetch.zip, 'toolfetch.zip'"
    })
    void testResolveFromHeader(String contentDisposition, String expectedName) {
        HttpResponse<InputStream> httpResponse = mockHttpResponse(contentDisposition);

        String actualName = archiveNameResolver.resolve(httpResponse);

        assertThat(actualName).isEqualTo(expectedName);
        verify(archiveNameResolver).resolveFromHeader(anyString());
        verify(archiveNameResolver).resolveFromFilenameRfc5987Pattern(anyString());
        if (Strings.CI.contains(contentDisposition, "filename*") && StringUtils.isNotEmpty(expectedName)) {
            verify(archiveNameResolver, never()).resolveFromFilenamePattern(anyString());
        } else {
            verify(archiveNameResolver).resolveFromFilenamePattern(anyString());
        }
        if ("attachment".equalsIgnoreCase(contentDisposition) || (Strings.CI.contains(contentDisposition, "filename*")
                && StringUtils.isEmpty(expectedName))) {
            verify(archiveNameResolver).resolveFromUri(any());
        }
        testLogListAppenderSteps.assertNoErrorNoWarn();
    }

    @Test
    void testResolveFromHeader_BlankCharset() {
        HttpResponse<InputStream> httpResponse = mockHttpResponse("attachment; filename*=  ''%C5%BC%C3%B3%C5%82%C4%87.zip");

        String actualName = archiveNameResolver.resolve(httpResponse);

        assertThat(actualName).isEqualTo("żółć.zip");
        testLogListAppenderSteps.assertNoErrorNoWarn();
    }

    @ParameterizedTest
    @ValueSource(strings = {"UTFF-8", "UTF 8"})
    void testResolveFromHeader_UnsupportedCharset(String charsetName) {
        HttpResponse<InputStream> httpResponse = mockHttpResponse(
                "attachment; filename*=" + charsetName + "''%C5%BC%C3%B3%C5%82%C4%87.zip");

        String actualName = archiveNameResolver.resolve(httpResponse);

        assertThat(actualName).isEqualTo("żółć.zip");
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "%s header uses an unsupported character encoding: %s. Falling back to UTF-8".formatted(CONTENT_DISPOSITION_HEADER,
                        charsetName));
    }

    @ParameterizedTest
    @CsvSource({
            "attachment; filename=tool%zz.zip, tool%zz.zip", "attachment; filename=tool%.zip, tool%.zip",
            "attachment; filename=tool%2, tool%2", "attachment; filename=tool%, tool%",
            "attachment; filename=\"tool%zz.zip\", tool%zz.zip",
            "attachment; filename=tool+a%20b%zz.zip, tool+a%20b%zz.zip",
            "attachment; filename=..%2Fx%zz.zip, ..%2Fx%zz.zip",
            "attachment; filename*=UTF-8''tool%zz.zip, tool%zz.zip",
            "attachment; filename*=UTF-8''tool+a%20b%zz.zip, tool+a%20b%zz.zip",
            "attachment; filename*=ISO-8859-1''tool%zz.zip, tool%zz.zip"
    })
    void testResolveFromHeader_InvalidPercentEncoding(String contentDisposition, String expectedName) {
        HttpResponse<InputStream> httpResponse = mockHttpResponse(contentDisposition);

        String actualName = archiveNameResolver.resolve(httpResponse);

        assertThat(actualName).isEqualTo(expectedName);
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(), INVALID_PERCENT_ENCODING_WARNING);
        assertThat(testLogListAppenderSteps.messages()).containsExactly(INVALID_PERCENT_ENCODING_WARNING);
    }

    @Test
    void testResolveFromHeader_UnsupportedCharsetAndInvalidPercentEncoding() {
        HttpResponse<InputStream> httpResponse = mockHttpResponse("attachment; filename*=UTFF-8''tool%zz.zip");

        String actualName = archiveNameResolver.resolve(httpResponse);

        assertThat(actualName).isEqualTo("tool%zz.zip");
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(), INVALID_PERCENT_ENCODING_WARNING);
        assertThat(testLogListAppenderSteps.messages()).containsExactly(
                CONTENT_DISPOSITION_HEADER + " header uses an unsupported character encoding: UTFF-8. Falling back to UTF-8",
                INVALID_PERCENT_ENCODING_WARNING);
    }

    @Test
    void testResolveFromHeader_ContentDispositionTooLong() {
        HttpResponse<InputStream> httpResponse = mockHttpResponse("attachment;filename=" + "a".repeat(8169) + ".zip");

        String actualName = archiveNameResolver.resolve(httpResponse);

        assertThat(actualName).isEqualTo(StringUtils.EMPTY);
        verify(archiveNameResolver).resolveFromHeader(anyString());
        verify(archiveNameResolver, never()).resolveFromFilenameRfc5987Pattern(anyString());
        verify(archiveNameResolver, never()).resolveFromFilenamePattern(anyString());
        verify(archiveNameResolver).resolveFromUri(any());
        testLogListAppenderSteps.assertAnyMatch(LogLevel.WARN.toString(),
                "%s header exceeds 8192 characters. Ignoring this header when determining the archive name".formatted(
                        CONTENT_DISPOSITION_HEADER));
    }

    @ParameterizedTest
    @CsvSource({
            "mailto:user@localhost, ''", "http://localhost, ''", "http://localhost/, ''", "http://localhost/download/, ''",
            "http://localhost/download/toolfetch.zip, toolfetch.zip",
            "http://localhost/download/v1/tool%20fetch.zip, 'tool fetch.zip'",
            "http://localhost/download/v2/this%20is%20tool%20fetch.zip?token=abc123&user=dev, 'this is tool fetch.zip'",
            "http://localhost/download/v3/this%20is%20tool%20fetch.zip#abc, 'this is tool fetch.zip'",
            "http://localhost/download/v4/tool%20fetch(1).zip, 'tool fetch(1).zip'",
            "http://localhost/download/v5/tool%2Bfetch.zip, tool+fetch.zip",
            "http://localhost/download/v6/tool+fetch.zip, tool+fetch.zip",
            "http://localhost/download/v7/%C5%BC%C3%B3%C5%82%C4%87.zip, żółć.zip"
    })
    void testResolveFromUri_NoContentDisposition(String uri, String expectedName) {
        HttpResponse<InputStream> httpResponse = mockHttpResponseNoContentDisposition(URI.create(uri));

        String actualName = archiveNameResolver.resolve(httpResponse);

        assertThat(actualName).isEqualTo(expectedName);
        verify(archiveNameResolver, never()).resolveFromHeader(anyString());
        verify(archiveNameResolver, never()).resolveFromFilenameRfc5987Pattern(anyString());
        verify(archiveNameResolver, never()).resolveFromFilenamePattern(anyString());
        verify(archiveNameResolver).resolveFromUri(any());
    }

    @ParameterizedTest
    @CsvSource({
            "mailto:user@localhost, ''", "http://localhost, ''", "http://localhost/, ''", "http://localhost/download/, ''",
            "http://localhost/download/toolfetch.zip, toolfetch.zip",
            "http://localhost/download/v1/tool%20fetch.zip, 'tool fetch.zip'",
            "http://localhost/download/v2/this%20is%20tool%20fetch.zip?token=abc123&user=dev, 'this is tool fetch.zip'",
            "http://localhost/download/v3/this%20is%20tool%20fetch.zip#abc, 'this is tool fetch.zip'",
            "http://localhost/download/v4/tool%20fetch(1).zip, 'tool fetch(1).zip'",
            "http://localhost/download/v5/tool%2Bfetch.zip, tool+fetch.zip",
            "http://localhost/download/v6/tool+fetch.zip, tool+fetch.zip",
            "http://localhost/download/v7/%C5%BC%C3%B3%C5%82%C4%87.zip, żółć.zip"
    })
    void testResolveFromUri_ContentDispositionNoFilename(String uri, String expectedName) {
        HttpResponse<InputStream> httpResponse = mockHttpResponseContentDispositionNoFilename(URI.create(uri));

        String actualName = archiveNameResolver.resolve(httpResponse);

        assertThat(actualName).isEqualTo(expectedName);
        verify(archiveNameResolver).resolveFromHeader(anyString());
        verify(archiveNameResolver).resolveFromFilenameRfc5987Pattern(anyString());
        verify(archiveNameResolver).resolveFromFilenamePattern(anyString());
        verify(archiveNameResolver).resolveFromUri(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "../tool.zip", "..%2Ftool.zip", "%2E%2E%2Ftool.zip", "/tmp/tool.zip", "%2Ftmp%2Ftool.zip", "\"/tmp/tool.zip\"",
            "dir/tool.zip", "tool.zip/", "..\\tool.zip", "..%5Ctool.zip", "dir%5Ctool.zip", "C:%5Ctool.zip",
            "\"tool\\\"fetch.zip\"", ".", "..", "%2E", "%2E%2E", "\"..\""
    })
    void testResolve_RejectsPathInFilename(String fileName) {
        assertRejected(mockHttpResponse("attachment; filename=" + fileName));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UTF-8''../tool.zip", "UTF-8''..%2Ftool.zip", "''..%2Ftool.zip", "ISO-8859-1'en'%2Ftmp%2Ftool.zip",
            "UTF-8''dir%5Ctool.zip", "UTF-8''.", "UTF-8''%2E%2E", "UTF-16''%00%2E%00%2E%00%2F%00%78",
            "UTF-16''%00%2E%00%2E", "IBM037''%4B%4B%61%A7", "IBM037''%4B%4B"
    })
    void testResolve_RejectsPathInFilenameRfc5987(String extendedValue) {
        assertRejected(mockHttpResponse("attachment; filename*=" + extendedValue));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "..%2Ftool.zip", "%2E%2E%2Ftool.zip", "%2Ftmp%2Ftool.zip", "dir%2Ftool.zip", "tool.zip%2F", "..%5Ctool.zip",
            ".", "..", "%2E", "%2E%2E"
    })
    void testResolve_RejectsPathInUri(String lastPathSegment) {
        assertRejected(mockHttpResponseNoContentDisposition(URI.create("http://localhost/download/" + lastPathSegment)));
    }

    /// The first and last C0 codes, NUL, tab, newline, carriage return, ESC, DEL, and the first and last C1 codes with CSI
    @ParameterizedTest
    @ValueSource(strings = {"%00", "%01", "%09", "%0A", "%0D", "%1B", "%1F", "%7F", "%C2%80", "%C2%9B", "%C2%9F"})
    void testResolve_RejectsControlCharacter(String controlCharacter) {
        String fileName = "tool" + controlCharacter + "fetch.zip";

        assertRejected(mockHttpResponse("attachment; filename=" + fileName));
        assertRejected(mockHttpResponse("attachment; filename*=UTF-8''" + fileName));
        assertRejected(mockHttpResponseNoContentDisposition(URI.create("http://localhost/download/" + fileName)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "attachment; filename=toolfetch.zip; filename*=UTF-8''..%2Ftool.zip",
            "attachment; filename*=UTF-8''..%2Ftool.zip; filename=toolfetch.zip", "attachment; filename=..%2Ftool.zip"
    })
    void testResolve_RejectedNameHasNoFallback(String contentDisposition) {
        assertRejected(mockHttpResponse(URI.create("http://localhost/download/toolfetch.zip"), contentDisposition));
    }

    private void assertRejected(HttpResponse<InputStream> httpResponse) {
        assertThatThrownBy(() -> archiveNameResolver.resolve(httpResponse)).isInstanceOf(UnsafeArchiveNameException.class);
        assertThat(testLogListAppenderSteps.messages()).isEmpty();
    }

    @Test
    void testResolve_RejectsPathWithInvalidPercentEncoding() {
        HttpResponse<InputStream> httpResponse = mockHttpResponse("attachment; filename=../tool%zz.zip");

        assertThatThrownBy(() -> archiveNameResolver.resolve(httpResponse)).isInstanceOf(UnsafeArchiveNameException.class);

        assertThat(testLogListAppenderSteps.messages()).containsExactly(INVALID_PERCENT_ENCODING_WARNING);
    }

    @ParameterizedTest
    @CsvSource({
            "a..b.zip, a..b.zip", "..tool.zip, ..tool.zip", "..., ...", "tool.zip., tool.zip.", "~, ~", "C:tool.zip, C:tool.zip",
            "tool:stream, tool:stream", "tool{}.zip, tool{}.zip", "tool+fetch.zip, tool+fetch.zip", "%20, ' '", "%7E, ~",
            "tool%C2%A0fetch.zip, tool\u00A0fetch.zip", "%252e%252e%252ftool.zip, %2e%2e%2ftool.zip",
            "..%C0%AFtool.zip, ..\uFFFD\uFFFDtool.zip"
    })
    void testResolve_AcceptsPlainName(String fileName, String expectedName) {
        HttpResponse<InputStream> fromFilename = mockHttpResponse("attachment; filename=" + fileName);
        HttpResponse<InputStream> fromFilenameRfc5987 = mockHttpResponse("attachment; filename*=UTF-8''" + fileName);

        assertThat(archiveNameResolver.resolve(fromFilename)).isEqualTo(expectedName);
        assertThat(archiveNameResolver.resolve(fromFilenameRfc5987)).isEqualTo(expectedName);
        testLogListAppenderSteps.assertNoErrorNoWarn();
    }

    @ParameterizedTest
    @CsvSource({
            "café.zip, café.zip", "Àpp.zip, Àpp.zip", "żółć.zip, żółć.zip", "инструмент.zip, инструмент.zip", "أداة.zip, أداة.zip",
            "工具.zip, 工具.zip", "🛠.zip, 🛠.zip", "工具 1+{}.zip, 工具 1+{}.zip", "工具%201%2B.zip, 工具 1+.zip",
            "工具%E5%85%B7.zip, 工具具.zip"
    })
    void testResolve_RawUtf8InHeader(String fileName, String expectedName) {
        HttpResponse<InputStream> unquoted = mockHttpResponse("attachment; filename=" + receivedAsIso88591(fileName));
        HttpResponse<InputStream> quoted = mockHttpResponse("attachment; filename=\"" + receivedAsIso88591(fileName) + "\"");
        HttpResponse<InputStream> rfc5987 = mockHttpResponse("attachment; filename*=UTF-8''" + receivedAsIso88591(fileName));

        assertThat(archiveNameResolver.resolve(unquoted)).isEqualTo(expectedName);
        assertThat(archiveNameResolver.resolve(quoted)).isEqualTo(expectedName);
        assertThat(archiveNameResolver.resolve(rfc5987)).isEqualTo(expectedName);
        testLogListAppenderSteps.assertNoErrorNoWarn();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "attachment; filename=toolfetch.zip; filename*=UTF-8''工具.zip",
            "attachment; filename*=UTF-8''工具.zip; filename=toolfetch.zip"
    })
    void testResolve_RawUtf8InFilenameRfc5987WithPlainFilename(String contentDisposition) {
        HttpResponse<InputStream> httpResponse = mockHttpResponse(receivedAsIso88591(contentDisposition));

        String actualName = archiveNameResolver.resolve(httpResponse);

        assertThat(actualName).isEqualTo("工具.zip");
        testLogListAppenderSteps.assertNoErrorNoWarn();
    }

    /// Raw UTF-8 is decoded first, then percent codes are decoded with the declared charset
    @ParameterizedTest
    @CsvSource({"工具.zip, 工具.zip", "工具%E9.zip, 工具é.zip", "é%E9.zip, éé.zip", "工具%C3%A9.zip, 工具\u00C3\u00A9.zip"})
    void testResolve_RawUtf8WithOtherDeclaredCharset(String fileName, String expectedName) {
        HttpResponse<InputStream> httpResponse = mockHttpResponse(
                "attachment; filename*=ISO-8859-1''" + receivedAsIso88591(fileName));

        String actualName = archiveNameResolver.resolve(httpResponse);

        assertThat(actualName).isEqualTo(expectedName);
        testLogListAppenderSteps.assertNoErrorNoWarn();
    }

    @ParameterizedTest
    @ValueSource(strings = {"filename=", "filename*=UTF-8''", "filename*=ISO-8859-1''"})
    void testResolve_RawUtf8WithInvalidPercentEncoding(String parameterStart) {
        HttpResponse<InputStream> httpResponse = mockHttpResponse(
                "attachment; " + parameterStart + receivedAsIso88591("工具%zz.zip"));

        String actualName = archiveNameResolver.resolve(httpResponse);

        assertThat(actualName).isEqualTo("工具%zz.zip");
        assertThat(testLogListAppenderSteps.messages()).containsExactly(INVALID_PERCENT_ENCODING_WARNING);
    }

    /// Text with characters above U+00FF, then bytes that are not valid UTF-8: a lone E9, a valid sequence before a lone E9,
    /// a truncated sequence, and an overlong slash
    @ParameterizedTest
    @ValueSource(strings = {
            "工具.zip", "\u00C3\u00A9工具.zip", "caf\u00E9.zip", "\u00C3\u00A9\u00E9.zip", "tool.zip\u00C3",
            "..\u00C0\u00AFtool.zip"
    })
    void testResolve_KeepsHeaderNameThatIsNotRawUtf8(String fileName) {
        HttpResponse<InputStream> fromFilename = mockHttpResponse("attachment; filename=" + fileName);
        HttpResponse<InputStream> fromFilenameRfc5987 = mockHttpResponse("attachment; filename*=UTF-8''" + fileName);
        HttpResponse<InputStream> withOtherCharset = mockHttpResponse("attachment; filename*=ISO-8859-1''" + fileName);

        assertThat(archiveNameResolver.resolve(fromFilename)).isEqualTo(fileName);
        assertThat(archiveNameResolver.resolve(fromFilenameRfc5987)).isEqualTo(fileName);
        assertThat(archiveNameResolver.resolve(withOtherCharset)).isEqualTo(fileName);
        testLogListAppenderSteps.assertNoErrorNoWarn();
    }

    /// Percent-decoded text is not decoded again, even if it looks like raw UTF-8
    @ParameterizedTest
    @ValueSource(strings = {"filename=", "filename*=UTF-8''"})
    void testResolve_KeepsPercentDecodedHeaderName(String parameterStart) {
        HttpResponse<InputStream> httpResponse = mockHttpResponse("attachment; " + parameterStart + "%C3%83%C2%A9.zip");

        String actualName = archiveNameResolver.resolve(httpResponse);

        assertThat(actualName).isEqualTo("\u00C3\u00A9.zip");
        testLogListAppenderSteps.assertNoErrorNoWarn();
    }

    @ParameterizedTest
    @ValueSource(strings = {"%C3%83%C2%A9.zip", "\u00C3\u00A9.zip"})
    void testResolve_KeepsUriNameThatLooksLikeRawUtf8(String lastPathSegment) {
        HttpResponse<InputStream> httpResponse = mockHttpResponseNoContentDisposition(
                URI.create("http://localhost/download/" + lastPathSegment));

        String actualName = archiveNameResolver.resolve(httpResponse);

        assertThat(actualName).isEqualTo("\u00C3\u00A9.zip");
        testLogListAppenderSteps.assertNoErrorNoWarn();
    }

    @ParameterizedTest
    @ValueSource(strings = {"é%2Ftool.zip", "..%2F工具.zip", "工具%5Ctool.zip", "é/tool.zip", "é%0Atool.zip"})
    void testResolve_RejectsUnsafeNameWithRawUtf8(String fileName) {
        assertRejectedInHeader(receivedAsIso88591(fileName));
    }

    /// C1 codes as raw UTF-8, as lone bytes (96 is a dash in Windows-1252), and next to other raw UTF-8
    @ParameterizedTest
    @ValueSource(strings = {
            "\u00C2\u0080", "\u00C2\u009B", "\u00C2\u009F", "\u0080", "\u009B", "\u0096", "\u00C3\u00A9\u00C2\u009B"
    })
    void testResolve_RejectsRawC1ControlCharacter(String receivedCharacters) {
        assertRejectedInHeader("tool" + receivedCharacters + "1.zip");
    }

    private void assertRejectedInHeader(String receivedFileName) {
        assertRejected(mockHttpResponse("attachment; filename=" + receivedFileName));
        assertRejected(mockHttpResponse("attachment; filename*=UTF-8''" + receivedFileName));
        assertRejected(mockHttpResponse("attachment; filename*=ISO-8859-1''" + receivedFileName));
        assertRejected(mockHttpResponse("attachment; filename=toolfetch.zip; filename*=UTF-8''" + receivedFileName));
    }

    @Test
    void testResolve_RejectsC1ControlCharacterFromOtherDeclaredCharset() {
        assertRejected(mockHttpResponse("attachment; filename*=ISO-8859-1''" + receivedAsIso88591("é%9Btool.zip")));
    }

    /// The JDK HTTP client decodes header bytes as ISO-8859-1
    private String receivedAsIso88591(String rawUtf8) {
        return new String(rawUtf8.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
    }

    private HttpResponse<InputStream> mockHttpResponse(String contentDisposition) {
        return mockHttpResponse(URI.create("http://localhost"), contentDisposition);
    }

    private HttpResponse<InputStream> mockHttpResponseNoContentDisposition(URI uri) {
        return mockHttpResponse(uri, StringUtils.EMPTY);
    }

    private HttpResponse<InputStream> mockHttpResponseContentDispositionNoFilename(URI uri) {
        return mockHttpResponse(uri, "attachment");
    }

    private HttpResponse<InputStream> mockHttpResponse(URI uri, String contentDisposition) {
        HttpResponse<InputStream> httpResponse = mock();
        when(httpResponse.uri()).thenReturn(uri);
        HttpHeaders httpHeaders = mock();
        when(httpResponse.headers()).thenReturn(httpHeaders);
        Optional<String> oContentDisposition =
                StringUtils.isEmpty(contentDisposition) ? Optional.empty() : Optional.of(contentDisposition);
        when(httpHeaders.firstValue(CONTENT_DISPOSITION_HEADER)).thenReturn(oContentDisposition);
        return httpResponse;
    }

}
