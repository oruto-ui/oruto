package org.glavo.oruto.i18n.compiler;

import org.jetbrains.annotations.*;
/// A source diagnostic with one-based coordinates.
@NotNullByDefault
@SuppressWarnings("exports")
public final class I18nCompileException extends IllegalArgumentException {
    /// Source file or logical input name.
    private final String file;
    /// One-based line.
    private final int line;
    /// One-based column.
    private final int column;

    /// Creates a compiler diagnostic.
    public I18nCompileException(String file, int line, int column, String detail) {
        super(file + ":" + line + ":" + column + ": " + detail);
        this.file = file;
        this.line = line;
        this.column = column;
    }

    /// Returns the source path.
    public String file() { return file; }
    /// Returns the source line.
    public int line() { return line; }
    /// Returns the source column.
    public int column() { return column; }
}
