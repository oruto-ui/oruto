package org.glavo.oruto.scene3d.gltf;

import java.util.List;
import java.util.Map;
import org.glavo.oruto.base.JSONValueParser;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Strict typed JSON accessors wrapping {@link JSONValueParser} and reporting schema errors as {@link GLTF2Exception}.
@NotNullByDefault
final class GLTF2JSON {
    /// Prevents instantiation.
    private GLTF2JSON() {}

    /// Parses a glTF JSON document into a root JSON object.
    @SuppressWarnings("unchecked")
    static Map<String, @Nullable Object> parseRoot(String json) throws GLTF2Exception {
        @Nullable Object parsed;
        try {
            parsed = JSONValueParser.parse(json, JSONValueParser.DEFAULT_MAX_DEPTH, false, true);
        } catch (IllegalArgumentException e) {
            throw new GLTF2Exception("Invalid glTF JSON: " + e.getMessage(), e);
        }
        if (!(parsed instanceof Map<?, ?> map)) {
            throw new GLTF2Exception("glTF root value must be a JSON object");
        }
        return (Map<String, @Nullable Object>) map;
    }

    /// Returns a required object property.
    static Map<String, @Nullable Object> requireObject(Map<String, @Nullable Object> parent, String key, String context)
            throws GLTF2Exception {
        @Nullable Map<String, @Nullable Object> value = optObject(parent, key, context);
        if (value == null) {
            throw new GLTF2Exception(context + " is missing required object property '" + key + "'");
        }
        return value;
    }

    /// Returns an optional object property, throwing if present with a non-object type.
    @SuppressWarnings("unchecked")
    static @Nullable Map<String, @Nullable Object> optObject(Map<String, @Nullable Object> parent, String key,
                                                             String context) throws GLTF2Exception {
        if (!parent.containsKey(key)) {
            return null;
        }
        @Nullable Object raw = parent.get(key);
        if (raw == null) {
            throw new GLTF2Exception(context + "." + key + " must be an object, got null");
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new GLTF2Exception(context + "." + key + " must be an object");
        }
        return (Map<String, @Nullable Object>) map;
    }

    /// Returns an optional array property, throwing if present with a non-array type.
    @SuppressWarnings("unchecked")
    static @Nullable List<@Nullable Object> optArray(Map<String, @Nullable Object> parent, String key, String context)
            throws GLTF2Exception {
        if (!parent.containsKey(key)) {
            return null;
        }
        @Nullable Object raw = parent.get(key);
        if (!(raw instanceof List<?> list)) {
            throw new GLTF2Exception(context + "." + key + " must be an array");
        }
        return (List<@Nullable Object>) list;
    }

    /// Casts an array element to a JSON object.
    @SuppressWarnings("unchecked")
    static Map<String, @Nullable Object> asObject(@Nullable Object value, String context) throws GLTF2Exception {
        if (!(value instanceof Map<?, ?> map)) {
            throw new GLTF2Exception(context + " must be an object");
        }
        return (Map<String, @Nullable Object>) map;
    }

    /// Returns a required string property.
    static String requireString(Map<String, @Nullable Object> parent, String key, String context)
            throws GLTF2Exception {
        @Nullable String value = optString(parent, key, context);
        if (value == null) {
            throw new GLTF2Exception(context + " is missing required string property '" + key + "'");
        }
        return value;
    }

    /// Returns an optional string property.
    static @Nullable String optString(Map<String, @Nullable Object> parent, String key, String context)
            throws GLTF2Exception {
        if (!parent.containsKey(key)) {
            return null;
        }
        @Nullable Object raw = parent.get(key);
        if (!(raw instanceof String str)) {
            throw new GLTF2Exception(context + "." + key + " must be a string");
        }
        return str;
    }

    /// Returns a required integer property, verifying exact integer representation within {@code int} bounds.
    static int requireInt(Map<String, @Nullable Object> parent, String key, String context) throws GLTF2Exception {
        if (!parent.containsKey(key)) {
            throw new GLTF2Exception(context + " is missing required integer property '" + key + "'");
        }
        return asInt(parent.get(key), context + "." + key);
    }

    /// Returns an optional integer property, or {@code defaultValue} when omitted.
    static int optInt(Map<String, @Nullable Object> parent, String key, int defaultValue, String context)
            throws GLTF2Exception {
        if (!parent.containsKey(key)) {
            return defaultValue;
        }
        return asInt(parent.get(key), context + "." + key);
    }

    /// Returns an optional boxed integer property, or {@code null} when omitted.
    static @Nullable Integer optBoxedInt(Map<String, @Nullable Object> parent, String key, String context)
            throws GLTF2Exception {
        if (!parent.containsKey(key)) {
            return null;
        }
        return asInt(parent.get(key), context + "." + key);
    }

    /// Converts a JSON number value strictly into an {@code int}.
    static int asInt(@Nullable Object raw, String context) throws GLTF2Exception {
        long val = asLong(raw, context);
        if (val < Integer.MIN_VALUE || val > Integer.MAX_VALUE) {
            throw new GLTF2Exception(context + " out of 32-bit integer range: " + val);
        }
        return (int) val;
    }

    /// Returns a required non-negative integer property checked against {@code long} range.
    static long requireLong(Map<String, @Nullable Object> parent, String key, String context) throws GLTF2Exception {
        if (!parent.containsKey(key)) {
            throw new GLTF2Exception(context + " is missing required integer property '" + key + "'");
        }
        return asLong(parent.get(key), context + "." + key);
    }

    /// Returns an optional integer property as {@code long}, or {@code defaultValue} when omitted.
    static long optLong(Map<String, @Nullable Object> parent, String key, long defaultValue, String context)
            throws GLTF2Exception {
        if (!parent.containsKey(key)) {
            return defaultValue;
        }
        return asLong(parent.get(key), context + "." + key);
    }

    /// Converts a JSON number value strictly into an exact {@code long}.
    static long asLong(@Nullable Object raw, String context) throws GLTF2Exception {
        if (raw instanceof Long l) {
            return l;
        }
        if (raw instanceof Integer i) {
            return i.longValue();
        }
        if (raw instanceof Double d) {
            if (!Double.isFinite(d) || Math.rint(d) != d || d < Long.MIN_VALUE || d >= 0x1.0p63) {
                throw new GLTF2Exception(context + " must be an exact integer");
            }
            return d.longValue();
        }
        throw new GLTF2Exception(context + " must be an integer");
    }

    /// Returns an optional finite {@code float} property, or {@code defaultValue} when omitted.
    static float optFloat(Map<String, @Nullable Object> parent, String key, float defaultValue, String context)
            throws GLTF2Exception {
        if (!parent.containsKey(key)) {
            return defaultValue;
        }
        return (float) asFiniteDouble(parent.get(key), context + "." + key);
    }

    /// Returns a required finite {@code float} property.
    static float requireFloat(Map<String, @Nullable Object> parent, String key, String context) throws GLTF2Exception {
        if (!parent.containsKey(key)) {
            throw new GLTF2Exception(context + " is missing required number property '" + key + "'");
        }
        return (float) asFiniteDouble(parent.get(key), context + "." + key);
    }

    /// Converts a JSON number value into a finite {@code double}.
    static double asFiniteDouble(@Nullable Object raw, String context) throws GLTF2Exception {
        if (!(raw instanceof Number num)) {
            throw new GLTF2Exception(context + " must be a number");
        }
        double val = num.doubleValue();
        if (!Double.isFinite(val)) {
            throw new GLTF2Exception(context + " must be finite");
        }
        return val;
    }

    /// Returns an optional boolean property, or {@code defaultValue} when omitted.
    static boolean optBoolean(Map<String, @Nullable Object> parent, String key, boolean defaultValue, String context)
            throws GLTF2Exception {
        if (!parent.containsKey(key)) {
            return defaultValue;
        }
        @Nullable Object raw = parent.get(key);
        if (!(raw instanceof Boolean b)) {
            throw new GLTF2Exception(context + "." + key + " must be a boolean");
        }
        return b;
    }

    /// Reads an optional fixed-length float array property, returning {@code null} when omitted.
    static float @Nullable [] optFloatArray(Map<String, @Nullable Object> parent, String key, int expectedLength,
                                            String context) throws GLTF2Exception {
        @Nullable List<@Nullable Object> list = optArray(parent, key, context);
        if (list == null) {
            return null;
        }
        if (list.size() != expectedLength) {
            throw new GLTF2Exception(context + "." + key + " must have length " + expectedLength
                    + ", got " + list.size());
        }
        float[] out = new float[expectedLength];
        for (int i = 0; i < expectedLength; i++) {
            float val = (float) asFiniteDouble(list.get(i), context + "." + key + "[" + i + "]");
            if (!Float.isFinite(val)) {
                throw new GLTF2Exception(context + "." + key + "[" + i + "] overflows float range");
            }
            out[i] = val;
        }
        return out;
    }

    /// Reads an optional array of non-negative integer indices, returning {@code null} when omitted.
    static int @Nullable [] optIntArray(Map<String, @Nullable Object> parent, String key, String context)
            throws GLTF2Exception {
        @Nullable List<@Nullable Object> list = optArray(parent, key, context);
        if (list == null) {
            return null;
        }
        int[] out = new int[list.size()];
        for (int i = 0; i < list.size(); i++) {
            out[i] = asInt(list.get(i), context + "." + key + "[" + i + "]");
        }
        return out;
    }
}
