package org.glavo.oruto.widgets.editor;

import org.jetbrains.annotations.NotNullByDefault;

/// Zero-based line and UTF-16 column.
@NotNullByDefault
public record LineColumn(int line, int columnUTF16) {}
