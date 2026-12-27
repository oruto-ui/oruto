package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusEventKind;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-vector HSV/RGB/OKLCH color picker available as a popover swatch trigger or inline panel.
/// Retains the last chromatic hue when saturation or value drops to zero.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ColorPicker extends Component {
    /// Logical inner width shared by the SV canvas, sliders, and format controls.
    private static final float PANEL_WIDTH = 240f;
    /// Logical height of the 2D saturation-by-value canvas.
    private static final float SV_HEIGHT = 148f;
    /// Logical height of the horizontal hue and alpha sliders.
    private static final float SLIDER_HEIGHT = 14f;
    /// Logical edge length of each preset color chip.
    private static final float SWATCH_SIZE = 20f;
    /// Logical spacing between preset swatches.
    private static final float SWATCH_GAP = 6f;
    /// Default curated neutral and accent preset swatches.
    private static final @Unmodifiable List<Color> DEFAULT_PRESETS = List.of(
            Color.argb8(0xff111827), Color.argb8(0xff6b7280), Color.argb8(0xffffffff),
            Color.argb8(0xffef4444), Color.argb8(0xfff97316), Color.argb8(0xffeab308),
            Color.argb8(0xff22c55e), Color.argb8(0xff06b6d4), Color.argb8(0xff3b82f6),
            Color.argb8(0xff6366f1), Color.argb8(0xffa855f7), Color.argb8(0xffec4899));
    /// Seven-stop HSV hue spectrum sweeping 0 through 360 degrees.
    private static final @Unmodifiable List<ColorStop> HUE_STOPS = List.of(
            new ColorStop(0f / 6f, Color.srgb(1f, 0f, 0f)),
            new ColorStop(1f / 6f, Color.srgb(1f, 1f, 0f)),
            new ColorStop(2f / 6f, Color.srgb(0f, 1f, 0f)),
            new ColorStop(3f / 6f, Color.srgb(0f, 1f, 1f)),
            new ColorStop(4f / 6f, Color.srgb(0f, 0f, 1f)),
            new ColorStop(5f / 6f, Color.srgb(1f, 0f, 1f)),
            new ColorStop(6f / 6f, Color.srgb(1f, 0f, 0f)));
    /// Light square color for alpha checkerboards.
    private static final Color CHECKER_LIGHT = Color.argb8(0xffffffff);
    /// Neutral square color for alpha checkerboards.
    private static final Color CHECKER_DARK = Color.argb8(0xffd1d5db);

    /// True when rendered directly without a popover trigger.
    private final boolean inlinePanel;
    /// Authoritative color source.
    private final ReadableSignal<Color> source;
    /// Local storage when uncontrolled.
    private final @Nullable Signal<Color> local;
    /// External listener notified on user-initiated color changes.
    private Consumer<Color> listener;
    /// Whether the popover panel is currently visible in trigger mode.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Active text serialization format.
    private final Signal<ColorFormat> format = Signal.of(ColorFormat.HEX);
    /// Current editable text representation inside the format input field.
    private final Signal<String> textDraft;
    /// Whether the current text draft failed parsing.
    private final BooleanSignal textInvalid = Signal.ofBoolean(false);
    /// Whether the alpha slider and translucent formatting are enabled.
    private boolean showAlpha = true;
    /// Trigger control size density.
    private ControlSize size = ControlSize.M;
    /// Preset swatch colors shown beneath the format controls.
    private @Unmodifiable List<Color> presets = DEFAULT_PRESETS;
    /// Retained HSV hue in degrees [0, 360), preserved across zero saturation or value.
    private float hue;
    /// Retained HSV saturation in [0, 1].
    private float saturation;
    /// Retained HSV value in [0, 1].
    private float value;
    /// Retained straight alpha in [0, 1].
    private float alpha;
    /// Last color emitted by this picker to prevent overwriting retained hue on echo updates.
    private @Nullable Color lastCommitted;
    /// True while updating `textDraft` programmatically so change listeners do not re-parse.
    private boolean syncingText;
    /// Live trigger control in popover mode.
    private @Nullable Trigger trigger;
    /// Live popover wrapper in trigger mode.
    private @Nullable Popover popover;

    /// Initializes shared state for trigger and inline panel modes.
    private ColorPicker(boolean inlinePanel, Color initial, @Nullable ReadableSignal<Color> external,
                        Consumer<Color> listener) {
        this.inlinePanel = inlinePanel;
        local = external == null ? Signal.of(initial.toSrgb()) : null;
        source = external == null ? Objects.requireNonNull(local) : external;
        this.listener = Objects.requireNonNull(listener);
        float[] hsv = colorToHsv(source.peek());
        hue = hsv[0];
        saturation = hsv[1];
        value = hsv[2];
        alpha = showAlpha ? source.peek().alpha() : 1f;
        textDraft = Signal.of(formatColor(hsvToColor(hue, saturation, value, alpha), format.peek(), showAlpha));
    }

    /// Creates an uncontrolled popover-backed swatch trigger.
    public static ColorPicker of(Color initial) {
        return new ColorPicker(false, Objects.requireNonNull(initial), null, ignored -> {});
    }

    /// Creates a controlled popover-backed swatch trigger.
    public static ColorPicker controlled(ReadableSignal<Color> value, Consumer<Color> onChange) {
        Objects.requireNonNull(value);
        Objects.requireNonNull(onChange);
        return new ColorPicker(false, value.peek(), value, onChange);
    }

    /// Creates an uncontrolled inline color picker panel.
    public static ColorPicker panel(Color initial) {
        return new ColorPicker(true, Objects.requireNonNull(initial), null, ignored -> {});
    }

    /// Creates a controlled inline color picker panel.
    public static ColorPicker panelControlled(ReadableSignal<Color> value, Consumer<Color> onChange) {
        Objects.requireNonNull(value);
        Objects.requireNonNull(onChange);
        return new ColorPicker(true, value.peek(), value, onChange);
    }

    /// Replaces the user change callback.
    public ColorPicker onChange(Consumer<Color> listener) {
        checkMutation();
        this.listener = Objects.requireNonNull(listener);
        return this;
    }

    /// Shows or hides the alpha channel slider and alpha notation.
    public ColorPicker showAlpha(boolean enabled) {
        checkMutation();
        if (showAlpha != enabled) {
            showAlpha = enabled;
            if (!enabled) alpha = 1f;
            syncTextDraft();
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Sets the active text serialization and parsing format.
    public ColorPicker format(ColorFormat value) {
        checkMutation();
        format.set(Objects.requireNonNull(value));
        syncTextDraft();
        return this;
    }

    /// Replaces the preset swatch palette; pass an empty list to hide the row.
    public ColorPicker presets(List<Color> colors) {
        checkMutation();
        presets = List.copyOf(Objects.requireNonNull(colors));
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the trigger button size in popover mode.
    public ColorPicker size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value);
        if (trigger != null) trigger.markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Returns the currently committed color.
    public Color value() {
        return source.peek();
    }

    /// Whether the popover panel is currently open (always false in inline panel mode).
    public boolean isOpen() {
        return !inlinePanel && open.peek();
    }

    /// Returns the active retained hue in degrees [0, 360).
    float hue() {
        syncFromSource();
        return hue;
    }

    /// Returns the active retained saturation in [0, 1].
    float saturation() {
        syncFromSource();
        return saturation;
    }

    /// Returns the active retained value in [0, 1].
    float brightness() {
        syncFromSource();
        return value;
    }

    /// Returns the active alpha in [0, 1].
    float alphaValue() {
        syncFromSource();
        return showAlpha ? alpha : 1f;
    }

    /// Whether this picker or any ancestor is currently disabled.
    boolean isEffectivelyDisabled() {
        for (@Nullable Widget w = this; w != null; w = w.parent()) {
            if (w.isDisabled()) return true;
        }
        return false;
    }

    /// Synchronizes internal HSV channels with external signal updates while preserving hue on achromatic colors.
    private void syncFromSource() {
        Color current = source.peek();
        if (sameQuantized(current, lastCommitted)) return;
        float[] hsv = colorToHsv(current);
        if (hsv[1] > 1e-4f && hsv[2] > 1e-4f) hue = hsv[0];
        saturation = hsv[1];
        value = hsv[2];
        alpha = showAlpha ? current.alpha() : 1f;
        lastCommitted = current;
    }

    /// Commits a new HSV+A tuple and emits the corresponding sRGB color.
    private void commitHsv(float h, float s, float v, float a) {
        if (isEffectivelyDisabled()) return;
        hue = wrapHue(h);
        saturation = clamp01(s);
        value = clamp01(v);
        alpha = showAlpha ? clamp01(a) : 1f;
        Color next = hsvToColor(hue, saturation, value, alpha);
        lastCommitted = next;
        if (local != null) local.set(next);
        syncTextDraft();
        listener.accept(next);
    }

    /// Commits an explicit color (from preset swatch or parsed text), preserving hue when achromatic.
    private void commitColor(Color next, boolean updateText) {
        if (isEffectivelyDisabled()) return;
        Color srgb = next.toSrgb();
        float a = showAlpha ? srgb.alpha() : 1f;
        Color normalized = Color.srgb(clamp01(srgb.c0()), clamp01(srgb.c1()), clamp01(srgb.c2()), a);
        float[] hsv = colorToHsv(normalized);
        if (hsv[1] > 1e-4f && hsv[2] > 1e-4f) hue = hsv[0];
        saturation = hsv[1];
        value = hsv[2];
        alpha = a;
        lastCommitted = normalized;
        if (local != null) local.set(normalized);
        if (updateText) syncTextDraft();
        else textInvalid.set(false);
        listener.accept(normalized);
    }

    /// Refreshes the text field draft from the current color and active format.
    private void syncTextDraft() {
        syncingText = true;
        try {
            textInvalid.set(false);
            textDraft.set(formatColor(hsvToColor(hue, saturation, value, showAlpha ? alpha : 1f),
                    format.peek(), showAlpha));
        } finally {
            syncingText = false;
        }
    }

    /// Keeps HSV state and formatted text synchronized with external signal changes while mounted.
    @Override protected void onMount() {
        mountScope().effect(() -> {
            Color incoming = source.get();
            if (!sameQuantized(incoming, lastCommitted)) {
                float[] hsv = colorToHsv(incoming);
                if (hsv[1] > 1e-4f && hsv[2] > 1e-4f) hue = hsv[0];
                saturation = hsv[1];
                value = hsv[2];
                alpha = showAlpha ? incoming.alpha() : 1f;
                lastCommitted = incoming;
                runtime().scheduleAfterCommit(this::syncTextDraft);
            }
        });
    }

    /// Builds either the inline panel directly or the popover-backed swatch trigger.
    @Override protected Widget build(BuildContext cx) {
        if (inlinePanel) return buildPanel();
        var btn = new Trigger(this);
        trigger = btn;
        var pop = Popover.controlled(btn, open, next -> {
            if (next && isEffectivelyDisabled()) return;
            open.set(next);
        }, this::buildPanel).placement(PopoverPlacement.BOTTOM_START).padding(12f, 12f);
        popover = pop;
        return pop;
    }

    /// Builds the 240px vector picker surface shared by popover and inline panel modes.
    private Widget buildPanel() {
        var sv = new SvCanvas(this);
        var hueBar = new HueSlider(this);
        var formatSwitch = SegmentedControl.controlled(List.of(
                SegmentOption.of(ColorFormat.HEX, "HEX"),
                SegmentOption.of(ColorFormat.RGB, "RGB"),
                SegmentOption.of(ColorFormat.OKLCH, "OKLCH")),
                format, next -> {
                    format.set(next);
                    syncTextDraft();
                }).size(ControlSize.S).fullWidth(true);

        var input = TextField.controlled(textDraft, draft -> {
            if (syncingText) return;
            textDraft.set(draft);
            @Nullable Color parsed = parseColor(draft, format.peek(), showAlpha, alpha);
            if (parsed != null) {
                commitColor(parsed, false);
            } else {
                textInvalid.set(true);
            }
        }).size(ControlSize.S).invalid(Signal.computed(textInvalid::get));
        input.onSubmit(() -> {
            @Nullable Color parsed = parseColor(textDraft.peek(), format.peek(), showAlpha, alpha);
            if (parsed != null) commitColor(parsed, true);
            else textInvalid.set(true);
        });
        input.input().onKey(EventPhase.AT_TARGET, kx -> {
            if (kx.event().action() == KeyAction.DOWN && kx.event().physicalKey() == PhysicalKey.ESCAPE
                    && textInvalid.peek()) {
                syncTextDraft();
                kx.preventDefault();
                kx.stopPropagation();
            }
        });
        input.input().onFocus(fx -> {
            if (fx.kind() == FocusEventKind.BLUR && textInvalid.peek()) {
                syncTextDraft();
            }
        });

        var children = new java.util.ArrayList<Widget>(5);
        children.add(sv);
        children.add(hueBar);
        if (showAlpha) children.add(new AlphaSlider(this));
        children.add(formatSwitch);
        children.add(input);
        if (!presets.isEmpty()) children.add(new SwatchRow(this, presets));

        var col = Flex.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(children.toArray(Widget[]::new));
        return Box.create().width(PANEL_WIDTH).child(col);
    }

    /// Closes the popover when in trigger mode.
    void closePopover() {
        if (popover != null && popover.isOpen()) popover.close();
    }

    /// Converts HSV degrees [0, 360) and unit saturation/value/alpha to sRGB.
    static Color hsvToColor(float hueDegrees, float sat, float val, float alpha) {
        float h = wrapHue(hueDegrees) / 60f;
        float s = clamp01(sat);
        float v = clamp01(val);
        float c = v * s;
        float x = c * (1f - Math.abs((h % 2f) - 1f));
        float m = v - c;
        float r, g, b;
        int sector = (int) Math.floor(h) % 6;
        switch (sector) {
            case 0 -> { r = c; g = x; b = 0; }
            case 1 -> { r = x; g = c; b = 0; }
            case 2 -> { r = 0; g = c; b = x; }
            case 3 -> { r = 0; g = x; b = c; }
            case 4 -> { r = x; g = 0; b = c; }
            default -> { r = c; g = 0; b = x; }
        }
        return Color.srgb(clamp01(r + m), clamp01(g + m), clamp01(b + m), clamp01(alpha));
    }

    /// Converts a color to HSV `{hueDegrees, saturation, value}`.
    static float[] colorToHsv(Color color) {
        Color rgb = color.toSrgb();
        float r = clamp01(rgb.c0());
        float g = clamp01(rgb.c1());
        float b = clamp01(rgb.c2());
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float delta = max - min;
        float h = 0f;
        if (delta > 1e-6f) {
            if (max == r) h = 60f * (((g - b) / delta) % 6f);
            else if (max == g) h = 60f * (((b - r) / delta) + 2f);
            else h = 60f * (((r - g) / delta) + 4f);
            h = wrapHue(h);
        }
        float s = max <= 1e-6f ? 0f : delta / max;
        return new float[]{h, s, max};
    }

    /// Formats a color canonically according to the selected format and alpha toggle.
    static String formatColor(Color color, ColorFormat fmt, boolean showAlpha) {
        Color srgb = color.toSrgb();
        float a = showAlpha ? clamp01(srgb.alpha()) : 1f;
        int r8 = Math.round(clamp01(srgb.c0()) * 255f);
        int g8 = Math.round(clamp01(srgb.c1()) * 255f);
        int b8 = Math.round(clamp01(srgb.c2()) * 255f);
        int a8 = Math.round(a * 255f);
        return switch (fmt) {
            case HEX -> showAlpha && a8 < 255
                    ? String.format(Locale.ROOT, "#%02X%02X%02X%02X", r8, g8, b8, a8)
                    : String.format(Locale.ROOT, "#%02X%02X%02X", r8, g8, b8);
            case RGB -> showAlpha && a8 < 255
                    ? String.format(Locale.ROOT, "rgba(%d, %d, %d, %.2f)", r8, g8, b8, a)
                    : String.format(Locale.ROOT, "%d, %d, %d", r8, g8, b8);
            case OKLCH -> {
                var lch = srgb.toOklch();
                yield showAlpha && a8 < 255
                        ? String.format(Locale.ROOT, "oklch(%.3f %.3f %.1f / %.2f)", lch.l(), lch.c(), lch.hueDegrees(), a)
                        : String.format(Locale.ROOT, "%.3f %.3f %.1f", lch.l(), lch.c(), lch.hueDegrees());
            }
        };
    }

    /// Parses a user-entered color string for the specified format, returning null on invalid input.
    static @Nullable Color parseColor(String raw, ColorFormat fmt, boolean showAlpha, float fallbackAlpha) {
        String text = raw.trim();
        if (text.isEmpty()) return null;
        return switch (fmt) {
            case HEX -> parseHex(text, showAlpha);
            case RGB -> parseRgb(text, showAlpha, fallbackAlpha);
            case OKLCH -> parseOklch(text, showAlpha, fallbackAlpha);
        };
    }

    /// Parses `#RGB`, `#RGBA`, `#RRGGBB`, or `#RRGGBBAA` with optional leading `#`.
    private static @Nullable Color parseHex(String text, boolean showAlpha) {
        String hex = text.startsWith("#") ? text.substring(1) : text;
        int len = hex.length();
        if (len != 3 && len != 4 && len != 6 && len != 8) return null;
        for (int i = 0; i < len; i++) {
            if (Character.digit(hex.charAt(i), 16) < 0) return null;
        }
        int r, g, b, a = 255;
        if (len <= 4) {
            r = Character.digit(hex.charAt(0), 16) * 17;
            g = Character.digit(hex.charAt(1), 16) * 17;
            b = Character.digit(hex.charAt(2), 16) * 17;
            if (len == 4 && showAlpha) a = Character.digit(hex.charAt(3), 16) * 17;
        } else {
            r = Integer.parseInt(hex.substring(0, 2), 16);
            g = Integer.parseInt(hex.substring(2, 4), 16);
            b = Integer.parseInt(hex.substring(4, 6), 16);
            if (len == 8 && showAlpha) a = Integer.parseInt(hex.substring(6, 8), 16);
        }
        return Color.srgb8(r, g, b, showAlpha ? a : 255);
    }

    /// Parses `r, g, b`, `rgb(...)`, or `rgba(...)`.
    private static @Nullable Color parseRgb(String text, boolean showAlpha, float fallbackAlpha) {
        String lower = text.toLowerCase(Locale.ROOT);
        String body = text;
        if (lower.startsWith("rgba(") && text.endsWith(")")) body = text.substring(5, text.length() - 1);
        else if (lower.startsWith("rgb(") && text.endsWith(")")) body = text.substring(4, text.length() - 1);
        String[] parts = body.replace('/', ' ').replace(',', ' ').trim().split("\\s+");
        if (parts.length != 3 && parts.length != 4) return null;
        try {
            float r = Float.parseFloat(parts[0]);
            float g = Float.parseFloat(parts[1]);
            float b = Float.parseFloat(parts[2]);
            if (!Float.isFinite(r) || !Float.isFinite(g) || !Float.isFinite(b)
                    || r < 0 || r > 255 || g < 0 || g > 255 || b < 0 || b > 255) return null;
            float a = showAlpha ? fallbackAlpha : 1f;
            if (parts.length == 4) {
                float parsedAlpha = Float.parseFloat(parts[3]);
                if (!Float.isFinite(parsedAlpha) || parsedAlpha < 0 || parsedAlpha > 1) return null;
                a = showAlpha ? parsedAlpha : 1f;
            }
            return Color.srgb(r / 255f, g / 255f, b / 255f, a);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /// Parses `oklch(l c h [/ a])` or space/comma-separated `l c h [/ a]`.
    private static @Nullable Color parseOklch(String text, boolean showAlpha, float fallbackAlpha) {
        String lower = text.toLowerCase(Locale.ROOT);
        String body = text;
        if (lower.startsWith("oklch(") && text.endsWith(")")) body = text.substring(6, text.length() - 1);
        String[] parts = body.replace('/', ' ').replace(',', ' ').trim().split("\\s+");
        if (parts.length != 3 && parts.length != 4) return null;
        try {
            String ls = parts[0];
            float l = ls.endsWith("%")
                    ? Float.parseFloat(ls.substring(0, ls.length() - 1)) / 100f
                    : Float.parseFloat(ls);
            float c = Float.parseFloat(parts[1]);
            String hs = parts[2].toLowerCase(Locale.ROOT);
            float h = hs.endsWith("deg")
                    ? Float.parseFloat(hs.substring(0, hs.length() - 3))
                    : Float.parseFloat(hs);
            if (!Float.isFinite(l) || !Float.isFinite(c) || !Float.isFinite(h) || l < 0f || l > 1f || c < 0f) {
                return null;
            }
            float a = showAlpha ? fallbackAlpha : 1f;
            if (parts.length == 4) {
                String as = parts[3];
                float parsedAlpha = as.endsWith("%")
                        ? Float.parseFloat(as.substring(0, as.length() - 1)) / 100f
                        : Float.parseFloat(as);
                if (!Float.isFinite(parsedAlpha) || parsedAlpha < 0f || parsedAlpha > 1f) return null;
                a = showAlpha ? parsedAlpha : 1f;
            }
            Color srgb = Color.oklch(l, c, wrapHue(h), a).toSrgb();
            return Color.srgb(clamp01(srgb.c0()), clamp01(srgb.c1()), clamp01(srgb.c2()), a);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /// Draws an alternating checkerboard grid clipped inside `shape`.
    private static void paintCheckerboard(Canvas canvas, RoundedRect shape, float cellSize) {
        var box = shape.bounds();
        canvas.withClip(shape, clip -> {
            clip.fillRect(box, Brush.solid(CHECKER_LIGHT));
            int cols = (int) Math.ceil(box.width() / cellSize);
            int rows = (int) Math.ceil(box.height() / cellSize);
            var dark = Brush.solid(CHECKER_DARK);
            for (int row = 0; row < rows; row++) {
                for (int col = (row & 1); col < cols; col += 2) {
                    clip.fillRect(new Rect(box.x() + col * cellSize, box.y() + row * cellSize, cellSize, cellSize), dark);
                }
            }
        });
    }

    /// Tests whether two colors match at 8-bit sRGB precision.
    private static boolean sameQuantized(Color a, @Nullable Color b) {
        return b != null && a.toRgba8() == b.toRgba8();
    }

    /// Normalizes hue into `[0, 360)`.
    private static float wrapHue(float degrees) {
        float h = degrees % 360f;
        return h < 0f ? h + 360f : h;
    }

    /// Clamps a float into `[0, 1]`.
    private static float clamp01(float v) {
        return Float.isNaN(v) ? 0f : Math.clamp(v, 0f, 1f);
    }

    /// Focusable swatch button that opens the popover color panel.
    @NotNullByDefault
    private static final class Trigger extends SpectrumControl<Trigger> {
        /// Owning picker state.
        private final ColorPicker owner;

        /// Creates a popover trigger button.
        Trigger(ColorPicker owner) {
            super(new TriggerBehavior(), new TriggerSkin());
            this.owner = owner;
            semanticName("Color");
            style(s -> s.cursor(CursorShape.POINTER));
        }

        /// Watches active color and popover expansion.
        @Override protected void onMount() {
            super.onMount();
            watchLayout(() -> {
                owner.source.get();
                owner.format.get();
                owner.open.get();
            });
        }

        /// Exposes button semantics with expansion state.
        @Override public SemanticRole semanticRole() {
            return SemanticRole.BUTTON;
        }

        /// Reports popover expansion for assistive technologies.
        @Override public int semanticFlags(@Nullable PartId part) {
            return owner.open.peek() ? SemanticFlag.EXPANDED.mask() : 0;
        }

        /// Reports the formatted active color as the semantic label.
        @Override public String semanticName() {
            @Nullable String explicit = super.semanticName();
            String value = formatColor(owner.value(), owner.format.peek(), owner.showAlpha);
            return explicit != null && !explicit.isEmpty() ? explicit + " " + value : value;
        }

        /// Toggles the popover unless effectively disabled.
        private void toggle() {
            if (owner.isEffectivelyDisabled()) return;
            owner.open.set(!owner.open.peek());
        }

        /// Requests pointer focus on this trigger.
        void focusSelf() {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
        }

        /// Shapes trigger readout text.
        @Nullable TextLayoutResult shapeReadout(String text, float fontSize) {
            return shape(text, 0L, WritingMode.HORIZONTAL_TB, fontSize);
        }
    }

    /// Input behavior for the popover color trigger.
    @NotNullByDefault
    private static final class TriggerBehavior implements ControlBehavior<Trigger> {
        /// Toggles on primary press.
        @Override public void pointer(Trigger c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && !c.owner.isEffectivelyDisabled()) {
                c.focusSelf();
                c.toggle();
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Supports Enter, Space, and Down arrow to open/toggle the picker.
        @Override public void key(Trigger c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() != KeyAction.DOWN || c.owner.isEffectivelyDisabled()) return;
            switch (cx.event().physicalKey()) {
                case ENTER, SPACE -> c.toggle();
                case DOWN -> { if (!c.owner.open.peek()) c.owner.open.set(true); }
                default -> { return; }
            }
            cx.preventDefault();
        }

        /// Supports assistive click activation.
        @Override public boolean perform(Trigger c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || c.owner.isEffectivelyDisabled()) return false;
            c.toggle();
            return true;
        }
    }

    /// Draws the swatch preview, formatted readout, and chevron indicator.
    @NotNullByDefault
    private static final class TriggerSkin implements ControlSkin<Trigger> {
        /// Cached formatted readout layout.
        private @Nullable TextLayoutResult label;

        /// Computes trigger bounds aligned with sibling form controls.
        @Override public LayoutMetrics measure(Trigger c, LayoutContext cx, BoxConstraints limits) {
            var picker = c.owner;
            String text = formatColor(picker.value(), picker.format.peek(), picker.showAlpha);
            boolean vertical = cx.writingMode().isVertical();
            label = c.shapeReadout(text, c.theme().fontSize(picker.size));
            float textW = label == null ? text.length() * 7.5f : label.extent().width();
            float height = c.theme().height(picker.size);
            float width = Math.max(132f, 10f + 18f + 8f + textW + 28f);
            var size = limits.constrain(vertical ? new Size(height, width) : new Size(width, height));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Renders swatch checkerboard, fill, readout, and dropdown chevron.
        @Override public void paint(Trigger c, Canvas canvas, Rect box, float scale) {
            var p = c.theme().palette();
            boolean disabled = c.owner.isEffectivelyDisabled();
            boolean hover = !disabled && (c.pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
            boolean expanded = c.owner.open.peek();
            var outline = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 6f);
            canvas.fillRoundedRect(outline, Brush.solid(disabled ? p.surfaceSubtle()
                    : hover ? p.surfaceHover() : p.surface()));
            canvas.strokeRoundedRect(outline, expanded ? 1.5f : 1f,
                    Brush.solid(expanded ? p.accent() : disabled ? p.borderSubtle()
                            : hover ? p.borderStrong() : p.border()));

            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float swatchEdge = Math.min(18f, Math.max(12f, box.height() - 10f));
            float sx = rtl ? box.maxX() - 8f - swatchEdge : box.x() + 8f;
            float sy = box.centerY() - swatchEdge * 0.5f;
            var swatchShape = RoundedRect.of(sx, sy, swatchEdge, swatchEdge, 4f);
            Color current = c.owner.value().toSrgb();
            if (c.owner.showAlpha || current.alpha() < 0.999f) {
                paintCheckerboard(canvas, swatchShape, 4f);
            }
            canvas.fillRoundedRect(swatchShape, Brush.solid(current));
            canvas.strokeRoundedRect(swatchShape, 1f, Brush.solid(p.border()));

            var chevron = new Rect(rtl ? box.x() + 8f : box.maxX() - 22f, box.centerY() - 7f, 14f, 14f);
            var ink = disabled ? p.textDisabled() : p.textPrimary();
            VectorIcons.paint(canvas, expanded ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN,
                    chevron, disabled ? p.textDisabled() : p.textSecondary(), 1.5f);

            if (label != null) {
                var clip = new Rect(box.x() + (rtl ? 24f : 16f + swatchEdge), box.y(),
                        Math.max(0f, box.width() - swatchEdge - 40f), box.height());
                float tx = rtl ? clip.maxX() - label.extent().width() : clip.x();
                float ty = box.centerY() - label.extent().height() * 0.5f;
                canvas.withClip(clip, cl -> cl.drawGlyphRuns(label.glyphRuns(), tx, ty, Brush.solid(ink)));
            }
            c.ring(canvas, box, 6f, null);
        }
    }

    /// Interactive 2D saturation-by-value canvas drawn strictly with two stacked linear gradients.
    @NotNullByDefault
    private static final class SvCanvas extends SpectrumControl<SvCanvas> {
        /// Owning picker state.
        private final ColorPicker owner;
        /// Active pointer capture identifier or -1 when idle.
        private int pointer = -1;

        /// Creates the 2D SV spectrum canvas.
        SvCanvas(ColorPicker owner) {
            super(new SvBehavior(), new SvSkin());
            this.owner = owner;
            semanticName("Saturation and brightness");
            style(s -> s.cursor(CursorShape.CROSSHAIR));
        }

        /// Repaints when external color changes.
        @Override protected void onMount() {
            super.onMount();
            watchPaint(owner.source::get);
        }

        /// Clears active capture state on unmount.
        @Override protected void onUnmount() {
            pointer = -1;
            super.onUnmount();
        }

        /// Maps pointer coordinates to clamped `(saturation, value)`.
        private void pick(RoutedEventContext<PointerEvent> cx) {
            var b = hitEntry().worldBounds();
            float s = clamp01(cx.localX() / Math.max(1f, b.width()));
            float v = clamp01(1f - cx.localY() / Math.max(1f, b.height()));
            owner.commitHsv(owner.hue(), s, v, owner.alphaValue());
            markDirty(DirtyDomain.PAINT);
        }

        /// Exposes the canvas as a slider-like adjustable control.
        @Override public SemanticRole semanticRole() {
            return SemanticRole.SLIDER;
        }

        /// Begins pointer capture on this SV plane.
        void beginCapture(RoutedEventContext<PointerEvent> cx) {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
            pointer = cx.event().pointerId();
            runtime().inputDispatcher().setPointerCapture(pointer, this, null);
            setPseudoState(PseudoState.PRESSED, true);
            pick(cx);
        }

        /// Releases active pointer capture.
        void endCapture() {
            runtime().inputDispatcher().releasePointerCapture(pointer);
            pointer = -1;
            setPseudoState(PseudoState.PRESSED, false);
        }
    }

    /// Pointer capture and keyboard adjustment behavior for the 2D SV canvas.
    @NotNullByDefault
    private static final class SvBehavior implements ControlBehavior<SvCanvas> {
        /// Captures primary pointer drags across the SV plane.
        @Override public void pointer(SvCanvas c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && c.pointer < 0 && !c.owner.isEffectivelyDisabled()) {
                c.beginCapture(cx);
            } else if (e.pointerId() == c.pointer && e.action() == PointerAction.MOVE) {
                c.pick(cx);
            } else if (e.pointerId() == c.pointer && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
                c.endCapture();
            } else return;
            cx.preventDefault();
            cx.stopPropagation();
        }

        /// Adjusts saturation with Left/Right and value with Up/Down (Shift accelerates).
        @Override public void key(SvCanvas c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() != KeyAction.DOWN || c.owner.isEffectivelyDisabled()) return;
            float step = (cx.event().modifiersMask() & KeyEvent.SHIFT) != 0 ? 0.10f : 0.02f;
            float s = c.owner.saturation();
            float v = c.owner.brightness();
            switch (cx.event().physicalKey()) {
                case LEFT -> s -= step;
                case RIGHT -> s += step;
                case UP -> v += step;
                case DOWN -> v -= step;
                default -> { return; }
            }
            c.owner.commitHsv(c.owner.hue(), s, v, c.owner.alphaValue());
            c.markDirty(DirtyDomain.PAINT);
            cx.preventDefault();
        }
    }

    /// Renders the stacked white-to-hue and transparent-to-black gradients plus dual-ring reticle.
    @NotNullByDefault
    private static final class SvSkin implements ControlSkin<SvCanvas> {
        /// Reserves the fixed SV plane aspect ratio.
        @Override public LayoutMetrics measure(SvCanvas c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(PANEL_WIDTH, SV_HEIGHT));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the pure-vector SV plane and high-contrast circular reticle.
        @Override public void paint(SvCanvas c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var shape = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 6f);
            Color pureHue = hsvToColor(c.owner.hue(), 1f, 1f, 1f);
            canvas.withClip(shape, clip -> {
                clip.fillRect(box, Gradient.linear(box.x(), box.y(), box.maxX(), box.y(),
                        Color.WHITE, pureHue));
                clip.fillRect(box, Gradient.linear(box.x(), box.y(), box.x(), box.maxY(),
                        Color.TRANSPARENT, Color.BLACK));
            });
            canvas.strokeRoundedRect(shape, 1f, Brush.solid(c.theme().palette().borderSubtle()));

            float rx = box.x() + c.owner.saturation() * box.width();
            float ry = box.y() + (1f - c.owner.brightness()) * box.height();
            canvas.strokeCircle(rx, ry, 6.5f, 2f, Brush.solid(Color.argb8(0xcc000000)));
            canvas.strokeCircle(rx, ry, 5f, 1.5f, Brush.solid(Color.WHITE));
            c.ring(canvas, box, 6f, null);
        }
    }

    /// Horizontal 7-stop HSV hue bar.
    @NotNullByDefault
    private static final class HueSlider extends SpectrumControl<HueSlider> {
        /// Owning picker state.
        private final ColorPicker owner;
        /// Active pointer capture id or -1.
        private int pointer = -1;

        /// Creates the hue spectrum bar.
        HueSlider(ColorPicker owner) {
            super(new HueBehavior(), new HueSkin());
            this.owner = owner;
            semanticName("Hue");
            style(s -> s.cursor(CursorShape.GRAB).pseudo(PseudoState.PRESSED, p -> p.cursor(CursorShape.GRABBING)));
        }

        /// Repaints when external color changes.
        @Override protected void onMount() {
            super.onMount();
            watchPaint(owner.source::get);
        }

        /// Clears active capture state on unmount.
        @Override protected void onUnmount() {
            pointer = -1;
            super.onUnmount();
        }

        /// Updates hue from pointer position while retaining saturation, value, and alpha.
        private void pick(RoutedEventContext<PointerEvent> cx) {
            var b = hitEntry().worldBounds();
            float t = clamp01(cx.localX() / Math.max(1f, b.width()));
            float degrees = t >= 1f ? 359.99f : t * 360f;
            owner.commitHsv(degrees, owner.saturation(), owner.brightness(), owner.alphaValue());
            markDirty(DirtyDomain.PAINT);
        }

        /// Exposes hue slider semantics.
        @Override public SemanticRole semanticRole() { return SemanticRole.SLIDER; }
        @Override public Double semanticValueMin() { return 0d; }
        @Override public Double semanticValueMax() { return 360d; }
        @Override public Double semanticValueNow() { return (double) owner.hue(); }

        /// Begins pointer capture on the hue bar.
        void beginCapture(RoutedEventContext<PointerEvent> cx) {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
            pointer = cx.event().pointerId();
            runtime().inputDispatcher().setPointerCapture(pointer, this, null);
            setPseudoState(PseudoState.PRESSED, true);
            pick(cx);
        }

        /// Releases active pointer capture.
        void endCapture() {
            runtime().inputDispatcher().releasePointerCapture(pointer);
            pointer = -1;
            setPseudoState(PseudoState.PRESSED, false);
        }
    }

    /// Pointer and keyboard behavior for the hue bar.
    @NotNullByDefault
    private static final class HueBehavior implements ControlBehavior<HueSlider> {
        /// Captures primary pointer drags along the hue track.
        @Override public void pointer(HueSlider c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && c.pointer < 0 && !c.owner.isEffectivelyDisabled()) {
                c.beginCapture(cx);
            } else if (e.pointerId() == c.pointer && e.action() == PointerAction.MOVE) {
                c.pick(cx);
            } else if (e.pointerId() == c.pointer && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
                c.endCapture();
            } else return;
            cx.preventDefault();
            cx.stopPropagation();
        }

        /// Steps hue with Left/Right (±1° / ±15° with Shift) and jumps with Home/End.
        @Override public void key(HueSlider c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() != KeyAction.DOWN || c.owner.isEffectivelyDisabled()) return;
            float step = (cx.event().modifiersMask() & KeyEvent.SHIFT) != 0 ? 15f : 1f;
            float next = switch (cx.event().physicalKey()) {
                case LEFT -> c.owner.hue() - step;
                case RIGHT -> c.owner.hue() + step;
                case HOME -> 0f;
                case END -> 360f;
                default -> Float.NaN;
            };
            if (Float.isNaN(next)) return;
            c.owner.commitHsv(next >= 360f ? 359.99f : Math.max(0f, next), c.owner.saturation(), c.owner.brightness(), c.owner.alphaValue());
            c.markDirty(DirtyDomain.PAINT);
            cx.preventDefault();
        }
    }

    /// Paints the 7-stop linear hue gradient pill and draggable thumb.
    @NotNullByDefault
    private static final class HueSkin implements ControlSkin<HueSlider> {
        /// Reserves pill slider bounds.
        @Override public LayoutMetrics measure(HueSlider c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(PANEL_WIDTH, SLIDER_HEIGHT));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the rainbow track and thumb indicator.
        @Override public void paint(HueSlider c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            float r = box.height() * 0.5f;
            var pill = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), r);
            canvas.fillRoundedRect(pill, Gradient.linear(
                    new Point(box.x(), box.y()), new Point(box.maxX(), box.y()),
                    HUE_STOPS, GradientSpread.CLAMP, GradientInterpolation.SRGB));
            canvas.strokeRoundedRect(pill, 1f, Brush.solid(c.theme().palette().borderSubtle()));

            float t = clamp01(c.owner.hue() / 360f);
            float tx = box.x() + r + t * Math.max(0f, box.width() - box.height());
            float ty = box.centerY();
            canvas.fillCircle(tx, ty, r + 0.5f, Brush.solid(hsvToColor(c.owner.hue(), 1f, 1f, 1f)));
            canvas.strokeCircle(tx, ty, r + 0.5f, 2f, Brush.solid(Color.WHITE));
            canvas.strokeCircle(tx, ty, r + 1.5f, 1f, Brush.solid(Color.argb8(0x66000000)));
            c.ring(canvas, box, r, null);
        }
    }

    /// Horizontal alpha slider over a deterministic checkerboard underlay.
    @NotNullByDefault
    private static final class AlphaSlider extends SpectrumControl<AlphaSlider> {
        /// Owning picker state.
        private final ColorPicker owner;
        /// Active pointer capture id or -1.
        private int pointer = -1;

        /// Creates the opacity bar.
        AlphaSlider(ColorPicker owner) {
            super(new AlphaBehavior(), new AlphaSkin());
            this.owner = owner;
            semanticName("Opacity");
            style(s -> s.cursor(CursorShape.GRAB).pseudo(PseudoState.PRESSED, p -> p.cursor(CursorShape.GRABBING)));
        }

        /// Repaints when external color changes.
        @Override protected void onMount() {
            super.onMount();
            watchPaint(owner.source::get);
        }

        /// Clears active capture state on unmount.
        @Override protected void onUnmount() {
            pointer = -1;
            super.onUnmount();
        }

        /// Updates alpha from pointer position while retaining HSV hue, saturation, and value.
        private void pick(RoutedEventContext<PointerEvent> cx) {
            var b = hitEntry().worldBounds();
            float a = clamp01(cx.localX() / Math.max(1f, b.width()));
            owner.commitHsv(owner.hue(), owner.saturation(), owner.brightness(), a);
            markDirty(DirtyDomain.PAINT);
        }

        /// Exposes alpha slider semantics.
        @Override public SemanticRole semanticRole() { return SemanticRole.SLIDER; }
        @Override public Double semanticValueMin() { return 0d; }
        @Override public Double semanticValueMax() { return 1d; }
        @Override public Double semanticValueNow() { return (double) owner.alphaValue(); }

        /// Begins pointer capture on the alpha bar.
        void beginCapture(RoutedEventContext<PointerEvent> cx) {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
            pointer = cx.event().pointerId();
            runtime().inputDispatcher().setPointerCapture(pointer, this, null);
            setPseudoState(PseudoState.PRESSED, true);
            pick(cx);
        }

        /// Releases active pointer capture.
        void endCapture() {
            runtime().inputDispatcher().releasePointerCapture(pointer);
            pointer = -1;
            setPseudoState(PseudoState.PRESSED, false);
        }
    }

    /// Pointer and keyboard behavior for the opacity slider.
    @NotNullByDefault
    private static final class AlphaBehavior implements ControlBehavior<AlphaSlider> {
        /// Captures primary pointer drags along the alpha track.
        @Override public void pointer(AlphaSlider c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && c.pointer < 0 && !c.owner.isEffectivelyDisabled()) {
                c.beginCapture(cx);
            } else if (e.pointerId() == c.pointer && e.action() == PointerAction.MOVE) {
                c.pick(cx);
            } else if (e.pointerId() == c.pointer && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
                c.endCapture();
            } else return;
            cx.preventDefault();
            cx.stopPropagation();
        }

        /// Steps alpha with Left/Right (±0.01 / ±0.10 with Shift).
        @Override public void key(AlphaSlider c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() != KeyAction.DOWN || c.owner.isEffectivelyDisabled()) return;
            float step = (cx.event().modifiersMask() & KeyEvent.SHIFT) != 0 ? 0.10f : 0.01f;
            float next = switch (cx.event().physicalKey()) {
                case LEFT -> c.owner.alphaValue() - step;
                case RIGHT -> c.owner.alphaValue() + step;
                case HOME -> 0f;
                case END -> 1f;
                default -> Float.NaN;
            };
            if (Float.isNaN(next)) return;
            c.owner.commitHsv(c.owner.hue(), c.owner.saturation(), c.owner.brightness(), next);
            c.markDirty(DirtyDomain.PAINT);
            cx.preventDefault();
        }
    }

    /// Paints the checkerboard underlay, transparent-to-opaque gradient, and thumb.
    @NotNullByDefault
    private static final class AlphaSkin implements ControlSkin<AlphaSlider> {
        /// Reserves pill slider bounds.
        @Override public LayoutMetrics measure(AlphaSlider c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(PANEL_WIDTH, SLIDER_HEIGHT));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the checkerboard, alpha gradient, and circular thumb.
        @Override public void paint(AlphaSlider c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            float r = box.height() * 0.5f;
            var pill = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), r);
            paintCheckerboard(canvas, pill, 5f);
            Color opaque = hsvToColor(c.owner.hue(), c.owner.saturation(), c.owner.brightness(), 1f);
            Color transparent = Color.srgb(opaque.c0(), opaque.c1(), opaque.c2(), 0f);
            canvas.fillRoundedRect(pill, Gradient.linear(
                    box.x(), box.y(), box.maxX(), box.y(), transparent, opaque));
            canvas.strokeRoundedRect(pill, 1f, Brush.solid(c.theme().palette().borderSubtle()));

            float t = clamp01(c.owner.alphaValue());
            float tx = box.x() + r + t * Math.max(0f, box.width() - box.height());
            float ty = box.centerY();
            canvas.fillCircle(tx, ty, r + 0.5f, Brush.solid(Color.srgb(opaque.c0(), opaque.c1(), opaque.c2(), t)));
            canvas.strokeCircle(tx, ty, r + 0.5f, 2f, Brush.solid(Color.WHITE));
            canvas.strokeCircle(tx, ty, r + 1.5f, 1f, Brush.solid(Color.argb8(0x66000000)));
            c.ring(canvas, box, r, null);
        }
    }

    /// Wrapping horizontal row of preset color chips.
    @NotNullByDefault
    private static final class SwatchRow extends ContainerWidget {
        /// Builds one button chip per preset color.
        SwatchRow(ColorPicker owner, @Unmodifiable List<Color> colors) {
            var nodes = new Widget[colors.size()];
            for (int i = 0; i < colors.size(); i++) {
                nodes[i] = new SwatchButton(owner, colors.get(i));
            }
            children(nodes);
        }

        /// Wraps fixed-size chips across lines cleanly.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float maxW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : PANEL_WIDTH;
            var loose = BoxConstraints.loose(new Size(SWATCH_SIZE, SWATCH_SIZE));
            float x = 0f, y = 0f, maxUsed = 0f;
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            var kids = children();
            for (var kid : kids) {
                cx.layout(kid, loose, false);
                if (x > 0f && x + SWATCH_SIZE > maxW) {
                    x = 0f;
                    y += SWATCH_SIZE + SWATCH_GAP;
                }
                x += SWATCH_SIZE + SWATCH_GAP;
                maxUsed = Math.max(maxUsed, x - SWATCH_GAP);
            }
            float totalW = Math.clamp(maxUsed, limits.minWidth(), maxW);
            float totalH = kids.isEmpty() ? 0f : y + SWATCH_SIZE;
            x = 0f;
            y = 0f;
            for (var kid : kids) {
                if (x > 0f && x + SWATCH_SIZE > maxW) {
                    x = 0f;
                    y += SWATCH_SIZE + SWATCH_GAP;
                }
                cx.place(kid, rtl ? totalW - x - SWATCH_SIZE : x, y);
                x += SWATCH_SIZE + SWATCH_GAP;
            }
            return LayoutMetrics.of(totalW, Math.clamp(totalH, limits.minHeight(), limits.maxHeight()));
        }
    }

    /// Individual clickable preset color swatch chip.
    @NotNullByDefault
    private static final class SwatchButton extends SpectrumControl<SwatchButton> {
        /// Owning picker state.
        private final ColorPicker owner;
        /// Preset color represented by this chip.
        private final Color color;

        /// Creates one selectable swatch chip.
        SwatchButton(ColorPicker owner, Color color) {
            super(new SwatchBehavior(), new SwatchSkin());
            this.owner = owner;
            this.color = color.toSrgb();
            semanticName(formatColor(this.color, ColorFormat.HEX, true));
            style(s -> s.cursor(CursorShape.POINTER));
        }

        /// Repaints selection ring on external color changes.
        @Override protected void onMount() {
            super.onMount();
            watchPaint(owner.source::get);
        }

        /// Selects this preset swatch.
        private void select() {
            owner.commitColor(color, true);
            markDirty(DirtyDomain.PAINT);
        }

        /// Requests pointer focus on this swatch.
        void focusSelf() {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
        }

        /// Exposes button semantics.
        @Override public SemanticRole semanticRole() { return SemanticRole.BUTTON; }

        /// Marks the matching swatch as pressed/selected.
        @Override public int semanticFlags(@Nullable PartId part) {
            return sameQuantized(owner.value(), color) ? SemanticFlag.CHECKED.mask() : 0;
        }
    }

    /// Pointer and keyboard behavior for a preset color swatch.
    @NotNullByDefault
    private static final class SwatchBehavior implements ControlBehavior<SwatchButton> {
        /// Selects on primary press.
        @Override public void pointer(SwatchButton c, RoutedEventContext<PointerEvent> cx) {
            if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1 && !c.owner.isEffectivelyDisabled()) {
                c.focusSelf();
                c.select();
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Selects on Enter or Space.
        @Override public void key(SwatchButton c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() == KeyAction.DOWN && !c.owner.isEffectivelyDisabled()
                    && (cx.event().physicalKey() == PhysicalKey.ENTER || cx.event().physicalKey() == PhysicalKey.SPACE)) {
                c.select();
                cx.preventDefault();
            }
        }

        /// Supports assistive click activation.
        @Override public boolean perform(SwatchButton c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || c.owner.isEffectivelyDisabled()) return false;
            c.select();
            return true;
        }
    }

    /// Renders a rounded preset color chip with selection ring and keyboard focus ring.
    @NotNullByDefault
    private static final class SwatchSkin implements ControlSkin<SwatchButton> {
        /// Fixed square chip bounds.
        @Override public LayoutMetrics measure(SwatchButton c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(SWATCH_SIZE, SWATCH_SIZE));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the checkerboard (if translucent), color fill, border, and selection ring.
        @Override public void paint(SwatchButton c, Canvas canvas, Rect box, float scale) {
            var shape = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 5f);
            if (c.color.alpha() < 0.999f) paintCheckerboard(canvas, shape, 4f);
            canvas.fillRoundedRect(shape, Brush.solid(c.color));
            var p = c.theme().palette();
            boolean selected = sameQuantized(c.owner.value(), c.color);
            boolean contrast = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
            canvas.strokeRoundedRect(shape, selected ? 2f : 1f,
                    Brush.solid(selected ? p.accent() : contrast ? p.border() : p.borderSubtle()));
            c.ring(canvas, box, 5f, null);
        }
    }
}
