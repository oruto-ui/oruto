package org.glavo.oruto.core.environment;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.spi.host.AppMenuCapability;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.InteractionHints;
import org.glavo.oruto.spi.host.NavigationHistoryCapability;

import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.GlyphHintingMode;

import org.glavo.oruto.core.adorner.AdornerHostController;
import org.glavo.oruto.core.focus.FocusVisualStyle;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.interaction.Indication;
import org.glavo.oruto.core.saveable.SaveableStateRegistry;
import org.glavo.oruto.core.task.SuspenseTracker;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.ShortcutPlatform;
import org.glavo.oruto.spi.controller.ConfirmButtonPolicy;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.PlatformBehavior;
import org.glavo.oruto.spi.host.SystemPowerState;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.PrimarySelectionCapability;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.spi.storage.StorageCapability;
import org.glavo.oruto.spi.surface.PointerLockCapability;
import org.glavo.oruto.spi.host.SystemAppearance;
import java.util.concurrent.Executor;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Persistent identity-keyed environment. Values should themselves be immutable.
@NotNullByDefault
public final class Environment {
    /// Most recent input family.
    public static final EnvironmentKey<InputModality> INPUT_MODALITY = EnvironmentKey.of(() -> InputModality.MOUSE_KEYBOARD);
    /// Prompt family for the most recent controller.
    public static final EnvironmentKey<ControllerGlyphStyle> CONTROLLER_GLYPH_STYLE = EnvironmentKey.of(() -> ControllerGlyphStyle.GENERIC);
    /// Policy selecting which face button confirms and which cancels.
    public static final EnvironmentKey<ConfirmButtonPolicy> CONFIRM_BUTTON_POLICY =
            EnvironmentKey.of(() -> ConfirmButtonPolicy.AUTO_BY_GLYPH);

    /// Host shell actions, if available.
    public static final EnvironmentKey<@Nullable DesktopLaunchCapability> DESKTOP_LAUNCH = EnvironmentKey.of(() -> null);
    /// Native activation state of the owning window.
    public static final EnvironmentKey<Boolean> WINDOW_FOCUSED = EnvironmentKey.of(() -> true);

    /// Current system energy preferences.
    public static final EnvironmentKey<SystemPowerState> SYSTEM_POWER = EnvironmentKey.of(() -> SystemPowerState.UNKNOWN);

    /// Optional asynchronous file picker.
    public static final EnvironmentKey<@Nullable FileDialogCapability> FILE_DIALOG = EnvironmentKey.of(() -> null);
    /// Optional path-independent asynchronous file transfer capability.
    public static final EnvironmentKey<@Nullable FileTransferCapability> FILE_TRANSFER = EnvironmentKey.of(() -> null);
    /// Optional handle-based, streamable, bookmarkable storage capability.
    public static final EnvironmentKey<@Nullable StorageCapability> STORAGE = EnvironmentKey.of(() -> null);
    /// Current host preferences before application overrides.
    public static final EnvironmentKey<SystemAppearance> SYSTEM_APPEARANCE =
            EnvironmentKey.of(() -> SystemAppearance.DEFAULT);
    /// Current host interaction timing, gesture thresholds, and wheel scroll preferences.
    public static final EnvironmentKey<InteractionHints> INTERACTION_HINTS =
            EnvironmentKey.of(() -> InteractionHints.DEFAULT);
    /// Host clipboard when explicitly installed by a window or test environment.
    public static final EnvironmentKey<ClipboardCapability> CLIPBOARD = EnvironmentKey.of(() -> {
        throw new IllegalStateException("No host clipboard");
    });
    /// Optional X11/Wayland primary selection (middle-click paste) distinct from {@link #CLIPBOARD}.
    public static final EnvironmentKey<@Nullable PrimarySelectionCapability> PRIMARY_SELECTION =
            EnvironmentKey.of(() -> null);
    /// Optional unbounded relative mouse input capability for the owning window.
    public static final EnvironmentKey<@Nullable PointerLockCapability> POINTER_LOCK =
            EnvironmentKey.of(() -> null);
    /// Marshals background completions onto the UI thread. Headless inline callbacks must run on that thread.
    public static final EnvironmentKey<Executor> UI_EXECUTOR = EnvironmentKey.of(() -> Runnable::run);
    /// Resolves inherited family and style preferences for text widgets.
    public static final EnvironmentKey<@Nullable FontManager> FONT_MANAGER = EnvironmentKey.of(() -> null);
    /// Inherited application font fallback chain. No system font discovery is performed.
    public static final EnvironmentKey<FontFallbackChain> FONTS = EnvironmentKey.of(() -> {
        throw new IllegalStateException("TextWidget requires a font fallback chain");
    });

    /// Language and regional formatting.
    public static final EnvironmentKey<Locale> LOCALE = EnvironmentKey.of(() -> Locale.ROOT);
    /// Physical writing axes.
    public static final EnvironmentKey<WritingMode> WRITING_MODE = EnvironmentKey.of(() -> WritingMode.HORIZONTAL_TB);
    /// Logical inline direction.
    public static final EnvironmentKey<TextDirection> TEXT_DIRECTION = EnvironmentKey.of(() -> TextDirection.AUTO);
    /// Suppresses motion where requested.
    public static final EnvironmentKey<Boolean> REDUCED_MOTION = EnvironmentKey.of(() -> false);
    /// Application-level subtree animation toggle (defaults to {@code true}).
    /// Always subordinate to {@link #REDUCED_MOTION} and {@link DisplayMedium#E_PAPER}.
    public static final EnvironmentKey<Boolean> ANIMATIONS_ENABLED = EnvironmentKey.of(() -> true);
    /// Enables translucent optical glass materials when supported by the system and display.
    public static final EnvironmentKey<Boolean> TRANSPARENCY_ENABLED = EnvironmentKey.of(() -> true);
    /// Enables dynamic auto-hiding scrollbars when supported by the scroll container.
    public static final EnvironmentKey<Boolean> DYNAMIC_SCROLLBARS = EnvironmentKey.of(() -> false);
    /// Optional dual-ring keyboard focus indicator rendered in the top-level unclipped overlay.
    public static final EnvironmentKey<@Nullable FocusVisualStyle> FOCUS_VISUAL_STYLE = EnvironmentKey.of(() -> null);
    /// Default visual feedback factory used by {@code WidgetDirectives.indication(...)} when none is specified.
    public static final EnvironmentKey<Indication> INDICATION = EnvironmentKey.of(() -> Indication.NONE);
    /// Active redaction reasons applied to descendants (placeholders and privacy masks).
    public static final EnvironmentKey<RedactionReasons> REDACTION_REASONS =
            EnvironmentKey.of(() -> RedactionReasons.NONE);
    /// Nearest enclosing {@link SuspenseTracker}, or {@code null} outside a {@code Suspense} boundary.
    public static final EnvironmentKey<@Nullable SuspenseTracker> SUSPENSE_TRACKER =
            EnvironmentKey.of(() -> null);
    /// Nearest enclosing {@link AdornerHostController} supporting interactive anchored adorners.
    public static final EnvironmentKey<@Nullable AdornerHostController> ADORNER_HOST =
            EnvironmentKey.of(() -> null);
    /// Active {@link SaveableStateRegistry} for the enclosing branch or navigation entry, or {@code null} if none.
    public static final EnvironmentKey<@Nullable SaveableStateRegistry> SAVEABLE_STATE_REGISTRY =
            EnvironmentKey.of(() -> null);
    /// Enables forced color overrides.
    public static final EnvironmentKey<Boolean> HIGH_CONTRAST = EnvironmentKey.of(() -> false);
    /// Optional host OS accent or Material You wallpaper seed color.
    public static final EnvironmentKey<@Nullable Color> SYSTEM_ACCENT_COLOR = EnvironmentKey.of(() -> null);
    /// Logical distances from the left, top, right and bottom edges in x, y, width and height respectively.
    public static final EnvironmentKey<Rect> SAFE_INSETS = EnvironmentKey.of(() -> Rect.EMPTY);
    /// Dynamic software-keyboard / input-pane insets (left, top, right, bottom in x, y, width, height).
    /// Kept separate from {@link #SAFE_INSETS} so keyboard transitions avoid unnecessary full-tree relayouts.
    public static final EnvironmentKey<Rect> IME_INSETS = EnvironmentKey.of(() -> Rect.EMPTY);
    /// Occluded rectangle of the active software keyboard or floating input pane in logical surface coordinates.
    public static final EnvironmentKey<Rect> INPUT_PANE_RECT = EnvironmentKey.of(() -> Rect.EMPTY);
    /// Deflated inner corner radii propagated by rounded containers for concentric nesting.
    public static final EnvironmentKey<@Nullable CornerRadii> CONTAINER_CORNER_RADII = EnvironmentKey.of(() -> null);
    /// Device pixels per logical unit on the actual host.
    public static final EnvironmentKey<Float> RENDER_SCALE = EnvironmentKey.of(() -> 1f);
    /// Dynamic accessibility text scale multiplier applied to text and scaled metrics.
    public static final EnvironmentKey<Float> TEXT_SCALE = EnvironmentKey.of(() -> 1.0f);
    /// Theme-independent OS or client interaction conventions driving shortcuts, keymaps, menus, dialogs, and text behavior.
    public static final EnvironmentKey<PlatformBehavior> PLATFORM_BEHAVIOR =
            EnvironmentKey.of(PlatformBehavior::current);
    /// Operating-system convention governing {@link org.glavo.oruto.core.input.StandardShortcut} mappings and formatting.
    /// Defaults to {@link #PLATFORM_BEHAVIOR} when not explicitly bound.
    public static final EnvironmentKey<ShortcutPlatform> SHORTCUT_PLATFORM =
            EnvironmentKey.of(() -> ShortcutPlatform.fromBehavior(PlatformBehavior.current()));
    /// Platform primary shortcut modifier mask (`Ctrl` on Windows/Linux, `Meta` on macOS).
    /// Defaults to {@link #SHORTCUT_PLATFORM} / {@link #PLATFORM_BEHAVIOR} when not explicitly bound.
    public static final EnvironmentKey<Integer> PRIMARY_MODIFIER_MASK = EnvironmentKey.of(
            () -> PlatformBehavior.current().useMetaAsPrimaryModifier() ? KeyEvent.META : KeyEvent.CTRL);
    /// Whether shortcut labels use macOS glyph symbols (`⌘`, `⇧`, `⌥`, `⌃`).
    /// Defaults to {@link #SHORTCUT_PLATFORM} / {@link #PLATFORM_BEHAVIOR} when not explicitly bound.
    public static final EnvironmentKey<Boolean> USE_MAC_SHORTCUT_SYMBOLS = EnvironmentKey.of(
            () -> PlatformBehavior.current().useMacShortcutSymbols());
    /// Empty snapshot shared across roots.
    private static final Environment EMPTY = new Environment(Map.of());
    /// Distinguishes an explicit null override from an absent binding in immutable maps.
    private static final Object NULL_SENTINEL = new Object();
    /// Distinct immutable bindings.
    private final @Unmodifiable Map<EnvironmentKey<?>, Object> values;

    /// Accepts a frozen map.
    private Environment(@Unmodifiable Map<EnvironmentKey<?>, Object> values) {
        this.values = values;
    }

    /// Returns the snapshot with no explicit bindings.
    public static Environment empty() {
        return EMPTY;
    }

    /// Replaces one binding without changing the source.
    public <T> Environment with(EnvironmentKey<T> key, T value) {
        if (key == RENDER_SCALE && (!(value instanceof Float scale) || !(scale > 0) || !Float.isFinite(scale))) {
            throw new IllegalArgumentException("Invalid render scale");
        }
        if (key == TEXT_SCALE && (!(value instanceof Float scale) || !(scale > 0) || !Float.isFinite(scale))) {
            throw new IllegalArgumentException("Invalid text scale");
        }
        Object stored = value == null ? NULL_SENTINEL : value;
        if (stored.equals(values.get(key))) return this;
        var copy = new HashMap<>(values);
        copy.put(key, stored);
        return new Environment(Map.copyOf(copy));
    }

    /// Returns the effective caret blink interval, forcing {@link java.time.Duration#ZERO} under
    /// {@link #REDUCED_MOTION} or {@link DisplayMedium#E_PAPER}.
    public java.time.Duration effectiveCaretBlinkInterval() {
        return get(INTERACTION_HINTS).effectiveCaretBlinkInterval(get(REDUCED_MOTION), get(DISPLAY_MEDIUM));
    }

    /// Reports whether animations are enabled in this environment after applying OS reduced-motion
    /// and e-paper constraints.
    public boolean effectiveAnimationsEnabled() {
        return get(ANIMATIONS_ENABLED)
                && !get(REDUCED_MOTION)
                && get(DISPLAY_MEDIUM) != DisplayMedium.E_PAPER;
    }

    /// Reads a retained value or the key's default.
    @SuppressWarnings("unchecked")
    public <T> T get(EnvironmentKey<T> key) {
        @Nullable Object value = values.get(key);
        if (value != null) {
            return value == NULL_SENTINEL ? (T) null : (T) value;
        }
        if (key == SHORTCUT_PLATFORM) {
            return (T) ShortcutPlatform.fromBehavior(get(PLATFORM_BEHAVIOR));
        }
        if (key == PRIMARY_MODIFIER_MASK) {
            if (values.containsKey(SHORTCUT_PLATFORM)) {
                return (T) Integer.valueOf(get(SHORTCUT_PLATFORM).primaryModifierMask());
            }
            return (T) Integer.valueOf(get(PLATFORM_BEHAVIOR).useMetaAsPrimaryModifier() ? KeyEvent.META : KeyEvent.CTRL);
        }
        if (key == USE_MAC_SHORTCUT_SYMBOLS) {
            if (values.containsKey(SHORTCUT_PLATFORM)) {
                return (T) Boolean.valueOf(get(SHORTCUT_PLATFORM).usesMacSymbols());
            }
            return (T) Boolean.valueOf(get(PLATFORM_BEHAVIOR).useMacShortcutSymbols());
        }
        if (key == org.glavo.oruto.core.control.KeymapPreset.KEY) {
            return (T) (get(PLATFORM_BEHAVIOR).macOSKeymap()
                    ? org.glavo.oruto.core.control.KeymapPreset.MACOS
                    : org.glavo.oruto.core.control.KeymapPreset.STANDARD);
        }
        return key.defaultValue();
    }

    /// Whether the snapshot explicitly contains this key.
    public boolean containsLocal(EnvironmentKey<?> key) {
        return values.containsKey(key);
    }

    /// Overlays all explicit provider bindings.
    public Environment overlay(Environment overrides) {
        if (overrides.values.isEmpty()) return this;
        if (values.isEmpty()) return overrides;
        boolean changed = false;
        for (var entry : overrides.values.entrySet()) {
            if (!Objects.equals(values.get(entry.getKey()), entry.getValue())) {
                changed = true;
                break;
            }
        }
        if (!changed) return this;
        var copy = new HashMap<>(values);
        copy.putAll(overrides.values);
        return new Environment(Map.copyOf(copy));
    }

    /// Compares explicit bindings, including explicit null overrides.
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || other instanceof Environment env && values.equals(env.values);
    }

    /// Hashes explicit bindings.
    @Override
    public int hashCode() {
        return values.hashCode();
    }

    /// A popup inherits its logical owner's context and its host's scale, safe insets, medium, subpixel layout, and display color.
    public static Environment mergeSurfaceOverrides(Environment logicalOwnerEnv, Environment hostSurfaceEnv) {
        return logicalOwnerEnv.with(RENDER_SCALE, hostSurfaceEnv.get(RENDER_SCALE))
                .with(SAFE_INSETS, hostSurfaceEnv.get(SAFE_INSETS))
                .with(IME_INSETS, hostSurfaceEnv.get(IME_INSETS))
                .with(INPUT_PANE_RECT, hostSurfaceEnv.get(INPUT_PANE_RECT))
                .with(DISPLAY_MEDIUM, hostSurfaceEnv.get(DISPLAY_MEDIUM))
                .with(SUBPIXEL_LAYOUT, hostSurfaceEnv.get(SUBPIXEL_LAYOUT))
                .with(DISPLAY_COLOR_SPACE, hostSurfaceEnv.get(DISPLAY_COLOR_SPACE))
                .with(HDR_HEADROOM, hostSurfaceEnv.get(HDR_HEADROOM));
    }

    /// Physical display medium class guiding contrast, motion, and effect policies.
    public static final EnvironmentKey<DisplayMedium> DISPLAY_MEDIUM =
            EnvironmentKey.of(() -> DisplayMedium.STANDARD);
    /// Primary color gamut reported by the active display.
    public static final EnvironmentKey<DisplayColorSpace> DISPLAY_COLOR_SPACE =
            EnvironmentKey.of(() -> DisplayColorSpace.SRGB);
    /// Peak HDR luminance headroom multiplier (`>= 1.0f`; `1.0f` for SDR) reported by the active display.
    public static final EnvironmentKey<Float> HDR_HEADROOM = EnvironmentKey.of(() -> 1.0f);
    /// Policy controlling automatic tone/gamut mapping versus raw pass-through.
    public static final EnvironmentKey<ColorManagementPolicy> COLOR_MANAGEMENT_POLICY =
            EnvironmentKey.of(() -> ColorManagementPolicy.MANAGED);
    /// Tone-mapping operator applied when resolving extended-linear highlights to display headroom.
    public static final EnvironmentKey<ToneMappingMode> TONE_MAPPING_MODE =
            EnvironmentKey.of(() -> ToneMappingMode.BT2408);
    /// Preferred physical pixel order for opaque presentation.
    public static final EnvironmentKey<SubpixelLayout> SUBPIXEL_LAYOUT = EnvironmentKey.of(() -> SubpixelLayout.NONE);
    /// Low-resolution text grid fitting.
    public static final EnvironmentKey<GlyphHintingMode> GLYPH_HINTING = EnvironmentKey.of(() -> GlyphHintingMode.NONE);

    /// Optional system-wide application menu on the platform thread.
    public static final EnvironmentKey<@Nullable AppMenuCapability> APP_MENU =
            EnvironmentKey.of(() -> null);
    /// Optional host browser URL history capability for navigation stacks.
    public static final EnvironmentKey<@Nullable NavigationHistoryCapability> NAVIGATION_HISTORY =
            EnvironmentKey.of(() -> null);

    /// Owner window width class. Defaults to an 800-pixel viewport without a session.
    public static final EnvironmentKey<WindowSizeClass> WINDOW_SIZE_CLASS =
            EnvironmentKey.of(() -> WindowSizeClass.MEDIUM);
    /// Owner window height class. Defaults to a 600-pixel viewport without a session.
    public static final EnvironmentKey<WindowHeightSizeClass> WINDOW_HEIGHT_SIZE_CLASS =
            EnvironmentKey.of(() -> WindowHeightSizeClass.MEDIUM);
}
