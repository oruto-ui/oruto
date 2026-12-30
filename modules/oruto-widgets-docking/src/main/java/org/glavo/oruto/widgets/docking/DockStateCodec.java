package org.glavo.oruto.widgets.docking;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.widgets.SplitOrientation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Zero-reflection JSON encoder/decoder for {@link DockLayout} with multi-monitor bounds clamping.
@NotNullByDefault
public final class DockStateCodec {
    /// Current schema version.
    private static final int SCHEMA_VERSION = 1;

    /// Utility codec only.
    private DockStateCodec() {}

    /// Serializes {@code layout} to compact deterministic JSON without reflection.
    public static String encode(DockLayout layout) {
        Objects.requireNonNull(layout, "layout");
        var sb = new StringBuilder(256);
        sb.append("{\"version\":").append(SCHEMA_VERSION).append(",\"root\":");
        if (layout.root() == null) sb.append("null");
        else encodeNode(sb, layout.root());
        sb.append(",\"floating\":[");
        var floating = layout.floatingWindows();
        for (int i = 0; i < floating.size(); i++) {
            if (i > 0) sb.append(',');
            var fw = floating.get(i);
            var b = fw.logicalBounds();
            sb.append("{\"windowId\":");
            writeString(sb, fw.windowId());
            sb.append(",\"x\":").append(b.x())
                    .append(",\"y\":").append(b.y())
                    .append(",\"w\":").append(b.width())
                    .append(",\"h\":").append(b.height())
                    .append(",\"root\":");
            encodeNode(sb, fw.root());
            sb.append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    /// Decodes JSON, filters out unavailable panel IDs, collapses empty branches, and clamps floating windows.
    public static DockLayout decode(
            String json,
            @Unmodifiable Set<String> availablePanelIds,
            @Unmodifiable List<Rect> displayBounds) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(availablePanelIds, "availablePanelIds");
        Objects.requireNonNull(displayBounds, "displayBounds");
        var parser = new Parser(json);
        parser.expect('{');
        int version = -1;
        @Nullable DockNode root = null;
        var floating = new ArrayList<DockFloatingWindow>();
        if (!parser.tryConsume('}')) {
            do {
                String key = parser.readString();
                parser.expect(':');
                switch (key) {
                    case "version" -> version = (int) parser.readNumber();
                    case "root" -> root = parser.tryConsumeNull() ? null : decodeNode(parser, availablePanelIds);
                    case "floating" -> {
                        parser.expect('[');
                        if (!parser.tryConsume(']')) {
                            do {
                                var fw = decodeFloating(parser, availablePanelIds, displayBounds);
                                if (fw != null) floating.add(fw);
                            } while (parser.tryConsume(','));
                            parser.expect(']');
                        }
                    }
                    default -> parser.skipValue();
                }
            } while (parser.tryConsume(','));
            parser.expect('}');
        }
        parser.skipWhitespace();
        if (!parser.atEnd()) throw new IllegalArgumentException("Unexpected trailing JSON content");
        if (version != SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported dock layout version: " + version);
        }
        return new DockLayout(root, floating);
    }

    /// Clamps {@code bounds} so it fits cleanly inside a visible display after monitor unplug or DPI changes.
    public static Rect clampToDisplays(Rect bounds, @Unmodifiable List<Rect> displayBounds) {
        if (displayBounds.isEmpty()) return bounds;
        for (var display : displayBounds) {
            if (bounds.intersects(display)) {
                float w = Math.min(bounds.width(), display.width());
                float h = Math.min(bounds.height(), display.height());
                float x = Math.clamp(bounds.x(), display.x(), Math.max(display.x(), display.maxX() - w));
                float y = Math.clamp(bounds.y(), display.y(), Math.max(display.y(), display.maxY() - h));
                return new Rect(x, y, w, h);
            }
        }
        var primary = displayBounds.getFirst();
        float w = Math.min(bounds.width(), primary.width());
        float h = Math.min(bounds.height(), primary.height());
        float x = Math.clamp(bounds.x(), primary.x(), Math.max(primary.x(), primary.maxX() - w));
        float y = Math.clamp(bounds.y(), primary.y(), Math.max(primary.y(), primary.maxY() - h));
        return new Rect(x, y, w, h);
    }

    /// Encodes one {@link DockNode} recursively.
    private static void encodeNode(StringBuilder sb, DockNode node) {
        if (node instanceof DockNode.DockTabGroupNode g) {
            sb.append("{\"type\":\"tabs\",\"groupId\":");
            writeString(sb, g.groupId());
            sb.append(",\"active\":");
            writeString(sb, g.activePanelId());
            sb.append(",\"panels\":[");
            for (int i = 0; i < g.panelIds().size(); i++) {
                if (i > 0) sb.append(',');
                writeString(sb, g.panelIds().get(i));
            }
            sb.append("]}");
        } else {
            var s = (DockNode.DockSplitNode) node;
            sb.append("{\"type\":\"split\",\"splitId\":");
            writeString(sb, s.splitId());
            sb.append(",\"orientation\":");
            writeString(sb, s.orientation().name());
            sb.append(",\"weights\":[");
            for (int i = 0; i < s.weights().size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(s.weights().get(i));
            }
            sb.append("],\"children\":[");
            for (int i = 0; i < s.children().size(); i++) {
                if (i > 0) sb.append(',');
                encodeNode(sb, s.children().get(i));
            }
            sb.append("]}");
        }
    }

    /// Decodes one {@link DockNode}, pruning unknown panels and collapsing empty splits.
    private static @Nullable DockNode decodeNode(Parser p, Set<String> available) {
        p.expect('{');
        @Nullable String type = null;
        @Nullable String id = null;
        @Nullable String active = null;
        @Nullable String orientation = null;
        var panels = new ArrayList<String>();
        var weights = new ArrayList<Float>();
        var children = new ArrayList<@Nullable DockNode>();
        if (!p.tryConsume('}')) {
            do {
                String key = p.readString();
                p.expect(':');
                switch (key) {
                    case "type" -> type = p.readString();
                    case "groupId", "splitId" -> id = p.readString();
                    case "active" -> active = p.readString();
                    case "orientation" -> orientation = p.readString();
                    case "panels" -> {
                        p.expect('[');
                        if (!p.tryConsume(']')) {
                            do {
                                panels.add(p.readString());
                            } while (p.tryConsume(','));
                            p.expect(']');
                        }
                    }
                    case "weights" -> {
                        p.expect('[');
                        if (!p.tryConsume(']')) {
                            do {
                                weights.add((float) p.readNumber());
                            } while (p.tryConsume(','));
                            p.expect(']');
                        }
                    }
                    case "children" -> {
                        p.expect('[');
                        if (!p.tryConsume(']')) {
                            do {
                                children.add(decodeNode(p, available));
                            } while (p.tryConsume(','));
                            p.expect(']');
                        }
                    }
                    default -> p.skipValue();
                }
            } while (p.tryConsume(','));
            p.expect('}');
        }
        if ("tabs".equals(type)) {
            if (id == null) throw new IllegalArgumentException("Missing groupId");
            var kept = new ArrayList<String>();
            for (String pid : panels) {
                if (available.contains(pid) && !kept.contains(pid)) kept.add(pid);
            }
            if (kept.isEmpty()) return null;
            String resolvedActive = active != null && kept.contains(active) ? active : kept.getFirst();
            return new DockNode.DockTabGroupNode(id, kept, resolvedActive);
        }
        if ("split".equals(type)) {
            if (id == null || orientation == null) throw new IllegalArgumentException("Missing split metadata");
            var keptChildren = new ArrayList<DockNode>();
            var keptWeights = new ArrayList<Float>();
            for (int i = 0; i < children.size(); i++) {
                var child = children.get(i);
                if (child != null) {
                    keptChildren.add(child);
                    keptWeights.add(i < weights.size() && weights.get(i) > 0f ? weights.get(i) : 1f);
                }
            }
            if (keptChildren.isEmpty()) return null;
            if (keptChildren.size() == 1) return keptChildren.getFirst();
            return new DockNode.DockSplitNode(id, SplitOrientation.valueOf(orientation), keptWeights, keptChildren);
        }
        throw new IllegalArgumentException("Unknown dock node type: " + type);
    }

    /// Decodes one floating window entry and clamps its bounds onto {@code displayBounds}.
    private static @Nullable DockFloatingWindow decodeFloating(Parser p, Set<String> available, List<Rect> displayBounds) {
        p.expect('{');
        @Nullable String windowId = null;
        float x = 0f, y = 0f, w = 400f, h = 300f;
        @Nullable DockNode root = null;
        if (!p.tryConsume('}')) {
            do {
                String key = p.readString();
                p.expect(':');
                switch (key) {
                    case "windowId" -> windowId = p.readString();
                    case "x" -> x = (float) p.readNumber();
                    case "y" -> y = (float) p.readNumber();
                    case "w" -> w = (float) p.readNumber();
                    case "h" -> h = (float) p.readNumber();
                    case "root" -> root = p.tryConsumeNull() ? null : decodeNode(p, available);
                    default -> p.skipValue();
                }
            } while (p.tryConsume(','));
            p.expect('}');
        }
        if (windowId == null || root == null) return null;
        var clamped = clampToDisplays(new Rect(x, y, Math.max(80f, w), Math.max(60f, h)), displayBounds);
        return new DockFloatingWindow(windowId, clamped, root);
    }

    /// Writes a JSON-escaped string literal.
    private static void writeString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        sb.append('"');
    }

    /// Minimal recursive-descent JSON parser.
    @NotNullByDefault
    private static final class Parser {
        /// Source JSON text.
        private final String input;
        /// Current cursor index.
        private int pos;

        /// Creates a parser positioned at index 0.
        Parser(String input) { this.input = input; }

        boolean atEnd() { return pos >= input.length(); }

        void skipWhitespace() {
            while (pos < input.length() && Character.isWhitespace(input.charAt(pos))) pos++;
        }

        void expect(char expected) {
            skipWhitespace();
            if (pos >= input.length() || input.charAt(pos) != expected) {
                throw new IllegalArgumentException("Expected '" + expected + "' at index " + pos);
            }
            pos++;
        }

        boolean tryConsume(char expected) {
            skipWhitespace();
            if (pos < input.length() && input.charAt(pos) == expected) {
                pos++;
                return true;
            }
            return false;
        }

        boolean tryConsumeNull() {
            skipWhitespace();
            if (input.startsWith("null", pos)) {
                pos += 4;
                return true;
            }
            return false;
        }

        String readString() {
            expect('"');
            var sb = new StringBuilder();
            while (pos < input.length()) {
                char c = input.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= input.length()) throw new IllegalArgumentException("Unterminated escape");
                    char esc = input.charAt(pos++);
                    switch (esc) {
                        case '"' -> sb.append('"');
                        case '\\' -> sb.append('\\');
                        case '/' -> sb.append('/');
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 > input.length()) throw new IllegalArgumentException("Invalid unicode escape");
                            sb.append((char) Integer.parseInt(input.substring(pos, pos + 4), 16));
                            pos += 4;
                        }
                        default -> throw new IllegalArgumentException("Invalid escape: \\" + esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated string");
        }

        double readNumber() {
            skipWhitespace();
            int start = pos;
            while (pos < input.length()) {
                char c = input.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') pos++;
                else break;
            }
            if (start == pos) throw new IllegalArgumentException("Expected number at index " + pos);
            return Double.parseDouble(input.substring(start, pos));
        }

        void skipValue() {
            skipWhitespace();
            if (atEnd()) throw new IllegalArgumentException("Unexpected end of JSON");
            char c = input.charAt(pos);
            if (c == '"') readString();
            else if (c == '{') {
                pos++;
                if (!tryConsume('}')) {
                    do {
                        readString();
                        expect(':');
                        skipValue();
                    } while (tryConsume(','));
                    expect('}');
                }
            } else if (c == '[') {
                pos++;
                if (!tryConsume(']')) {
                    do {
                        skipValue();
                    } while (tryConsume(','));
                    expect(']');
                }
            } else if (input.startsWith("true", pos)) pos += 4;
            else if (input.startsWith("false", pos)) pos += 5;
            else if (input.startsWith("null", pos)) pos += 4;
            else readNumber();
        }
    }
}
