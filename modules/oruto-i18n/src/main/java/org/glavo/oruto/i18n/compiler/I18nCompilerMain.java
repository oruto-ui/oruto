package org.glavo.oruto.i18n.compiler;

import org.jetbrains.annotations.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/// Command-line entry point for a directory of UTF-8 locale files.
@NotNullByDefault
@SuppressWarnings("exports")
public final class I18nCompilerMain {
    private I18nCompilerMain() {}

    /// Accepts input directory, output directory, base tag, package, class and optional strict flag.
    public static void main(String[] args) throws IOException {
        if (args.length < 5 || args.length > 6) throw new IllegalArgumentException("Expected input output base package class [strict]");
        compile(Path.of(args[0]), Path.of(args[1]), Locale.forLanguageTag(args[2]), args[3], args[4],
                args.length == 6 && Boolean.parseBoolean(args[5]) ? MissingKeyPolicy.ERROR : MissingKeyPolicy.FALLBACK_TO_BASE);
    }

    /// Compiles all files in a single bundle directory and returns the generated source path.
    public static Path compile(Path input, Path output, Locale base, String pkg, String type, MissingKeyPolicy policy) throws IOException {
        var catalogs = new LinkedHashMap<Locale, MessageCatalog>();
        try (var paths = Files.list(input)) {
            for (var path : paths.filter(Files::isRegularFile).sorted().toList()) {
                String file = path.getFileName().toString();
                boolean fluent = file.endsWith(".ftl");
                if (!fluent && !file.endsWith(".mf2")) continue;
                String tag = file.substring(file.lastIndexOf('_') + 1, file.lastIndexOf('.'));
                Locale locale;
                try { locale = new Locale.Builder().setLanguageTag(tag).build(); }
                catch (IllformedLocaleException failure) { throw new I18nCompileException(file, 1, 1, "Invalid locale " + tag); }
                var catalog = fluent ? FluentParser.parse(path) : Mf2Parser.parse(path);
                if (catalogs.putIfAbsent(locale, catalog) != null) throw new I18nCompileException(file, 1, 1, "Duplicate locale");
            }
        }
        if (!catalogs.containsKey(base)) throw new I18nCompileException(input.toString(), 1, 1, "Missing base " + base);
        String java = BundleCodegen.generate(pkg, type, base, catalogs, policy);
        Path dir = Files.createDirectories(output.resolve(pkg.replace('.', '/')));
        Path result = Files.writeString(dir.resolve(type + ".java"), java);
        return result;
    }
}
