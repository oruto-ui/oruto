package org.glavo.oruto.conformance;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.lwjgl.util.freetype.FreeType.*;

/// Hinting engine and target matrix matching upstream fauntlet's CLI flags and FreeType load flags.
@NotNullByDefault
public final class FauntletHinting {
    /// Hinting engine selector.
    @NotNullByDefault
    public enum Engine {
        /// Disable hinting.
        NONE,
        /// Use the TrueType or CFF native interpreter.
        INTERPRETER,
        /// Force FreeType's autohinter and Oruto's automatic fitter.
        AUTO,
        /// Expand across unhinted, interpreter, and autohint engines.
        ALL
    }

    /// Hinting target selector.
    @NotNullByDefault
    public enum Target {
        /// Standard normal hinting mode.
        NORMAL,
        /// Light vertical-oriented hinting mode.
        LIGHT,
        /// Horizontal LCD hinting mode.
        LCD,
        /// Vertical LCD hinting mode.
        VERTICAL_LCD,
        /// Monochrome grid-fitting mode.
        MONO,
        /// Expand across all five targets.
        ALL
    }

    /// Concrete engine and target pair used for a single comparison instance.
    @NotNullByDefault
    public record Mode(Engine engine, Target target) {
        /// Unhinted mode constant.
        public static final Mode NONE = new Mode(Engine.NONE, Target.NORMAL);

        /// Rejects aggregate selectors on concrete instances.
        public Mode {
            if (engine == Engine.ALL) throw new IllegalArgumentException("Concrete mode cannot use Engine.ALL");
            if (engine != Engine.NONE && target == Target.ALL) {
                throw new IllegalArgumentException("Concrete mode cannot use Target.ALL");
            }
        }

        /// Returns the matching FreeType load flags excluding {@code FT_LOAD_NO_BITMAP}.
        public int freetypeLoadFlags() {
            return switch (engine) {
                case NONE -> FT_LOAD_NO_HINTING;
                case INTERPRETER -> FT_LOAD_NO_AUTOHINT | targetFlag(target);
                case AUTO -> FT_LOAD_FORCE_AUTOHINT | targetFlag(target);
                case ALL -> throw new IllegalStateException("Unexpected Engine.ALL");
            };
        }

        /// Formats the mode compactly for diagnostics.
        @Override public String toString() {
            return engine == Engine.NONE ? "None" : engine + "(" + target + ")";
        }
    }

    /// Utility class.
    private FauntletHinting() {}

    /// Parses a kebab-case engine option matching upstream fauntlet.
    public static Engine parseEngine(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "none" -> Engine.NONE;
            case "interpreter" -> Engine.INTERPRETER;
            case "auto" -> Engine.AUTO;
            case "all" -> Engine.ALL;
            default -> throw new IllegalArgumentException("Unknown hinting engine: " + value);
        };
    }

    /// Parses a kebab-case target option matching upstream fauntlet.
    public static Target parseTarget(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "normal" -> Target.NORMAL;
            case "light" -> Target.LIGHT;
            case "lcd" -> Target.LCD;
            case "vertical-lcd", "verticallcd" -> Target.VERTICAL_LCD;
            case "mono" -> Target.MONO;
            case "all" -> Target.ALL;
            default -> throw new IllegalArgumentException("Unknown hinting target: " + value);
        };
    }

    /// Expands engine and target selectors into concrete modes in upstream fauntlet order.
    public static @Unmodifiable List<Mode> expand(@Nullable Engine engine, @Nullable Target target) {
        Engine actualEngine = engine == null ? Engine.NONE : engine;
        Target actualTarget = target == null ? Target.NORMAL : target;
        var modes = new ArrayList<Mode>();
        switch (actualEngine) {
            case NONE -> modes.add(Mode.NONE);
            case INTERPRETER -> collect(Engine.INTERPRETER, actualTarget, modes);
            case AUTO -> collect(Engine.AUTO, actualTarget, modes);
            case ALL -> {
                modes.add(Mode.NONE);
                collect(Engine.INTERPRETER, actualTarget, modes);
                collect(Engine.AUTO, actualTarget, modes);
            }
        }
        return List.copyOf(modes);
    }

    /// Adds one or all targets for a concrete engine.
    private static void collect(Engine engine, Target target, List<Mode> modes) {
        if (target == Target.ALL) {
            for (var item : new Target[]{Target.NORMAL, Target.LIGHT, Target.LCD, Target.VERTICAL_LCD, Target.MONO}) {
                modes.add(new Mode(engine, item));
            }
        } else {
            modes.add(new Mode(engine, target));
        }
    }

    /// Converts a concrete target to its FreeType {@code FT_LOAD_TARGET_*} bitmask.
    private static int targetFlag(Target target) {
        return switch (target) {
            case NORMAL -> FT_LOAD_TARGET_NORMAL;
            case LIGHT -> FT_LOAD_TARGET_LIGHT;
            case LCD -> FT_LOAD_TARGET_LCD;
            case VERTICAL_LCD -> FT_LOAD_TARGET_LCD_V;
            case MONO -> FT_LOAD_TARGET_MONO;
            case ALL -> throw new IllegalStateException("Unexpected Target.ALL");
        };
    }
}
