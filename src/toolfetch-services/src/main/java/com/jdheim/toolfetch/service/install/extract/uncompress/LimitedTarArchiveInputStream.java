/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.uncompress;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import com.jdheim.toolfetch.service.install.extract.validation.ArchiveZipBombValidator;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveStructSparse;

/// Limits the memory, CPU time and stack that TAR metadata and sparse files can use.
final class LimitedTarArchiveInputStream extends TarArchiveInputStream {

    /// The superclass calls itself for every sparse part that a single read covers.
    private static final int MAX_SPARSE_READ_SIZE = 1024;

    private static final long ATTRIBUTE_CHARGE = 16;

    private final TarMetadataLimitInputStream metadataStream;

    private int metadataDepth;

    private long largestGlobalHeaderSize;

    LimitedTarArchiveInputStream(InputStream inputStream) {
        this(new TarMetadataLimitInputStream(inputStream));
    }

    private LimitedTarArchiveInputStream(TarMetadataLimitInputStream metadataStream) {
        super(metadataStream);
        this.metadataStream = metadataStream;
    }

    /// The superclass calls this method again after every metadata entry, to get the entry that the metadata belongs to.
    @Override
    public TarArchiveEntry getNextEntry() throws IOException {
        if (metadataDepth == 0) {
            metadataStream.startEntry();
        } else {
            ArchiveZipBombValidator.validateMetadataDepth(metadataDepth);
            updateLargestGlobalHeaderSize(getCurrentEntry());
        }
        metadataStream.charge(largestGlobalHeaderSize);

        metadataDepth++;
        TarArchiveEntry entry = super.getNextEntry();
        metadataDepth--;

        if (entry != null) {
            limitAttributes(entry);
        }
        if (metadataDepth == 0) {
            metadataStream.finishEntry();
        }
        return entry;
    }

    private void updateLargestGlobalHeaderSize(TarArchiveEntry metadataEntry) {
        if (metadataEntry.isGlobalPaxHeader()) {
            largestGlobalHeaderSize = Math.max(largestGlobalHeaderSize, metadataEntry.getSize());
        }
    }

    private void limitAttributes(TarArchiveEntry entry) {
        List<TarArchiveStructSparse> sparseParts = entry.getSparseHeaders();
        int sparsePartCount = sparseParts != null ? sparseParts.size() : 0;
        int attributeCount = entry.getExtraPaxHeaders().size() + sparsePartCount;
        ArchiveZipBombValidator.validateAttributeCount(attributeCount);
        metadataStream.charge(ATTRIBUTE_CHARGE * attributeCount);
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        int maxLength = getCurrentEntry().isSparse() ? Math.min(length, MAX_SPARSE_READ_SIZE) : length;
        return super.read(buffer, offset, maxLength);
    }

}
