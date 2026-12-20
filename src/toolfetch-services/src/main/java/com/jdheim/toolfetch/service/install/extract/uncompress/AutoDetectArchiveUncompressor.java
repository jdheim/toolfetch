/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.uncompress;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import com.jdheim.toolfetch.logging.ToolFetchLogger;
import com.jdheim.toolfetch.service.exception.SkippedArchiveException;
import com.jdheim.toolfetch.service.install.extract.model.ArchiveWithCompressorInputStream;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveException;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.archivers.ArchiveStreamFactory;
import org.apache.commons.compress.compressors.CompressorException;
import org.apache.commons.compress.compressors.CompressorInputStream;
import org.apache.commons.compress.compressors.CompressorStreamFactory;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.tuple.ImmutablePair;

public class AutoDetectArchiveUncompressor implements Uncompressor {

    private static final ToolFetchLogger LOGGER = ToolFetchLogger.getLogger(AutoDetectArchiveUncompressor.class);

    private static final CompressorStreamFactory COMPRESSOR_STREAM_FACTORY = new CompressorStreamFactory(true);

    private static final ArchiveStreamFactory ARCHIVE_STREAM_FACTORY = new ArchiveStreamFactory();

    private static final String NO_ARCHIVER_FOUND_FOR_THE_STREAM_SIGNATURE = ToolFetchLogger.message(
            "exception.archive-uncompress.no-archiver");

    /// [@Patch COMPRESS-710](https://issues.apache.org/jira/browse/COMPRESS-710)
    private static final List<String> EXCLUDED_ARCHIVERS = List.of(ArchiveStreamFactory.AR, ArchiveStreamFactory.ARJ,
            ArchiveStreamFactory.CPIO, ArchiveStreamFactory.DUMP);

    protected static CompressorStreamFactory compressorStreamFactory() {
        return COMPRESSOR_STREAM_FACTORY;
    }

    protected static ArchiveStreamFactory archiveStreamFactory() {
        return ARCHIVE_STREAM_FACTORY;
    }

    @Override
    public ArchiveWithCompressorInputStream uncompress(Path archivePath) throws IOException {
        BufferedInputStream bufferedInputStream = new BufferedInputStream(Files.newInputStream(archivePath));
        try {
            ImmutablePair<BufferedInputStream, CompressorInputStream> decompressed = createCompressorInputStream(
                    bufferedInputStream, archivePath);
            bufferedInputStream = decompressed.getLeft();
            String archiveFormat = detect(bufferedInputStream);
            ArchiveInputStream<? extends ArchiveEntry> archiveStream = createArchiveInputStream(archiveFormat,
                    bufferedInputStream);
            return new ArchiveWithCompressorInputStream(archiveStream, decompressed.getRight());
        } catch (IOException | RuntimeException failure) {
            IOUtils.closeQuietlySuppress(bufferedInputStream, failure);
            throw failure;
        }
    }

    /// Creates Compressor InputStream with `mark`/`reset` support
    ///
    /// @param bufferedInputStream InputStream with `mark`/`reset` support
    /// @param archivePath         May be used for further computation in overriding classes
    protected ImmutablePair<BufferedInputStream, CompressorInputStream> createCompressorInputStream(
            BufferedInputStream bufferedInputStream, Path archivePath) throws IOException {
        BufferedInputStream currentStream = bufferedInputStream;
        CompressorInputStream lastCompressorStream = null;
        while (true) {
            try {
                lastCompressorStream = compressorStreamFactory().createCompressorInputStream(currentStream);
                currentStream = limitDecompression(lastCompressorStream);
            } catch (CompressorException e) {
                LOGGER.log(e);
                return ImmutablePair.of(currentStream, lastCompressorStream);
            }
        }
    }

    protected static BufferedInputStream limitDecompression(CompressorInputStream compressorStream) {
        return new BufferedInputStream(new DecompressionLimitInputStream(compressorStream));
    }

    private ArchiveInputStream<? extends ArchiveEntry> createArchiveInputStream(String archiveFormat,
            BufferedInputStream bufferedInputStream) throws ArchiveException {
        if (ArchiveStreamFactory.TAR.equals(archiveFormat)) {
            return new LimitedTarArchiveInputStream(bufferedInputStream);
        }
        return archiveStreamFactory().createArchiveInputStream(archiveFormat, bufferedInputStream);
    }

    private String detect(BufferedInputStream bufferedInputStream) throws ArchiveException, SkippedArchiveException {
        String archiverName;
        try {
            archiverName = ArchiveStreamFactory.detect(bufferedInputStream);
        } catch (ArchiveException e) {
            if (NO_ARCHIVER_FOUND_FOR_THE_STREAM_SIGNATURE.equals(e.getMessage())) {
                LOGGER.log(e);
                throw new SkippedArchiveException();
            }
            throw e;
        }
        if (EXCLUDED_ARCHIVERS.contains(archiverName)) {
            throw new ArchiveException(NO_ARCHIVER_FOUND_FOR_THE_STREAM_SIGNATURE);
        }
        return archiverName;
    }

    protected boolean isArchive(Path archivePath, String archiveSuffix) {
        return archivePath.toString().toLowerCase(Locale.ROOT).endsWith(archiveSuffix);
    }

}
