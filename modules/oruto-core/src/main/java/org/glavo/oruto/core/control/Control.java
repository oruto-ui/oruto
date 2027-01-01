package org.glavo.oruto.core.control;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContentClipHost;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestEntry;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.interaction.FocusInteraction;
import org.glavo.oruto.core.interaction.HoverInteraction;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.interaction.PressInteraction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutGeometry;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.RectClip;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import java.util.IdentityHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// A lookless leaf. The first type parameter must be the concrete control type.
@NotNullByDefault
public abstract class Control<C extends Control<C, B>, B extends ControlBehavior<C>> extends Widget implements ContentClipHost {
    /// Interaction logic retained across presentation changes.
    private final B behavior;
    /// Active presentation.
    private ControlSkin<C> skin;
    /// Local presentation overrides take priority over inherited skins.
    private boolean explicitSkin;
    /// Identity of the registry supplying the cached presentation.
    private @Nullable Object skinRevision;
    /// Per-control presentation retained across unrelated theme changes.
    private @Nullable ControlSkin<C> resolvedSkin;
    /// Presentation installed for the current mount.
    private @Nullable ControlSkin<C> activeSkin;
    /// Overrides application-provided fonts for this control.
    private @Nullable FontFallbackChain fonts;
    /// Independent interaction flags indexed by part identity, allocated on first non-zero state.
    private @Nullable Map<PartId, Integer> states;
    /// Sub-parts invalidated since the last paint pass; null until the first partial invalidation.
    private @Nullable Set<PartId> dirtyParts;
    /// Whether the entire control must be re-recorded on the next paint pass.
    private boolean allPartsDirty = true;
    /// Latest projected sub-part bounds used to report partial local paint hints.
    private @Nullable Map<PartId, Rect> cachedPartBounds;
    /// Optional highest-priority per-control keybinding override layer.
    private @Nullable InputMap<C> inputMapOverride;
    /// Optional interaction event stream; null until opted in so PseudoState-only controls allocate nothing.
    private @Nullable MutableInteractionSource interactionSource;
    /// Tracks open interactions emitted by this control while {@link #interactionSource} is non-null.
    private @Nullable ControlInteractionTracker interactionTracker;

    /// Initializes an opaque control. Composite controls can move focusability to their parts.
    @SuppressWarnings("this-escape") // The final setters only update private slots on this detached widget.
    protected Control(B behavior, ControlSkin<C> skin) {
        this.behavior = Objects.requireNonNull(behavior);
        this.skin = Objects.requireNonNull(skin);
        focusable(true);
        touchSlopEnabled(true);
        hitTestPolicy(HitTestPolicy.OPAQUE);
    }

    /// Returns the concrete receiver required by the skin contract.
    @SuppressWarnings("unchecked")
    private C self() {
        return (C) this;
    }

    /// Current input behavior.
    public final B behavior() {
        return behavior;
    }

    /// Replaces this control's optional hosted content children while keeping leaf controls zero-allocation.
    protected final void setControlChildren(Widget... contentChildren) {
        Objects.requireNonNull(contentChildren, "contentChildren");
        replaceChildren(contentChildren.length == 0 ? List.of() : List.of(contentChildren));
    }

    /// Replaces this control's optional hosted content children from a list.
    protected final void setControlChildren(List<? extends Widget> contentChildren) {
        Objects.requireNonNull(contentChildren, "contentChildren");
        replaceChildren(contentChildren.isEmpty() ? List.of() : List.copyOf(contentChildren));
    }

    /// Returns the single hosted content widget when present, or {@code null} for zero-allocation leaf controls.
    public final @Nullable Widget contentSlot() {
        var current = children();
        return current.isEmpty() ? null : current.getFirst();
    }

    /// Reports whether hosted content children clip to this control's bounds during hit testing and projection.
    public boolean clipsContentChildren() {
        return false;
    }

    /// Optional clip shape constraining hosted content children without clipping outer focus rings or shadows.
    /// Defaults to {@code null} (unclipped, or {@code RectClip(bounds)} when {@link #clipsContentChildren()} is {@code true}).
    public @Nullable ClipShape contentClipShape(Rect bounds, float scale) {
        return null;
    }

    /// Resolves the unified world-space content clip for hosted child widgets.
    @Override
    public @Nullable ClipShape resolveContentClip(Rect worldBounds, float scale) {
        if (children().isEmpty()) return null;
        @Nullable ClipShape shape = contentClipShape(worldBounds, scale);
        if (shape != null) return shape;
        return clipsContentChildren() ? new RectClip(worldBounds) : null;
    }

    /// Enforces {@link #resolveContentClip(Rect, float)} during hit testing whenever content children are mounted.
    @Override
    public boolean clipsContentHitTest() {
        return !children().isEmpty();
    }

    /// Records the active skin directly into this control's base display list.
    @Override
    public java.util.function.Consumer<Canvas> recordPrimaryPaint(Rect localArea, float scale, boolean ePaper) {
        return org.glavo.oruto.core.internal.PrimaryPainters.skin(this, localArea, scale);
    }

    /// Returns the attached {@link MutableInteractionSource}, or {@code null} when unused.
    public final @Nullable MutableInteractionSource interactionSource() {
        return interactionSource;
    }

    /// Lazily allocates and returns this control's {@link MutableInteractionSource}.
    public final MutableInteractionSource getOrCreateInteractionSource() {
        if (interactionSource == null) {
            interactionSource(MutableInteractionSource.create());
        }
        return Objects.requireNonNull(interactionSource);
    }

    /// Attaches, replaces, or clears this control's optional {@link MutableInteractionSource}.
    public final C interactionSource(@Nullable MutableInteractionSource source) {
        checkMutation();
        if (this.interactionSource == source) return self();
        if (this.interactionSource != null && interactionTracker != null) {
            interactionTracker.resetAll(this.interactionSource);
        }
        this.interactionSource = source;
        if (source == null) {
            this.interactionTracker = null;
        } else if (this.interactionTracker == null) {
            this.interactionTracker = new ControlInteractionTracker();
        }
        return self();
    }

    /// Emits a paired focus interaction when an optional {@link MutableInteractionSource} is attached.
    public final void notifyFocusInteraction(@Nullable PartId part, boolean focused, boolean focusVisible) {
        if (interactionSource != null && interactionTracker != null) {
            interactionTracker.onFocus(interactionSource, part, focused, focusVisible);
        }
    }

    /// Emits paired hover enter/exit interactions directly from pointer hover routing.
    @Override
    public void notifyHoverInteraction(@Nullable PartId part, boolean entered) {
        if (interactionSource != null && interactionTracker != null) {
            boolean partDisabled = part != null && (isPartDisabled(part)
                    || (partPseudoStateMask(part) & PseudoState.DISABLED.mask()) != 0);
            interactionTracker.onHover(interactionSource, part, entered, !disabledForParts() && !partDisabled);
        }
        super.notifyHoverInteraction(part, entered);
    }

    /// Installs or clears a highest-priority {@link InputMap} override for this control instance.
    public final C inputMapOverride(@Nullable InputMap<C> override) {
        checkMutation();
        this.inputMapOverride = override;
        return self();
    }

    /// Returns the installed {@link InputMap} override, or {@code null} when using shared defaults.
    public final @Nullable InputMap<C> inputMapOverride() {
        return inputMapOverride;
    }

    /// Optional explicit {@link KeymapPreset} overriding {@link KeymapPreset#KEY} for this control.
    private @Nullable KeymapPreset keymapPresetOverride;

    /// Overrides the active {@link KeymapPreset} for this control (null restores environment lookup).
    public final C keymapPreset(@Nullable KeymapPreset preset) {
        checkMutation();
        keymapPresetOverride = preset;
        return self();
    }

    /// Returns the explicit {@link KeymapPreset} override, or {@code null} when inheriting from environment.
    public final @Nullable KeymapPreset keymapPreset() {
        return keymapPresetOverride;
    }

    /// Resolves the effective {@link KeymapPreset} honoring per-control overrides over environment defaults.
    private KeymapPreset effectiveKeymapPreset() {
        return keymapPresetOverride != null ? keymapPresetOverride : environment().get(KeymapPreset.KEY);
    }

    /// Allows controls (such as {@link TextInput} during active IME preedit) to bypass input-map dispatch.
    protected boolean shouldConsultInputMap(KeyEvent event) {
        return true;
    }

    /// Reports whether the active layered {@link InputMap} claims {@code ShortcutOverrideEvent} for {@code event}.
    public final boolean claimsInputMapOverride(KeyEvent event) {
        if (disabledForParts() || !shouldConsultInputMap(event)) return false;
        int primaryMask = environment().get(Environment.PRIMARY_MODIFIER_MASK);
        var preset = effectiveKeymapPreset();
        return InputMap.claimsShortcutOverride(
                event, primaryMask, inputMapOverride, behavior.presetInputMap(preset), behavior.defaultInputMap());
    }

    /// Class key used by {@code SkinRegistry} when no skin is registered for {@link #getClass()}.
    /// Override in concrete controls to share skins registered against a base interface or class.
    public Class<?> skinRegistrationType() {
        return getClass();
    }

    /// Current presentation.
    public final ControlSkin<C> skin() {
        var current = explicitSkin ? skin : resolveSkin(skin);
        if (isMounted()) syncActiveSkin(current);
        return current;
    }

    /// Switches presentation lifetimes in uninstall-before-install order.
    private void syncActiveSkin(@Nullable ControlSkin<C> next) {
        if (activeSkin == next) return;
        if (activeSkin != null) activeSkin.uninstall(self());
        activeSkin = next;
        if (next != null) next.install(self());
    }

    /// Tracks inherited skin changes without replacing the mounted behavior.
    @Override
    protected void onMount() {
        super.onMount();
        if (explicitSkin) {
            syncActiveSkin(skin);
            return;
        }
        skinRevision = skinProvider().skinRevision();
        resolvedSkin = null;
        skin();
        watchLayoutChange(() -> {
            if (explicitSkin) return false;
            var next = skinProvider().skinRevision();
            if (next == skinRevision) return false;
            skinRevision = next;
            resolvedSkin = null;
            skin();
            return true;
        });
    }

    /// Returns the inherited source of default presentations.
    protected ControlSkinProvider skinProvider() {
        return environment().get(ControlSkinProvider.KEY);
    }

    /// Reuses a default presentation while its provider revision remains current.
    protected ControlSkin<C> resolveSkin(ControlSkin<C> fallback) {
        var provider = skinProvider();
        var revision = provider.skinRevision();
        if (resolvedSkin == null || revision != skinRevision) {
            resolvedSkin = Objects.requireNonNull(provider.resolve(self(), fallback));
            skinRevision = revision;
        }
        return resolvedSkin;
    }

    /// Replaces presentation while preserving the control and its state.
    public final C skin(ControlSkin<C> value) {
        checkMutation();
        skin = Objects.requireNonNull(value);
        explicitSkin = true;
        resolvedSkin = null;
        skinRevision = null;
        if (isMounted()) syncActiveSkin(value);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return self();
    }

    /// Sets a local font chain in preference to the inherited one.
    public final C fonts(FontFallbackChain chain) {
        checkMutation();
        fonts = Objects.requireNonNull(chain);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return self();
    }

    /// Shapes one horizontal line. Hosts without a font chain still get interactive geometry.
    protected final @Nullable TextLayoutResult shape(String text, long revision) {
        return shape(text, revision, WritingMode.HORIZONTAL_TB);
    }

    /// Shapes one unwrapped line in the requested writing mode.
    protected final @Nullable TextLayoutResult shape(String text, long revision, WritingMode mode) {
        return shape(text, revision, mode, presented(StyleKey.FONT_SIZE));
    }

    /// Shapes a line at a size resolved from the active density.
    protected final @Nullable TextLayoutResult shape(String text, long revision, WritingMode mode, float fontSize) {
        return shape(text, revision, mode, fontSize, Float.POSITIVE_INFINITY);
    }

    /// Wraps text along the writing mode's inline axis.
    protected final @Nullable TextLayoutResult shape(String text, long revision, WritingMode mode, float fontSize,
                                                      float inlineExtent) {
        return shape(text, revision, mode, fontSize, inlineExtent, presented(StyleKey.FONT_WEIGHT));
    }

    /// Shapes an individual label when a control uses multiple weights.
    protected final @Nullable TextLayoutResult shape(String text, long revision, WritingMode mode, float fontSize,
                                                      float inlineExtent, float weight) {
        return shape(text, revision, mode, fontSize, inlineExtent, weight, 1.2f, 0f);
    }

    /// Shapes an individual label with explicit weight, line-height multiplier, and letter spacing.
    protected final @Nullable TextLayoutResult shape(String text, long revision, WritingMode mode, float fontSize,
                                                      float inlineExtent, float weight,
                                                      float lineHeightMultiplier, float letterSpacing) {
        return shapeWithLimits(text, mode, fontSize, weight, lineHeightMultiplier, letterSpacing,
                new TextLayoutConstraints(inlineExtent, mode,
                        environment().get(Environment.TEXT_DIRECTION), TextAlign.START, revision, 64));
    }

    /// Shapes a single line constrained to {@code maxInlineExtent} using the requested {@link TextOverflow} policy.
    protected final @Nullable TextLayoutResult shapeSingleLine(String text, long revision, WritingMode mode,
                                                                float fontSize, float maxInlineExtent,
                                                                float weight, float lineHeightMultiplier,
                                                                float letterSpacing, TextOverflow overflow) {
        Objects.requireNonNull(overflow, "overflow");
        var limits = new TextLayoutConstraints(Math.max(0f, maxInlineExtent), mode,
                environment().get(Environment.TEXT_DIRECTION), TextAlign.START, revision, 64)
                .withMaxLines(1)
                .withOverflow(overflow);
        return shapeWithLimits(text, mode, fontSize, weight, lineHeightMultiplier, letterSpacing, limits);
    }

    /// Shared text shaping implementation resolving local or inherited font chains and style attributes.
    private @Nullable TextLayoutResult shapeWithLimits(String text, WritingMode mode, float fontSize, float weight,
                                                       float lineHeightMultiplier, float letterSpacing,
                                                       TextLayoutConstraints limits) {
        @Nullable FontFallbackChain chain = fonts;
        if (chain == null) {
            if (!environment().containsLocal(Environment.FONTS)) return null;
            chain = environment().get(Environment.FONTS);
        }
        var style = TextStyle.builder(chain, fontSize)
                .lineHeightMultiplier(lineHeightMultiplier)
                .letterSpacing(letterSpacing)
                .features(presented(StyleKey.FONT_FEATURES))
                .language(language(environment().get(Environment.LOCALE)))
                .textOrientation(presented(StyleKey.TEXT_ORIENTATION))
                .combineDigits(this instanceof TextInputClient ? 0 : presented(StyleKey.COMBINE_DIGITS)).build();
        if (weight != 400f || chain.entries().getFirst().face().isVariable()) style = style.withWeight(weight);
        return runtime().textLayoutEngine().layout(TextParagraph.of(text, style), limits);
    }

    /// Shapes one unwrapped control label using explicit font metrics and inherited writing mode.
    public final @Nullable TextLayoutResult shapeControlText(String text, float fontSize, float weight,
                                                             float lineHeightMultiplier, float letterSpacing) {
        return shape(text, 0, environment().get(Environment.WRITING_MODE), fontSize,
                Float.POSITIVE_INFINITY, weight, lineHeightMultiplier, letterSpacing);
    }

    /// Maps common locale-specific OpenType language systems.
    private static @Nullable TableTag language(Locale locale) {
        return switch (locale.getLanguage()) {
            case "mn" -> TableTag.of("MNG ");
            case "zh", "ja", "ko" -> TextStyle.openTypeLanguage(locale);
            case "ar" -> TableTag.of("ARA ");
            case "he" -> TableTag.of("IWR ");
            case "en" -> TableTag.of("ENG ");
            default -> null;
        };
    }

    /// Current region of the widget before ancestor clipping.
    protected final HitTestEntry hitEntry() {
        var snapshot = Objects.requireNonNull(runtime().lastHitTestSnapshot());
        return Objects.requireNonNull(snapshot.entry(this, null));
    }

    /// Whether this control or an ancestor disables part interactions.
    protected final boolean disabledForParts() {
        for (@Nullable Widget node = this; node != null; node = node.parent()) {
            if (node.isDisabled()) return true;
        }
        return false;
    }

    /// Visual parts normally share their owner's state.
    @Override protected int effectivePartPseudoStateMask(PartId part) {
        int mask = pseudoStateMask() | partPseudoStateMask(part);
        return disabledForParts() || isPartDisabled(part) ? mask | PseudoState.DISABLED.mask() : mask;
    }

    /// Current presentation or the skin's natural value.
    public final <T> T partPresented(PartId part, StyleKey<T> key, T fallback) {
        @Nullable T value = partPresentedOrNull(part, key);
        return value == null ? fallback : value;
    }

    /// Destination or the skin's natural value.
    public final <T> T partTarget(PartId part, StyleKey<T> key, T fallback) {
        @Nullable T value = partTargetOrNull(part, key);
        return value == null ? fallback : value;
    }

    /// Resolves a background without constructing an unused solid brush.
    public final Brush partBrush(PartId part, Color fallback) {
        @Nullable var brush = partPresentedOrNull(part, StyleKey.BACKGROUND);
        return brush == null ? Brush.solid(fallback) : brush;
    }

    /// Resolves foreground ink for a label, glyph or focus ring.
    public final Color partInk(PartId part, Color fallback) {
        return partPresented(part, StyleKey.FOREGROUND, fallback);
    }

    /// Reuses the skin's outline when no corner override applies.
    public final RoundedRect partShape(PartId part, RoundedRect fallback) {
        @Nullable var radii = partPresentedOrNull(part, StyleKey.CORNER_RADII);
        return radii == null ? fallback : RoundedRect.of(fallback.bounds(), radii);
    }

    /// Resolves a stroke thickness. An explicit color enables a one-unit stroke on unbordered parts.
    public final float partBorderWidth(PartId part, float fallback) {
        @Nullable var width = partPresentedOrNull(part, StyleKey.BORDER_WIDTH);
        if (width != null) return Math.max(0, width);
        return fallback == 0 && hasPartStyle(part, StyleKey.BORDER_COLOR) ? 1 : fallback;
    }

    /// Draws a part border inside its silhouette.
    public final void paintPartBorder(PartId part, Canvas canvas, RoundedRect shape, float width, Color color) {
        width = partBorderWidth(part, width);
        if (width <= 0) return;
        var brush = Brush.solid(partPresented(part, StyleKey.BORDER_COLOR, color));
        float half = width / 2;
        var bounds = shape.bounds().inset(half, half);
        if (bounds.isEmpty()) {
            canvas.fillRoundedRect(shape, brush);
            return;
        }
        var r = shape.radii();
        var inner = new CornerRadii(Math.max(0, r.topLeft() - half), Math.max(0, r.topRight() - half),
                Math.max(0, r.bottomRight() - half), Math.max(0, r.bottomLeft() - half));
        canvas.strokeRoundedRect(RoundedRect.of(bounds, inner), width, brush);
    }

    /// Draws a circular part with independently optional shadow and inner stroke.
    public final void paintPartCircle(PartId part, Canvas canvas, Rect box, Color fill,
                                      float width, Color border, @Nullable Shadow shadow) {
        @Nullable var custom = partPresentedOrNull(part, StyleKey.SHADOW);
        if (custom != null) shadow = custom;
        float radius = box.width() / 2;
        float x = box.centerX(), y = box.centerY();
        if (shadow != null && !shadow.inset()) canvas.drawShadow(RoundedRect.of(box, CornerRadii.all(radius)), shadow);
        canvas.fillCircle(x, y, radius, partBrush(part, fill));
        if (shadow != null && shadow.inset()) canvas.drawShadow(RoundedRect.of(box, CornerRadii.all(radius)), shadow);
        width = partBorderWidth(part, width);
        if (width > 0) {
            var stroke = Brush.solid(partPresented(part, StyleKey.BORDER_COLOR, border));
            if (width >= radius) canvas.fillCircle(x, y, radius, stroke);
            else canvas.strokeCircle(x, y, radius - width / 2, width, stroke);
        }
    }

    /// Independent state of one part or zero before its first interaction.
    public final int partPseudoStateMask(PartId part) {
        return states == null ? 0 : states.getOrDefault(part, 0);
    }

    /// Updates the selected part without affecting sibling interactions.
    public final void setPartPseudoState(PartId part, PseudoState state, boolean enabled) {
        checkMutation();
        int before = partPseudoStateMask(part);
        int next = enabled ? before | state.mask() : before & ~state.mask();
        if (next == before) return;
        if (state == PseudoState.DISABLED) {
            markHitGeometryDirty();
            if (enabled && interactionSource != null && interactionTracker != null) {
                interactionTracker.cancelPart(interactionSource, part);
            }
        }
        if (next == 0) {
            if (states != null) states.remove(part);
        } else {
            if (states == null) states = new IdentityHashMap<>();
            states.put(part, next);
        }
        if (hasStyledPart(part)) markDirty(DirtyDomain.STYLE);
        else invalidatePaint(part);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// Invalidates only the specified sub-part for partial re-recording on the next paint pass.
    public final void invalidatePaint(PartId part) {
        Objects.requireNonNull(part, "part");
        if (!allPartsDirty) {
            if (dirtyParts == null) dirtyParts = new HashSet<>();
            dirtyParts.add(part);
        }
        @Nullable Rect bounds = cachedPartBounds == null ? null : cachedPartBounds.get(part);
        if (bounds != null && !bounds.isEmpty()) {
            invalidatePaint(bounds);
        } else {
            schedulePartialPaint();
        }
    }

    /// Reports whether {@code part} requires re-recording during the current paint pass.
    public final boolean isPartPaintDirty(PartId part) {
        return allPartsDirty || (dirtyParts != null && dirtyParts.contains(part));
    }

    /// Reports whether the entire control (all sub-parts) must be re-recorded.
    public final boolean isFullPaintDirty() {
        return allPartsDirty;
    }

    /// Clears per-part and full paint invalidation flags after a paint pass completes.
    public final void clearPartPaintDirty() {
        allPartsDirty = false;
        if (dirtyParts != null) dirtyParts.clear();
        clearPaintHint();
    }

    /// Marks all sub-parts dirty whenever full paint, layout, or style invalidation occurs.
    @Override
    protected void onFullPaintInvalidated() {
        allPartsDirty = true;
        if (dirtyParts != null) dirtyParts.clear();
    }

    /// Uses the same snapped coordinates for each projected representation.
    public final @Unmodifiable List<SubPart> subParts() {
        @Nullable LayoutGeometry geometry = layoutGeometry();
        if (geometry == null) return List.of();
        var box = geometry.snappedLogicalBounds();
        var parts = List.copyOf(skin().subParts(self(), new Rect(0, 0, box.width(), box.height())));
        if (parts.isEmpty()) {
            cachedPartBounds = null;
        } else {
            var map = cachedPartBounds == null ? new IdentityHashMap<PartId, Rect>(parts.size()) : cachedPartBounds;
            map.clear();
            for (int i = 0; i < parts.size(); i++) {
                var sp = parts.get(i);
                map.put(sp.id(), sp.localBounds());
            }
            cachedPartBounds = map;
        }
        return parts;
    }

    /// Collects independently animated skin drawings for this projection.
    public final @Unmodifiable List<CompositionSubLayer> compositionSubLayers(Rect bounds, float scale, long nowNanos) {
        return List.copyOf(skin().compositionSubLayers(self(), bounds, scale, nowNanos));
    }

    /// Delegates final measurement to the skin.
    @Override
    public final LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        return skin().measure(self(), cx, constraints);
    }

    /// Delegates natural extents to the skin.
    @Override
    public final float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return skin().intrinsic(self(), kind, crossExtent);
    }

    /// Records local drawing commands for the current presentation.
    public final void paint(Canvas canvas, Rect localBounds, float scale) {
        skin().paint(self(), canvas, localBounds, scale);
        clearPartPaintDirty();
    }

    /// Performs the uncancelled pointer action.
    public final void handlePointer(RoutedEventContext<PointerEvent> cx) {
        @Nullable PartId part = cx.targetPartId();
        boolean partDisabled = part != null && (isPartDisabled(part)
                || (partPseudoStateMask(part) & PseudoState.DISABLED.mask()) != 0);
        boolean effectivelyDisabled = disabledForParts();
        if ((!effectivelyDisabled && !partDisabled) || cx.event().action() == PointerAction.CANCEL) {
            if (interactionSource != null && interactionTracker != null) {
                interactionTracker.onPointer(self(), interactionSource, cx, !effectivelyDisabled && !partDisabled);
            }
            skin().onPointer(self(), cx);
            behavior.pointer(self(), cx);
        } else if (interactionSource != null && interactionTracker != null
                && cx.event().action() == PointerAction.LEAVE) {
            interactionTracker.onPointer(self(), interactionSource, cx, false);
        }
    }

    /// Performs the uncancelled keyboard action, consulting layered {@link InputMap}s before fallback behavior.
    public final void handleKey(RoutedEventContext<KeyEvent> cx) {
        @Nullable PartId part = cx.targetPartId();
        boolean partDisabled = part != null && (isPartDisabled(part)
                || (partPseudoStateMask(part) & PseudoState.DISABLED.mask()) != 0);
        if (disabledForParts() || partDisabled) return;
        if (shouldConsultInputMap(cx.event())) {
            int primaryMask = environment().get(Environment.PRIMARY_MODIFIER_MASK);
            var preset = effectiveKeymapPreset();
            var result = InputMap.resolveAndDispatch(
                    self(), cx, primaryMask,
                    inputMapOverride, behavior.presetInputMap(preset), behavior.defaultInputMap());
            if (result != InputMap.Resolution.UNMATCHED) return;
        }
        behavior.key(self(), cx);
    }

    /// Invokes the semantic equivalent of an input action.
    public final boolean performAction(@Nullable PartId part, SemanticAction action, @Nullable Object argument) {
        checkMutation();
        boolean partDisabled = part != null && (isPartDisabled(part)
                || (partPseudoStateMask(part) & PseudoState.DISABLED.mask()) != 0);
        return isMounted() && !disabledForParts() && !partDisabled && behavior.perform(self(), part, action, argument);
    }

    /// Cancels open interactions owned by this control when the whole control becomes disabled.
    @Override
    protected void onPseudoStateChanged(PseudoState state, boolean active) {
        if (state == PseudoState.DISABLED && active && interactionSource != null && interactionTracker != null) {
            interactionTracker.resetAll(interactionSource);
        }
    }

    /// Releases transient flags and inherited presentation when this binding retires.
    @Override
    protected void onUnmount() {
        if (interactionSource != null && interactionTracker != null) {
            interactionTracker.resetAll(interactionSource);
        }
        syncActiveSkin(null);
        if (states != null) states.clear();
        if (dirtyParts != null) dirtyParts.clear();
        cachedPartBounds = null;
        allPartsDirty = true;
        skinRevision = null;
        resolvedSkin = null;
        super.onUnmount();
    }

    /// Skins with moving subparts need a new input snapshot after paint invalidation.
    public boolean hasDynamicHitGeometry() { return true; }

    /// Lazily allocated tracker keeping each control's emitted interactions balanced without touching
    /// sibling controls that may share the same {@link MutableInteractionSource}.
    @NotNullByDefault
    private static final class ControlInteractionTracker {
        /// Active pointer presses keyed by pointer id.
        private @Nullable java.util.HashMap<Integer, PressInteraction.Press> presses;
        /// Active hover enter events keyed by part identity (null key permitted in {@link IdentityHashMap}).
        private @Nullable IdentityHashMap<@Nullable PartId, HoverInteraction.Enter> hovers;
        /// Active focus events keyed by part identity.
        private @Nullable IdentityHashMap<@Nullable PartId, FocusInteraction.Focus> focuses;

        /// Emits pointer press and hover transitions into {@code source}.
        void onPointer(Control<?, ?> control, MutableInteractionSource source,
                       RoutedEventContext<PointerEvent> cx, boolean enabled) {
            var event = cx.event();
            @Nullable PartId part = cx.targetPartId();
            switch (event.action()) {
                case ENTER -> {
                    if (!enabled) return;
                    if (hovers == null) hovers = new IdentityHashMap<>(2);
                    if (!hovers.containsKey(part)) {
                        var enter = new HoverInteraction.Enter(part);
                        hovers.put(part, enter);
                        source.emit(enter);
                    }
                }
                case LEAVE -> {
                    if (hovers != null) {
                        @Nullable var enter = hovers.remove(part);
                        if (enter != null) source.emit(new HoverInteraction.Exit(enter));
                    }
                    if (presses != null && control.runtime().inputDispatcher().capturedTarget(event.pointerId()) == null) {
                        @Nullable var press = presses.remove(event.pointerId());
                        if (press != null) source.emit(new PressInteraction.Cancel(press));
                    }
                }
                case DOWN -> {
                    if (!enabled || event.button() > 1) return;
                    if (presses == null) presses = new java.util.HashMap<>(2);
                    @Nullable var previous = presses.remove(event.pointerId());
                    if (previous != null) source.emit(new PressInteraction.Cancel(previous));
                    var press = new PressInteraction.Press(cx.localX(), cx.localY(), part, false);
                    presses.put(event.pointerId(), press);
                    source.emit(press);
                }
                case UP -> {
                    if (presses == null || event.button() > 1) return;
                    @Nullable var press = presses.remove(event.pointerId());
                    if (press != null) {
                        source.emit(enabled ? new PressInteraction.Release(press) : new PressInteraction.Cancel(press));
                    }
                }
                case CANCEL -> {
                    if (presses == null) return;
                    @Nullable var press = presses.remove(event.pointerId());
                    if (press != null) source.emit(new PressInteraction.Cancel(press));
                }
                default -> {}
            }
        }

        /// Emits paired hover enter and exit transitions into {@code source}.
        void onHover(MutableInteractionSource source, @Nullable PartId part, boolean entered, boolean enabled) {
            if (entered) {
                if (!enabled) return;
                if (hovers == null) hovers = new IdentityHashMap<>(2);
                if (!hovers.containsKey(part)) {
                    var enter = new HoverInteraction.Enter(part);
                    hovers.put(part, enter);
                    source.emit(enter);
                }
            } else if (hovers != null) {
                @Nullable var enter = hovers.remove(part);
                if (enter != null) source.emit(new HoverInteraction.Exit(enter));
            }
        }

        /// Emits paired focus and unfocus transitions into {@code source}.
        void onFocus(MutableInteractionSource source, @Nullable PartId part, boolean focused, boolean focusVisible) {
            if (focused) {
                if (focuses == null) focuses = new IdentityHashMap<>(2);
                @Nullable var prev = focuses.remove(part);
                if (prev != null) source.emit(new FocusInteraction.Unfocus(prev));
                var next = new FocusInteraction.Focus(part, focusVisible);
                focuses.put(part, next);
                source.emit(next);
            } else if (focuses != null) {
                @Nullable var prev = focuses.remove(part);
                if (prev != null) source.emit(new FocusInteraction.Unfocus(prev));
            }
        }

        /// Cancels open press, hover, and focus interactions targeting {@code part}.
        void cancelPart(MutableInteractionSource source, @Nullable PartId part) {
            if (presses != null && !presses.isEmpty()) {
                var it = presses.entrySet().iterator();
                while (it.hasNext()) {
                    var entry = it.next();
                    if (entry.getValue().partId() == part) {
                        it.remove();
                        source.emit(new PressInteraction.Cancel(entry.getValue()));
                    }
                }
            }
            if (hovers != null) {
                @Nullable var enter = hovers.remove(part);
                if (enter != null) source.emit(new HoverInteraction.Exit(enter));
            }
            if (focuses != null) {
                @Nullable var focus = focuses.remove(part);
                if (focus != null) source.emit(new FocusInteraction.Unfocus(focus));
            }
        }

        /// Cancels all open interactions emitted by this control.
        void resetAll(MutableInteractionSource source) {
            if (presses != null && !presses.isEmpty()) {
                var list = List.copyOf(presses.values());
                presses.clear();
                for (var p : list) source.emit(new PressInteraction.Cancel(p));
            }
            if (hovers != null && !hovers.isEmpty()) {
                var list = List.copyOf(hovers.values());
                hovers.clear();
                for (var h : list) source.emit(new HoverInteraction.Exit(h));
            }
            if (focuses != null && !focuses.isEmpty()) {
                var list = List.copyOf(focuses.values());
                focuses.clear();
                for (var f : list) source.emit(new FocusInteraction.Unfocus(f));
            }
        }
    }
}
