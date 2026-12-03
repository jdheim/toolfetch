/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.model;

import java.io.IOException;
import com.jdheim.toolfetch.service.install.extract.validation.ArchiveZipBombValidator;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.compressors.CompressorInputStream;
import org.apache.commons.compress.utils.InputStreamStatistics;
import org.jspecify.annotations.Nullable;

public class ArchiveWithCompressorInputStream implements AutoCloseable, InputStreamStatistics {

    private final ArchiveInputStream<? extends ArchiveEntry> archiveStream;

    private final @Nullable InputStreamStatistics statistics;

    @SuppressFBWarnings(value = "EI_EXPOSE_REP2",
            justification = "Streams are intentionally stored. Cannot be defensively copied")
    public ArchiveWithCompressorInputStream(ArchiveInputStream<? extends ArchiveEntry> archiveStream,
            @Nullable CompressorInputStream lastCompressorStream) {
        this.archiveStream = archiveStream;
        statistics = selectStatistics(archiveStream, lastCompressorStream);
    }

    /// Security Hotspot (java:S5042): expanding archives requires resource limits. See [ArchiveZipBombValidator].
    @SuppressWarnings("java:S5042")
    public ArchiveEntry getNextEntry() throws IOException {
        return archiveStream.getNextEntry();
    }

    public boolean canReadEntryData(final ArchiveEntry archiveEntry) {
        return archiveStream.canReadEntryData(archiveEntry);
    }

    public int read(byte[] buffer) throws IOException {
        return archiveStream.read(buffer);
    }

    private static @Nullable InputStreamStatistics selectStatistics(ArchiveInputStream<? extends ArchiveEntry> archiveStream,
            @Nullable CompressorInputStream lastCompressorStream) {
        if (archiveStream instanceof InputStreamStatistics archiveStatistics) {
            return archiveStatistics;
        }
        if (lastCompressorStream instanceof InputStreamStatistics compressorStatistics) {
            return compressorStatistics;
        }
        return null;
    }

    public boolean hasInputStreamStatistics() {
        return statistics != null;
    }

    @Override
    public long getCompressedCount() {
        return statistics != null ? statistics.getCompressedCount() : 0;
    }

    @Override
    public long getUncompressedCount() {
        return statistics != null ? statistics.getUncompressedCount() : 0;
    }

    @Override
    public void close() throws IOException {
        archiveStream.close();
    }

}
