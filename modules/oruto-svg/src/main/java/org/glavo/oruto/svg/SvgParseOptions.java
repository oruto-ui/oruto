package org.glavo.oruto.svg;

import org.jetbrains.annotations.NotNullByDefault;

/// Safety limits and unit resolution settings for parsing an SVG document.
@SuppressWarnings("exports")
@NotNullByDefault
public record SvgParseOptions(
        int maxNestingDepth, int maxNodes, int maxUseDepth, float defaultDpi, int maxDocumentBytes) {
    /// Default maximum raw or decompressed SVG document size (16 MiB).
    public static final int DEFAULT_MAX_DOCUMENT_BYTES = 16 * 1024 * 1024;

    /// Safe default options suitable for untrusted SVG input.
    public static final SvgParseOptions DEFAULT =
            new SvgParseOptions(64, 50_000, 16, 96f, DEFAULT_MAX_DOCUMENT_BYTES);

    /// Creates parse options using {@link #DEFAULT_MAX_DOCUMENT_BYTES}.
    public SvgParseOptions(int maxNestingDepth, int maxNodes, int maxUseDepth, float defaultDpi) {
        this(maxNestingDepth, maxNodes, maxUseDepth, defaultDpi, DEFAULT_MAX_DOCUMENT_BYTES);
    }

    /// Validates that all limits and DPI values are strictly positive and finite.
    public SvgParseOptions {
        if (maxNestingDepth <= 0) {
            throw new IllegalArgumentException("maxNestingDepth must be positive");
        }
        if (maxNodes <= 0) {
            throw new IllegalArgumentException("maxNodes must be positive");
        }
        if (maxUseDepth <= 0) {
            throw new IllegalArgumentException("maxUseDepth must be positive");
        }
        if (!Float.isFinite(defaultDpi) || defaultDpi <= 0f) {
            throw new IllegalArgumentException("defaultDpi must be positive and finite");
        }
        if (maxDocumentBytes <= 0) {
            throw new IllegalArgumentException("maxDocumentBytes must be positive");
        }
    }
}
