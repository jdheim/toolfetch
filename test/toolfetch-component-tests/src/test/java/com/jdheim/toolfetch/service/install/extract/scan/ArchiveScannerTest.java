/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.scan;

import static com.jdheim.toolfetch.step.archive.ArchiveSteps.addSparseTarFile;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.addTarDir;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.addTarEntry;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.addTarFile;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.addTarMetadataChain;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.addTarPaxHeader;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.createTar;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.createTarBr;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.createTarGz;
import static com.jdheim.toolfetch.step.archive.ArchiveSteps.paxRecord;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;
import com.jdheim.toolfetch.service.install.extract.uncompress.Uncompressor;
import com.jdheim.toolfetch.step.archive.ArchiveSteps;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.apache.commons.compress.archivers.zip.UnixStat;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

/// Component Tests for [ArchiveScanner]
class ArchiveScannerTest {

    /// Every hostile archive is finite, so a scan without limits also ends soon after the timeout.
    private static final int TIMEOUT_SECONDS = 30;

    private static final int MIB = 1024 * 1024;

    private static final int INCOMPRESSIBLE_SIZE = 1_060_000;

    private static final long ZEROS_OVER_RATIO = 130L * MIB;

    private static final String LAYER_RATIO_MESSAGE = "Possible zip bomb: archive has an unsafe compression ratio "
            + "\"100\\.0\\d\" \\(compressed size = 1 MB, extracted size = 1\\d\\d MB\\)";

    private static final String ENTRY_METADATA_MESSAGE = "Possible zip bomb: archive metadata exceeds 1 MB";

    private static final String TOTAL_METADATA_MESSAGE = "Possible zip bomb: archive metadata exceeds 32 MB";

    private static final String NAME_TOO_LONG_MESSAGE = "Possible zip bomb: archive entry name exceeds 4096 bytes";

    private static final String NAME_TOO_DEEP_MESSAGE = "Possible zip bomb: archive entry name has more than 100 path segments";

    ArchiveScanner archiveScanner;

    Uncompressor uncompressor;

    ArchiveScanner streamScanner;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        archiveScanner = new ArchiveScanner();
        uncompressor = mock();
        streamScanner = new ArchiveScanner(uncompressor);
    }

    @Test
    void testScan_IgnoresUnreadableStreamEntryWhenDeterminingRoot() throws IOException {
        Path archive = Files.createFile(tempDir.resolve("tool.tar"));
        ArchiveWithCompressorInputStream stream = mock();
        TarArchiveEntry unreadable = new TarArchiveEntry("unreadable");
        TarArchiveEntry readable = new TarArchiveEntry("pkg/tool");
        when(uncompressor.uncompress(archive)).thenReturn(stream);
        when(stream.getNextEntry()).thenReturn(unreadable, readable, null);
        when(stream.canReadEntryData(readable)).thenReturn(true);

        assertThat(streamScanner.scan(archive).topLevelDir()).isEqualTo("pkg/");
    }

    @Test
    void testScan_CollectsZipModesAfterRootEntry() throws IOException {
        Path archive = Files.write(tempDir.resolve("sample1.zip"), ArchiveSteps.readTestFile("/archive/zip/sample1.zip"));

        ScanResult result = archiveScanner.scan(archive);

        assertThat(result.zipModes()).hasSize(1)
                .containsValue(UnixStat.LINK_FLAG | UnixStat.DEFAULT_LINK_PERM);
    }

    @Test
    void testScan_UsesArchiveSeparatorsForWindowsParentPath() throws IOException {
        Path archive = tempDir.resolve("tool.zip");
        try (ZipArchiveOutputStream out = new ZipArchiveOutputStream(Files.newOutputStream(archive))) {
            out.putArchiveEntry(new ZipArchiveEntry("pkg/bin/tool"));
            out.write(1);
            out.closeArchiveEntry();
        }
        Path entryPath = mock();
        Path parent = mock();
        FileSystem fileSystem = mock();
        when(entryPath.getParent()).thenReturn(parent);
        when(parent.toString()).thenReturn("pkg\\bin");
        when(parent.getFileSystem()).thenReturn(fileSystem);
        when(fileSystem.getSeparator()).thenReturn("\\");
        try (MockedStatic<Path> paths = mockStatic(CALLS_REAL_METHODS)) {
            paths.when(() -> Path.of("pkg/bin/tool")).thenReturn(entryPath);

            ScanResult result = archiveScanner.scan(archive);

            assertThat(result.topLevelDir()).isEqualTo("pkg/bin/");
        }
    }

    @ParameterizedTest
    @CsvSource({"755, true", "654, true", "644, false", "444, false", "645, false", "0, false"})
    void testScan_RetainsOnlyExecutableZipFileModes(String octalPermissions, boolean executable) throws IOException {
        Path archive = tempDir.resolve("tool.zip");
        int mode = UnixStat.FILE_FLAG | Integer.parseInt(octalPermissions, 8);
        try (ZipArchiveOutputStream out = new ZipArchiveOutputStream(Files.newOutputStream(archive))) {
            ZipArchiveEntry entry = new ZipArchiveEntry("tool");
            entry.setUnixMode(mode);
            out.putArchiveEntry(entry);
            out.write(1);
            out.closeArchiveEntry();
        }

        ScanResult result = archiveScanner.scan(archive);

        if (executable) {
            assertThat(result.zipModes()).containsValue(mode);
        } else {
            assertThat(result.zipModes()).isEmpty();
        }
    }

    @Test
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsSkippedDataOverCompressionRatio() {
        Path archive = tempDir.resolve("tool.tar.gz");
        createTarGz(archive, tar -> {
            addTarEntry(tar, "tool/zeros", TarConstants.LF_NORMAL, ArchiveSteps.incompressibleBytes(INCOMPRESSIBLE_SIZE),
                    ZEROS_OVER_RATIO);
            addTarFile(tar, "tool/last", "x");
        });

        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> archiveScanner.scan(archive))
                .withMessageMatching(LAYER_RATIO_MESSAGE);
    }

    @Test
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsSkippedBrotliDataOverCompressionRatio() {
        Path archive = tempDir.resolve("tool.tar.br");
        createTarBr(archive, "tool/zeros", ArchiveSteps.incompressibleBytes(INCOMPRESSIBLE_SIZE), 8);

        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> archiveScanner.scan(archive))
                .withMessageMatching(LAYER_RATIO_MESSAGE);
    }

    /// The inner layer has no output until its last member, so only a check of the outer layer can stop this archive.
    @Test
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsOuterLayerOverCompressionRatioDuringDetection() throws IOException {
        int memberDataSize = 65_000;
        Path inner = tempDir.resolve("inner.tar.gz");
        createTarGz(inner, tar -> addTarFile(tar, "tool/tool", "x"));
        Path archive = tempDir.resolve("tool.tar.gz.gz");
        try (OutputStream out = new GzipCompressorOutputStream(Files.newOutputStream(archive))) {
            byte[] incompressible = ArchiveSteps.incompressibleBytes(memberDataSize);
            for (int i = 0; i < INCOMPRESSIBLE_SIZE / memberDataSize + 1; i++) {
                ArchiveSteps.writeEmptyGzipMember(out, incompressible);
            }
            for (int i = 0; i < ZEROS_OVER_RATIO / memberDataSize; i++) {
                ArchiveSteps.writeEmptyGzipMember(out, new byte[memberDataSize]);
            }
            Files.copy(inner, out);
        }

        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> archiveScanner.scan(archive))
                .withMessageMatching(LAYER_RATIO_MESSAGE);
    }

    @Test
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsSparseDataOverTotalSize() {
        String realSize = String.valueOf(10L * 1024 * MIB + 1);

        testScan_RejectsTar("Possible zip bomb: extracted archive exceeds 10 GB", tar -> {
            addTarPaxHeader(tar, TarConstants.LF_PAX_EXTENDED_HEADER_LC,
                    paxRecord("SCHILY.filetype", "sparse") + paxRecord("SCHILY.realsize", realSize)
                            + paxRecord("GNU.sparse.map", realSize + ",0"));
            addTarFile(tar, "tool/sparse", "");
        });
    }

    @Test
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsCutOffSparseFileWithManyParts() {
        int parts = 4990;
        Path archive = tempDir.resolve("tool.tar");
        createTar(archive, tar -> addSparseTarFile(tar, "tool/sparse", parts, 1, 1));
        ArchiveSteps.cutOffLastTarData(archive, parts);

        assertThatExceptionOfType(EOFException.class).isThrownBy(() -> archiveScanner.scan(archive))
                .withMessage("Truncated TAR archive");
    }

    @ParameterizedTest
    @ValueSource(bytes = {TarConstants.LF_GNUTYPE_LONGNAME, TarConstants.LF_GNUTYPE_LONGLINK})
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsOversizedLongNameOrLink(byte type) {
        testScan_RejectsTarGz(ENTRY_METADATA_MESSAGE, tar -> {
            addTarEntry(tar, "metadata", type, new byte[0], 2 * MIB);
            addTarFile(tar, "tool/tool", "x");
        });
    }

    @ParameterizedTest
    @ValueSource(bytes = {TarConstants.LF_PAX_EXTENDED_HEADER_LC, TarConstants.LF_PAX_GLOBAL_EXTENDED_HEADER})
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsOversizedPaxHeader(byte type) {
        testScan_RejectsTarGz(ENTRY_METADATA_MESSAGE, tar -> {
            addTarPaxHeader(tar, type, paxRecord("comment", "a".repeat(MIB)));
            addTarFile(tar, "tool/tool", "x");
        });
    }

    @Test
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsOversizedSparseMap() {
        testScan_RejectsTarGz(ENTRY_METADATA_MESSAGE, tar -> addSparseTarFile(tar, "tool/sparse", 300_000, 0, 0));
    }

    @Test
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsTooManySparseParts() {
        testScan_RejectsTarGz("Possible zip bomb: archive entry has more than 5000 headers or sparse parts",
                tar -> addSparseTarFile(tar, "tool/sparse", 5001, 0, 0));
    }

    @Test
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsTooManyPaxHeaders() {
        testScan_RejectsTarGz("Possible zip bomb: archive entry has more than 5000 headers or sparse parts", tar -> {
            addTarPaxHeader(tar, TarConstants.LF_PAX_EXTENDED_HEADER_LC, differentPaxRecords(5001));
            addTarFile(tar, "tool/tool", "x");
        });
    }

    @ParameterizedTest
    @ValueSource(bytes = {
            TarConstants.LF_GNUTYPE_LONGNAME, TarConstants.LF_GNUTYPE_LONGLINK, TarConstants.LF_PAX_EXTENDED_HEADER_LC,
            TarConstants.LF_PAX_GLOBAL_EXTENDED_HEADER
    })
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsDeeplyNestedMetadata(byte type) {
        testScan_RejectsTarGz("Possible zip bomb: archive has more than 100 nested metadata entries", tar -> {
            addTarMetadataChain(tar, type, 101);
            addTarFile(tar, "tool/tool", "x");
        });
    }

    @Test
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsMetadataOfManyEntriesOverTotalSize() {
        String paxRecord = paxRecord("comment", "a".repeat(1_040_000));

        testScan_RejectsTarGz(TOTAL_METADATA_MESSAGE, tar -> {
            for (int i = 0; i < 33; i++) {
                addTarPaxHeader(tar, TarConstants.LF_PAX_EXTENDED_HEADER_LC, paxRecord);
                addTarFile(tar, "tool/tool" + i, "x");
            }
        });
    }

    @Test
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsManyGlobalHeadersRepeatedForEveryFolder() {
        testScan_RejectsRepeatedGlobalHeaders(500, differentPaxRecords(4990));
    }

    @Test
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsLongGlobalHeaderRepeatedForEveryFolder() {
        testScan_RejectsRepeatedGlobalHeaders(40, paxRecord("comment", "a".repeat(990_000)));
    }

    @Test
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsLongGlobalHeaderFollowedByShortOneRepeatedForEveryFolder() {
        testScan_RejectsRepeatedGlobalHeaders(40, paxRecord("comment", "a".repeat(990_000)), paxRecord("x", "y"));
    }

    private void testScan_RejectsRepeatedGlobalHeaders(int folders, String... globalHeaders) {
        testScan_RejectsTarGz(TOTAL_METADATA_MESSAGE, tar -> {
            for (String globalHeader : globalHeaders) {
                addTarPaxHeader(tar, TarConstants.LF_PAX_GLOBAL_EXTENDED_HEADER, globalHeader);
            }
            for (int i = 0; i < folders; i++) {
                addTarDir(tar, "tool/folder/");
            }
        });
    }

    private String differentPaxRecords(int count) {
        return IntStream.range(0, count).mapToObj(i -> paxRecord("key" + i, "a")).collect(Collectors.joining());
    }

    private void testScan_RejectsTar(String message, Consumer<TarArchiveOutputStream> tarEntries) {
        Path archive = tempDir.resolve("tool.tar");
        createTar(archive, tarEntries);
        testScan_Rejects(archive, message);
    }

    private void testScan_RejectsTarGz(String message, Consumer<TarArchiveOutputStream> tarEntries) {
        Path archive = tempDir.resolve("tool.tar.gz");
        createTarGz(archive, tarEntries);
        testScan_Rejects(archive, message);
    }

    private void testScan_Rejects(Path archive, String message) {
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> archiveScanner.scan(archive))
                .withMessage(message);
    }

    @Test
    void testScan_RejectsTooLongZipFileName() throws IOException {
        testScan_RejectsZipFileName(ArchiveSteps.entryNameWithBytes(4097), NAME_TOO_LONG_MESSAGE);
    }

    @Test
    void testScan_RejectsTooDeepZipFileName() throws IOException {
        testScan_RejectsZipFileName(ArchiveSteps.entryNameWithSegments(101), NAME_TOO_DEEP_MESSAGE);
    }

    /// The name in the local header is valid, so only a check of the name from `ZipFile` can reject the archive.
    private void testScan_RejectsZipFileName(String name, String message) throws IOException {
        testScan_RejectsZip(ArchiveSteps.createZipWithTwoNames(name, "tool", "x"), message);
    }

    @Test
    void testScan_RejectsTooLongZipFolderName() throws IOException {
        testScan_RejectsZipFolderName("a".repeat(4096) + "/", NAME_TOO_LONG_MESSAGE);
    }

    @Test
    void testScan_RejectsTooDeepZipFolderName() throws IOException {
        testScan_RejectsZipFolderName("a/".repeat(101), NAME_TOO_DEEP_MESSAGE);
    }

    private void testScan_RejectsZipFolderName(String name, String message) throws IOException {
        testScan_RejectsZip(ArchiveSteps.createZip(zip -> ArchiveSteps.addZipEntryDir(zip, name)), message);
    }

    private void testScan_RejectsZip(byte[] zip, String message) throws IOException {
        testScan_Rejects(Files.write(tempDir.resolve("tool.zip"), zip), message);
    }

    @Test
    void testScan_RejectsTooLongTarName() {
        testScan_RejectsTarGz(NAME_TOO_LONG_MESSAGE, tar -> addTarFile(tar, ArchiveSteps.entryNameWithBytes(4097), "x"));
    }

    @Test
    void testScan_RejectsTooDeepTarName() {
        testScan_RejectsTarGz(NAME_TOO_DEEP_MESSAGE, tar -> addTarFile(tar, ArchiveSteps.entryNameWithSegments(101), "x"));
    }

    /// The name breaks both limits, and either message is fine.
    @Test
    @Timeout(value = TIMEOUT_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void testScan_RejectsExtremelyDeepSecondTarName() {
        Path archive = tempDir.resolve("tool.tar.gz");
        createTarGz(archive, tar -> {
            addTarFile(tar, "a/b/tool", "x");
            addTarPaxHeader(tar, TarConstants.LF_PAX_EXTENDED_HEADER_LC,
                    paxRecord("path", ArchiveSteps.entryNameWithSegments(20_001)));
            addTarFile(tar, "deep", "x");
        });

        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> archiveScanner.scan(archive))
                .withMessageStartingWith("Possible zip bomb: archive entry name ");
    }

    @Test
    void testScan_AcceptsLongestNames() throws IOException {
        testScan_AcceptsName(ArchiveSteps.entryNameWithBytes(4096));
    }

    @Test
    void testScan_AcceptsDeepestNames() throws IOException {
        testScan_AcceptsName(ArchiveSteps.entryNameWithSegments(100));
    }

    private void testScan_AcceptsName(String name) throws IOException {
        String folder = name.substring(0, name.lastIndexOf('/') + 1);
        Path zip = Files.write(tempDir.resolve("tool.zip"),
                ArchiveSteps.createZip(out -> ArchiveSteps.addZipEntryFile(out, name, "x")));
        Path tar = tempDir.resolve("tool.tar.gz");
        createTarGz(tar, out -> addTarFile(out, name, "x"));

        assertThat(archiveScanner.scan(zip).topLevelDir()).isEqualTo(folder);
        assertThat(archiveScanner.scan(tar).topLevelDir()).isEqualTo(folder);
    }

}
