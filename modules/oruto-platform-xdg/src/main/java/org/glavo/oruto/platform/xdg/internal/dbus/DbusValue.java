package org.glavo.oruto.platform.xdg.internal.dbus;

import org.jetbrains.annotations.*;

import java.util.List;

/// One complete D-Bus value with its wire signature.
@NotNullByDefault
public sealed interface DbusValue {
    /// Complete wire type.
    String signature();

    /// Basic value or a nested variant.
    @NotNullByDefault
    record Atom(String signature, Object value) implements DbusValue {}

    /// Ordered children of an array, struct or dictionary entry.
    @NotNullByDefault
    record Group(String signature, @Unmodifiable List<DbusValue> items) implements DbusValue {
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
    default @Unmodifiable List<DbusValue> items() { return ((Group) this).items(); }
    /// Removes one variant wrapper if present.
    default DbusValue unwrap() { return signature().equals("v") ? (DbusValue) atom() : this; }

    /// Wraps a D-Bus `y` value.
    static DbusValue y(int value) { return new Atom("y", value & 255); }
    /// Wraps a D-Bus `b` value.
    static DbusValue b(boolean value) { return new Atom("b", value); }
    /// Wraps a D-Bus `n` (signed 16-bit) value.
    static DbusValue n(short value) { return new Atom("n", value); }
    /// Wraps a D-Bus `q` (unsigned 16-bit) value.
    static DbusValue q(int value) { return new Atom("q", value & 0xFFFF); }
    /// Wraps a D-Bus `i` value.
    static DbusValue i(int value) { return new Atom("i", value); }
    /// Wraps a D-Bus `u` value.
    static DbusValue u(int value) { return new Atom("u", value); }
    /// Wraps a D-Bus `x` value.
    static DbusValue x(long value) { return new Atom("x", value); }
    /// Wraps a D-Bus `t` value.
    static DbusValue t(long value) { return new Atom("t", value); }
    /// Wraps a D-Bus `d` value.
    static DbusValue d(double value) { return new Atom("d", value); }
    /// Wraps a D-Bus `s` value.
    static DbusValue s(String value) { return new Atom("s", value); }
    /// Wraps a D-Bus `o` value.
    static DbusValue o(String value) { return new Atom("o", value); }
    /// Wraps a D-Bus `g` value.
    static DbusValue g(String value) { return new Atom("g", value); }
    /// Wraps a D-Bus `v` value.
    static DbusValue v(DbusValue value) { return new Atom("v", value); }

    /// Typed array, including empty arrays.
    static DbusValue array(String elementSignature, List<DbusValue> values) {
        return new Group("a" + elementSignature, values);
    }

    /// Ordered structure.
    static DbusValue struct(DbusValue... fields) {
        StringBuilder signature = new StringBuilder("(");
        for (var field : fields) signature.append(field.signature());
        return new Group(signature.append(')').toString(), List.of(fields));
    }

    /// Key and value of one dictionary entry.
    static DbusValue entry(DbusValue key, DbusValue value) {
        return new Group("{" + key.signature() + value.signature() + "}", List.of(key, value));
    }
}
