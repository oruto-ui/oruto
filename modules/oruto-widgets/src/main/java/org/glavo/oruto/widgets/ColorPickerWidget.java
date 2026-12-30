package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusEventKind;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.theme.ControlSize;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.glavo.oruto.widgets.ColorPickerAreaCanvas.SvCanvas;
import org.glavo.oruto.widgets.ColorPickerChannelSliders.AlphaSlider;
import org.glavo.oruto.widgets.ColorPickerChannelSliders.HueSlider;
import org.glavo.oruto.widgets.ColorPickerTriggerAndSwatches.Trigger;
import org.glavo.oruto.widgets.ColorPickerTriggerAndSwatches.SwatchRow;
import static org.glavo.oruto.widgets.ColorPickerFormatCodec.clamp01;
import static org.glavo.oruto.widgets.ColorPickerFormatCodec.sameQuantized;
import static org.glavo.oruto.widgets.ColorPickerFormatCodec.wrapHue;

/// Pure-vector HSV/RGB/OKLCH color picker available as a popover swatch trigger or inline panel.
/// Retains the last chromatic hue when saturation or value drops to zero.
@NotNullByDefault
public final class ColorPickerWidget extends Component {
    /// Logical inner width shared by the SV canvas, sliders, and format controls.
    static final float PANEL_WIDTH = 240f;
    /// Default curated neutral and accent preset swatches.
    private static final @Unmodifiable List<Color> DEFAULT_PRESETS = List.of(
            Color.argb8(0xff111827), Color.argb8(0xff6b7280), Color.argb8(0xffffffff),
            Color.argb8(0xffef4444), Color.argb8(0xfff97316), Color.argb8(0xffeab308),
            Color.argb8(0xff22c55e), Color.argb8(0xff06b6d4), Color.argb8(0xff3b82f6),
            Color.argb8(0xff6366f1), Color.argb8(0xffa855f7), Color.argb8(0xffec4899));

    /// True when rendered directly without a popover trigger.
    private final boolean inlinePanel;
    /// Authoritative color source.
    final ReadableSignal<Color> source;
    /// Local storage when uncontrolled.
    private final @Nullable Signal<Color> local;
    /// External listener notified on user-initiated color changes.
    private Consumer<Color> listener;
    /// Whether the popover panel is currently visible in trigger mode.
    final BooleanSignal open = Signal.ofBoolean(false);
    /// Active text serialization format.
    final Signal<ColorFormat> format = Signal.of(ColorFormat.HEX);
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
    private @Nullable PopoverWidget popover;

    /// Initializes shared state for trigger and inline panel modes.
    private ColorPickerWidget(boolean inlinePanel, Color initial, @Nullable ReadableSignal<Color> external,
                        Consumer<Color> listener) {
        this.inlinePanel = inlinePanel;
        local = external == null ? Signal.of(initial.toSRGB()) : null;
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
    public static ColorPickerWidget of(Color initial) {
        return new ColorPickerWidget(false, Objects.requireNonNull(initial), null, ignored -> {});
    }

    /// Creates a controlled popover-backed swatch trigger.
    public static ColorPickerWidget controlled(ReadableSignal<Color> value, Consumer<Color> onChange) {
        Objects.requireNonNull(value);
        Objects.requireNonNull(onChange);
        return new ColorPickerWidget(false, value.peek(), value, onChange);
    }

    /// Creates an uncontrolled inline color picker panel.
    public static ColorPickerWidget panel(Color initial) {
        return new ColorPickerWidget(true, Objects.requireNonNull(initial), null, ignored -> {});
    }

    /// Creates a controlled inline color picker panel.
    public static ColorPickerWidget panelControlled(ReadableSignal<Color> value, Consumer<Color> onChange) {
        Objects.requireNonNull(value);
        Objects.requireNonNull(onChange);
        return new ColorPickerWidget(true, value.peek(), value, onChange);
    }

    /// Replaces the user change callback.
    public ColorPickerWidget onChange(Consumer<Color> listener) {
        checkMutation();
        this.listener = Objects.requireNonNull(listener);
        return this;
    }

    /// Shows or hides the alpha channel slider and alpha notation.
    public ColorPickerWidget showAlpha(boolean enabled) {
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
    public ColorPickerWidget format(ColorFormat value) {
        checkMutation();
        format.set(Objects.requireNonNull(value));
        syncTextDraft();
        return this;
    }

    /// Replaces the preset swatch palette; pass an empty list to hide the row.
    public ColorPickerWidget presets(List<Color> colors) {
        checkMutation();
        presets = List.copyOf(Objects.requireNonNull(colors));
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the trigger button size in popover mode.
    public ColorPickerWidget size(ControlSize value) {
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
    void commitHsv(float h, float s, float v, float a) {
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
    void commitColor(Color next, boolean updateText) {
        if (isEffectivelyDisabled()) return;
        Color srgb = next.toSRGB();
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
        var pop = PopoverWidget.controlled(btn, open, next -> {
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
        var formatSwitch = SegmentedControlWidget.controlled(List.of(
                SegmentOption.of(ColorFormat.HEX, "HEX"),
                SegmentOption.of(ColorFormat.RGB, "RGB"),
                SegmentOption.of(ColorFormat.OKLCH, "OKLCH")),
                format, next -> {
                    format.set(next);
                    syncTextDraft();
                }).size(ControlSize.S).fullWidth(true);

        var input = TextFieldWidget.controlled(textDraft, draft -> {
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

        var col = FlexWidget.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(children.toArray(Widget[]::new));
        return BoxWidget.create().width(PANEL_WIDTH).child(col);
    }

    /// Whether the trigger previews transparency.
    boolean showsAlpha() { return showAlpha; }

    /// Current trigger size.
    ControlSize triggerSize() { return size; }

    /// Closes the popover when in trigger mode.
    void closePopover() {
        if (popover != null && popover.isOpen()) popover.close();
    }

    /// Converts HSV degrees [0, 360) and unit saturation/value/alpha to sRGB.
    static Color hsvToColor(float hueDegrees, float sat, float val, float alpha) {
        return ColorPickerFormatCodec.hsvToColor(hueDegrees, sat, val, alpha);
    }

    /// Converts a color to HSV `{hueDegrees, saturation, value}`.
    static float[] colorToHsv(Color color) {
        return ColorPickerFormatCodec.colorToHsv(color);
    }

    /// Formats a color canonically according to the selected format and alpha toggle.
    static String formatColor(Color color, ColorFormat fmt, boolean showAlpha) {
        return ColorPickerFormatCodec.formatColor(color, fmt, showAlpha);
    }

    /// Parses a user-entered color string for the specified format, returning null on invalid input.
    static @Nullable Color parseColor(String raw, ColorFormat fmt, boolean showAlpha, float fallbackAlpha) {
        return ColorPickerFormatCodec.parseColor(raw, fmt, showAlpha, fallbackAlpha);
    }
}
