package org.glavo.oruto.i18n.compiler;

import org.jetbrains.annotations.*;
import org.glavo.oruto.i18n.compiler.MessagePart.*;
import java.util.*;

/// Emits self-contained Java methods. No catalog or expression parser is needed at runtime.
@NotNullByDefault
@SuppressWarnings("exports")
public final class BundleCodegen {
    /// Reserved Java keywords and literals invalid in packages, types, and identifiers.
    private static final @Unmodifiable Set<String> JAVA_KEYWORDS = Set.of((
            "abstract assert boolean break byte case catch char class const continue default do double else enum extends "
            + "final finally float for goto if implements import instanceof int interface long native new package private "
            + "protected public return short static strictfp super switch synchronized this throw throws transient try "
            + "void volatile while null true false _ var record sealed permits yield").split(" "));
    /// Zero-argument methods on generated bundles and java.lang.Object.
    private static final @Unmodifiable Set<String> BUNDLE_METHOD_NAMES = Set.of((
            "locale supportedLocales isRightToLeft getClass hashCode toString notify notifyAll wait clone finalize").split(" "));

    private BundleCodegen() {}

    /// Converts separators to camel case and protects keywords.
    private static String name(String id) {
        var result = new StringBuilder();
        boolean upper = false;
        for (char c : id.toCharArray()) {
            if (c == '.' || c == '-' || c == '_') { upper = !result.isEmpty(); continue; }
            if (result.isEmpty() && Character.isDigit(c)) result.append('_');
            result.append(upper ? Character.toUpperCase(c) : c);
            upper = false;
        }
        if (!result.isEmpty()) result.setCharAt(0, Character.toLowerCase(result.charAt(0)));
        if (result.isEmpty() || JAVA_KEYWORDS.contains(result.toString())
                || BUNDLE_METHOD_NAMES.contains(result.toString())) result.append("_key");
        return result.toString();
    }

    /// Quotes a Java string without permitting source injection.
    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
                .replace("\r", "\\r").replace("\t", "\\t") + "\"";
    }

    /// Generates the complete compilation unit in deterministic locale order.
    public static String generate(String pkg, String type, Locale baseLocale,
                                  Map<Locale, MessageCatalog> catalogs, MissingKeyPolicy policy) {
        for (String id : (pkg + "." + type).split("\\.", -1)) {
            if (!id.matches("[A-Za-z_][A-Za-z_0-9]*") || JAVA_KEYWORDS.contains(id))
                throw new I18nCompileException(pkg, 1, 1, "Invalid Java identifier " + id);
        }
        var base = Objects.requireNonNull(catalogs.get(baseLocale), "Missing base catalog");
        var locales = catalogs.keySet().stream().sorted(Comparator.comparing(Locale::toLanguageTag)).toList();
        for (var catalog : catalogs.values()) CatalogValidator.validate(base, catalog, policy);
        var out = new StringBuilder("package " + pkg + ";\n\nimport org.glavo.oruto.i18n.*;\n"
                + "import java.util.Locale;\nimport java.util.List;\nimport java.time.*;\nimport java.time.format.FormatStyle;\n"
                + "import org.jetbrains.annotations.*;\n\n/// Generated localized messages. Do not edit.\n@NotNullByDefault\n@SuppressWarnings(\"exports\")\n"
                + "public final class " + type + " {\n"
                + "    /// Supported locales in canonical tag order.\n    private static final @Unmodifiable List<Locale> LOCALES = List.of(");
        var tags = new StringJoiner(", ");
        for (var locale : locales) tags.add("Locale.forLanguageTag(" + quote(locale.toLanguageTag()) + ")");
        out.append(tags).append(");\n");
        for (int i = 0; i < locales.size(); i++) out.append("    /// Shared instance for ").append(locales.get(i).toLanguageTag())
                .append(".\n    private static final ").append(type).append(" B").append(i).append(" = new ").append(type).append("(").append(i).append(");\n");
        out.append("    /// Dispatch index.\n    private final int index;\n"
                + "    /// Formatting locale.\n    private final Locale locale;\n"
                + "    /// Text direction.\n    private final boolean rtl;\n"
                + "    /// Binds the immutable locale.\n    private " + type + "(int index) {\n"
                + "        this.index = index;\n        locale = LOCALES.get(index);\n        rtl = LocaleMatcher.isRightToLeft(locale);\n    }\n"
                + "    /// Returns the available translations.\n    public static @Unmodifiable List<Locale> supportedLocales() { return LOCALES; }\n"
                + "    /// Returns the selected locale.\n    public Locale locale() { return locale; }\n"
                + "    /// Reports right-to-left layout.\n    public boolean isRightToLeft() { return rtl; }\n"
                + "    /// Selects an existing bundle, falling back to the base locale.\n    public static " + type + " forLocale(Locale requested) {\n"
                + "        return switch (LOCALES.indexOf(LocaleMatcher.resolve(requested, LOCALES, LOCALES.get(" + locales.indexOf(baseLocale) + ")))) {\n");
        for (int i = 0; i < locales.size(); i++) out.append("            case ").append(i).append(" -> B").append(i).append(";\n");
        out.append("            default -> throw new AssertionError();\n        };\n    }\n");
        var methods = new HashSet<String>();
        for (var message : base.entries().values()) {
            String method = name(message.id());
            if (!methods.add(method)) throw message.error("Java name collision " + method);
            var parameters = new StringJoiner(", ");
            var seen = new HashSet<String>();
            message.parameters().forEach((key, kind) -> {
                String javaType = switch (kind) {
                    case STRING -> "String"; case LONG -> "long"; case DOUBLE -> "double";
                    case LOCAL_DATE -> "LocalDate"; case ZONED_DATE_TIME -> "ZonedDateTime";
                };
                if (!seen.add(name(key))) throw message.error("Parameter collision " + key);
                parameters.add(javaType + " p_" + name(key));
            });
            out.append("\n    /// Formats ").append(message.id()).append(".\n    public String ").append(method)
                    .append("(").append(parameters).append(") {\n        switch (index) {\n");
            for (int i = 0; i < locales.size(); i++) {
                var entry = catalogs.get(locales.get(i)).entries().getOrDefault(message.id(), message);
                out.append("            case ").append(i).append(" -> {\n");
                if (entry.parts().size() == 1 && entry.parts().getFirst() instanceof Literal literal) {
                    out.append("                return ").append(quote(literal.text())).append(";\n");
                } else {
                    out.append("                var out = new StringBuilder();\n");
                    emit(out, entry.parts(), "                ", entry);
                    out.append("                return out.toString();\n");
                }
                out.append("            }\n");
            }
            out.append("            default -> throw new AssertionError();\n        }\n    }\n");
        }
        return out.append("}\n").toString();
    }

    /// Emits direct append operations for each part.
    private static void emit(StringBuilder out, List<MessagePart> parts, String pad, MessageEntry entry) {
        for (var part : parts) switch (part) {
            case Literal text -> out.append(pad).append("out.append(").append(quote(text.text())).append(");\n");
            case Variable v -> out.append(pad).append("BidiIsolate.append(out, ").append(format(v))
                    .append(", ").append(v.isolate() ? "rtl" : "false").append(");\n");
            case Select s -> select(out, s, pad, entry);
        }
    }

    /// Java 25 without preview features uses comparisons for exact long and double keys.
    private static void select(StringBuilder out, Select s, String pad, MessageEntry entry) {
        String arg = "p_" + name(s.selector().name());
        String expression = arg;
        boolean decimal = entry.parameters().get(s.selector().name()) == ParamType.DOUBLE;
        if (s.numeric()) {
            if (s.ordinal()) expression = "PluralRules.selectOrdinal(locale, " + (decimal ? "(long) " : "") + arg + ")";
            else expression = "PluralRules.selectCardinal(locale, " + arg + (decimal
                    ? ", Double.isFinite(" + arg + ") ? Math.max(" + precision(s.selector(), "minimumFractionDigits", 0)
                    + ", java.math.BigDecimal.valueOf(" + arg + ").stripTrailingZeros().scale()) : 0" : "") + ")";
        }
        String prefix = pad;
        for (var branch : s.variants()) if (s.numeric() && CatalogParser.NUMBER.matcher(branch.key()).matches()) {
            String value;
            try {
                if (decimal) {
                    double d = Double.parseDouble(branch.key());
                    if (!Double.isFinite(d)) throw new NumberFormatException();
                    value = Double.toString(d);
                } else value = Long.parseLong(branch.key()) + "L";
            } catch (NumberFormatException failure) { throw entry.error("Invalid numeric key " + branch.key()); }
            out.append(prefix).append("if (").append(arg).append(" == ").append(value).append(") {\n");
            emit(out, branch.parts(), pad + "    ", entry);
            out.append(pad).append("} else ");
            prefix = "";
        }
        out.append(prefix).append("switch (").append(expression).append(") {\n");
        for (var branch : s.variants()) {
            if (branch.fallback() && (branch.key().equals("*") || branch.key().equals("other") && s.numeric())) continue;
            if (s.numeric() && CatalogParser.NUMBER.matcher(branch.key()).matches()) continue;
            String key = s.numeric() ? branch.key().toUpperCase(Locale.ROOT) : quote(branch.key());
            if (s.numeric() && !key.matches("ZERO|ONE|TWO|FEW|MANY|OTHER")) throw entry.error("Invalid category " + key);
            out.append(pad).append("    case ").append(key).append(" -> {\n");
            emit(out, branch.parts(), pad + "        ", entry);
            out.append(pad).append("    }\n");
        }
        out.append(pad).append("    default -> {\n");
        emit(out, s.variants().stream().filter(Variant::fallback).findFirst().orElseThrow().parts(), pad + "        ", entry);
        out.append(pad).append("    }\n").append(pad).append("}\n");
    }

    /// Converts validated precision options to canonical decimal Java tokens.
    private static int precision(Variable v, String key, int fallback) {
        return Integer.parseInt(v.options().getOrDefault(key, Integer.toString(fallback)));
    }

    /// Compiles formatter options to literal arguments.
    private static String format(Variable v) {
        String arg = "p_" + name(v.name());
        String prefix = "LocaleFormatter.format";
        int min = precision(v, "minimumFractionDigits", 0);
        int max = precision(v, "maximumFractionDigits", Math.max(min, 3));
        String date = "FormatStyle." + v.options().getOrDefault("dateStyle", v.options().getOrDefault("style", "medium")).toUpperCase(Locale.ROOT);
        String time = "FormatStyle." + v.options().getOrDefault("timeStyle", "short").toUpperCase(Locale.ROOT);
        return switch (v.format()) {
            case "integer" -> prefix + "Integer(locale, " + arg + ")";
            case "number" -> prefix + "Number(locale, " + arg + ", " + min + ", " + max + ")";
            case "percent" -> prefix + "Percent(locale, " + arg + ", " + max + ")";
            case "currency" -> prefix + "Currency(locale, " + arg + ", " + quote(v.options().get("currency")) + ")";
            case "date" -> prefix + "Date(locale, " + arg + ", " + date + ")";
            case "datetime" -> prefix + "DateTime(locale, " + arg + ", " + date + ", " + time + ")";
            default -> "String.valueOf(" + arg + ")";
        };
    }
}
