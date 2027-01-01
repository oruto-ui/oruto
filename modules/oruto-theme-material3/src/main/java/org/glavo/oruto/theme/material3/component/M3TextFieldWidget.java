package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HoverBoundary;
import org.glavo.oruto.core.input.PointerAction;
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
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.theme.ControlStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-line Material input with a floating label and optional validation and count hints.
@NotNullByDefault
public final class M3TextFieldWidget extends ContainerWidget implements UnderlayPainter, HoverBoundary {
    /// Field surface treatment.
    private final M3TextFieldVariant variant;
    /// Accessible name and floating caption.
    private final String label;
    /// Native editing, selection, accessibility and IME host.
    private final TextInput input;
    /// Label position and type scale.
    private final SpringDriver floating = Material3MotionScheme.springDriver();
    /// Focus stroke thickness.
    private final SpringDriver stroke = Material3MotionScheme.springDriver();
    /// Hover state-layer opacity used only by the Filled variant.
    private final SpringDriver hoverAlpha = Material3MotionScheme.springDriver();
    /// Whether the pointer is hovering over the field or its children.
    private boolean hovered;
    /// Last clear-button visibility applied during layout so disabled transitions re-layout cleanly.
    private boolean lastClearVisible;
    /// Optional leading glyph.
    private @Nullable StandardIcon leading;
    /// Optional trailing glyph.
    private @Nullable StandardIcon trailing;
    /// Optional clear action in the trailing slot.
    private @Nullable IconButtonWidget clear;
    /// Normal supporting line.
    private String support = "";
    /// Validation message, null when valid.
    private ReadableSignal<@Nullable String> error = Signal.of(null);
    /// Advisory character limit, zero to omit the counter.
    private int limit;

    /// Wraps an existing editable or controlled input. Configure adornments before mounting.
    public M3TextFieldWidget(M3TextFieldVariant variant, String label, TextInput input) {
        this.variant = Objects.requireNonNull(variant);
        this.label = Objects.requireNonNull(label);
        this.input = input.chromeless(true).skin(new EditorSkin());
        input.semanticName(label);
        input.style(s -> s
                .bind(StyleKey.FONT_SIZE, () -> Material3Tokens.from(environment()).typography().bodyLarge().fontSize())
                .bind(StyleKey.FOREGROUND, () -> {
                    var colors = Material3Tokens.from(environment()).colors();
                    if (isFieldDisabled()) {
                        return M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
                    }
                    return error.get() == null ? colors.primary() : colors.error();
                }));
        onPointer(EventPhase.AT_TARGET, cx -> {
            if (isFieldDisabled() || cx.event().action() != PointerAction.DOWN || cx.event().button() > 1) {
                return;
            }
            float topOffset = variant == M3TextFieldVariant.OUTLINED ? 8f : 0f;
            if (cx.localY() >= topOffset && cx.localY() <= topOffset + 56f) {
                focusManager().requestFocus(new FocusTarget(this.input, null), FocusOrigin.POINTER, false);
            }
        });
        children(input);
    }

    /// Creates a field with local editing state.
    public static M3TextFieldWidget of(M3TextFieldVariant variant, String label) {
        return new M3TextFieldWidget(variant, label, TextInput.create());
    }

    /// Returns the editor for focus, selection and change listeners.
    public TextInput input() { return input; }

    /// Sets the leading glyph.
    public M3TextFieldWidget leadingIcon(StandardIcon icon) { checkMutation(); leading = icon; markDirty(DirtyDomain.LAYOUT); markDirty(DirtyDomain.PAINT); return this; }

    /// Sets the trailing glyph, replaced by a clear button when configured.
    public M3TextFieldWidget trailingIcon(StandardIcon icon) { checkMutation(); trailing = icon; markDirty(DirtyDomain.LAYOUT); markDirty(DirtyDomain.PAINT); return this; }

    /// Adds an accessible action that requests an empty value when text is present and enabled.
    public M3TextFieldWidget clearable() {
        checkBeforeMount();
        clear = IconButtonWidget.of(StandardIcon.CLOSE, "Clear " + label, () -> input.requestText(""))
                .controlStyle(ControlStyle.QUIET);
        clear.focusable(false);
        children(input, clear);
        return this;
    }

    /// Sets the helper shown when valid.
    public M3TextFieldWidget supportingText(String text) { checkMutation(); support = text; markDirty(DirtyDomain.LAYOUT); markDirty(DirtyDomain.PAINT); return this; }

    /// Binds the validation message.
    public M3TextFieldWidget errorText(ReadableSignal<@Nullable String> message) { checkBeforeMount(); error = message; return this; }

    /// Shows a code point count against an advisory maximum.
    public M3TextFieldWidget maxLength(int maximum) {
        checkMutation();
        if (maximum <= 0) throw new IllegalArgumentException("Expected a positive limit");
        limit = maximum;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns whether the field wrapper or inner editor is effectively disabled.
    private boolean isFieldDisabled() {
        return org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this) || org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(input);
    }

    /// Tracks pointer hover across the field container and its children.
    @Override
    public void onHoverWithin(boolean inside) {
        boolean next = inside && !isFieldDisabled();
        if (hovered != next) {
            hovered = next;
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Repaints the field and re-layouts adornments when validation, emptiness, or disabled state changes.
    @Override
    protected void onMount() {
        super.onMount();
        watchLayout(error::get);
        watchLayout(() -> input.textSignal().get().isEmpty());
        watchPaint(input.textSignal()::get);
    }

    /// Reserves `8dp` top label clearance for Outlined, `56dp` for the field box, and `22dp` for helper/counter text.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float topOffset = variant == M3TextFieldVariant.OUTLINED ? 8f : 0f;
        float extra = limit > 0 || !support.isEmpty() || error.peek() != null ? 22f : 0f;
        var size = limits.constrain(new Size(280f, topOffset + 56f + extra));
        float startPad = leading == null ? 8f : 44f;
        float endPad = clear != null || trailing != null ? 44f : 8f;
        float inputX = rtl ? endPad : startPad;
        float width = Math.max(0f, size.width() - startPad - endPad);
        float h = Math.min(56f, Math.max(0f, size.height() - topOffset));
        float inputTop = variant == M3TextFieldVariant.FILLED ? Math.min(16f, h) : topOffset;
        float inputH = variant == M3TextFieldVariant.FILLED ? h - inputTop : h;
        cx.layout(input, new BoxConstraints(width, width, inputH, inputH), false);
        cx.place(input, inputX, inputTop);
        if (clear != null) {
            boolean showClear = !input.text().isEmpty() && !isFieldDisabled();
            lastClearVisible = showClear;
            if (clear.isFocusable() != showClear) {
                var guard = mountGuard();
                var button = clear;
                runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive()) {
                        button.focusable(!input.text().isEmpty() && !isFieldDisabled());
                    }
                });
            }
            if (showClear) {
                cx.layout(clear, new BoxConstraints(40f, 40f, 40f, 40f), false);
                cx.place(clear, rtl ? 4f : size.width() - 44f, topOffset + (h - 40f) / 2f);
            } else {
                cx.layout(clear, new BoxConstraints(0f, 0f, 0f, 0f), false);
                cx.place(clear, 0f, 0f);
            }
        }
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Cache key for shaped floating label, supporting text, error, and counter lines.
    private record ShapeKey(String text, float size) {}
    /// Bounded cache invalidated when fonts, revision, locale, or direction changes.
    private final java.util.LinkedHashMap<ShapeKey, TextLayoutResult> shapeCache =
            new java.util.LinkedHashMap<>(16, 0.75f, true) {
                @Override protected boolean removeEldestEntry(java.util.Map.Entry<ShapeKey, TextLayoutResult> eldest) {
                    return size() > 32;
                }
            };
    private @Nullable org.glavo.oruto.text.FontFallbackChain cachedFonts;
    private long cachedFontRevision = -1L;
    private @Nullable java.util.Locale cachedLocale;
    private @Nullable TextDirection cachedDirection;

    /// Shapes a single line at the current label scale, reusing cached layouts across frames.
    private @Nullable TextLayoutResult shape(String text, float size) {
        if (text.isEmpty() || !environment().containsLocal(TextWidget.FONTS)) return null;
        var env = environment();
        var fonts = env.get(TextWidget.FONTS);
        long rev = env.containsLocal(Environment.FONT_MANAGER) ? env.get(Environment.FONT_MANAGER).revision() : 0L;
        var loc = env.get(Environment.LOCALE);
        var dir = env.get(Environment.TEXT_DIRECTION);
        if (fonts != cachedFonts || rev != cachedFontRevision
                || !Objects.equals(loc, cachedLocale) || dir != cachedDirection) {
            shapeCache.clear();
            cachedFonts = fonts;
            cachedFontRevision = rev;
            cachedLocale = loc;
            cachedDirection = dir;
        }
        var key = new ShapeKey(text, size);
        @Nullable var cached = shapeCache.get(key);
        if (cached != null) return cached;
        var style = TextStyle.builder(fonts, size).build();
        var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                TextDirection.AUTO, TextAlign.START, rev, 1);
        var result = runtime().textLayoutEngine().layout(TextParagraph.of(text, style), limits);
        shapeCache.put(key, result);
        return result;
    }

    /// Centers a shaped line vertically within its slot.
    private static void draw(Canvas canvas, @Nullable TextLayoutResult text, float x, float y, float width, Color ink) {
        if (text == null || width <= 0f) return;
        canvas.withClip(new Rect(x, y - 14f, width, 28f), clip -> clip.drawGlyphRuns(text.glyphRuns(),
                x, y - text.extent().height() / 2f, Brush.solid(ink)));
    }

    /// Paints MD3 Filled or notched Outlined chrome, adornments, supporting text, and character counter.
    @Override
    public void paintUnderlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var tokens = Material3Tokens.from(environment());
        var colors = tokens.colors();
        boolean disabled = isFieldDisabled();
        if (clear != null) {
            boolean showClear = !input.text().isEmpty() && !disabled;
            if (showClear != lastClearVisible) {
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive()) {
                        markDirty(DirtyDomain.LAYOUT);
                    }
                });
            }
        }
        boolean focused = !disabled && (input.pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0;
        boolean filled = variant == M3TextFieldVariant.FILLED;
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float topOffset = filled ? 0f : 8f;
        float w = bounds.width();
        float h = Math.min(56f, Math.max(0f, bounds.height() - topOffset));
        float line = stroke.animateTo(this, focused ? (filled ? 2f : 3f) : 1f, tokens.motion().fastEffects());
        if (w <= line || h <= line) return;

        boolean raised = focused || !input.text().isEmpty() || input.hasPreedit();
        float t = Math.clamp(floating.animateTo(this, raised ? 1f : 0f, tokens.motion().fastSpatial()), 0f, 1f);
        @Nullable String message = error.peek();
        boolean hasError = message != null;
        Color errorAccent = !focused && hovered && !disabled ? colors.onErrorContainer() : colors.error();
        Color disabledContent = M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
        Color accent = disabled ? disabledContent
                : hasError ? errorAccent
                : focused ? colors.primary()
                : hovered ? colors.onSurface()
                : colors.onSurfaceVariant();
        Color borderColor = disabled
                ? M3StateLayer.overlayColor(colors.onSurface(),
                        filled ? M3StateLayer.DISABLED_CONTENT_ALPHA : M3StateLayer.DISABLED_CONTAINER_ALPHA)
                : hasError ? errorAccent
                : focused ? colors.primary()
                : hovered ? colors.onSurface()
                : (filled ? colors.onSurfaceVariant() : colors.outline());
        var border = Brush.solid(borderColor);

        float leadInset = leading == null ? 16f : 52f;
        float trailSpace = clear != null || trailing != null ? 52f : 16f;
        float startInset = filled ? leadInset : leadInset + (16f - leadInset) * t;
        float restFontSize = tokens.typography().bodyLarge().fontSize();
        float floatFontSize = tokens.typography().bodySmall().fontSize();
        float fontSize = restFontSize + (floatFontSize - restFontSize) * t;
        @Nullable var caption = shape(label, fontSize);
        float available = Math.max(0f, w - startInset - trailSpace);
        float span = label.isEmpty() ? 0f : Math.min(available, caption == null ? label.length() * 7f : caption.extent().width());
        float labelX = rtl ? Math.max(trailSpace, w - startInset - span) : startInset;
        float r = tokens.shapes().extraSmall();
        var box = new Rect(0f, topOffset, w, h);

        if (filled) {
            var shape = RoundedRect.of(box, new CornerRadii(r, r, 0f, 0f));
            canvas.fillRoundedRect(shape, Brush.solid(disabled
                    ? M3StateLayer.overlayColor(colors.onSurface(), 0.04f)
                    : colors.surfaceContainerHighest()));
            float alpha = hoverAlpha.animateTo(this, !disabled && hovered ? M3StateLayer.HOVER_ALPHA : 0f,
                    tokens.motion().fastEffects());
            if (alpha > 0f) {
                canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.overlayColor(colors.onSurface(), alpha)));
            }
            canvas.fillRect(new Rect(0f, topOffset + h - line, w, line), border);
        } else {
            // Outlined text fields never render a hover state-layer fill.
            var outline = RoundedRect.of(box.inset(line / 2f, line / 2f), CornerRadii.all(Math.max(0f, r - line / 2f)));
            if (label.isEmpty() || t <= 0f) {
                canvas.strokeRoundedRect(outline, line, border);
            } else {
                float gapSpan = (span + 8f) * t;
                float gapEnd = rtl ? Math.min(w, labelX + span + 4f) : Math.min(w, Math.max(0f, labelX - 4f) + gapSpan);
                float gapStart = rtl ? Math.max(0f, gapEnd - gapSpan) : Math.max(0f, labelX - 4f);
                canvas.withClip(new Rect(0f, topOffset, gapStart, h),
                        clip -> clip.strokeRoundedRect(outline, line, border));
                canvas.withClip(new Rect(gapEnd, topOffset, Math.max(0f, w - gapEnd), h),
                        clip -> clip.strokeRoundedRect(outline, line, border));
                canvas.withClip(new Rect(gapStart, topOffset + h / 2f, Math.max(0f, gapEnd - gapStart), h / 2f),
                        clip -> clip.strokeRoundedRect(outline, line, border));
            }
        }

        float restCenterY = topOffset + h / 2f;
        float raisedCenterY = filled ? 16f : topOffset;
        draw(canvas, caption, labelX, restCenterY + (raisedCenterY - restCenterY) * t, available, accent);

        Color leadingInk = disabled ? disabledContent : colors.onSurfaceVariant();
        if (leading != null) {
            VectorIcons.paint(canvas, leading,
                    new Rect(rtl ? w - 36f : 12f, topOffset + (h - 24f) / 2f, 24f, 24f), leadingInk, 1.8f);
        }
        if (trailing != null && clear == null) {
            Color trailingInk = disabled ? disabledContent : hasError ? errorAccent : colors.onSurfaceVariant();
            VectorIcons.paint(canvas, trailing,
                    new Rect(rtl ? 12f : w - 36f, topOffset + (h - 24f) / 2f, 24f, 24f), trailingInk, 1.8f);
        }

        float hintSize = tokens.typography().bodySmall().fontSize();
        float hintY = topOffset + h + 12f;
        Color hintInk = disabled ? disabledContent : hasError ? colors.error() : colors.onSurfaceVariant();
        String helperText = hasError ? message : support;
        if (rtl) {
            float left = 16f;
            if (limit > 0) {
                String value = input.text();
                @Nullable var counter = shape(value.codePointCount(0, value.length()) + "/" + limit, hintSize);
                if (counter != null) {
                    draw(canvas, counter, left, hintY, counter.extent().width(), hintInk);
                    left += counter.extent().width() + 16f;
                }
            }
            @Nullable var helper = shape(helperText, hintSize);
            if (helper != null) {
                float maxW = Math.max(0f, w - 16f - left);
                float drawW = Math.min(maxW, helper.extent().width());
                draw(canvas, helper, w - 16f - drawW, hintY, drawW, hintInk);
            }
        } else {
            float right = w - 16f;
            if (limit > 0) {
                String value = input.text();
                @Nullable var counter = shape(value.codePointCount(0, value.length()) + "/" + limit, hintSize);
                if (counter != null) {
                    right -= counter.extent().width();
                    draw(canvas, counter, right, hintY, counter.extent().width(), hintInk);
                    right -= 16f;
                }
            }
            draw(canvas, shape(helperText, hintSize), 16f, hintY, Math.max(0f, right - 16f), hintInk);
        }
    }

    /// Preserves native text geometry, suppresses resting placeholder text, and disables caret when inactive.
    @NotNullByDefault
    private final class EditorSkin implements ControlSkin<TextInput> {
        /// Delegates shaping and scroll geometry to the editor.
        @Override
        public LayoutMetrics measure(TextInput c, LayoutContext cx, BoxConstraints limits) {
            return c.measureTextContent(cx, limits);
        }

        /// Uses MD3 selection, disabled, placeholder, and validation caret colors.
        @Override
        public void paint(TextInput c, Canvas canvas, Rect box, float scale) {
            var colors = Material3Tokens.from(c.environment()).colors();
            boolean disabled = isFieldDisabled();
            boolean focused = !disabled && (c.pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0;
            boolean raised = focused || !c.text().isEmpty() || c.hasPreedit() || label.isEmpty();
            Color textColor = disabled
                    ? M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                    : colors.onSurface();
            Color placeholderColor = (!raised || disabled) ? Color.TRANSPARENT : colors.onSurfaceVariant();
            Color caretColor = disabled ? Color.TRANSPARENT
                    : (error.peek() != null ? colors.error() : colors.primary());
            c.paintTextContent(canvas, box, scale, textColor, placeholderColor,
                    colors.primaryContainer(), caretColor, caretColor);
        }
    }
}
