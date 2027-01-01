package org.glavo.oruto.nativeinput.controller;

import org.glavo.oruto.spi.controller.*;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/// Immutable SDL controller mappings. Later rows override earlier rows on the same platform.
@NotNullByDefault
public final class GameControllerDB {
    /// Physical source.
    @NotNullByDefault public sealed interface Binding permits ButtonBinding, AxisBinding, HatBinding {}
    /// Digital button index.
    @NotNullByDefault public record ButtonBinding(int index) implements Binding {}
    /// Axis with optional negative or positive half selection.
    @NotNullByDefault public record AxisBinding(int index, int direction, boolean inverted) implements Binding {}
    /// Hat direction mask.
    @NotNullByDefault public record HatBinding(int hatIndex, int mask) implements Binding {}
    /// Logical controls for a single device.
    @NotNullByDefault public record Mapping(String guid, String name, @Nullable String platform,
            @Unmodifiable Map<GamepadButton, Binding> buttons, @Unmodifiable Map<GamepadAxis, Binding> axes) {
        /// Takes independent immutable snapshots.
        public Mapping {
            buttons = Map.copyOf(buttons);
            axes = Map.copyOf(axes);
        }

        /// Tests a digital, hat or thresholded analog binding. Missing inputs are neutral.
        public boolean evaluateButton(GamepadButton button, boolean[] rawButtons, float[] rawAxes, int[] rawHats) {
            return pressed(buttons.get(button), rawButtons, rawAxes, rawHats);
        }

        /// Resolves the selected half after inversion.
        private static boolean pressed(@Nullable Binding source, boolean[] keys, float[] values, int[] hats) {
            return switch (source) {
                case null -> false;
                case ButtonBinding(int i) -> i >= 0 && i < keys.length && keys[i];
                case HatBinding(int i, int mask) -> i >= 0 && i < hats.length && (hats[i] & mask) != 0;
                case AxisBinding(int i, int direction, boolean inverted) -> {
                    if (i < 0 || i >= values.length) yield false;
                    float v = inverted ? -values[i] : values[i];
                    yield direction == 0 ? Math.abs(v) >= .5f : v * Integer.signum(direction) >= .5f;
                }
            };
        }

        /// Returns a signed stick or unipolar trigger value.
        public float evaluateAxis(GamepadAxis axis, boolean[] rawButtons, float[] rawAxes, int[] rawHats) {
            @Nullable var source = axes.get(axis);
            if (!(source instanceof AxisBinding(int i, int direction, boolean inverted)))
                return pressed(source, rawButtons, rawAxes, rawHats) ? 1f : 0f;
            if (i < 0 || i >= rawAxes.length || !Float.isFinite(rawAxes[i])) return 0;
            float v = Math.clamp(inverted ? -rawAxes[i] : rawAxes[i], -1f, 1f);
            if (axis != GamepadAxis.LEFT_TRIGGER && axis != GamepadAxis.RIGHT_TRIGGER) {
                return direction == 0 ? v : Math.max(0f, direction < 0 ? -v : v);
            }
            return direction == 0 ? (v + 1f) * .5f : Math.max(0f, direction < 0 ? -v : v);
        }
    }

    /// Precompiled GUID format pattern.
    private static final Pattern GUID_PATTERN = Pattern.compile("[a-fA-F0-9]{32}");
    /// SDL input grammar.
    private static final Pattern SOURCE = Pattern.compile("b([0-9]+)|([+-]?)a([0-9]+)(~?)|h([0-9]+)\\.([0-9]+)");
    /// Names mapped to positional buttons.
    private static final @Unmodifiable Map<String, GamepadButton> BUTTON_MAP = index(
            ("a b x y dpup dpdown dpleft dpright leftshoulder rightshoulder leftstick rightstick "
                    + "back start guide misc1 paddle1 paddle2 paddle3 paddle4").split(" "),
            GamepadButton.values());
    /// Names mapped to analog axes.
    private static final @Unmodifiable Map<String, GamepadAxis> AXIS_MAP = index(
            "leftx lefty rightx righty lefttrigger righttrigger".split(" "),
            GamepadAxis.values());
    /// Cached built-in mapping database.
    private static final GameControllerDB BUILTINS = buildBuiltins();
    /// Thread-safe overlay of application-registered custom SDL mapping lines.
    private static final AtomicReference<GameControllerDB> CUSTOM = new AtomicReference<>(new GameControllerDB());
    /// Cached merge of {@link #BUILTINS} and {@link #CUSTOM} for lock-free reads.
    private static final AtomicReference<GameControllerDB> EFFECTIVE = new AtomicReference<>(BUILTINS);

    /// Builds an immutable name-to-enum lookup map.
    private static <E> @Unmodifiable Map<String, E> index(String[] names, E[] values) {
        var map = new HashMap<String, E>(names.length * 2);
        for (int i = 0; i < names.length; i++) map.put(names[i], values[i]);
        return Map.copyOf(map);
    }
    /// GUID and platform index.
    private final @Unmodifiable Map<String, Mapping> rows;

    /// Empty mapping collection.
    public GameControllerDB() { this(Map.of()); }
    /// Snapshots a merged index.
    private GameControllerDB(Map<String, Mapping> rows) { this.rows = Map.copyOf(rows); }

    /// Encodes four little-endian USB identity words.
    public static String sdlGuid(int busType, int vendorId, int productId, int version) {
        byte[] bytes = new byte[16];
        int i = 0;
        for (int word : new int[]{busType, vendorId, productId, version}) {
            bytes[i] = (byte) word;
            bytes[i + 1] = (byte) (word >>> 8);
            i += 4;
        }
        return HexFormat.of().formatHex(bytes);
    }

    /// Common USB identities and positional layouts, overlaid with any mappings registered via {@link #registerMapping(String)}.
    public static GameControllerDB withBuiltins() {
        return EFFECTIVE.get();
    }

    /// Registers one or more SDL controller mapping lines into the global copy-on-write registry
    /// consulted by {@link #withBuiltins()}.
    public static synchronized void registerMapping(String sdlMappingLine) {
        Objects.requireNonNull(sdlMappingLine, "sdlMappingLine");
        GameControllerDB nextCustom = CUSTOM.get().load(sdlMappingLine);
        if (nextCustom.rows.equals(CUSTOM.get().rows)) return;
        CUSTOM.set(nextCustom);
        var merged = new HashMap<>(BUILTINS.rows);
        merged.putAll(nextCustom.rows);
        EFFECTIVE.set(new GameControllerDB(merged));
    }

    /// Constructs the cached built-in mapping database once.
    private static GameControllerDB buildBuiltins() {
        var text = new StringBuilder();
        for (String row : List.of("045e028e Xbox 360", "045e02d1 Xbox One", "045e02ea Xbox One S",
                "045e0b12 Xbox Series", "045e0b13 Xbox Series Wireless", "045e02dd Xbox One", "054c05c4 DualShock 4", "054c09cc DualShock 4", "054c0ce6 DualSense",
                "057e2009 Switch Pro", "28de1205 Steam Deck", "28de1206 Steam Deck", "28de11ff Steam Virtual", "2dc86001 8BitDo",
                "2dc83106 8BitDo Ultimate", "2dc86003 8BitDo Pro 2", "046dc21d Logitech F310", "046dc21f Logitech F710")) {
            int vid = Integer.parseInt(row, 0, 4, 16);
            int pid = Integer.parseInt(row, 4, 8, 16);
            for (int version : new int[]{0, 0x100, 0x110, 0x111, 0x114, 0x200, 0x8111}) {
                text.append(sdlGuid(3, vid, pid, version)).append(',').append(row.substring(9))
                        .append(",dpup:h0.1,dpright:h0.2,dpdown:h0.4,dpleft:h0.8,leftx:a0,lefty:a1,")
                        .append("leftshoulder:b4,rightshoulder:b5,back:b6,start:b7,guide:b8,leftstick:b9,rightstick:b10,")
                        .append(vid == 0x057e ? "a:b1,b:b0,x:b3,y:b2,rightx:a2,righty:a3,lefttrigger:b6,righttrigger:b7,back:b8,start:b9,leftstick:b10,rightstick:b11,guide:b12,"
                                : vid == 0x054c ? "a:b0,b:b1,x:b3,y:b2,rightx:a2,righty:a5,lefttrigger:a3,righttrigger:a4,back:b8,start:b9,guide:b10,leftstick:b11,rightstick:b12,"
                                : "a:b0,b:b1,x:b2,y:b3,rightx:a3,righty:a4,lefttrigger:a2,righttrigger:a5,")
                        .append('\n');
                if (vid == 0x054c) {
                    text.append(sdlGuid(3, vid, pid, version)).append(',').append(row.substring(9))
                            .append(",platform:Windows,a:b1,b:b2,x:b0,y:b3,leftshoulder:b4,rightshoulder:b5,")
                            .append("back:b8,start:b9,leftstick:b10,rightstick:b11,guide:b12,misc1:b13,")
                            .append("leftx:a0,lefty:a1,rightx:a2,righty:a5,lefttrigger:a3,righttrigger:a4,")
                            .append("dpup:h0.1,dpright:h0.2,dpdown:h0.4,dpleft:h0.8\n");
                }
            }
        }
        return new GameControllerDB().load(text.toString());
    }

    /// Decodes a single source, skipping unsupported extensions.
    private static @Nullable Binding parse(String value) {
        var m = SOURCE.matcher(value);
        if (!m.matches()) return null;
        try {
            if (m.group(1) != null) return new ButtonBinding(Integer.parseInt(m.group(1)));
            if (m.group(3) != null) return new AxisBinding(Integer.parseInt(m.group(3)),
                    switch (m.group(2)) { case "-" -> -1; case "+" -> 1; default -> 0; }, !m.group(4).isEmpty());
            return new HatBinding(Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)));
        } catch (NumberFormatException ignored) { return null; }
    }

    /// Merges a mapping file without mutating the original.
    public GameControllerDB load(String dbText) {
        var result = new HashMap<>(rows);
        dbText.lines().map(String::strip).filter(line -> !line.startsWith("#")).forEach(line -> {
            var fields = line.split(",");
            if (fields.length < 3 || !GUID_PATTERN.matcher(fields[0]).matches()) return;
            var guid = fields[0].toLowerCase(Locale.ROOT);
            @Nullable String platform = null;
            var buttons = new EnumMap<GamepadButton, Binding>(GamepadButton.class);
            var axes = new EnumMap<GamepadAxis, Binding>(GamepadAxis.class);
            for (int i = 2; i < fields.length; i++) {
                var pair = fields[i].strip().split(":", 2);
                if (pair.length != 2) continue;
                if (pair[0].equals("platform")) { platform = pair[1].strip(); continue; }
                @Nullable var source = parse(pair[1]);
                if (source == null) continue;
                @Nullable GamepadButton b = BUTTON_MAP.get(pair[0]);
                @Nullable GamepadAxis a = AXIS_MAP.get(pair[0]);
                if (b != null) buttons.put(b, source);
                if (a != null) axes.put(a, source);
            }
            result.put(guid + Objects.toString(platform, "").toLowerCase(Locale.ROOT),
                    new Mapping(guid, fields[1], platform, buttons, axes));
        });
        return new GameControllerDB(result);
    }

    /// Prefers an exact platform match over a generic mapping.
    public @Nullable Mapping find(String guid, String platform) {
        String id = guid.toLowerCase(Locale.ROOT);
        return rows.getOrDefault(id + platform.toLowerCase(Locale.ROOT), rows.get(id));
    }

    /// Prefers the exact firmware revision, then version-independent rows, falling back across
    /// bus types (e.g., matching USB {@code busType=3} rows for Bluetooth {@code busType=5} pads).
    public @Nullable Mapping findByIds(int busType, int vendorId, int productId, int version, String platform) {
        @Nullable var row = find(sdlGuid(busType, vendorId, productId, version), platform);
        if (row != null) return row;
        if (version != 0) {
            row = find(sdlGuid(busType, vendorId, productId, 0), platform);
            if (row != null) return row;
        }
        if (busType != 3) {
            row = find(sdlGuid(3, vendorId, productId, version), platform);
            if (row != null) return row;
            if (version != 0) {
                return find(sdlGuid(3, vendorId, productId, 0), platform);
            }
        }
        return null;
    }
}
