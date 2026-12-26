package org.glavo.oruto.i18n.compiler;

import org.jetbrains.annotations.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/// Reads MessageFormat 2 key-value bundles.
@NotNullByDefault
@SuppressWarnings("exports")
public final class Mf2Parser {
    private Mf2Parser() {}

    /// Parses a UTF-8 bundle.
    public static MessageCatalog parse(Path file) throws IOException { return parse(file.toString(), Files.readString(file)); }

    /// Parses a named source for deterministic diagnostics.
    public static MessageCatalog parse(String file, String source) {
        return new CatalogParser(file, source, true).parse();
    }
}
