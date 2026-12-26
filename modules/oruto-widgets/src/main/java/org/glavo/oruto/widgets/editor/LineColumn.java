package org.glavo.oruto.widgets.editor;

import org.jetbrains.annotations.NotNullByDefault;

/// Zero-based line and UTF-16 column.
@NotNullByDefault
@SuppressWarnings("exports")
public record LineColumn(int line, int columnUtf16) {}
