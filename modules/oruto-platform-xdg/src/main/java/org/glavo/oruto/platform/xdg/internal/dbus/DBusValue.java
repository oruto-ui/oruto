package org.glavo.oruto.platform.xdg.internal.dbus;

import org.jetbrains.annotations.*;

import java.util.List;

/// One complete D-Bus value with its wire signature.
@NotNullByDefault
public sealed interface DBusValue {
    /// Complete wire type.
    String signature();

    /// Basic value or a nested variant.
    @NotNullByDefault
    record Atom(String signature, Object value) implements DBusValue {}

    /// Ordered children of an array, struct or dictionary entry.
    @NotNullByDefault
    record Group(String signature, @Unmodifiable List<DBusValue> items) implements DBusValue {
        /// Snapshots the children and checks array homogeneity.
        public Group {
            items = List.copyOf(items);
            if (signature.startsWith("a")) {
                String element = signature.substring(1);
                for (var item : items) if (!element.equals(item.signature())) throw new IllegalArgumentException(element);
            }
        }
    }

    /// Extracts the basic value.
    private Object atom() { return ((Atom) this).value(); }
    /// String, path or signature text.
    default String text() { return (String) atom(); }
    /// Numeric bits in their wire-width carrier.
    default Number number() { return (Number) atom(); }
    /// Boolean value.
    default boolean bool() { return (Boolean) atom(); }
    /// Elements or fields.
    default @Unmodifiable List<DBusValue> items() { return ((Group) this).items(); }
    /// Removes one variant wrapper if present.
    default DBusValue unwrap() { return signature().equals("v") ? (DBusValue) atom() : this; }

    /// Wraps a D-Bus `y` value.
    static DBusValue y(int value) { return new Atom("y", value & 255); }
    /// Wraps a D-Bus `b` value.
    static DBusValue b(boolean value) { return new Atom("b", value); }
    /// Wraps a D-Bus `n` (signed 16-bit) value.
    static DBusValue n(short value) { return new Atom("n", value); }
    /// Wraps a D-Bus `q` (unsigned 16-bit) value.
    static DBusValue q(int value) { return new Atom("q", value & 0xFFFF); }
    /// Wraps a D-Bus `i` value.
    static DBusValue i(int value) { return new Atom("i", value); }
    /// Wraps a D-Bus `u` value.
    static DBusValue u(int value) { return new Atom("u", value); }
    /// Wraps a D-Bus `x` value.
    static DBusValue x(long value) { return new Atom("x", value); }
    /// Wraps a D-Bus `t` value.
    static DBusValue t(long value) { return new Atom("t", value); }
    /// Wraps a D-Bus `d` value.
    static DBusValue d(double value) { return new Atom("d", value); }
    /// Wraps a D-Bus `s` value.
    static DBusValue s(String value) { return new Atom("s", value); }
    /// Wraps a D-Bus `o` value.
    static DBusValue o(String value) { return new Atom("o", value); }
    /// Wraps a D-Bus `g` value.
    static DBusValue g(String value) { return new Atom("g", value); }
    /// Wraps a D-Bus `v` value.
    static DBusValue v(DBusValue value) { return new Atom("v", value); }

    /// Typed array, including empty arrays.
    static DBusValue array(String elementSignature, List<DBusValue> values) {
        return new Group("a" + elementSignature, values);
    }

    /// Ordered structure.
    static DBusValue struct(DBusValue... fields) {
        StringBuilder signature = new StringBuilder("(");
        for (var field : fields) signature.append(field.signature());
        return new Group(signature.append(')').toString(), List.of(fields));
    }

    /// Key and value of one dictionary entry.
    static DBusValue entry(DBusValue key, DBusValue value) {
        return new Group("{" + key.signature() + value.signature() + "}", List.of(key, value));
    }
}
