package org.glavo.oruto.platform.web;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.platform.web.internal.protocol.JsonCodec;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Browser protocol primitives. Surface IDs always resolve within the sender's session.
@NotNullByDefault
record Wire(Map<?, ?> fields) {
    /// Builds a typed control envelope, preserving explicit nulls.
    static String message(String type, long surfaceId, @Nullable Object... pairs) {
        var result = new LinkedHashMap<String, @Nullable Object>();
        result.put("type", type);
        result.put("surfaceId", surfaceId);
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return JsonCodec.stringify(result);
    }

    /// Logical geometry in CSS pixels.
    static @Unmodifiable Map<String, Float> rect(Rect r) {
        return Map.of("x", r.x(), "y", r.y(), "width", r.width(), "height", r.height());
    }

    /// Reads a string with a protocol default.
    String text(String name, String fallback) {
        return fields.get(name) instanceof String s ? s : fallback;
    }

    /// Reads a numeric field with a protocol default.
    Number number(String name, Number fallback) {
        return fields.get(name) instanceof Number n ? n : fallback;
    }

    /// Finite logical coordinate.
    float coordinate(String name, float fallback) {
        float value = number(name, fallback).floatValue();
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Invalid coordinate");
        return value;
    }

    /// Integer control field.
    int integer(String name) { return number(name, 0).intValue(); }

    /// Explicit positive flag.
    boolean flag(String name) { return Boolean.TRUE.equals(fields.get(name)); }

    /// Control message discriminator.
    String type() { return text("type", ""); }
}
