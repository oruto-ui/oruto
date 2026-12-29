package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.internal.M3SpringValue;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.widgets.theme.ControlStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-line Material input with a floating label and optional validation and count hints.
@NotNullByDefault
public final class M3TextField extends ContainerWidget implements UnderlayPainter {
    /// Field surface treatment.
    @NotNullByDefault
    public enum Variant {
        /// Transparent field with a label notch.
        OUTLINED,
        /// Tonal field with a bottom indicator.
        FILLED
    }

    /// Field surface treatment.
    private final Variant variant;
    /// Accessible name and floating caption.
    private final String label;
    /// Native editing, selection, accessibility and IME host.
    private final TextInput input;
    /// Label position and type scale.
    private final M3SpringValue floating = new M3SpringValue();
    /// Focus stroke thickness.
    private final M3SpringValue stroke = new M3SpringValue();
    /// Optional leading glyph.
    private @Nullable StandardIcon leading;
    /// Optional trailing glyph.
    private @Nullable StandardIcon trailing;
    /// Optional clear action in the trailing slot.
    private @Nullable IconButton clear;
    /// Normal supporting line.
    private String support = "";
    /// Validation message, null when valid.
    private ReadableSignal<@Nullable String> error = Signal.of(null);
    /// Advisory character limit, zero to omit the counter.
    private int limit;

    /// Wraps an existing editable or controlled input. Configure adornments before mounting.
    public M3TextField(Variant variant, String label, TextInput input) {
        this.variant = Objects.requireNonNull(variant);
        this.label = Objects.requireNonNull(label);
        this.input = input.chromeless(true).skin(new EditorSkin());
        input.semanticName(label);
        input.style(s -> s.fontSize(16f).bind(StyleKey.FOREGROUND, () -> {
            var colors = Material3Tokens.from(environment()).colors();
            return error.get() == null ? colors.primary() : colors.error();
        }));
        children(input);
    }

    /// Creates a field with local editing state.
    public static M3TextField of(Variant variant, String label) {
        return new M3TextField(variant, label, TextInput.create());
    }

    /// Returns the editor for focus, selection and change listeners.
    public TextInput input() { return input; }

    /// Sets the leading glyph.
    public M3TextField leadingIcon(StandardIcon icon) { leading = icon; return this; }

    /// Sets the trailing glyph, replaced by a clear button when configured.
    public M3TextField trailingIcon(StandardIcon icon) { trailing = icon; return this; }

    /// Adds an accessible action that requests an empty value.
    public M3TextField clearable() {
        clear = IconButton.of(StandardIcon.CLOSE, "Clear " + label, () -> input.requestText(""))
                .controlStyle(ControlStyle.QUIET);
        children(input, clear);
        return this;
    }

    /// Sets the helper shown when valid.
    public M3TextField supportingText(String text) { support = text; return this; }

    /// Binds the validation message.
    public M3TextField errorText(ReadableSignal<@Nullable String> message) { error = message; return this; }

    /// Shows a code point count against an advisory maximum.
    public M3TextField maxLength(int maximum) {
        if (maximum <= 0) throw new IllegalArgumentException("Expected a positive limit");
        limit = maximum;
        return this;
    }

    /// Repaints both the field and the editor when validation changes.
    @Override protected void onMount() {
        super.onMount();
        watchLayout(error::get);
    }

    /// Reserves 56 units for editing and a separate helper line when needed.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float extra = limit > 0 || !support.isEmpty() || error.peek() != null ? 22f : 0f;
        var size = limits.constrain(new Size(280f, 56f + extra));
        float start = leading == null ? 8f : 44f;
        float end = clear != null || trailing != null ? 44f : 8f;
        float width = Math.max(0f, size.width() - start - end);
        float h = Math.min(56f, size.height());
        float offset = variant == Variant.FILLED ? Math.min(16f, h) : 0f;
        cx.layout(input, new BoxConstraints(width, width, h - offset, h - offset), false);
        cx.place(input, start, offset);
        if (clear != null) {
            cx.layout(clear, new BoxConstraints(40, 40, 40, 40), false);
            cx.place(clear, size.width() - 48f, (h - 40f) / 2f);
        }
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Shapes a single line at the current label scale.
    private @Nullable TextLayoutResult shape(String text, float size) {
        if (text.isEmpty() || !environment().containsLocal(TextWidget.FONTS)) return null;
        var style = TextStyle.builder(environment().get(TextWidget.FONTS), size).build();
        var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                TextDirection.AUTO, TextAlign.START, 0L, 1);
        return runtime().textLayoutEngine().layout(TextParagraph.of(text, style), limits);
    }

    /// Centers a shaped line vertically within its slot.
    private static void draw(Canvas canvas, @Nullable TextLayoutResult text, float x, float y, float width, Color ink) {
        if (text == null || width <= 0f) return;
        canvas.withClip(new Rect(x, y - 14f, width, 28f), clip -> clip.drawGlyphRuns(text.glyphRuns(),
                x, y - text.extent().height() / 2f, Brush.solid(ink)));
    }

    /// Paints the outline as three clipped strokes so the notch remains transparent on arbitrary backgrounds.
    @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var tokens = Material3Tokens.from(environment());
        var colors = tokens.colors();
        boolean focused = (input.pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0;
        boolean filled = variant == Variant.FILLED;
        boolean raised = focused || !input.text().isEmpty() || input.hasPreedit();
        float t = Math.clamp(floating.animateTo(this, raised ? 1f : 0f, tokens.motion().fastSpatial()), 0f, 1f);
        float line = stroke.animateTo(this, focused ? 2f : 1f, tokens.motion().fastEffects());
        float w = bounds.width(), h = Math.min(56f, bounds.height());
        if (w <= line || h <= line) return;
        @Nullable String message = error.peek();
        var ink = message != null ? colors.error() : focused ? colors.primary() : colors.onSurfaceVariant();
        var border = Brush.solid(!filled && !focused && message == null ? colors.outline() : ink);
        float x = leading == null ? 16f : 52f;
        if (!filled) x += (16f - x) * t;
        @Nullable var caption = shape(label, 16f - 4f * t);
        float available = Math.max(0f, w - x - (clear != null || trailing != null ? 52f : 16f));
        float span = Math.min(available, caption == null ? label.length() * 7f : caption.extent().width());
        var box = new Rect(0, 0, w, h);
        if (filled) {
            canvas.fillRoundedRect(RoundedRect.of(box, new CornerRadii(4, 4, 0, 0)),
                    Brush.solid(colors.surfaceContainerHighest()));
            canvas.fillRect(new Rect(0, h - line, w, line), border);
        } else {
            var outline = RoundedRect.of(box.inset(line / 2, line / 2), CornerRadii.all(4f - line / 2));
            float left = Math.min(w, x - 4f);
            float right = Math.min(w, left + (span + 8f) * t);
            canvas.withClip(new Rect(0, 0, left, h), clip -> clip.strokeRoundedRect(outline, line, border));
            canvas.withClip(new Rect(right, 0, w - right, h), clip -> clip.strokeRoundedRect(outline, line, border));
            canvas.withClip(new Rect(left, h / 2, right - left, h / 2),
                    clip -> clip.strokeRoundedRect(outline, line, border));
        }
        draw(canvas, caption, x, h / 2f + ((filled ? 15f : 0f) - h / 2f) * t, available, ink);
        if (leading != null) VectorIcons.paint(canvas, leading, new Rect(12, 16, 24, 24), colors.onSurfaceVariant(), 1.8f);
        if (trailing != null && clear == null) VectorIcons.paint(canvas, trailing, new Rect(w - 36, 16, 24, 24), ink, 1.8f);
        float right = w - 16f;
        var hintInk = message == null ? colors.onSurfaceVariant() : colors.error();
        if (limit > 0) {
            String value = input.text();
            @Nullable var counter = shape(value.codePointCount(0, value.length()) + " / " + limit, 12f);
            if (counter != null) {
                right -= counter.extent().width();
                draw(canvas, counter, right, h + 12f, counter.extent().width(), hintInk);
                right -= 8f;
            }
        }
        draw(canvas, shape(message == null ? support : message, 12f), 16f, h + 12f, right - 16f, hintInk);
    }

    /// Preserves native text geometry and colors the live caret according to validation.
    @NotNullByDefault
    private final class EditorSkin implements ControlSkin<TextInput> {
        /// Delegates shaping and scroll geometry to the editor.
        @Override public LayoutMetrics measure(TextInput c, LayoutContext cx, BoxConstraints limits) {
            return c.measureTextContent(cx, limits);
        }

        /// Uses the active selection and caret roles.
        @Override public void paint(TextInput c, Canvas canvas, Rect box, float scale) {
            var colors = Material3Tokens.from(c.environment()).colors();
            var caret = c.presented(StyleKey.FOREGROUND);
            c.paintTextContent(canvas, box, scale, colors.onSurface(), colors.onSurfaceVariant(),
                    colors.primaryContainer(), caret, caret);
        }
    }
}
