/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.step.archive;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.Consumer;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.compressors.CompressorException;
import org.apache.commons.compress.compressors.CompressorStreamFactory;
import org.apache.commons.compress.compressors.brotli.BrotliUtils;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;

public final class ArchiveSteps {

    private static final String BROTLI_SUFFIX = ".br";

    private static final int END_OF_TAR_SIZE = 2 * TarConstants.DEFAULT_RCDSIZE;

    private static final int WRITE_BUFFER_SIZE = 64 * 1024;

    /// Size of the record that ends a ZIP without a comment
    private static final int END_OF_ZIP_SIZE = 22;

    private static final int CENTRAL_DIRECTORY_OFFSET_POSITION = 16;

    private static final int GZIP_SUBFIELD_HEADER_SIZE = 4;

    private static final int GZIP_HEADER_SIZE = 12;

    private static final int BROTLI_ZERO_RUN_SIZE = 16 * 1024 * 1024;

    /// Brotli meta-block (RFC 7932, section 9.2) with a single command: copy 16 MiB from 4 bytes back, the initial "last
    /// distance". An empty metadata block follows, which only fills up the last byte.
    private static final byte[] BROTLI_ZERO_RUN = {
            (byte) 0xfc, (byte) 0xff, (byte) 0xff, 7, 0, 2, 32,
            14, 11, 64, (byte) 0xf7, (byte) 0xfe, (byte) 0xdf, 0
    };

    /// Brotli meta-block that is the last one and empty
    private static final byte BROTLI_END = 3;

    private ArchiveSteps() {
        throw new AssertionError();
    }

    public static byte[] readTestFile(Path path) {
        try (InputStream in = Files.newInputStream(path)) {
            assertThat(in).withFailMessage("Test File not found: " + path).isNotNull();
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static byte[] readTestFile(String path) {
        return readTestFile(path, null);
    }

    public static byte[] readTestFile(String path, @Nullable String expectedCompressorName) {
        try (InputStream in = ArchiveSteps.class.getResourceAsStream(path)) {
            assertThat(in).withFailMessage("Test File not found: " + path).isNotNull();
            byte[] data = in.readAllBytes();
            assertCompressorName(path, expectedCompressorName, data);
            return data;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void assertCompressorName(String path, @Nullable String expectedCompressorName, byte[] data) throws
            CompressorException {
        try {
            String compressorName = CompressorStreamFactory.detect(new ByteArrayInputStream(data));
            assertThat(compressorName).isEqualTo(expectedCompressorName);
        } catch (CompressorException e) {
            if (path.toLowerCase(Locale.ROOT).endsWith(BROTLI_SUFFIX)) {
                assertThat(BrotliUtils.isBrotliCompressionAvailable()).isTrue();
            } else if (StringUtils.isNotEmpty(expectedCompressorName)) {
                throw e;
            }
        }
    }

    public static byte[] createZip(Consumer<ZipArchiveOutputStream> zipEntries) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipArchiveOutputStream zaos = new ZipArchiveOutputStream(baos)) {
            zipEntries.accept(zaos);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return baos.toByteArray();
    }

    public static void addZipEntryFile(ZipArchiveOutputStream zaos, String path, String content) {
        byte[] data = content.getBytes(StandardCharsets.UTF_8);
        ZipArchiveEntry archiveEntry = new ZipArchiveEntry(path);
        archiveEntry.setSize(data.length);
        try {
            zaos.putArchiveEntry(archiveEntry);
            zaos.write(data);
            zaos.closeArchiveEntry();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void addZipEntryDir(ZipArchiveOutputStream zaos, String path) {
        if (!path.endsWith("/")) {
            path += "/";
        }
        ZipArchiveEntry archiveEntry = new ZipArchiveEntry(path);
        try {
            zaos.putArchiveEntry(archiveEntry);
            zaos.closeArchiveEntry();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /// Creates a ZIP with one file that has two names. `ZipFile` reads the name in the central directory, while streams read
    /// the name in the local header.
    public static byte[] createZipWithTwoNames(String centralName, String localName, String content) {
        byte[] centralZip = createZip(zaos -> addZipEntryFile(zaos, centralName, content));
        byte[] localZip = createZip(zaos -> addZipEntryFile(zaos, localName, content));
        int centralDirectorySize = centralZip.length - centralDirectoryOffset(centralZip);
        int localEntrySize = centralDirectoryOffset(localZip);
        ByteBuffer zip = ByteBuffer.allocate(localEntrySize + centralDirectorySize)
                .order(ByteOrder.LITTLE_ENDIAN)
                .put(localZip, 0, localEntrySize)
                .put(centralZip, centralZip.length - centralDirectorySize, centralDirectorySize);
        zip.putInt(centralDirectoryOffsetPosition(zip.array()), localEntrySize);
        return zip.array();
    }

    private static int centralDirectoryOffset(byte[] zip) {
        return ByteBuffer.wrap(zip).order(ByteOrder.LITTLE_ENDIAN).getInt(centralDirectoryOffsetPosition(zip));
    }

    private static int centralDirectoryOffsetPosition(byte[] zip) {
        return zip.length - END_OF_ZIP_SIZE + CENTRAL_DIRECTORY_OFFSET_POSITION;
    }

    /// Returns the name of a file in one folder
    public static String entryNameWithBytes(int bytes) {
        String fileName = "/tool";
        return "a".repeat(bytes - fileName.length()) + fileName;
    }

    /// Returns the name of a file in nested folders
    public static String entryNameWithSegments(int segments) {
        return "a/".repeat(segments - 1) + "tool";
    }

    public static void createTar(Path archive, Consumer<TarArchiveOutputStream> tarEntries) {
        try {
            createTar(Files.newOutputStream(archive), tarEntries);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void createTarGz(Path archive, Consumer<TarArchiveOutputStream> tarEntries) {
        try {
            createTar(new GzipCompressorOutputStream(Files.newOutputStream(archive)), tarEntries);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /// Creates a TAR with one file, whose data is the content followed by runs of 16 MiB of zeros. There is no Brotli encoder, so
    /// the content is stored uncompressed and each run is a prepared meta-block. The content must have 1 to 15 MiB, because the
    /// size in the Brotli header always takes 6 nibbles.
    public static void createTarBr(Path archive, String name, byte[] content, int zeroRuns) {
        TarArchiveEntry entry = new TarArchiveEntry(name);
        entry.setSize(content.length + (long) zeroRuns * BROTLI_ZERO_RUN_SIZE);
        byte[] tarStart = new byte[TarConstants.DEFAULT_RCDSIZE + roundUpToTarRecord(content.length) + END_OF_TAR_SIZE];
        entry.writeEntryHeader(tarStart);
        System.arraycopy(content, 0, tarStart, TarConstants.DEFAULT_RCDSIZE, content.length);
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(archive))) {
            out.write(brotliStoredHeader(tarStart.length));
            out.write(tarStart);
            for (int i = 0; i < zeroRuns; i++) {
                out.write(BROTLI_ZERO_RUN);
            }
            out.write(BROTLI_END);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /// Returns the start of a Brotli stream whose first meta-block is uncompressed. From the lowest bit: window size (1 bit),
    /// not the last block (1), size in 6 nibbles (2), size - 1 (24), uncompressed (1).
    private static byte[] brotliStoredHeader(int size) {
        int header = 2 << 2 | (size - 1) << 4 | 1 << 28;
        return ByteBuffer.allocate(Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN).putInt(header).array();
    }

    private static void createTar(OutputStream out, Consumer<TarArchiveOutputStream> tarEntries) throws IOException {
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(new BufferedOutputStream(out, WRITE_BUFFER_SIZE))) {
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            tarEntries.accept(tar);
        }
    }

    public static void addTarFile(TarArchiveOutputStream tar, String name, String content) {
        addTarEntry(tar, name, TarConstants.LF_NORMAL, content.getBytes(StandardCharsets.UTF_8));
    }

    public static void addTarDir(TarArchiveOutputStream tar, String name) {
        addTarEntry(tar, name, TarConstants.LF_DIR, new byte[0]);
    }

    public static void addTarEntry(TarArchiveOutputStream tar, String name, byte type, byte[] content) {
        addTarEntry(tar, name, type, content, 0);
    }

    /// Adds an entry of any type, also a metadata entry, whose data is the content followed by zeros.
    public static void addTarEntry(TarArchiveOutputStream tar, String name, byte type, byte[] content, long trailingZeros) {
        TarArchiveEntry entry = new TarArchiveEntry(name, type) {
            // Keeps TarArchiveOutputStream from replacing the given content of a global PAX header
            @Override
            public boolean isGlobalPaxHeader() {
                return false;
            }
        };
        entry.setSize(content.length + trailingZeros);
        try {
            tar.putArchiveEntry(entry);
            tar.write(content);
            writeZeros(tar, trailingZeros);
            tar.closeArchiveEntry();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /// Adds metadata entries that all describe the next entry. Their names or comments are as short as possible.
    public static void addTarMetadataChain(TarArchiveOutputStream tar, byte type, int count) {
        boolean longNameOrLink = type == TarConstants.LF_GNUTYPE_LONGNAME || type == TarConstants.LF_GNUTYPE_LONGLINK;
        byte[] content = (longNameOrLink ? "a" : paxRecord("comment", "a")).getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < count; i++) {
            addTarEntry(tar, "metadata", type, content);
        }
    }

    public static void addTarPaxHeader(TarArchiveOutputStream tar, byte type, String paxRecords) {
        addTarEntry(tar, "pax", type, paxRecords.getBytes(StandardCharsets.UTF_8));
    }

    /// Adds a sparse file (PAX format 1.0). Each part is a gap, which is not stored, followed by data.
    public static void addSparseTarFile(TarArchiveOutputStream tar, String name, int parts, int gapSize, int dataSize) {
        int partSize = gapSize + dataSize;
        addTarPaxHeader(tar, TarConstants.LF_PAX_EXTENDED_HEADER_LC,
                paxRecord("GNU.sparse.major", "1") + paxRecord("GNU.sparse.minor", "0") + paxRecord("GNU.sparse.name", name)
                        + paxRecord("GNU.sparse.realsize", String.valueOf((long) parts * partSize)));
        StringBuilder sparseMap = new StringBuilder().append(parts).append('\n');
        for (int i = 0; i < parts; i++) {
            sparseMap.append((long) i * partSize + gapSize).append('\n').append(dataSize).append('\n');
        }
        byte[] map = sparseMap.toString().getBytes(StandardCharsets.UTF_8);
        int mapSize = roundUpToTarRecord(map.length);
        byte[] content = Arrays.copyOf(map, mapSize + parts * dataSize);
        Arrays.fill(content, mapSize, content.length, (byte) 'x');
        addTarEntry(tar, name, TarConstants.LF_NORMAL, content);
    }

    /// Returns the extracted content of a file added by [#addSparseTarFile]
    public static byte[] sparseFileContent(int parts, int gapSize, int dataSize) {
        int partSize = gapSize + dataSize;
        byte[] content = new byte[parts * partSize];
        for (int i = 0; i < parts; i++) {
            Arrays.fill(content, i * partSize + gapSize, (i + 1) * partSize, (byte) 'x');
        }
        return content;
    }

    /// Cuts off the end of a TAR whose last entry holds the given number of data bytes, so that these bytes are missing
    public static void cutOffLastTarData(Path archive, int dataSize) {
        try (FileChannel channel = FileChannel.open(archive, StandardOpenOption.WRITE)) {
            channel.truncate(channel.size() - END_OF_TAR_SIZE - roundUpToTarRecord(dataSize));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int roundUpToTarRecord(int size) {
        return Math.ceilDiv(size, TarConstants.DEFAULT_RCDSIZE) * TarConstants.DEFAULT_RCDSIZE;
    }

    /// Returns `length key=value\n`, where the length includes its own digits
    public static String paxRecord(String key, String value) {
        String record = " " + key + "=" + value + "\n";
        int recordSize = record.getBytes(StandardCharsets.UTF_8).length;
        int length = recordSize;
        while (length != recordSize + String.valueOf(length).length()) {
            length = recordSize + String.valueOf(length).length();
        }
        return length + record;
    }

    /// Writes a gzip member that decompresses to nothing, but holds the given data in its header
    public static void writeEmptyGzipMember(OutputStream out, byte[] headerData) {
        int extraFieldSize = GZIP_SUBFIELD_HEADER_SIZE + headerData.length;
        byte[] header = ByteBuffer.allocate(GZIP_HEADER_SIZE + extraFieldSize)
                .order(ByteOrder.LITTLE_ENDIAN)
                .put(new byte[]{0x1f, (byte) 0x8b, 8, 4, 0, 0, 0, 0, 0, 0})
                .putShort((short) extraFieldSize)
                .put(new byte[]{'T', 'F'})
                .putShort((short) headerData.length)
                .put(headerData)
                .array();
        byte[] emptyDeflateBlockAndTrailer = {3, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        try {
            out.write(header);
            out.write(emptyDeflateBlockAndTrailer);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void writeZeros(OutputStream out, long count) throws IOException {
        byte[] zeros = new byte[WRITE_BUFFER_SIZE];
        for (long remaining = count; remaining > 0; remaining -= zeros.length) {
            out.write(zeros, 0, (int) Math.min(remaining, zeros.length));
        }
    }

    /// Returns data that cannot be compressed and is the same on every run
    public static byte[] incompressibleBytes(int size) {
        ByteBuffer bytes = ByteBuffer.allocate(size);
        for (int counter = 0; bytes.hasRemaining(); counter++) {
            byte[] digest = DigestUtils.sha256(String.valueOf(counter));
            bytes.put(digest, 0, Math.min(digest.length, bytes.remaining()));
        }
        return bytes.array();
    }

    public static String computeMessageDigest(Path path, String algorithm) {
        try (InputStream in = Files.newInputStream(path)) {
            return new DigestUtils(algorithm).digestAsHex(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static String computeMessageDigest(byte[] bytes, String algorithm) {
        try (InputStream in = new ByteArrayInputStream(bytes)) {
            return new DigestUtils(algorithm).digestAsHex(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
