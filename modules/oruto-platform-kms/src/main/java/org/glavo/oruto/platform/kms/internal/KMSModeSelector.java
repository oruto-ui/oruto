package org.glavo.oruto.platform.kms.internal;

import org.glavo.oruto.spi.surface.SurfaceRotation;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Chooses one usable output without displacing another output's controller.
@NotNullByDefault
public final class KMSModeSelector {
    /// Timing index within a connector's native mode array.
    @NotNullByDefault
    public record Mode(int index, int width, int height, int refresh, boolean preferred) {}

    /// Controller masks index the resource table, not the DRM object IDs.
    @NotNullByDefault
    public record Connector(int id, String name, boolean connected, int mmWidth, int mmHeight,
                            int current, int possible, @Unmodifiable List<Mode> modes) {
        /// Retains a snapshot independent of the native resource lifetime.
        public Connector { modes = List.copyOf(modes); }
    }

    /// Complete scanout choice.
    @NotNullByDefault
    public record Selection(Connector connector, Mode mode, int crtc, float scale) {}

    /// Selection only.
    private KMSModeSelector() {}

    /// Parses a DRM `"panel orientation"` enum label into a clockwise {@link SurfaceRotation}.
    public static SurfaceRotation parsePanelOrientation(@Nullable String label) {
        if (label == null || label.isBlank()) {
            return SurfaceRotation.DEGREES_0;
        }
        return switch (label.strip().toLowerCase(Locale.ROOT)) {
            case "right side up" -> SurfaceRotation.DEGREES_90;
            case "upside down" -> SurfaceRotation.DEGREES_180;
            case "left side up" -> SurfaceRotation.DEGREES_270;
            default -> SurfaceRotation.DEGREES_0;
        };
    }

    /// Parses an explicit rotation degree override (`0`, `90`, `180`, or `270`), or returns `null` if unset or invalid.
    public static @Nullable SurfaceRotation parseRotationOverride(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return SurfaceRotation.fromDegrees(Integer.parseInt(value.strip()));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /// Resolves rotation from `ORUTO_KMS_ROTATION`, `-Doruto.kms.rotation`, or the DRM panel orientation label.
    public static SurfaceRotation resolveRotation(@Nullable String panelOrientation) {
        @Nullable SurfaceRotation env = parseRotationOverride(System.getenv("ORUTO_KMS_ROTATION"));
        if (env != null) {
            return env;
        }
        @Nullable SurfaceRotation prop = parseRotationOverride(System.getProperty("oruto.kms.rotation"));
        if (prop != null) {
            return prop;
        }
        return parsePanelOrientation(panelOrientation);
    }

    /// Prefers an existing route, otherwise uses a free compatible CRTC.
    public static @Nullable Selection select(List<Connector> connectors, List<Integer> controllers,
                                             @Nullable String requested, @Nullable String scale) {
        var occupied = new HashSet<Integer>();
        for (var connector : connectors) occupied.add(connector.current);
        for (var c : connectors) {
            if (!c.connected || c.modes.isEmpty() || requested != null && !requested.isBlank()
                    && !requested.equals(c.name)) continue;
            int crtc = controllers.contains(c.current) ? c.current : 0;
            for (int i = 0; crtc == 0 && i < Math.min(32, controllers.size()); i++) {
                if ((c.possible & (1 << i)) != 0 && !occupied.contains(controllers.get(i))) crtc = controllers.get(i);
            }
            if (crtc == 0) continue;
            var mode = c.modes.stream().max(Comparator.comparing(Mode::preferred)
                    .thenComparingLong(m -> (long) m.width * m.height).thenComparingInt(Mode::refresh)).orElseThrow();
            return new Selection(c, mode, crtc, scale(c, mode, scale));
        }
        return null;
    }

    /// Uses the physical diagonal when EDID reports a valid size.
    private static float scale(Connector c, Mode m, @Nullable String override) {
        if (override != null) {
            try {
                float value = Float.parseFloat(override);
                if (Float.isFinite(value) && value > 0) return value;
            } catch (NumberFormatException ignored) {
                // Fall back to the panel dimensions.
            }
        }
        return c.mmWidth > 0 && c.mmHeight > 0
                && Math.hypot(m.width, m.height) * 25.4 > 180 * Math.hypot(c.mmWidth, c.mmHeight) ? 2 : 1;
    }
}
