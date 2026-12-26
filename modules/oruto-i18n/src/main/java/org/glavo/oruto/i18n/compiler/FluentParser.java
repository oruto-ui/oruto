package org.glavo.oruto.i18n.compiler;

import org.jetbrains.annotations.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/// Reads Fluent key-value bundles.
@NotNullByDefault
@SuppressWarnings("exports")
public final class FluentParser {
    private FluentParser() {}

    /// Parses a UTF-8 bundle.
    public static MessageCatalog parse(Path file) throws IOException { return parse(file.toString(), Files.readString(file)); }

    /// Parses a named source for deterministic diagnostics.
    public static MessageCatalog parse(String file, String source) {
        return new CatalogParser(file, source, false).parse();
    }
}
