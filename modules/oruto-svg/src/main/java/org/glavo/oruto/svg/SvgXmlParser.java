package org.glavo.oruto.svg;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Zero-XXE, zero-dependency XML tokenizer and lightweight immutable element tree builder.
@NotNullByDefault
final class SvgXmlParser {
    /// Immutable XML element node.
    record XmlElement(
            String tag,
            @Unmodifiable Map<String, String> attributes,
            @Unmodifiable List<XmlElement> children,
            String text) {
        /// Returns an attribute value or `null` if absent.
        @Nullable String attr(String name) {
            return attributes.get(name);
        }

        /// Returns the first present attribute among the supplied names, or `null`.
        @Nullable String attr(String primary, String secondary) {
            String value = attributes.get(primary);
            return value != null ? value : attributes.get(secondary);
        }
    }

    /// Source characters.
    private final String src;
    /// Total character length.
    private final int len;
    /// Maximum allowed element nesting depth.
    private final int maxDepth;
    /// Maximum allowed element count.
    private final int maxNodes;
    /// Current cursor offset.
    private int pos;
    /// Current one-based line counter.
    private int line = 1;
    /// Total parsed elements.
    private int nodeCount;

    /// Initializes a parser over the given XML text.
    private SvgXmlParser(String src, SvgParseOptions options) {
        this.src = src;
        this.len = src.length();
        this.maxDepth = options.maxNestingDepth();
        this.maxNodes = options.maxNodes();
        // Skip optional UTF-8 BOM.
        if (len > 0 && src.charAt(0) == '\uFEFF') {
            pos = 1;
        }
    }

    /// Parses an SVG XML string and returns its root element.
    static XmlElement parse(String xml, SvgParseOptions options) {
        var parser = new SvgXmlParser(xml, options);
        return parser.parseDocument();
    }

    /// Reads prolog constructs and the single root element.
    private XmlElement parseDocument() {
        XmlElement root = null;
        while (true) {
            skipWhitespace();
            if (pos >= len) {
                break;
            }
            if (startsWith("<!--")) {
                skipComment();
            } else if (startsWith("<?")) {
                skipProcessingInstruction();
            } else if (startsWith("<!DOCTYPE") || startsWith("<!doctype")) {
                skipDoctype();
            } else if (startsWith("<!")) {
                skipDeclaration();
            } else if (src.charAt(pos) == '<') {
                if (root != null) {
                    throw error("Multiple root elements");
                }
                root = parseElement(1);
            } else {
                throw error("Unexpected character outside root element: '" + src.charAt(pos) + "'");
            }
        }
        if (root == null) {
            throw error("Empty XML document");
        }
        return root;
    }

    /// Parses one element subtree recursively up to `maxDepth`.
    private XmlElement parseElement(int depth) {
        if (depth > maxDepth) {
            throw error("XML nesting depth exceeds limit of " + maxDepth);
        }
        if (++nodeCount > maxNodes) {
            throw error("XML node count exceeds limit of " + maxNodes);
        }
        expect('<');
        String tag = readName();
        if (tag.isEmpty()) {
            throw error("Expected element tag name");
        }
        var attrs = new LinkedHashMap<String, String>();
        while (true) {
            skipWhitespace();
            if (pos >= len) {
                throw error("Unterminated start tag <" + tag + ">");
            }
            char ch = src.charAt(pos);
            if (ch == '/') {
                advance();
                expect('>');
                return new XmlElement(stripNamespace(tag), Map.copyOf(attrs), List.of(), "");
            }
            if (ch == '>') {
                advance();
                break;
            }
            String attrName = readName();
            if (attrName.isEmpty()) {
                throw error("Expected attribute name in <" + tag + ">");
            }
            skipWhitespace();
            expect('=');
            skipWhitespace();
            String attrValue = readQuotedValue();
            attrs.putIfAbsent(attrName, attrValue);
        }

        var children = new ArrayList<XmlElement>();
        var text = new StringBuilder();
        while (pos < len) {
            if (startsWith("<!--")) {
                skipComment();
            } else if (startsWith("<![CDATA[")) {
                text.append(readCdata());
            } else if (startsWith("<?")) {
                skipProcessingInstruction();
            } else if (startsWith("</")) {
                pos += 2;
                String closeTag = readName();
                skipWhitespace();
                expect('>');
                if (!closeTag.equals(tag)) {
                    throw error("Mismatched closing tag </" + closeTag + "> for <" + tag + ">");
                }
                return new XmlElement(stripNamespace(tag), Map.copyOf(attrs), List.copyOf(children), text.toString());
            } else if (src.charAt(pos) == '<') {
                children.add(parseElement(depth + 1));
            } else if (src.charAt(pos) == '&') {
                text.append(readEntity());
            } else {
                text.append(advance());
            }
        }
        throw error("Unterminated element <" + tag + ">");
    }

    /// Reads an XML element or attribute name.
    private String readName() {
        int start = pos;
        while (pos < len) {
            char ch = src.charAt(pos);
            if (isNameChar(ch)) {
                advance();
            } else {
                break;
            }
        }
        return src.substring(start, pos);
    }

    /// Reads a single- or double-quoted attribute value with entity unescaping.
    private String readQuotedValue() {
        if (pos >= len) {
            throw error("Expected attribute value");
        }
        char quote = src.charAt(pos);
        if (quote != '"' && quote != '\'') {
            throw error("Expected quote for attribute value");
        }
        advance();
        var sb = new StringBuilder();
        while (pos < len) {
            char ch = src.charAt(pos);
            if (ch == quote) {
                advance();
                return sb.toString();
            }
            if (ch == '&') {
                sb.append(readEntity());
            } else {
                sb.append(advance());
            }
        }
        throw error("Unterminated attribute value");
    }

    /// Unescapes standard XML entities and numeric character references without expanding custom entities.
    private String readEntity() {
        expect('&');
        int semi = src.indexOf(';', pos);
        if (semi <= pos || semi - pos > 16) {
            // Preserve stray ampersand safely rather than crashing on loose SVG text.
            return "&";
        }
        String entity = src.substring(pos, semi);
        if (!isValidEntityToken(entity)) {
            return "&";
        }
        pos = semi + 1;
        return switch (entity) {
            case "amp" -> "&";
            case "lt" -> "<";
            case "gt" -> ">";
            case "quot" -> "\"";
            case "apos" -> "'";
            default -> {
                if (entity.startsWith("#x") || entity.startsWith("#X")) {
                    yield decodeCodePoint(entity.substring(2), 16, entity);
                }
                if (entity.startsWith("#")) {
                    yield decodeCodePoint(entity.substring(1), 10, entity);
                }
                // Unknown custom/external entities are never expanded (XXE-safe).
                yield "";
            }
        };
    }

    /// Returns whether `entity` has valid XML entity name or numeric reference characters.
    private static boolean isValidEntityToken(String entity) {
        if (entity.startsWith("#x") || entity.startsWith("#X")) {
            if (entity.length() <= 2) {
                return false;
            }
            for (int i = 2; i < entity.length(); i++) {
                if (Character.digit(entity.charAt(i), 16) < 0) {
                    return false;
                }
            }
            return true;
        }
        if (entity.startsWith("#")) {
            if (entity.length() <= 1) {
                return false;
            }
            for (int i = 1; i < entity.length(); i++) {
                char ch = entity.charAt(i);
                if (ch < '0' || ch > '9') {
                    return false;
                }
            }
            return true;
        }
        for (int i = 0; i < entity.length(); i++) {
            if (!isNameChar(entity.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /// Decodes a numeric XML character reference.
    private String decodeCodePoint(String digits, int radix, String raw) {
        try {
            int cp = Integer.parseInt(digits, radix);
            if (Character.isValidCodePoint(cp)) {
                return new String(Character.toChars(cp));
            }
        } catch (NumberFormatException ignored) {
        }
        throw error("Invalid character reference &" + raw + ";");
    }

    /// Reads the raw text content of a CDATA section.
    private String readCdata() {
        pos += 9; // "<![CDATA["
        int end = src.indexOf("]]>", pos);
        if (end < 0) {
            throw error("Unterminated CDATA section");
        }
        String content = src.substring(pos, end);
        for (int i = pos; i < end; i++) {
            if (src.charAt(i) == '\n') {
                line++;
            }
        }
        pos = end + 3;
        return content;
    }

    /// Skips an XML comment `<!-- ... -->`.
    private void skipComment() {
        pos += 4;
        int end = src.indexOf("-->", pos);
        if (end < 0) {
            throw error("Unterminated XML comment");
        }
        for (int i = pos; i < end; i++) {
            if (src.charAt(i) == '\n') {
                line++;
            }
        }
        pos = end + 3;
    }

    /// Skips an XML processing instruction `<? ... ?>`.
    private void skipProcessingInstruction() {
        pos += 2;
        int end = src.indexOf("?>", pos);
        if (end < 0) {
            throw error("Unterminated processing instruction");
        }
        for (int i = pos; i < end; i++) {
            if (src.charAt(i) == '\n') {
                line++;
            }
        }
        pos = end + 2;
    }

    /// Safely skips `<!DOCTYPE ...>` including comments and any internal `[ ... ]` subset without evaluating entities.
    private void skipDoctype() {
        pos += 2; // "<!"
        int brackets = 0;
        char quote = 0;
        while (pos < len) {
            if (quote == 0 && startsWith("<!--")) {
                skipComment();
                continue;
            }
            char ch = advance();
            if (quote != 0) {
                if (ch == quote) {
                    quote = 0;
                }
            } else if (ch == '"' || ch == '\'') {
                quote = ch;
            } else if (ch == '[') {
                brackets++;
            } else if (ch == ']') {
                if (brackets > 0) {
                    brackets--;
                }
            } else if (ch == '>' && brackets == 0) {
                return;
            }
        }
        throw error("Unterminated DOCTYPE declaration");
    }

    /// Skips a generic `<! ... >` declaration.
    private void skipDeclaration() {
        pos += 2;
        while (pos < len) {
            if (advance() == '>') {
                return;
            }
        }
        throw error("Unterminated XML declaration");
    }

    /// Advances past XML whitespace.
    private void skipWhitespace() {
        while (pos < len) {
            char ch = src.charAt(pos);
            if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                advance();
            } else {
                break;
            }
        }
    }

    /// Consumes a required literal character.
    private void expect(char expected) {
        if (pos >= len || src.charAt(pos) != expected) {
            throw error("Expected '" + expected + "'");
        }
        advance();
    }

    /// Advances one character and tracks newlines.
    private char advance() {
        char ch = src.charAt(pos++);
        if (ch == '\n') {
            line++;
        }
        return ch;
    }

    /// Tests whether the source matches a literal prefix at the current cursor.
    private boolean startsWith(String prefix) {
        return src.startsWith(prefix, pos);
    }

    /// Drops any XML namespace prefix on element names (e.g., `svg:path` -> `path`).
    private static String stripNamespace(String name) {
        int colon = name.indexOf(':');
        return colon >= 0 ? name.substring(colon + 1) : name;
    }

    /// Returns true for valid ASCII/Unicode XML name characters.
    private static boolean isNameChar(char ch) {
        return (ch >= 'a' && ch <= 'z')
                || (ch >= 'A' && ch <= 'Z')
                || (ch >= '0' && ch <= '9')
                || ch == '_' || ch == '-' || ch == ':' || ch == '.'
                || ch >= 0x80;
    }

    /// Constructs a positioned {@link SvgException}.
    private SvgException error(String message) {
        return new SvgException(message, line, pos);
    }
}
