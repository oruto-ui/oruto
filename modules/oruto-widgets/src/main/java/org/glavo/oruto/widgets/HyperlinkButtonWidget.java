package org.glavo.oruto.widgets;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticMergePolicy;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.RoundedRectClip;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Focusable, accessible hyperlink control publishing {@link SemanticRole#LINK}.
///
/// Opens its {@link URI} through {@link Environment#DESKTOP_LAUNCH} when no custom {@code onClick}
/// handler overrides activation, and supports visited styling and hybrid visual content slots.
@NotNullByDefault
public final class HyperlinkButtonWidget extends FormControl<HyperlinkButtonWidget> {
    /// Default contextual gamepad prompt for focused hyperlinks.
    private static final List<GamepadHint> DEFAULT_HINTS =
            List.of(GamepadHint.of(UINavigationAction.CONFIRM, "Open"));

    /// Visible link text (or accessible fallback when using custom content).
    private String label;
    /// Optional external URI launched when no custom {@link #onClick} overrides activation.
    private @Nullable URI uri;
    /// Optional custom click handler overriding automatic URI launch.
    private @Nullable Runnable onClick;
    /// Density-relative sizing tier.
    private ControlSize size = ControlSize.M;
    /// Optional icon rendered before the label.
    private @Nullable StandardIcon leading;
    /// Optional icon rendered after the label.
    private @Nullable StandardIcon trailing;
    /// Local visited state used when no external signal is bound.
    private final BooleanSignal localVisited = Signal.ofBoolean(false);
    /// Authoritative visited state signal (local or application-owned).
    private ReadableBooleanSignal visitedSource = localVisited;
    /// Whether the underline is hidden until hover, press, or keyboard focus.
    private boolean underlineOnHoverOnly = true;
    /// Optional custom non-interactive content widget.
    private @Nullable Widget customContent;
    /// Non-interactive wrapper propagating active link foreground ink to {@link #customContent}.
    private @Nullable BoxWidget contentWrapper;
    /// Cached ink bound on {@link #contentWrapper}.
    private @Nullable Color contentInk;
    /// Whether automatic merge/clear semantics were applied for custom content.
    private boolean autoContentSemantics;

    /// Optional skin contract exposing link foreground ink and corner radius for hybrid content slots.
    @NotNullByDefault
    public interface ContentSkin {
        /// Returns the foreground ink that custom content inside {@code link} should inherit.
        Color contentInk(HyperlinkButtonWidget link);

        /// Returns the corner radius clipping custom content inside {@code box}.
        default float contentCornerRadius(HyperlinkButtonWidget link, Rect box) {
            return 4f;
        }
    }

    /// Creates a hyperlink with an accessible label.
    public HyperlinkButtonWidget(String label) {
        super(new Skin());
        this.label = Objects.requireNonNull(label, "label");
        semanticName(label);
        style(s -> s.cursor(CursorShape.POINTER));
        focusedValue(FocusedValues.GAMEPAD_HINTS, DEFAULT_HINTS);
    }

    /// Creates a hyperlink without an action or URI.
    public static HyperlinkButtonWidget of(String label) {
        return new HyperlinkButtonWidget(label);
    }

    /// Creates a hyperlink that launches {@code uri} via {@link Environment#DESKTOP_LAUNCH}.
    public static HyperlinkButtonWidget of(String label, URI uri) {
        return of(label).uri(Objects.requireNonNull(uri, "uri"));
    }

    /// Creates a hyperlink invoking a custom action.
    public static HyperlinkButtonWidget of(String label, Runnable onClick) {
        return of(label).onClick(Objects.requireNonNull(onClick, "onClick"));
    }

    /// Creates a hybrid hyperlink hosting custom non-interactive content whose semantics merge into the link.
    public static HyperlinkButtonWidget ofContent(Widget content, Runnable onClick) {
        return ofContent("", content, onClick);
    }

    /// Creates a hybrid hyperlink hosting custom non-interactive content with an explicit accessible name.
    public static HyperlinkButtonWidget ofContent(String accessibleName, Widget content, Runnable onClick) {
        return new HyperlinkButtonWidget(Objects.requireNonNull(accessibleName, "accessibleName"))
                .content(Objects.requireNonNull(content, "content"))
                .onClick(Objects.requireNonNull(onClick, "onClick"));
    }

    /// Creates a hybrid hyperlink hosting custom non-interactive content that opens {@code uri}.
    public static HyperlinkButtonWidget ofContent(String accessibleName, Widget content, URI uri) {
        return new HyperlinkButtonWidget(Objects.requireNonNull(accessibleName, "accessibleName"))
                .content(Objects.requireNonNull(content, "content"))
                .uri(Objects.requireNonNull(uri, "uri"));
    }

    /// Returns the visible link label.
    public String label() {
        return label;
    }

    /// Replaces the activation handler (suppressing automatic URI launch when non-null).
    public HyperlinkButtonWidget onClick(@Nullable Runnable listener) {
        checkMutation();
        onClick = listener;
        return this;
    }

    /// Returns the configured external URI, if any.
    public @Nullable URI uri() {
        return uri;
    }

    /// Sets or clears the external URI launched on activation when {@code onClick} is null.
    public HyperlinkButtonWidget uri(@Nullable URI value) {
        checkMutation();
        uri = value;
        return this;
    }

    /// Returns the density-relative size tier.
    public ControlSize size() {
        return size;
    }

    /// Updates the density-relative size tier.
    public HyperlinkButtonWidget size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value, "size");
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the optional leading icon.
    public @Nullable StandardIcon leadingIcon() {
        return leading;
    }

    /// Sets or clears the leading icon.
    public HyperlinkButtonWidget leadingIcon(@Nullable StandardIcon value) {
        checkMutation();
        leading = value;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the optional trailing icon.
    public @Nullable StandardIcon trailingIcon() {
        return trailing;
    }

    /// Sets or clears the trailing icon.
    public HyperlinkButtonWidget trailingIcon(@Nullable StandardIcon value) {
        checkMutation();
        trailing = value;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns whether this link is currently styled as visited.
    public boolean isVisited() {
        return visitedSource.peek();
    }

    /// Sets static visited state backed by the local signal.
    public HyperlinkButtonWidget visited(boolean value) {
        checkMutation();
        localVisited.set(value);
        visitedSource = localVisited;
        syncContentInk();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Binds an external reactive visited state signal.
    public HyperlinkButtonWidget visited(ReadableBooleanSignal signal) {
        checkMutation();
        visitedSource = Objects.requireNonNull(signal, "signal");
        syncContentInk();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns whether underlines only appear on hover, press, or focus.
    public boolean underlineOnHoverOnly() {
        return underlineOnHoverOnly;
    }

    /// Configures whether the underline is shown continuously or only on hover/focus/press.
    public HyperlinkButtonWidget underlineOnHoverOnly(boolean value) {
        checkMutation();
        underlineOnHoverOnly = value;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the optional custom content widget, or {@code null} for leaf rendering.
    public @Nullable Widget content() {
        return customContent;
    }

    /// Attaches, replaces, or clears custom non-interactive visual content inside this hyperlink.
    public HyperlinkButtonWidget content(@Nullable Widget widget) {
        checkMutation();
        if (customContent == widget) return this;
        customContent = widget;
        if (widget == null) {
            contentWrapper = null;
            contentInk = null;
            setControlChildren();
            if (autoContentSemantics) {
                semanticMergePolicy(SemanticMergePolicy.NONE);
                autoContentSemantics = false;
            }
        } else {
            contentInk = resolveContentInk();
            var wrapper = BoxWidget.create().child(widget);
            wrapper.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
            wrapper.style(s -> s.bind(StyleKey.FOREGROUND, this::effectiveContentInk));
            contentWrapper = wrapper;
            setControlChildren(wrapper);
            semanticMergePolicy(label.isEmpty()
                    ? SemanticMergePolicy.MERGE_DESCENDANTS : SemanticMergePolicy.CLEAR_AND_SET);
            autoContentSemantics = true;
        }
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Resolves foreground link ink from the active skin or built-in Spectrum 2 defaults.
    Color resolveContentInk() {
        if (skin() instanceof ContentSkin cs) {
            return cs.contentInk(this);
        }
        return defaultInk(this);
    }

    /// Computes Spectrum 2 default link ink across normal, hovered, pressed, visited, and disabled states.
    static Color defaultInk(HyperlinkButtonWidget c) {
        var p = c.theme().palette();
        if (c.isEffectivelyDisabled()) return p.textDisabled();
        if (c.hasPseudoState(PseudoState.PRESSED)) return p.accentActive();
        if (c.hasPseudoState(PseudoState.HOVERED)) return p.accentHover();
        if (c.isVisited()) {
            if (c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST) return p.accent();
            Color visitedTint = c.theme().appearance() == ThemeAppearance.DARK
                    ? Color.argb8(0xFFB39DDB) : Color.argb8(0xFF5A3286);
            return p.accent().lerpOklab(visitedTint, 0.65f);
        }
        return p.accent();
    }

    /// Reads and caches foreground ink while tracking theme changes.
    private Color effectiveContentInk() {
        if (isMounted()) {
            Theme.from(environment());
            contentInk = resolveContentInk();
            return contentInk;
        }
        return contentInk != null ? contentInk : resolveContentInk();
    }

    /// Schedules wrapper style refresh when link pseudo-states change outside commit phases.
    private void syncContentInk() {
        if (contentWrapper == null) return;
        Color next = resolveContentInk();
        if (!next.equals(contentInk)) {
            contentInk = next;
            if (isMounted()) {
                var phase = runtime().currentPhase();
                if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                        || phase == CommitPhase.POST_COMMIT_EFFECTS) {
                    contentWrapper.markDirty(DirtyDomain.STYLE);
                }
            }
        }
    }

    @Override
    public boolean clipsContentChildren() {
        return customContent != null;
    }

    @Override
    public @Nullable ClipShape contentClipShape(Rect bounds, float scale) {
        if (customContent == null) return null;
        float radius = skin() instanceof ContentSkin cs ? cs.contentCornerRadius(this, bounds) : 4f;
        float capped = Math.max(0f, Math.min(radius, Math.min(bounds.width(), bounds.height()) * 0.5f));
        return new RoundedRectClip(RoundedRect.of(bounds, CornerRadii.all(capped)));
    }

    @Override
    protected void onPseudoStateChanged(PseudoState state, boolean active) {
        super.onPseudoStateChanged(state, active);
        if (contentWrapper != null) {
            syncContentInk();
        }
    }

    @Override
    protected void onMount() {
        super.onMount();
        if (contentWrapper != null) {
            contentInk = resolveContentInk();
        }
        watchPaint(() -> visitedSource.get());
    }

    /// Publishes {@link SemanticRole#LINK} so native bridges map it to UIA Hyperlink / AXLink / AT-SPI LINK / ARIA link.
    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.LINK;
    }

    /// Marks local visited state and either invokes {@code onClick} or opens {@code uri} via {@link Environment#DESKTOP_LAUNCH}.
    @Override
    void activate(@Nullable PartId part) {
        if (visitedSource == localVisited && !localVisited.peek()) {
            localVisited.set(true);
            syncContentInk();
            markDirty(DirtyDomain.PAINT);
        }
        if (onClick != null) {
            onClick.run();
        } else if (uri != null) {
            @Nullable DesktopLaunchCapability launch = environment().get(Environment.DESKTOP_LAUNCH);
            if (launch != null) {
                launch.openURI(uri);
            }
        }
    }

    @Override
    public void invokeAccessKey() {
        if (!isEffectivelyDisabled()) activate(null);
    }

    @Override
    public boolean hasDynamicHitGeometry() {
        return false;
    }

    /// Default Spectrum 2 hyperlink skin with accent ink, subtle hover pill, underline, and outer focus ring.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<HyperlinkButtonWidget>, ContentSkin {
        /// Cached shaped label for the active size and font chain.
        private @Nullable TextLayoutResult caption;

        @Override
        public Color contentInk(HyperlinkButtonWidget link) {
            return defaultInk(link);
        }

        @Override
        public LayoutMetrics measure(HyperlinkButtonWidget c, LayoutContext cx, BoxConstraints limits) {
            float height = Math.max(24f, c.theme().height(c.size) - 4f);
            float pad = Math.max(6f, c.theme().padding(c.size) * 0.5f);
            if (c.contentSlot() != null) {
                caption = null;
                return SkinDrawing.measureContentSlot(c, cx, limits, pad, 2f, 24f, height);
            }
            caption = SkinDrawing.label(c, c.label, c.size, 500);
            float edge = Math.max(12f, c.theme().fontSize(c.size));
            float span = SkinDrawing.span(SkinDrawing.advance(c, caption, c.label),
                    c.leading, c.trailing, edge, DefaultSkinDrawing.ICON_GAP);
            return SkinDrawing.measureBox(c, limits, Math.max(24f, span + pad * 2f), height);
        }

        @Override
        public void paint(HyperlinkButtonWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean disabled = c.isEffectivelyDisabled();
            boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
            boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
            boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
            float radius = 4f;
            if (hovered || pressed) {
                Color bg = pressed ? p.surfaceActive() : p.surfaceHover();
                canvas.fillRoundedRect(SkinDrawing.rounded(box, radius), Brush.solid(bg));
            }
            Color ink = defaultInk(c);
            if (c.contentSlot() == null) {
                float edge = Math.max(12f, c.theme().fontSize(c.size));
                SkinDrawing.content(c, canvas, box, caption, c.leading, c.trailing,
                        edge, DefaultSkinDrawing.ICON_GAP, DefaultSkinDrawing.ICON_STROKE, ink);
                boolean drawUnderline = !c.underlineOnHoverOnly || hovered || pressed || focused;
                if (drawUnderline && !c.label.isEmpty() && !disabled) {
                    float adv = SkinDrawing.advance(c, caption, c.label);
                    float total = SkinDrawing.span(adv, c.leading, c.trailing, edge, DefaultSkinDrawing.ICON_GAP);
                    float start = (SkinDrawing.length(c, box) - total) * 0.5f
                            + (c.leading == null ? 0f : edge + DefaultSkinDrawing.ICON_GAP);
                    float fontH = c.theme().fontSize(c.size);
                    Rect line = c.isVerticalWriting()
                            ? new Rect(box.centerX() - fontH * 0.5f - 2f, box.y() + start, 1f, adv)
                            : new Rect(c.isRtlHorizontal() ? box.maxX() - start - adv : box.x() + start,
                                    box.centerY() + fontH * 0.55f, adv, 1f);
                    canvas.fillRect(line, Brush.solid(ink));
                }
            }
            DefaultSkinDrawing.focus(c, canvas, box, box, radius, null);
        }
    }
}
