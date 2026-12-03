/*
 * Copyright 2026 JDHeim.com
 * SPDX-License-Identifier: Apache-2.0
 */

package com.jdheim.toolfetch.service.install.extract.uncompress;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import org.apache.commons.compress.compressors.CompressorInputStream;
import org.apache.commons.compress.compressors.CompressorStreamFactory;
import org.apache.commons.compress.compressors.pack200.Pack200CompressorInputStream;
import org.apache.commons.lang3.tuple.ImmutablePair;

public class Pack200ArchiveUncompressor extends AutoDetectArchiveUncompressor {

    private static final String PACK200_SUFFIX = ".pack";

    private static final String PACK200_GZIP_SUFFIX = ".pack.gz";

    @Override
    public boolean isApplicable(Path archivePath) {
        return isPack200(archivePath) || isPack200Gz(archivePath);
    }

    @Override
    protected ImmutablePair<BufferedInputStream, CompressorInputStream> createCompressorInputStream(
            BufferedInputStream bufferedInputStream, Path archivePath) throws IOException {
        if (isPack200(archivePath)) {
            return ImmutablePair.of(getPack200InputStream(bufferedInputStream), null);
        }
        if (isPack200Gz(archivePath)) {
            CompressorInputStream compressorStream = compressorStreamFactory().createCompressorInputStream(bufferedInputStream);
            return ImmutablePair.of(getPack200InputStream(new BufferedInputStream(compressorStream)), compressorStream);
        }
        return ImmutablePair.of(bufferedInputStream, null);
    }

    private boolean isPack200(Path archivePath) {
        return isArchive(archivePath, PACK200_SUFFIX);
    }

    private boolean isPack200Gz(Path archivePath) {
        return isArchive(archivePath, PACK200_GZIP_SUFFIX);
    }

    /// See [The Pack200 package](https://commons.apache.org/proper/commons-compress/pack200.html).
    /// The Pack200 API consumes its input completely in a single operation.
    /// Because of this Pack200CompressorInputStream's constructor will immediately unpack the stream,
    /// cache the results and provide an input stream to the cache.
    /// This means we cannot use [CompressorStreamFactory#detect(InputStream)]
    private BufferedInputStream getPack200InputStream(BufferedInputStream bufferedInputStream) throws IOException {
        return new BufferedInputStream(new Pack200CompressorInputStream(bufferedInputStream));
    }

}
