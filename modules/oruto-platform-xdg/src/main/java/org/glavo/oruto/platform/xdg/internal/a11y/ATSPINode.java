package org.glavo.oruto.platform.xdg.internal.a11y;

import org.glavo.oruto.platform.xdg.internal.dbus.DbusMessage;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusValue;
import org.glavo.oruto.spi.a11y.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.*;
import static org.glavo.oruto.spi.a11y.A11yFlag.*;

/// View of one published node for the duration of an AT-SPI method call.
@NotNullByDefault
record ATSPINode(AccessibilityBridgeHandler handler, String bus, A11yNodeSnapshot node, long root) {
    /// Prefix shared by the standard accessibility interfaces.
    static final String PREFIX = "org.a11y.atspi.";
    /// Exported object subtree.
    static final String PATH = "/org/a11y/atspi/accessible/";
    /// Each connection exports exactly one application root.
    static final String ROOT = PATH + "root";
    /// Standard sentinel for missing or defunct elements.
    private static final DbusValue NONE = struct(s(""), o("/org/a11y/atspi/null"));

    /// Queries a published state bit.
    private boolean has(A11yFlag flag) {
        return (node.flags() & flag.mask()) != 0;
    }

    /// Stable AT-SPI role IDs, independent of Java enum order.
    private int role() {
        if (has(PASSWORD)) return 40;
        return switch (node.role()) {
            case WINDOW -> 69;
            case GROUP, RADIO_GROUP -> 99;
            case REGION, TAB_PANEL -> 39;
            case BUTTON -> 43;
            case LINK -> 86;
            case TEXT -> 61;
            case TEXT_FIELD -> 79;
            case SLIDER -> 51;
            case LIST -> 31;
            case LIST_ITEM -> 32;
            case DIALOG -> 16;
            case LIVE_REGION, STATUS -> 54;
            case ALERT -> 2;
            case SEPARATOR -> 50;
            case TOOLTIP -> 64;
            case IMAGE -> 27;
            case MENU_BAR -> 34;
            case TOOLBAR -> 63;
            case CHECKBOX -> 7;
            case SWITCH -> 130;
            case RADIO -> 44;
            case PROGRESS_BAR -> 42;
            case TAB_LIST -> 38;
            case TAB -> 37;
            case COMBO_BOX -> 11;
            case MENU -> 33;
            case MENU_ITEM -> 35;
            case GRID, TABLE -> 55;
            case GRID_CELL, CELL -> 56;
            case TREE -> 65;
            case TREE_ITEM -> 91;
            case COLUMN_HEADER -> 57;
            case ROW -> 90;
        };
    }

    /// AT-SPI StateSet uses two unsigned words, low bits first.
    private DbusValue state() {
        long bits = (1L << 25) | (1L << 30);
        if (has(ENABLED)) bits |= (1L << 8) | (1L << 24);
        if (has(CHECKED)) bits |= 1L << 4;
        if (has(EXPANDED)) bits |= (1L << 9) | (1L << 10);
        if (has(FOCUSABLE)) bits |= 1L << 11;
        if (has(FOCUSED)) bits |= 1L << 12;
        if (has(MODAL)) bits |= 1L << 16;
        if (has(SELECTED)) bits |= (1L << 22) | (1L << 23);
        if (has(MIXED)) bits |= 1L << 32;
        if (has(READ_ONLY)) bits |= 1L << 43;
        else if (node.role() == A11yRole.TEXT_FIELD) bits |= 1L << 7;
        return array("u", List.of(u((int) bits), u((int) (bits >>> 32))));
    }

    /// Does not use accessible labels as fallback content for protected fields.
    private String content() {
        if (has(PASSWORD) || has(SENSITIVE)) return "";
        return Objects.requireNonNullElse(node.value(), node.role() == A11yRole.TEXT ? node.name() : "");
    }

    /// AT-SPI offsets count Unicode scalar values, including a single unit for supplementary characters.
    private String range(int first, int last) {
        String text = content();
        int size = text.codePointCount(0, text.length());
        int from = Math.clamp(first, 0, size);
        int end = last < 0 ? size : Math.clamp(last, from, size);
        return text.substring(text.offsetByCodePoints(0, from), text.offsetByCodePoints(0, end));
    }

    /// Resolves a parent only on demand, without retaining an additional shadow tree.
    private @Nullable A11yNodeSnapshot parent() {
        if (node.id() == root) return null;
        var visited = new HashSet<Long>();
        var queue = new ArrayDeque<Long>();
        visited.add(root);
        queue.add(root);
        while (!queue.isEmpty()) {
            @Nullable var candidate = handler.node(queue.remove());
            if (candidate == null) continue;
            if (candidate.childIds().contains(node.id())) return candidate;
            for (long childId : candidate.childIds()) {
                if (visited.add(childId)) queue.add(childId);
            }
        }
        return null;
    }

    /// Returns the canonical object reference for this connection.
    private DbusValue reference(long id) {
        return struct(s(bus), o(path(id, root)));
    }

    /// Null pointers are represented by the AT-SPI null object.
    private DbusValue reference(@Nullable A11yNodeSnapshot snapshot) {
        return snapshot == null ? NONE : reference(snapshot.id());
    }

    /// Numeric paths also support the full range of signed semantic IDs.
    static String path(long id, long root) {
        return id == root ? ROOT : PATH + Long.toUnsignedString(id);
    }

    /// Requests a virtual slot before looking up the new snapshot.
    private DbusValue child(int index) {
        if (index < 0) return NONE;
        if (node.role() == A11yRole.LIST) {
            @Nullable var item = handler.virtualItem(node.id(), index);
            if (item != null) return reference(item);
            if (handler.realizeVirtualItem(node.id(), index)) return reference(handler.virtualItem(node.id(), index));
        }
        return index < node.childIds().size() ? reference(node.childIds().get(index)) : NONE;
    }

    /// Enumerates the capabilities applicable to this role.
    private DbusValue interfaces() {
        var names = new ArrayList<DbusValue>();
        names.add(s(PREFIX + "Accessible"));
        names.add(s(PREFIX + "Component"));
        if (node.id() == root) names.add(s(PREFIX + "Application"));
        if (actions() > 0) names.add(s(PREFIX + "Action"));
        if (node.role() == A11yRole.TEXT || node.role() == A11yRole.TEXT_FIELD) names.add(s(PREFIX + "Text"));
        if (node.role() == A11yRole.TEXT_FIELD && !has(READ_ONLY)) names.add(s(PREFIX + "EditableText"));
        if (node.valueNow() != null) names.add(s(PREFIX + "Value"));
        return array("s", names);
    }

    /// Number of default actions advertised on interactive controls.
    private int actions() {
        return switch (node.role()) {
            case BUTTON, LINK, CHECKBOX, SWITCH, RADIO, TAB, MENU_ITEM, COMBO_BOX, TREE_ITEM, LIST_ITEM -> 1;
            default -> 0;
        };
    }

    /// Returns a typed value for Properties.Get and Properties.GetAll.
    private @Unmodifiable Map<String, DbusValue> properties(String iface) {
        return switch (iface) {
            case PREFIX + "Accessible" -> Map.of(
                    "Name", s(node.name()), "Description", s(""), "Parent", reference(parent()),
                    "ChildCount", i(node.childIds().size()), "Locale", s(Locale.getDefault().toLanguageTag()),
                    "AccessibleId", s(Long.toUnsignedString(node.id())), "HelpText", s(""));
            case PREFIX + "Value" -> Map.of(
                    "MinimumValue", d(Objects.requireNonNullElse(node.valueMin(), 0d)),
                    "MaximumValue", d(Objects.requireNonNullElse(node.valueMax(), 0d)),
                    "CurrentValue", d(Objects.requireNonNullElse(node.valueNow(), 0d)),
                    "MinimumIncrement", d(0), "Text", s(content()));
            case PREFIX + "Text" -> Map.of("CharacterCount", i(content().codePointCount(0, content().length())),
                    "CaretOffset", i(-1));
            case PREFIX + "Action" -> Map.of("NActions", i(actions()));
            case PREFIX + "Component", PREFIX + "EditableText" -> Map.of();
            default -> throw new IllegalArgumentException("Unknown interface");
        };
    }

    /// Enforces action permissions again through the semantic handler.
    private boolean setValue(DbusValue value) {
        return !has(READ_ONLY) && node.valueNow() != null && handler.setNumericValue(node.id(), value.number().doubleValue());
    }

    /// Gets an argument using the signed integer representation.
    private static int arg(DbusMessage call, int index) {
        return call.body().get(index).number().intValue();
    }

    /// Handles the requested interface on the UI thread.
    @Unmodifiable List<DbusValue> reply(DbusMessage call) {
        var args = call.body();
        String member = call.member();
        if (call.iface().equals("org.freedesktop.DBus.Properties")) {
            String iface = args.getFirst().text();
            var map = properties(iface);
            if (member.equals("GetAll")) return List.of(dictionary(map));
            String name = args.get(1).text();
            if (member.equals("Get")) return List.of(v(Objects.requireNonNull(map.get(name))));
            if (member.equals("Set") && iface.equals(PREFIX + "Value") && name.equals("CurrentValue")
                    && setValue(args.get(2).unwrap())) return List.of();
            throw new IllegalArgumentException("Invalid property");
        }
        var bounds = node.logicalBounds();
        return List.of(switch (call.iface() + "." + member) {
            case PREFIX + "Accessible.GetRole" -> u(role());
            case PREFIX + "Accessible.GetRoleName", PREFIX + "Accessible.GetLocalizedRoleName" ->
                    s(has(PASSWORD) ? "password text" : node.role().name().toLowerCase(Locale.ROOT).replace('_', ' '));
            case PREFIX + "Accessible.GetState" -> state();
            case PREFIX + "Accessible.GetChildAtIndex" -> child(arg(call, 0));
            case PREFIX + "Accessible.GetChildren" -> array("(so)", node.childIds().stream().map(this::reference).toList());
            case PREFIX + "Accessible.GetApplication" -> reference(root);
            case PREFIX + "Accessible.GetIndexInParent" -> {
                @Nullable var parent = parent();
                yield i(parent == null ? -1 : parent.childIds().indexOf(node.id()));
            }
            case PREFIX + "Accessible.GetRelationSet" -> array("(ua(so))", List.of());
            case PREFIX + "Accessible.GetAttributes" -> array("{ss}", List.of());
            case PREFIX + "Accessible.GetInterfaces" -> interfaces();
            case PREFIX + "Component.GetExtents" -> struct(i(Math.round(bounds.x())), i(Math.round(bounds.y())),
                    i(Math.round(bounds.width())), i(Math.round(bounds.height())));
            case PREFIX + "Component.GetAccessibleAtPoint" -> reference(handler.hitTest(arg(call, 0), arg(call, 1)));
            case PREFIX + "Component.GrabFocus" -> b(handler.setFocus(node.id()));
            case PREFIX + "Action.GetNActions" -> i(actions());
            case PREFIX + "Action.GetName", PREFIX + "Action.GetLocalizedName" -> s("click");
            case PREFIX + "Action.GetActions" -> array("(sss)", actions() == 0 ? List.of()
                    : List.of(struct(s("click"), s(""), s(""))));
            case PREFIX + "Action.DoAction" -> b(arg(call, 0) == 0 && actions() != 0 && handler.invokeDefaultAction(node.id()));
            case PREFIX + "Text.GetText" -> s(range(arg(call, 0), arg(call, 1)));
            case PREFIX + "EditableText.SetTextContents" -> b(!has(READ_ONLY) && node.role() == A11yRole.TEXT_FIELD
                    && handler.setTextValue(node.id(), args.getFirst().text()));
            case PREFIX + "Value.MinimumValue", PREFIX + "Value.MaximumValue", PREFIX + "Value.CurrentValue" ->
                    properties(call.iface()).get(member);
            case PREFIX + "Value.SetCurrentValue" -> b(setValue(args.getFirst()));
            default -> throw new IllegalArgumentException("Unsupported accessibility method");
        });
    }

    /// Wraps property values in D-Bus variants.
    static DbusValue dictionary(Map<String, DbusValue> map) {
        return array("{sv}", map.entrySet().stream().map(e -> entry(s(e.getKey()), v(e.getValue()))).toList());
    }
}
