package org.glavo.oruto.i18n.compiler;

import org.jetbrains.annotations.*;
import org.glavo.oruto.i18n.PluralCategory;
import org.glavo.oruto.i18n.compiler.MessagePart.*;
import java.time.format.FormatStyle;
import java.util.*;
import java.util.regex.Pattern;

/// Bounded recursive descent over the original source, including multiline patterns.
@NotNullByDefault
final class CatalogParser {
    /// Start of a message, term or indented Fluent attribute.
    private static final Pattern HEADER = Pattern.compile(
            "(?m)^(?:(-?[a-zA-Z_][\\w.-]*)|[ \\t]+(\\.[a-zA-Z_][\\w-]*))[ \\t]*=[ \\t]*");
    /// Parameter name or option key.
    private static final Pattern NAME = Pattern.compile("[a-zA-Z_][\\w-]*");
    /// Numeric keys are checked before category keys.
    static final Pattern NUMBER = Pattern.compile("-?[0-9]+(?:\\.[0-9]+)?");
    /// Complete source with comments blanked to preserve offsets.
    private final String source;
    /// Diagnostic source name.
    private final String file;
    /// Enables MF2 escapes and declarations.
    private final boolean mf;
    /// Definition slices allow forward term references.
    private final Map<String, Slice> definitions = new LinkedHashMap<>();
    /// Active stack of term expansions.
    private final Set<String> expanding = new HashSet<>();
    /// Parameters in first-use order.
    private final Map<String, ParamType> types = new LinkedHashMap<>();
    /// Implicit placeholders may acquire a type from a later selection.
    private final Set<String> explicit = new HashSet<>();
    /// MF2 input declarations.
    private final Map<String, Variable> inputs = new HashMap<>();
    /// Source line starts for logarithmic diagnostic lookup.
    private final int @Unmodifiable [] starts;
    /// Current source offset.
    private int pos;
    /// Exclusive definition limit.
    private int end;
    /// Nesting limit protects the build from deeply nested expressions.
    private int depth;
    /// Maximum expanded expression count per message.
    private int budget;

    /// Original declaration span.
    @NotNullByDefault
    private record Slice(int header, int start, int end) {}

    /// Normalizes line endings once.
    CatalogParser(String file, String source, boolean mf) {
        this.file = file;
        this.mf = mf;
        this.source = Pattern.compile("(?m)^[ \\t]*#.*").matcher(source.replace("\r\n", "\n").replace('\r', '\n'))
                .replaceAll(m -> " ".repeat(m.group().length()));
        starts = java.util.stream.IntStream.rangeClosed(0, this.source.length())
                .filter(i -> i == 0 || this.source.charAt(i - 1) == '\n').toArray();
    }

    /// Parses every definition, including unused terms.
    MessageCatalog parse() {
        var matcher = HEADER.matcher(source);
        String owner = "";
        end = source.length();
        while (matcher.find()) {
            if (definitions.isEmpty() && !source.substring(0, matcher.start()).isBlank()) throw error("Expected message ID");
            @Nullable String id = matcher.group(1);
            if (id == null) {
                if (mf || owner.isEmpty()) { pos = matcher.start(); throw error("Unexpected attribute"); }
                id = owner + matcher.group(2);
            } else owner = id;
            pos = matcher.start();
            int start = matcher.end();
            int limit = nextHeader(start);
            if (definitions.putIfAbsent(id, new Slice(pos, start, limit)) != null) throw error("Duplicate ID " + id);
        }
        if (definitions.isEmpty() && !source.isBlank()) throw error("Expected message ID");
        var result = new LinkedHashMap<String, MessageEntry>();
        for (var definition : definitions.entrySet()) {
            String id = definition.getKey();
            var slice = definition.getValue();
            types.clear();
            inputs.clear();
            explicit.clear();
            budget = 100_000;
            pos = slice.start();
            end = slice.end();
            skip();
            if (pos == end && definitions.keySet().stream().anyMatch(k -> k.startsWith(id + "."))) continue;
            if (pos == end) throw error("Empty message");
            if (mf) while (take(".input")) {
                skip();
                expect("{");
                var input = variable();
                if (inputs.putIfAbsent(input.name(), input) != null) throw error("Duplicate input");
                expect("}");
                skip();
            }
            List<MessagePart> parts;
            if (mf && take(".match")) parts = List.of(match());
            else if (mf && take("{{")) {
                parts = pattern("}}");
                expect("}}");
            } else parts = pattern("");
            skip();
            if (pos != end) throw error("Unexpected trailing input");
            if (!id.startsWith("-")) result.put(id, new MessageEntry(id, parts, types, file, line(slice.header()), 1));
        }
        return new MessageCatalog(file, result);
    }

    /// Finds the next definition without consuming the outer matcher.
    private int nextHeader(int start) {
        var matcher = HEADER.matcher(source);
        return matcher.find(start) ? matcher.start() : source.length();
    }

    /// Parses a possibly nested branch without treating text inside a placeholder as a key.
    private @Unmodifiable List<MessagePart> pattern(String stop) {
        if (++depth > 48) throw error("Excessive nesting");
        var parts = new ArrayList<MessagePart>();
        var text = new StringBuilder();
        while (pos < end) {
            if (--budget < 0) throw error("Expanded message too large");
            if (stop.equals("}}") && at("}}") || stop.equals("]") && (at("}") || at("[") || at("*["))) break;
            if (take("{")) {
                flush(parts, text);
                skip();
                if (!mf && take("-")) {
                    String term = "-" + name();
                    @Nullable var target = definitions.get(term);
                    if (target == null || !expanding.add(term)) throw error("Unknown or cyclic term " + term);
                    int cursor = pos, limit = end;
                    pos = target.start();
                    end = target.end();
                    skip();
                    parts.addAll(pattern(""));
                    expanding.remove(term);
                    pos = cursor;
                    end = limit;
                } else {
                    var value = variable();
                    if (!mf && take("->")) parts.add(select(value, false));
                    else parts.add(value);
                }
                skip();
                expect("}");
            } else if (take("\n")) {
                if (pos < end && !Character.isWhitespace(source.charAt(pos)) && !at("}") && !at("[") && !at("*[")
                        && !mf) throw error("Expected indented continuation");
                while (at(" ") || at("\t")) pos++;
                text.append('\n');
            } else if (mf && take("\\")) {
                if (!at("{") && !at("}") && !at("\\")) throw error("Invalid escape");
                text.append(source.charAt(pos++));
            } else {
                if (at("}")) throw error("Unmatched closing brace");
                text.append(source.charAt(pos++));
            }
        }
        if (!stop.equals("}}")) text.setLength(text.toString().stripTrailing().length());
        flush(parts, text);
        depth--;
        return List.copyOf(parts);
    }

    /// Coalesces literal characters.
    private static void flush(List<MessagePart> parts, StringBuilder text) {
        if (!text.isEmpty()) parts.add(new Literal(text.toString()));
        text.setLength(0);
    }

    /// Parses a single MF2 selector.
    private Select match() {
        skip();
        expect("$");
        String id = name();
        return select(inputs.getOrDefault(id, new Variable(id, "", Map.of(), true)), true);
    }

    /// Parses Fluent bracket variants or MF2 quoted patterns.
    private Select select(Variable selector, boolean quoted) {
        var branches = new ArrayList<Variant>();
        var keys = new HashSet<String>();
        boolean fallback = false;
        boolean numeric = !selector.format().isEmpty();
        skip();
        while (pos < end && (quoted || !at("}"))) {
            boolean star = take("*");
            if (star && fallback) throw error("Multiple default branches");
            fallback |= star;
            if (!quoted) expect("[");
            int begin = pos;
            while (pos < end && (quoted ? !Character.isWhitespace(source.charAt(pos)) && !at("{") : !at("]"))) pos++;
            String key = quoted && star ? "*" : source.substring(begin, pos).strip();
            if (key.isEmpty() || !keys.add(key)) throw error("Empty or duplicate variant " + key);
            if (!quoted) expect("]");
            if (NUMBER.matcher(key).matches() || !star && category(key)) numeric = true;
            skip();
            if (quoted) expect("{{");
            var body = pattern(quoted ? "}}" : "]");
            if (quoted) expect("}}");
            branches.add(new Variant(key, star, body));
            skip();
        }
        if (!fallback) throw error("Missing default branch");
        if (branches.size() == 1 && branches.getFirst().key().equals("other")) numeric = true;
        if (numeric) {
            var exact = new HashSet<java.math.BigDecimal>();
            for (var branch : branches) {
                if (NUMBER.matcher(branch.key()).matches()
                        && !exact.add(new java.math.BigDecimal(branch.key()).stripTrailingZeros()))
                    throw error("Duplicate exact variant " + branch.key());
                if (!branch.fallback() && !category(branch.key()) && !NUMBER.matcher(branch.key()).matches())
                    throw error("Invalid plural key " + branch.key());
            }
            boolean decimal = selector.format().equals("number")
                    || selector.format().equals("currency")
                    || selector.format().equals("percent")
                    || branches.stream().anyMatch(b -> b.key().contains("."));
            bind(selector.name(), decimal ? ParamType.DOUBLE : ParamType.LONG, true);
        } else bind(selector.name(), ParamType.STRING, true);
        return new Select(selector, numeric, "ordinal".equals(selector.options().get("select")), branches);
    }

    /// Tests a CLDR keyword.
    private static boolean category(String key) {
        for (var c : PluralCategory.values()) if (c.name().toLowerCase(Locale.ROOT).equals(key)) return true;
        return false;
    }

    /// Reads a typed formatter, an implicit reference or an input declaration.
    private Variable variable() {
        skip();
        String format = "";
        var options = new LinkedHashMap<String, String>();
        if (!mf && !at("$")) {
            format = name().toLowerCase(Locale.ROOT);
            skip();
            expect("(");
            skip();
        }
        expect("$");
        String id = name();
        skip();
        if (mf && take(":")) { format = name().toLowerCase(Locale.ROOT); skip(); }
        if (format.isEmpty() && inputs.containsKey(id)) return inputs.get(id);
        if (!format.isEmpty()) {
            while (mf ? !at("}") : take(",")) {
                skip();
                String option = name();
                skip();
                expect(mf ? "=" : ":");
                skip();
                boolean string = take("\"");
                int begin = pos;
                while (pos < end && (string ? !at("\"") : !Character.isWhitespace(source.charAt(pos))
                        && !at(",") && !at(")") && !at("}"))) pos++;
                String value = source.substring(begin, pos);
                if (string) expect("\"");
                if (value.isEmpty() || options.putIfAbsent(option, value) != null) throw error("Invalid option " + option);
                skip();
            }
            if (!mf) { expect(")"); skip(); }
        }
        var type = switch (format) {
            case "" -> ParamType.STRING;
            case "integer" -> ParamType.LONG;
            case "number", "currency", "percent" -> ParamType.DOUBLE;
            case "date" -> ParamType.LOCAL_DATE;
            case "datetime" -> ParamType.ZONED_DATE_TIME;
            default -> throw error("Unknown formatter " + format);
        };
        validate(format, options);
        bind(id, type, !format.isEmpty());
        return new Variable(id, format, options, true);
    }

    /// Rejects malformed or inapplicable options before Java emission.
    private void validate(String format, Map<String, String> options) {
        try {
            for (var option : options.entrySet()) {
                String key = option.getKey();
                String value = option.getValue();
                boolean allowed = switch (key) {
                    case "minimumFractionDigits" -> format.equals("number");
                    case "maximumFractionDigits" -> format.equals("number") || format.equals("percent");
                    case "style" -> format.equals("date");
                    case "dateStyle", "timeStyle" -> format.equals("date") || format.equals("datetime");
                    case "currency" -> format.equals("currency");
                    case "select" -> format.equals("integer") || format.equals("number");
                    default -> false;
                };
                if (!allowed) throw error("Unsupported option " + key + " for " + (format.isEmpty() ? "plain" : format));
                switch (key) {
                    case "minimumFractionDigits", "maximumFractionDigits" -> {
                        if (Integer.parseInt(value) < 0 || Integer.parseInt(value) > 340) throw error("Invalid precision");
                    }
                    case "dateStyle", "timeStyle", "style" -> FormatStyle.valueOf(value.toUpperCase(Locale.ROOT));
                    case "currency" -> Currency.getInstance(value);
                    case "select" -> {
                        if (!value.equals("ordinal") && !value.equals("cardinal")) throw error("Invalid selection");
                    }
                    default -> throw error("Unknown option " + key);
                }
            }
            if (format.equals("currency") && !options.containsKey("currency")) throw error("Missing currency");
            if (Integer.parseInt(options.getOrDefault("minimumFractionDigits", "0"))
                    > Integer.parseInt(options.getOrDefault("maximumFractionDigits", "340"))) throw error("Contradictory precision");
        } catch (I18nCompileException failure) {
            throw failure;
        } catch (IllegalArgumentException failure) {
            throw error("Invalid formatting option");
        }
    }

    /// Infers a single static type for every distinct variable.
    private void bind(String id, ParamType type, boolean typed) {
        types.putIfAbsent(id, type);
        if (!typed) return;
        if (explicit.contains(id) && types.get(id) != type) throw error("Type conflict for $" + id);
        explicit.add(id);
        types.put(id, type);
    }

    /// Reads an identifier at the cursor.
    private String name() {
        var matcher = NAME.matcher(source).region(pos, end);
        if (!matcher.lookingAt()) throw error("Expected identifier");
        pos = matcher.end();
        return matcher.group();
    }

    /// Tests a delimiter within the current slice.
    private boolean at(String s) { return pos + s.length() <= end && source.startsWith(s, pos); }
    /// Consumes an optional delimiter.
    private boolean take(String s) {
        if (!at(s)) return false;
        pos += s.length();
        return true;
    }
    /// Consumes a required delimiter.
    private void expect(String s) { if (!take(s)) throw error("Expected " + s); }
    /// Ignores structural whitespace.
    private void skip() { while (pos < end && Character.isWhitespace(source.charAt(pos))) pos++; }
    /// Converts a source offset to a one-based line.
    private int line(int offset) {
        int index = Arrays.binarySearch(starts, offset);
        return index < 0 ? -index - 1 : index + 1;
    }
    /// Attaches the cursor's coordinates to a diagnostic.
    private I18nCompileException error(String detail) {
        return new I18nCompileException(file, line(pos), pos - source.lastIndexOf('\n', pos - 1), detail);
    }
}
