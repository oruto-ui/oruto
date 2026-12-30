package org.glavo.oruto.svg;

import org.glavo.oruto.svg.XMLParser.XMLElement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Lightweight CSS `<style>` parser and specificity-ordered rule matcher supporting
/// element tag, `.class`, `#id`, and comma-separated selector lists.
@NotNullByDefault
final class CSSStylesheet {
    /// Compiled selector rule.
    record Rule(
            String selector,
            int specificity,
            int order,
            @Unmodifiable Map<String, String> declarations) {
        /// Returns whether this simple selector matches `element`.
        boolean matches(XMLElement element) {
            if (selector.startsWith("#")) {
                String id = element.attr("id");
                return id != null && id.equals(selector.substring(1));
            }
            if (selector.startsWith(".")) {
                String targetClass = selector.substring(1);
                String classAttr = element.attr("class");
                if (classAttr == null || classAttr.isBlank()) {
                    return false;
                }
                for (String token : classAttr.trim().split("\\s+")) {
                    if (token.equals(targetClass)) {
                        return true;
                    }
                }
                return false;
            }
            return selector.equals("*") || selector.equalsIgnoreCase(element.tag());
        }
    }

    /// Empty stylesheet singleton.
    static final CSSStylesheet EMPTY = new CSSStylesheet(List.of());

    /// Ordered CSS rules.
    private final @Unmodifiable List<Rule> rules;

    /// Wraps a list of parsed rules.
    private CSSStylesheet(List<Rule> rules) {
        this.rules = List.copyOf(rules);
    }

    /// Collects and parses all `<style>` blocks from the document tree.
    static CSSStylesheet parseFromTree(XMLElement root) {
        var rules = new ArrayList<Rule>();
        collectStyles(root, rules);
        return rules.isEmpty() ? EMPTY : new CSSStylesheet(rules);
    }

    /// Recursively extracts CSS rules from `<style>` elements.
    private static void collectStyles(XMLElement element, List<Rule> out) {
        if (element.tag().equals("style")) {
            String css = element.text();
            if (!css.isBlank()) {
                parseRules(css, out);
            }
            return;
        }
        for (XMLElement child : element.children()) {
            collectStyles(child, out);
        }
    }

    /// Strips CSS `/* ... */` comments and parses `selector { prop: val; ... }` blocks.
    private static void parseRules(String rawCss, List<Rule> out) {
        String css = stripComments(rawCss);
        int i = 0;
        int n = css.length();
        while (i < n) {
            int open = css.indexOf('{', i);
            if (open < 0) {
                break;
            }
            String selectorList = css.substring(i, open).trim();
            int close = findMatchingBrace(css, open);
            if (close < 0) {
                break;
            }
            String body = css.substring(open + 1, close);
            i = close + 1;
            if (selectorList.isEmpty() || selectorList.startsWith("@")) {
                continue;
            }
            @Unmodifiable Map<String, String> decls = parseDeclarations(body);
            if (decls.isEmpty()) {
                continue;
            }
            for (String rawSel : selectorList.split(",")) {
                String sel = rawSel.trim();
                if (sel.isEmpty()) {
                    continue;
                }
                int spec = sel.startsWith("#") ? 100 : sel.startsWith(".") ? 10 : sel.equals("*") ? 0 : 1;
                out.add(new Rule(sel, spec, out.size(), decls));
            }
        }
    }

    /// Finds the closing `}` matching the `{` at `openIndex`, respecting nested blocks and quotes.
    private static int findMatchingBrace(String css, int openIndex) {
        int depth = 0;
        char quote = 0;
        for (int i = openIndex; i < css.length(); i++) {
            char ch = css.charAt(i);
            if (quote != 0) {
                if (ch == '\\' && i + 1 < css.length()) {
                    i++;
                } else if (ch == quote) {
                    quote = 0;
                }
            } else if (ch == '"' || ch == '\'') {
                quote = ch;
            } else if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                if (--depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /// Parses a CSS declaration list (from a rule body or inline `style` attribute).
    static @Unmodifiable Map<String, String> parseDeclarations(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return Map.of();
        }
        var map = new LinkedHashMap<String, String>();
        int start = 0;
        int n = text.length();
        while (start < n) {
            int semi = text.indexOf(';', start);
            int end = semi < 0 ? n : semi;
            int colon = text.indexOf(':', start);
            if (colon > start && colon < end) {
                String key = text.substring(start, colon).trim().toLowerCase(Locale.ROOT);
                String val = text.substring(colon + 1, end).trim();
                // Strip trailing !important suffix if present.
                if (val.toLowerCase(Locale.ROOT).endsWith("!important")) {
                    val = val.substring(0, val.length() - 10).trim();
                }
                if (!key.isEmpty() && !val.isEmpty()) {
                    map.put(key, val);
                }
            }
            start = end + 1;
        }
        return map.isEmpty() ? Map.of() : Map.copyOf(map);
    }

    /// Resolves all matching stylesheet properties for `element` in ascending specificity/order.
    Map<String, String> resolve(XMLElement element) {
        if (rules.isEmpty()) {
            return Map.of();
        }
        var matching = new ArrayList<Rule>();
        for (Rule rule : rules) {
            if (rule.matches(element)) {
                matching.add(rule);
            }
        }
        if (matching.isEmpty()) {
            return Map.of();
        }
        matching.sort((a, b) -> {
            int cmp = Integer.compare(a.specificity(), b.specificity());
            return cmp != 0 ? cmp : Integer.compare(a.order(), b.order());
        });
        var result = new LinkedHashMap<String, String>();
        for (Rule rule : matching) {
            result.putAll(rule.declarations());
        }
        return result;
    }

    /// Removes CSS block comments `/* ... */`.
    private static String stripComments(String css) {
        int start = css.indexOf("/*");
        if (start < 0) {
            return css;
        }
        var sb = new StringBuilder(css.length());
        int pos = 0;
        while (start >= 0) {
            sb.append(css, pos, start);
            int end = css.indexOf("*/", start + 2);
            if (end < 0) {
                return sb.toString();
            }
            pos = end + 2;
            start = css.indexOf("/*", pos);
        }
        sb.append(css, pos, css.length());
        return sb.toString();
    }
}
