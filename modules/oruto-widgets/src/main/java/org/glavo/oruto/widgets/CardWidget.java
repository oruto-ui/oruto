package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Design-system-neutral surface card adapting automatically to Spectrum 2, Material 3, and Fluent 2 tokens.
///
/// Non-interactive cards expose {@link SemanticRole#GROUP} and remain non-focusable.
/// Clickable cards attach {@link MutableInteractionSource}, active theme {@code Indication},
/// keyboard Enter/Space activation, and {@link SemanticRole#BUTTON}.
@NotNullByDefault
public final class CardWidget extends ContainerWidget {
    /// Default inner padding when none is specified explicitly.
    private static final Insets DEFAULT_PADDING = CardSkin.DEFAULT_PADDING;

    /// Rounded clipping surface box painting background, border, and elevation.
    private final BoxWidget surface;
    /// Optional content child rendered inside {@link #surface}.
    private final Widget content;
    /// Visual card surface treatment.
    private final Signal<CardVariant> variant;
    /// Inner content padding in logical dp.
    private Insets padding = DEFAULT_PADDING;
    /// Optional explicit corner radius override (`Float.NaN` follows `theme.metrics().radiusMd()`).
    private float cornerRadius = Float.NaN;
    /// Optional click handler enabling interactive card behavior.
    private final @Nullable Runnable onClick;
    /// Stable reactive slot backing {@link #selected(boolean)} and {@link #selected(ReadableBooleanSignal)}.
    private final Signal<ReadableBooleanSignal> selectedSource = Signal.of(Signal.ofBoolean(false));
    /// Reactive selection signal delegating to {@link #selectedSource}.
    private final ReadableBooleanSignal selected = new ReadableBooleanSignal() {
        @Override public boolean get() { return selectedSource.get().get(); }
        @Override public boolean peek() { return selectedSource.peek().peek(); }
    };
    /// Backing local selected state for {@link #selected(boolean)}.
    private @Nullable BooleanSignal localSelected;
    /// Stable reactive slot backing {@link #enabled(boolean)} and {@link #enabled(ReadableBooleanSignal)}.
    private final Signal<ReadableBooleanSignal> enabledSource = Signal.of(Signal.ofBoolean(true));
    /// Reactive enablement signal delegating to {@link #enabledSource}.
    private final ReadableBooleanSignal effectiveEnabled = new ReadableBooleanSignal() {
        @Override public boolean get() { return enabledSource.get().get(); }
        @Override public boolean peek() { return enabledSource.peek().peek(); }
    };
    /// Shared interaction source exposed for interactive cards.
    private final @Nullable MutableInteractionSource interactionSource;
    /// Backing local enabled state for {@link #enabled(boolean)}.
    private @Nullable BooleanSignal localEnabled;

    /// Creates a card wrapping {@code content}.
    private CardWidget(WidgetSource content, CardVariant initialVariant, @Nullable Runnable onClick) {
        this.content = Objects.requireNonNull(content, "content").materialize();
        this.variant = Signal.of(Objects.requireNonNull(initialVariant, "initialVariant"));
        this.onClick = onClick;
        this.surface = BoxWidget.create().clipContent(true);
        this.surface.children(new PaddedContent(this, this.content));
        super.children(this.surface);

        // Bind reactive theme-adaptive card styling onto the inner surface box.
        this.surface.style(s -> s
                .bind(StyleKey.BACKGROUND, this::resolveBackground)
                .bind(StyleKey.BORDER_COLOR, this::resolveBorderColor)
                .bind(StyleKey.BORDER_WIDTH, this::resolveBorderWidth)
                .bind(StyleKey.CORNER_RADII, this::resolveCornerRadii)
                .bind(StyleKey.SHADOW, this::resolveShadow));

        if (onClick != null) {
            this.interactionSource = MutableInteractionSource.create();
            WidgetDirectives.clickable(this.interactionSource, effectiveEnabled, SemanticRole.BUTTON, null, onClick)
                    .attach(this);
            WidgetDirectives.indication(this.interactionSource, null, null, this::resolveCornerRadii)
                    .attach(this.surface);
        } else {
            this.interactionSource = null;
            focusable(false);
            semanticRole(SemanticRole.GROUP);
        }
        semanticFlagsSupplier(() -> selected.get() ? SemanticFlag.SELECTED.mask() : 0);
    }

    /// Creates an outlined neutral card.
    public static CardWidget of(WidgetSource content) {
        return new CardWidget(content, CardVariant.OUTLINED, null);
    }

    /// Creates a card with explicit {@code variant} and optional {@code onClick} action.
    public static CardWidget of(WidgetSource content, CardVariant variant, @Nullable Runnable onClick) {
        return new CardWidget(content, variant, onClick);
    }

    /// Sets the card surface variant.
    public CardWidget variant(CardVariant value) {
        checkMutation();
        variant.set(Objects.requireNonNull(value, "value"));
        return this;
    }

    /// Sets uniform or per-side inner content padding.
    public CardWidget padding(Insets value) {
        checkMutation();
        padding = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets symmetric inline and block inner content padding.
    public CardWidget padding(float inline, float block) {
        return padding(Insets.symmetric(inline, block));
    }

    /// Overrides the corner radius in logical dp (or {@code Float.NaN} for theme default).
    public CardWidget cornerRadius(float value) {
        checkMutation();
        if (!Float.isNaN(value) && (!(value >= 0f) || !Float.isFinite(value))) {
            throw new IllegalArgumentException("cornerRadius must be finite and >= 0 (or NaN): " + value);
        }
        cornerRadius = value;
        surface.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets static selected state.
    public CardWidget selected(boolean value) {
        checkMutation();
        if (localSelected == null) localSelected = Signal.ofBoolean(value);
        else localSelected.set(value);
        selectedSource.set(localSelected);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Binds selected state to a reactive boolean signal.
    public CardWidget selected(ReadableBooleanSignal signal) {
        checkMutation();
        selectedSource.set(Objects.requireNonNull(signal, "signal"));
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Sets static enabled state.
    public CardWidget enabled(boolean value) {
        checkMutation();
        if (localEnabled == null) localEnabled = Signal.ofBoolean(value);
        else localEnabled.set(value);
        enabledSource.set(localEnabled);
        disabled(!value);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Binds enabled state to a reactive boolean signal.
    public CardWidget enabled(ReadableBooleanSignal signal) {
        checkMutation();
        enabledSource.set(Objects.requireNonNull(signal, "signal"));
        disabled(!signal.peek());
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Returns the active card surface variant.
    public CardVariant variant() {
        return variant.peek();
    }

    /// Returns the configured inner padding.
    public Insets padding() {
        return padding;
    }

    /// Returns the interaction source for clickable cards, or {@code null} when non-interactive.
    public @Nullable MutableInteractionSource interactionSource() {
        return interactionSource;
    }

    /// Returns the wrapped content widget.
    public Widget content() {
        return content;
    }

    private Theme activeTheme() {
        return Theme.from(surface.environment());
    }

    private Brush resolveBackground() {
        var theme = activeTheme();
        return Brush.solid(CardSkin.resolve(theme).background(theme, variant.get(), selected.get()));
    }

    private Color resolveBorderColor() {
        var theme = activeTheme();
        return CardSkin.resolve(theme).borderColor(theme, variant.get(), selected.get());
    }

    private float resolveBorderWidth() {
        var theme = activeTheme();
        return CardSkin.resolve(theme).borderWidth(theme, variant.get(), selected.get());
    }

    private CornerRadii resolveCornerRadii() {
        var theme = activeTheme();
        return CardSkin.resolve(theme).cornerRadii(theme, cornerRadius);
    }

    private Shadow resolveShadow() {
        var theme = activeTheme();
        return CardSkin.resolve(theme).shadow(theme, variant.get());
    }

    @Override
    protected void onMount() {
        super.onMount();
        var guard = mountGuard();
        mountScope().effect(() -> {
            boolean shouldDisable = !effectiveEnabled.get();
            if (isDisabled() != shouldDisable) {
                runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive() && isDisabled() != shouldDisable) disabled(shouldDisable);
                });
            }
        });
        watchSemantics(mountScope(), () -> {
            selected.get();
            effectiveEnabled.get();
        });
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var sm = cx.layout(surface, limits, cx.parentUsesBaseline());
        cx.place(surface, 0f, 0f);
        // Apply explicit per-side padding cleanly by offsetting the inner content box when surface is laid out.
        return sm;
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return cx.intrinsic(surface);
    }

    /// Inner container applying asymmetric {@link Insets} inside {@link #surface}.
    @NotNullByDefault
    private static final class PaddedContent extends ContainerWidget {
        private final CardWidget owner;

        PaddedContent(CardWidget owner, Widget child) {
            this.owner = owner;
            super.children(child);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            Insets pad = owner.padding;
            float px = pad.left() + pad.right();
            float py = pad.top() + pad.bottom();
            var child = children().getFirst();
            var cm = cx.layout(child, limits.deflate(px, py), cx.parentUsesBaseline());
            cx.place(child, pad.left(), pad.top());
            Size size = limits.constrain(new Size(cm.width() + px, cm.height() + py));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
            Insets pad = owner.padding;
            boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
            boolean horizontal = inline != cx.writingMode().isVertical();
            return cx.intrinsic(children().getFirst()) + (horizontal ? pad.left() + pad.right() : pad.top() + pad.bottom());
        }
    }
}
