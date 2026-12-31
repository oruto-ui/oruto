package org.glavo.oruto.example.gallery;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.Edge;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.KeymapPreset;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.ModifierMatch;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.AnimatedSize;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogCategory;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogEntry;
import org.glavo.oruto.font.VariationSetting;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Left-aligned accordion tree directory for {@link WidgetCatalogPage} with animated chevrons,
/// indented guide rails, and full theme-pack/RTL/high-contrast parity.
@NotNullByDefault
final class CatalogDirectoryTree {
    /// Leading padding before category chevrons in logical pixels.
    private static final float CATEGORY_START_PAD = 8f;
    /// Square chevron slot width/height in logical pixels.
    private static final float CHEVRON_BOX = 14f;
    /// Horizontal center offset of the parent chevron (and vertical tree guide rail) from inline start.
    private static final float GUIDE_RAIL_OFFSET = CATEGORY_START_PAD + CHEVRON_BOX * 0.5f;
    /// Indentation applied to nested Level 1 control rows relative to Level 0 category headers.
    private static final float CHILD_INDENT = 20f;
    /// Default gamepad hint published by focused directory rows.
    private static final List<GamepadHint> DEFAULT_HINTS =
            List.of(GamepadHint.of(UINavigationAction.CONFIRM, "Select"));
    /// Shared immutable keyboard bindings for directory row controls.
    private static final InputMap<TreeRowButton> DEFAULT_INPUT_MAP = InputMap.<TreeRowButton>builder()
            .bind(KeyPattern.down(PhysicalKey.ENTER, ModifierSpec.NONE.withShift(ModifierMatch.ANY)),
                    TreeRowButton::invokeAction)
            .bind(KeyPattern.down(PhysicalKey.SPACE, ModifierSpec.NONE.withShift(ModifierMatch.ANY)),
                    TreeRowButton::invokeAction)
            .build();
    /// Shared stateless interaction behavior for category and entry rows.
    private static final ControlBehavior<TreeRowButton> ROW_BEHAVIOR = new RowBehavior();

    /// Utility container only.
    private CatalogDirectoryTree() {}

    /// Builds the directory body switching strictly between flat search results and the stable 8-category tree.
    static WidgetSpec build(GalleryState state, StudioMessages m, Runnable clearOverlay) {
        var searchQuery = Signal.computed(() -> state.widgetCatalogSearch.get().trim());
        var treeRoot = buildCategoryTree(state, m, clearOverlay);
        return Switch.of(searchQuery, query -> {
            if (query.isEmpty()) {
                return treeRoot;
            }
            var matches = WidgetCatalogRegistry.search(query, m);
            if (matches.isEmpty()) {
                return Box.of(GalleryComponents.text(state.theme, m.catEmpty(), 12f, 400, true))
                        .padding(8f, 12f);
            }
            var items = new ArrayList<WidgetSpec>(matches.size());
            for (var entry : matches) {
                var selected = Signal.computedBoolean(() -> entry.id().equals(state.catalogSelectedId.get()));
                items.add(new EntryRow(
                        selected,
                        entry.title().apply(m),
                        entry.category().label(m),
                        () -> {
                            clearOverlay.run();
                            state.catalogCategory.set(entry.category().id());
                            state.catalogSelectedId.set(entry.id());
                            state.catalogCategoryExpanded.set(true);
                        },
                        "catalog.entry." + entry.id()));
            }
            return Flex.block(items).gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        });
    }

    /// Constructs the stably mounted 8-category accordion tree so state and animations survive clicks.
    private static WidgetSpec buildCategoryTree(GalleryState state, StudioMessages m, Runnable clearOverlay) {
        var categories = CatalogCategory.values();
        var groups = new ArrayList<WidgetSpec>(categories.length);
        var childrenTransition = PresenceTransition.fade()
                .combinedWith(PresenceTransition.slide(Edge.TOP, 6f))
                .withSpring(SpringSpec.SNAPPY);

        for (var cat : categories) {
            var entries = WidgetCatalogRegistry.byCategory(cat);
            String catId = cat.id();
            var isSelectedCat = Signal.computedBoolean(() -> catId.equals(state.catalogCategory.get()));
            var hasSelectedChild = Signal.computedBoolean(() -> {
                if (!catId.equals(state.catalogCategory.get())) return false;
                @Nullable String selectedId = state.catalogSelectedId.get();
                return selectedId != null && entries.stream().anyMatch(e -> e.id().equals(selectedId));
            });
            var isExpanded = Signal.computedBoolean(() ->
                    isSelectedCat.get() && state.catalogCategoryExpanded.get());

            Runnable onHeaderClick = () -> {
                clearOverlay.run();
                if (catId.equals(state.catalogCategory.peek())) {
                    if (state.catalogSelectedId.peek() != null) {
                        state.catalogSelectedId.set(null);
                        state.catalogCategoryExpanded.set(true);
                    } else {
                        state.catalogCategoryExpanded.set(!state.catalogCategoryExpanded.peek());
                    }
                } else {
                    state.catalogCategory.set(catId);
                    state.catalogSelectedId.set(null);
                    state.catalogCategoryExpanded.set(true);
                }
            };

            var header = new CategoryRow(
                    isSelectedCat,
                    hasSelectedChild,
                    isExpanded,
                    cat.label(m),
                    entries.size(),
                    onHeaderClick,
                    "catalog.cat." + catId);

            var branch = Switch.of(Signal.computed(isExpanded::get), open -> open
                    ? Box.of(treeChildrenGroup(state, m, entries, clearOverlay))
                            .transition(childrenTransition, childrenTransition)
                    : Box.create().size(0f, 0f));
            var animatedChildren = AnimatedSize.of(branch).spring(SpringSpec.SNAPPY);

            groups.add(Flex.block(header, animatedChildren)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH));
        }

        return Flex.block(groups).gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Wraps a category's nested control rows with indentation and a vertical guide rail underlay.
    private static WidgetSpec treeChildrenGroup(GalleryState state, StudioMessages m,
                                                List<CatalogEntry> entries, Runnable clearOverlay) {
        var rows = new ArrayList<WidgetSpec>(entries.size());
        for (var entry : entries) {
            var selected = Signal.computedBoolean(() -> entry.id().equals(state.catalogSelectedId.get()));
            rows.add(new EntryRow(
                    selected,
                    entry.title().apply(m),
                    null,
                    () -> {
                        clearOverlay.run();
                        state.catalogCategory.set(entry.category().id());
                        state.catalogSelectedId.set(entry.id());
                        state.catalogCategoryExpanded.set(true);
                    },
                    "catalog.entry." + entry.id()));
        }
        var list = Flex.block(rows).gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        return () -> new TreeChildrenContainer(list.materialize());
    }

    /// Level 0 category header row spec featuring an animated chevron, label, and count pill.
    @NotNullByDefault
    private record CategoryRow(
            ReadableBooleanSignal active,
            ReadableBooleanSignal hasSelectedChild,
            ReadableBooleanSignal expanded,
            String label,
            int count,
            Runnable action,
            String tag) implements WidgetSpec {
        @Override
        public Widget materialize() {
            var driver = new SpringDriver(DirtyDomain.PAINT);
            var control = new TreeRowButton(label, action, expanded, null, active, hasSelectedChild, driver);
            control.semanticName(label + " (" + count + ")");
            control.testTag(tag);
            control.skin(new CategorySkin(this, driver));
            return control;
        }
    }

    /// Level 1 control entry row spec with neutral unselected ink and inline-start active accent bar.
    @NotNullByDefault
    private record EntryRow(
            ReadableBooleanSignal selected,
            String label,
            @Nullable String categorySubtitle,
            Runnable action,
            String tag) implements WidgetSpec {
        @Override
        public Widget materialize() {
            var control = new TreeRowButton(label, action, null, selected, null, null, null);
            control.semanticName(categorySubtitle != null ? label + ", " + categorySubtitle : label);
            control.testTag(tag);
            control.skin(new EntrySkin(this));
            return control;
        }
    }

    /// Focusable semantic button control exposing reactive {@code EXPANDED}/{@code SELECTED} flags.
    @NotNullByDefault
    private static final class TreeRowButton extends Control<TreeRowButton, ControlBehavior<TreeRowButton>> {
        /// Activation handler invoked on pointer click, keyboard Enter/Space, or semantic click.
        private final Runnable action;
        /// Optional disclosure flag for category header rows.
        private final @Nullable ReadableBooleanSignal expandedSignal;
        /// Optional selection flag for control entry rows.
        private final @Nullable ReadableBooleanSignal selectedSignal;
        /// Optional active-category flag for header styling.
        private final @Nullable ReadableBooleanSignal activeSignal;
        /// Optional flag indicating a child inside this category is selected.
        private final @Nullable ReadableBooleanSignal hasSelectedChildSignal;
        /// Optional spring driver animating the category chevron.
        private final @Nullable SpringDriver chevronDriver;
        /// Captured pointer ID while pressed.
        private int pointer;
        /// Last observed expanded value to suppress redundant invalidation.
        private boolean lastExpanded;
        /// Last observed selected value to suppress redundant invalidation.
        private boolean lastSelected;
        /// Last observed active value to suppress redundant invalidation.
        private boolean lastActive;
        /// Last observed child-selection value to suppress redundant invalidation.
        private boolean lastHasSelectedChild;
        /// Whether a deferred post-commit invalidation is already scheduled.
        private boolean refreshQueued;
        /// Whether the pending refresh includes semantics.
        private boolean semanticsDirty;

        /// Creates a directory row control with optional reactive semantic flags and chevron driver.
        TreeRowButton(
                String label,
                Runnable action,
                @Nullable ReadableBooleanSignal expandedSignal,
                @Nullable ReadableBooleanSignal selectedSignal,
                @Nullable ReadableBooleanSignal activeSignal,
                @Nullable ReadableBooleanSignal hasSelectedChildSignal,
                @Nullable SpringDriver chevronDriver) {
            super(ROW_BEHAVIOR, new PlaceholderSkin());
            this.action = Objects.requireNonNull(action, "action");
            this.expandedSignal = expandedSignal;
            this.selectedSignal = selectedSignal;
            this.activeSignal = activeSignal;
            this.hasSelectedChildSignal = hasSelectedChildSignal;
            this.chevronDriver = chevronDriver;
            semanticName(label);
            onNavigation(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() != UINavigationAction.CONFIRM || isDisabled()) return;
                setPseudoState(PseudoState.PRESSED, cx.event().isPressedOrRepeat());
            });
            focusedValue(FocusedValues.GAMEPAD_HINTS, DEFAULT_HINTS);
        }

        /// Triggers the configured row callback.
        void invokeAction() {
            if (!isDisabled()) {
                action.run();
            }
        }

        /// Reports whether the row is currently pressed.
        boolean isPressed() {
            return (pseudoStateMask() & PseudoState.PRESSED.mask()) != 0;
        }

        /// Projects directory rows as accessible buttons.
        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.BUTTON;
        }

        /// Exposes {@link SemanticFlag#EXPANDED} on category headers and {@link SemanticFlag#SELECTED} on entries.
        @Override
        public int semanticFlags(@Nullable PartId part) {
            if (part != null) return 0;
            int flags = 0;
            if (expandedSignal != null && expandedSignal.peek()) {
                flags |= SemanticFlag.EXPANDED.mask();
            }
            if (selectedSignal != null && selectedSignal.peek()) {
                flags |= SemanticFlag.SELECTED.mask();
            }
            return flags;
        }

        /// Tree rows have fixed rectangular hit bounds with no moving subparts.
        @Override
        public boolean hasDynamicHitGeometry() {
            return false;
        }

        /// Snaps chevron position before wiring reactive effects to preserve Zero Idle Cost on initial mount.
        @Override
        protected void onMount() {
            super.onMount();
            lastExpanded = expandedSignal != null && expandedSignal.peek();
            lastSelected = selectedSignal != null && selectedSignal.peek();
            lastActive = activeSignal != null && activeSignal.peek();
            lastHasSelectedChild = hasSelectedChildSignal != null && hasSelectedChildSignal.peek();
            if (chevronDriver != null) {
                chevronDriver.snap(lastExpanded ? 1f : 0f);
            }
            mountScope().effect(() -> {
                boolean nextExpanded = expandedSignal != null && expandedSignal.get();
                boolean nextSelected = selectedSignal != null && selectedSignal.get();
                boolean nextActive = activeSignal != null && activeSignal.get();
                boolean nextChild = hasSelectedChildSignal != null && hasSelectedChildSignal.get();
                boolean expandedChanged = nextExpanded != lastExpanded;
                boolean semChanged = expandedChanged || nextSelected != lastSelected;
                boolean paintChanged = semChanged || nextActive != lastActive || nextChild != lastHasSelectedChild;
                lastExpanded = nextExpanded;
                lastSelected = nextSelected;
                lastActive = nextActive;
                lastHasSelectedChild = nextChild;
                if (expandedChanged && chevronDriver != null) {
                    chevronDriver.animateTo(this, nextExpanded ? 1f : 0f, SpringSpec.SNAPPY);
                }
                if (paintChanged) {
                    queueRefresh(semChanged);
                }
            });
        }

        /// Detaches any running chevron spring when unmounted.
        @Override
        protected void onUnmount() {
            if (chevronDriver != null) {
                chevronDriver.detach();
            }
            super.onUnmount();
        }

        /// Defers paint/semantics invalidation safely outside reactive propagation.
        private void queueRefresh(boolean includeSemantics) {
            semanticsDirty |= includeSemantics;
            if (refreshQueued) return;
            refreshQueued = true;
            runtime().scheduleAfterCommit(() -> {
                boolean dirtySemantics = semanticsDirty;
                refreshQueued = false;
                semanticsDirty = false;
                if (!isMounted()) return;
                if (dirtySemantics) {
                    markDirty(DirtyDomain.SEMANTICS);
                }
                markDirty(DirtyDomain.PAINT);
            });
        }
    }

    /// Minimal placeholder replaced immediately before mount by {@link CategorySkin} or {@link EntrySkin}.
    @NotNullByDefault
    private static final class PlaceholderSkin implements ControlSkin<TreeRowButton> {
        @Override
        public float intrinsic(TreeRowButton c, IntrinsicKind kind, float crossExtent) {
            return 28f;
        }

        @Override
        public LayoutMetrics measure(TreeRowButton c, LayoutContext cx, BoxConstraints limits) {
            return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        }

        @Override
        public void paint(TreeRowButton c, Canvas canvas, Rect box, float scale) {}
    }

    /// Shared pointer, keyboard, and semantic-click behavior matching {@code Button.Behavior}.
    @NotNullByDefault
    private static final class RowBehavior implements ControlBehavior<TreeRowButton> {
        @Override
        public void pointer(TreeRowButton c, RoutedEventContext<PointerEvent> cx) {
            var event = cx.event();
            if (event.button() > 1 && (event.action() == PointerAction.DOWN || event.action() == PointerAction.UP)) {
                return;
            }
            int id = event.pointerId();
            if (event.action() == PointerAction.DOWN && !c.isPressed()) {
                c.runtime().focusManager().requestFocus(new FocusTarget(c, null), false);
                c.runtime().inputDispatcher().setPointerCapture(id, c, null, PointerCaptureMode.INTERRUPTIBLE);
                c.pointer = id;
                c.setPseudoState(PseudoState.PRESSED, true);
            } else if ((event.action() == PointerAction.UP || event.action() == PointerAction.CANCEL)
                    && c.isPressed() && id == c.pointer) {
                c.runtime().inputDispatcher().releasePointerCapture(id);
                c.setPseudoState(PseudoState.PRESSED, false);
                if (event.action() == PointerAction.UP) {
                    var hits = Objects.requireNonNull(c.runtime().lastHitTestSnapshot());
                    int before = hits.entries().size();
                    var pose = c.runtime().visualPose();
                    while ((before = hits.hitIndex(event.x(), event.y(), event.kind(), before, pose)) >= 0) {
                        var current = hits.entries().get(before);
                        if (current.widget() == c) {
                            c.invokeAction();
                            break;
                        }
                        if (current.policy() != HitTestPolicy.TRANSLUCENT) break;
                    }
                }
            }
        }

        @Override
        public InputMap<TreeRowButton> defaultInputMap() {
            return DEFAULT_INPUT_MAP;
        }

        @Override
        public @Nullable InputMap<TreeRowButton> presetInputMap(KeymapPreset preset) {
            return null;
        }

        @Override
        public void key(TreeRowButton c, RoutedEventContext<KeyEvent> cx) {}

        @Override
        public boolean perform(TreeRowButton c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
            if (action != SemanticAction.CLICK || part != null) return false;
            c.invokeAction();
            return true;
        }
    }

    /// Indented subtree wrapper painting a crisp vertical guide rail aligned under the parent chevron center.
    @NotNullByDefault
    private static final class TreeChildrenContainer extends ContainerWidget implements UnderlayPainter {
        /// Wrapped vertical stack of nested {@link EntryRow} items.
        private final Widget content;

        /// Creates an indented guide-rail container around {@code content}.
        TreeChildrenContainer(Widget content) {
            this.content = Objects.requireNonNull(content, "content");
            children(this.content);
        }

        /// Measures {@link #content} inset by {@link #CHILD_INDENT} on inline-start plus vertical breathing room.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float maxW = Float.isFinite(limits.maxWidth()) ? Math.max(0f, limits.maxWidth() - CHILD_INDENT)
                    : Float.POSITIVE_INFINITY;
            float minW = Math.max(0f, limits.minWidth() - CHILD_INDENT);
            float maxH = Float.isFinite(limits.maxHeight()) ? Math.max(0f, limits.maxHeight() - 8f)
                    : Float.POSITIVE_INFINITY;
            var childLimits = new BoxConstraints(minW, maxW, 0f, maxH);
            var measured = cx.layout(content, childLimits, false);
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            cx.place(content, rtl ? 0f : CHILD_INDENT, 2f);
            Size constrained = limits.constrain(new Size(measured.width() + CHILD_INDENT, measured.height() + 8f));
            return LayoutMetrics.of(constrained.width(), constrained.height());
        }

        /// Reports intrinsic width/height including indentation and vertical padding.
        @Override
        public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
            float base = cx.intrinsic(content);
            boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
            return inline ? base + CHILD_INDENT : base + 8f;
        }

        /// Paints the {@code 1.5dp} vertical tree guide line aligned beneath the parent chevron center.
        @Override
        public void paintUnderlay(Canvas canvas, Rect localBounds) {
            if (localBounds.height() <= 10f || localBounds.width() <= GUIDE_RAIL_OFFSET) return;
            var theme = Theme.from(environment());
            var p = theme.palette();
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float railX = rtl ? localBounds.width() - GUIDE_RAIL_OFFSET : GUIDE_RAIL_OFFSET;
            Color color = theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? p.border() : p.borderSubtle();
            canvas.fillRect(new Rect(railX - 0.75f, 2f, 1.5f, localBounds.height() - 8f), Brush.solid(color));
        }
    }

    /// Theme-aware skin for Level 0 category header rows with spring-rotated chevrons and count pills.
    @NotNullByDefault
    private static final class CategorySkin implements ControlSkin<TreeRowButton> {
        /// Row descriptor supplying label, count, and reactive flags.
        private final CategoryRow owner;
        /// Spring driver controlling continuous chevron rotation.
        private final SpringDriver chevronDriver;
        /// Reusable text shaping engine.
        private final TextLayoutEngine textEngine = new TextLayoutEngine();
        /// Material 3 pointer-origin ripple state.
        private final M3Ripple ripple = new M3Ripple();
        /// Cached shaped category label.
        private @Nullable TextLayoutResult labelLayout;
        /// Cached shaped count badge label.
        private @Nullable TextLayoutResult countLayout;
        /// Weight used to shape {@link #labelLayout}.
        private float cachedWeight = -1f;
        /// Max inline width used to shape {@link #labelLayout}.
        private float cachedMaxLabelWidth = -1f;
        /// Font chain used to shape cached text layouts.
        private @Nullable FontFallbackChain cachedFonts;

        /// Binds the skin to its row descriptor and chevron spring driver.
        CategorySkin(CategoryRow owner, SpringDriver chevronDriver) {
            this.owner = owner;
            this.chevronDriver = chevronDriver;
        }

        @Override
        public void onPointer(TreeRowButton c, RoutedEventContext<PointerEvent> cx) {
            if (GalleryComponents.m3Tokens(c.environment()) != null && !c.isDisabled()) {
                ripple.handlePointer(c, cx);
            } else {
                ripple.detach();
            }
        }

        @Override
        public void uninstall(TreeRowButton c) {
            ripple.detach();
        }

        /// Shapes the category count badge text once per font-chain change.
        private TextLayoutResult shapeCount(TreeRowButton c) {
            var env = c.environment();
            var chain = env.get(TextWidget.FONTS);
            var style = TextStyle.builder(chain, 11f)
                    .variations(List.of(VariationSetting.weight(500f))).build();
            var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY,
                    env.get(Environment.WRITING_MODE), env.get(Environment.TEXT_DIRECTION),
                    TextAlign.START, 0, 16);
            return textEngine.layout(TextParagraph.of(Integer.toString(owner.count), style), limits);
        }

        /// Shapes the single-line category label ellipsized to {@code maxWidth}.
        private TextLayoutResult shapeLabel(TreeRowButton c, float weight, float maxWidth) {
            var env = c.environment();
            var chain = env.get(TextWidget.FONTS);
            var style = TextStyle.builder(chain, 13f)
                    .variations(List.of(VariationSetting.weight(weight))).build();
            var limits = new TextLayoutConstraints(Math.max(0f, maxWidth),
                    env.get(Environment.WRITING_MODE), env.get(Environment.TEXT_DIRECTION),
                    TextAlign.START, 0, 32)
                    .withMaxLines(1)
                    .withOverflow(TextOverflow.ELLIPSIS);
            return textEngine.layout(TextParagraph.of(owner.label, style), limits);
        }

        @Override
        public float intrinsic(TreeRowButton c, IntrinsicKind kind, float crossExtent) {
            var theme = Theme.from(c.environment());
            boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
            if (!inline) return Math.max(32f, theme.height(ControlSize.S) + 4f);
            boolean emphasized = owner.active.peek() || owner.expanded.peek();
            var label = shapeLabel(c, emphasized ? 600f : 500f, Float.POSITIVE_INFINITY);
            var count = shapeCount(c);
            float pillW = Math.max(22f, count.extent().width() + 10f);
            return CATEGORY_START_PAD + CHEVRON_BOX + 6f + label.extent().width() + 8f + pillW + 8f;
        }

        @Override
        public LayoutMetrics measure(TreeRowButton c, LayoutContext cx, BoxConstraints limits) {
            var theme = Theme.from(c.environment());
            float height = Math.max(32f, theme.height(ControlSize.S) + 4f);
            var count = shapeCount(c);
            float pillW = Math.max(22f, count.extent().width() + 10f);
            float chrome = CATEGORY_START_PAD + CHEVRON_BOX + 6f + 8f + pillW + 8f;
            float maxLabel = Float.isFinite(limits.maxWidth())
                    ? Math.max(0f, limits.maxWidth() - chrome) : Float.POSITIVE_INFINITY;
            boolean emphasized = owner.active.peek() || owner.expanded.peek();
            float weight = emphasized ? 600f : 500f;
            countLayout = count;
            labelLayout = shapeLabel(c, weight, maxLabel);
            cachedWeight = weight;
            cachedMaxLabelWidth = maxLabel;
            cachedFonts = c.environment().get(TextWidget.FONTS);
            float naturalW = labelLayout.extent().width() + chrome;
            float width = Float.isFinite(limits.maxWidth()) ? Math.max(naturalW, limits.maxWidth()) : naturalW;
            Size constrained = limits.constrain(new Size(width, height));
            return LayoutMetrics.of(constrained.width(), constrained.height());
        }

        @Override
        public void paint(TreeRowButton c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var env = c.environment();
            var theme = Theme.from(env);
            var p = theme.palette();
            boolean active = owner.active.peek();
            boolean hasChild = owner.hasSelectedChild.peek();
            boolean expanded = owner.expanded.peek();
            boolean disabled = c.isDisabled();
            int mask = c.pseudoStateMask();
            boolean hover = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;
            boolean pressed = !disabled && (mask & PseudoState.PRESSED.mask()) != 0;
            boolean focused = !disabled && (mask & PseudoState.FOCUSED.mask()) != 0;
            boolean rtl = env.get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            @Nullable var tokens = GalleryComponents.m3Tokens(env);
            boolean fluent = GalleryComponents.isFluent2(theme);
            float radius = tokens != null ? Math.min(box.width(), box.height()) * 0.5f : fluent ? 4f : 8f;
            var pill = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), radius);
            boolean highContrast = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;

            // Background tonal highlight (never a solid primary CTA fill).
            if (tokens != null) {
                var colors = tokens.colors();
                if (active) {
                    Color bg = hasChild ? colors.surfaceContainerHigh() : colors.secondaryContainer();
                    canvas.fillRoundedRect(pill, Brush.solid(bg));
                    if (highContrast) {
                        canvas.strokeRoundedRect(pill, 1f, Brush.solid(colors.outline()));
                    }
                }
                if (!disabled) {
                    Color ink = active && !hasChild ? colors.onSecondaryContainer() : colors.onSurface();
                    float alpha = M3StateLayer.alpha(hover, focused, pressed && !ripple.isVisible(), false);
                    if (alpha > 0f) {
                        canvas.fillRoundedRect(pill, Brush.solid(M3StateLayer.overlayColor(ink, alpha)));
                    }
                    ripple.paint(canvas, box, pill, ink);
                }
            } else if (fluent) {
                if (active) {
                    canvas.fillRoundedRect(pill, Brush.solid(pressed ? p.surfaceActive() : p.surfaceHover()));
                    if (highContrast) {
                        canvas.strokeRoundedRect(pill, 1f, Brush.solid(p.accent()));
                    }
                    if (!hasChild) {
                        float barH = Math.min(16f, Math.max(6f, box.height() - 12f));
                        float barX = rtl ? box.maxX() - 6f : box.x() + 3f;
                        var bar = RoundedRect.of(barX, box.centerY() - barH * 0.5f, 3f, barH, 1.5f);
                        canvas.fillRoundedRect(bar, Brush.solid(p.accent()));
                    }
                } else if (pressed) {
                    canvas.fillRoundedRect(pill, Brush.solid(p.surfaceActive()));
                } else if (hover) {
                    canvas.fillRoundedRect(pill, Brush.solid(p.surfaceHover()));
                }
            } else {
                if (active) {
                    Color fill = hasChild ? withAlpha(p.selectionFill(), p.selectionFill().alpha() * 0.55f)
                            : p.selectionFill();
                    canvas.fillRoundedRect(pill, Brush.solid(fill));
                    if (highContrast) {
                        canvas.strokeRoundedRect(pill, 1f, Brush.solid(p.accent()));
                    }
                } else if (pressed) {
                    canvas.fillRoundedRect(pill, Brush.solid(p.surfaceActive()));
                } else if (hover) {
                    canvas.fillRoundedRect(pill, Brush.solid(p.surfaceHover()));
                }
            }

            // Shape count pill and label lazily if weight, fonts, or width changed.
            var currentFonts = env.get(TextWidget.FONTS);
            if (countLayout == null || cachedFonts != currentFonts) {
                countLayout = shapeCount(c);
            }
            float pillW = Math.max(22f, countLayout.extent().width() + 10f);
            float pillH = 18f;
            float chrome = CATEGORY_START_PAD + CHEVRON_BOX + 6f + 8f + pillW + 8f;
            float maxLabel = Math.max(0f, box.width() - chrome);
            float desiredWeight = active || expanded ? 600f : 500f;
            if (labelLayout == null || cachedWeight != desiredWeight
                    || Math.abs(cachedMaxLabelWidth - maxLabel) > 0.5f || cachedFonts != currentFonts) {
                labelLayout = shapeLabel(c, desiredWeight, maxLabel);
                cachedWeight = desiredWeight;
                cachedMaxLabelWidth = maxLabel;
                cachedFonts = currentFonts;
            }

            Color textColor = tokens != null && active && !hasChild && !disabled
                    ? tokens.colors().onSecondaryContainer()
                    : disabled ? p.textDisabled() : p.textPrimary();
            Color chevronColor = disabled ? p.textDisabled()
                    : active || expanded ? textColor : p.textSecondary();
            Color countBg = tokens != null ? tokens.colors().surfaceContainerHighest() : p.surfaceHover();
            Color countInk = disabled ? p.textDisabled() : p.textSecondary();

            float chevCenterX = rtl ? box.maxX() - GUIDE_RAIL_OFFSET : box.x() + GUIDE_RAIL_OFFSET;
            float chevCenterY = box.centerY();
            float progress = chevronDriver.value();
            double angleRad = rtl ? Math.PI - progress * (Math.PI * 0.5) : progress * (Math.PI * 0.5);

            var chevPath = Path.builder();
            chevPath.moveTo(-2.5f, -4f);
            chevPath.lineTo(2.0f, 0f);
            chevPath.lineTo(-2.5f, 4f);
            var chevStroke = Stroke.width(1.6f).capRound().joinRound();

            canvas.withTransform(Affine.translate(chevCenterX, chevCenterY).multiply(Affine.rotate((float) angleRad)),
                    xformed -> xformed.strokePath(chevPath.build(), chevStroke, Brush.solid(chevronColor)));

            float countX = rtl ? box.x() + 8f : box.maxX() - 8f - pillW;
            var countRect = RoundedRect.of(countX, box.centerY() - pillH * 0.5f, pillW, pillH, 9f);
            canvas.fillRoundedRect(countRect, Brush.solid(countBg));
            if (highContrast) {
                canvas.strokeRoundedRect(countRect, 1f, Brush.solid(p.border()));
            }
            canvas.drawGlyphRuns(countLayout.glyphRuns(),
                    countX + (pillW - countLayout.extent().width()) * 0.5f,
                    box.centerY() - countLayout.extent().height() * 0.5f,
                    Brush.solid(countInk));

            var shapedLabel = labelLayout;
            float labelX = rtl
                    ? box.maxX() - CATEGORY_START_PAD - CHEVRON_BOX - 6f - shapedLabel.extent().width()
                    : box.x() + CATEGORY_START_PAD + CHEVRON_BOX + 6f;
            float labelY = box.centerY() - shapedLabel.extent().height() * 0.5f;
            canvas.withClip(pill, clip -> clip.drawGlyphRuns(shapedLabel.glyphRuns(), labelX, labelY, Brush.solid(textColor)));

            if ((mask & PseudoState.FOCUS_VISIBLE.mask()) != 0 && !disabled) {
                var inset = box.inset(1f, 1f);
                canvas.strokeRoundedRect(RoundedRect.of(inset, CornerRadii.all(Math.max(0f, radius - 1f))),
                        2f, Brush.solid(p.focusRing()));
            }
        }
    }

    /// Theme-aware skin for Level 1 control rows with neutral unselected ink and inline-start active bar.
    @NotNullByDefault
    private static final class EntrySkin implements ControlSkin<TreeRowButton> {
        /// Row descriptor supplying label, optional category subtitle, and selected flag.
        private final EntryRow owner;
        /// Reusable text shaping engine.
        private final TextLayoutEngine textEngine = new TextLayoutEngine();
        /// Material 3 pointer-origin ripple state.
        private final M3Ripple ripple = new M3Ripple();
        /// Cached shaped entry title.
        private @Nullable TextLayoutResult labelLayout;
        /// Cached shaped search-mode category subtitle badge.
        private @Nullable TextLayoutResult subtitleLayout;
        /// Weight used to shape {@link #labelLayout}.
        private float cachedWeight = -1f;
        /// Max inline width used to shape {@link #labelLayout}.
        private float cachedMaxLabelWidth = -1f;
        /// Font chain used to shape cached text layouts.
        private @Nullable FontFallbackChain cachedFonts;

        /// Binds the skin to its entry descriptor.
        EntrySkin(EntryRow owner) {
            this.owner = owner;
        }

        @Override
        public void onPointer(TreeRowButton c, RoutedEventContext<PointerEvent> cx) {
            if (GalleryComponents.m3Tokens(c.environment()) != null && !c.isDisabled()) {
                ripple.handlePointer(c, cx);
            } else {
                ripple.detach();
            }
        }

        @Override
        public void uninstall(TreeRowButton c) {
            ripple.detach();
        }

        /// Shapes the optional search-mode category subtitle tag.
        private @Nullable TextLayoutResult shapeSubtitle(TreeRowButton c) {
            if (owner.categorySubtitle == null) return null;
            var env = c.environment();
            var chain = env.get(TextWidget.FONTS);
            var style = TextStyle.builder(chain, 10.5f)
                    .variations(List.of(VariationSetting.weight(500f))).build();
            var limits = new TextLayoutConstraints(100f,
                    env.get(Environment.WRITING_MODE), env.get(Environment.TEXT_DIRECTION),
                    TextAlign.START, 0, 16)
                    .withMaxLines(1)
                    .withOverflow(TextOverflow.ELLIPSIS);
            return textEngine.layout(TextParagraph.of(owner.categorySubtitle, style), limits);
        }

        /// Shapes the single-line entry label ellipsized to {@code maxWidth}.
        private TextLayoutResult shapeLabel(TreeRowButton c, float weight, float maxWidth) {
            var env = c.environment();
            var chain = env.get(TextWidget.FONTS);
            var style = TextStyle.builder(chain, 12.5f)
                    .variations(List.of(VariationSetting.weight(weight))).build();
            var limits = new TextLayoutConstraints(Math.max(0f, maxWidth),
                    env.get(Environment.WRITING_MODE), env.get(Environment.TEXT_DIRECTION),
                    TextAlign.START, 0, 32)
                    .withMaxLines(1)
                    .withOverflow(TextOverflow.ELLIPSIS);
            return textEngine.layout(TextParagraph.of(owner.label, style), limits);
        }

        @Override
        public float intrinsic(TreeRowButton c, IntrinsicKind kind, float crossExtent) {
            var env = c.environment();
            var theme = Theme.from(env);
            boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
            if (!inline) return Math.max(28f, theme.height(ControlSize.S));
            float startInset = GalleryComponents.m3Tokens(env) != null ? 14f : 10f;
            var label = shapeLabel(c, owner.selected.peek() ? 600f : 400f, Float.POSITIVE_INFINITY);
            @Nullable var sub = shapeSubtitle(c);
            float subReserve = sub == null ? 0f : 6f + sub.extent().width() + 10f;
            return startInset + label.extent().width() + subReserve + 8f;
        }

        @Override
        public LayoutMetrics measure(TreeRowButton c, LayoutContext cx, BoxConstraints limits) {
            var env = c.environment();
            var theme = Theme.from(env);
            float height = Math.max(28f, theme.height(ControlSize.S));
            float startInset = GalleryComponents.m3Tokens(env) != null ? 14f : 10f;
            @Nullable var sub = shapeSubtitle(c);
            float subReserve = sub == null ? 0f : 6f + sub.extent().width() + 10f;
            float chrome = startInset + subReserve + 8f;
            float maxLabel = Float.isFinite(limits.maxWidth())
                    ? Math.max(0f, limits.maxWidth() - chrome) : Float.POSITIVE_INFINITY;
            float weight = owner.selected.peek() ? 600f : 400f;
            subtitleLayout = sub;
            labelLayout = shapeLabel(c, weight, maxLabel);
            cachedWeight = weight;
            cachedMaxLabelWidth = maxLabel;
            cachedFonts = c.environment().get(TextWidget.FONTS);
            float naturalW = labelLayout.extent().width() + chrome;
            float width = Float.isFinite(limits.maxWidth()) ? Math.max(naturalW, limits.maxWidth()) : naturalW;
            Size constrained = limits.constrain(new Size(width, height));
            return LayoutMetrics.of(constrained.width(), constrained.height());
        }

        @Override
        public void paint(TreeRowButton c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var env = c.environment();
            var theme = Theme.from(env);
            var p = theme.palette();
            boolean selected = owner.selected.peek();
            boolean disabled = c.isDisabled();
            int mask = c.pseudoStateMask();
            boolean hover = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;
            boolean pressed = !disabled && (mask & PseudoState.PRESSED.mask()) != 0;
            boolean focused = !disabled && (mask & PseudoState.FOCUSED.mask()) != 0;
            boolean rtl = env.get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            @Nullable var tokens = GalleryComponents.m3Tokens(env);
            boolean fluent = GalleryComponents.isFluent2(theme);
            float radius = tokens != null ? Math.min(box.width(), box.height()) * 0.5f : fluent ? 4f : 6f;
            var pill = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), radius);
            boolean highContrast = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;

            if (tokens != null) {
                var colors = tokens.colors();
                if (selected) {
                    canvas.fillRoundedRect(pill, Brush.solid(colors.secondaryContainer()));
                    if (highContrast) {
                        canvas.strokeRoundedRect(pill, 1f, Brush.solid(colors.outline()));
                    }
                }
                if (!disabled) {
                    Color ink = selected ? colors.onSecondaryContainer() : colors.onSurface();
                    float alpha = M3StateLayer.alpha(hover, focused, pressed && !ripple.isVisible(), false);
                    if (alpha > 0f) {
                        canvas.fillRoundedRect(pill, Brush.solid(M3StateLayer.overlayColor(ink, alpha)));
                    }
                    ripple.paint(canvas, box, pill, ink);
                }
            } else if (fluent) {
                if (selected) {
                    canvas.fillRoundedRect(pill, Brush.solid(pressed ? p.surfaceActive() : p.surfaceHover()));
                    if (highContrast) {
                        canvas.strokeRoundedRect(pill, 1f, Brush.solid(p.accent()));
                    }
                } else if (pressed) {
                    canvas.fillRoundedRect(pill, Brush.solid(p.surfaceActive()));
                } else if (hover) {
                    canvas.fillRoundedRect(pill, Brush.solid(p.surfaceHover()));
                }
            } else {
                if (selected) {
                    canvas.fillRoundedRect(pill, Brush.solid(p.selectionFill()));
                    if (highContrast) {
                        canvas.strokeRoundedRect(pill, 1f, Brush.solid(p.accent()));
                    }
                } else if (pressed) {
                    canvas.fillRoundedRect(pill, Brush.solid(p.surfaceActive()));
                } else if (hover) {
                    canvas.fillRoundedRect(pill, Brush.solid(p.surfaceHover()));
                }
            }

            if (selected && !disabled) {
                if (fluent) {
                    float barH = Math.min(16f, Math.max(6f, box.height() - 12f));
                    float barX = rtl ? box.maxX() - 6f : box.x() + 3f;
                    var bar = RoundedRect.of(barX, box.centerY() - barH * 0.5f, 3f, barH, 1.5f);
                    canvas.fillRoundedRect(bar, Brush.solid(p.accent()));
                } else if (tokens == null) {
                    float barH = Math.max(8f, box.height() - 10f);
                    float barX = rtl ? box.maxX() - 2.5f : box.x();
                    var bar = RoundedRect.of(barX, box.centerY() - barH * 0.5f, 2.5f, barH, 1.25f);
                    canvas.fillRoundedRect(bar, Brush.solid(p.accent()));
                }
            }

            var currentFonts = env.get(TextWidget.FONTS);
            if (owner.categorySubtitle != null && (subtitleLayout == null || cachedFonts != currentFonts)) {
                subtitleLayout = shapeSubtitle(c);
            }
            @Nullable var sub = subtitleLayout;
            float startInset = tokens != null ? 14f : 10f;
            float subReserve = sub == null ? 0f : 6f + sub.extent().width() + 10f;
            float chrome = startInset + subReserve + 8f;
            float maxLabel = Math.max(0f, box.width() - chrome);
            float desiredWeight = selected ? 600f : 400f;
            if (labelLayout == null || cachedWeight != desiredWeight
                    || Math.abs(cachedMaxLabelWidth - maxLabel) > 0.5f || cachedFonts != currentFonts) {
                labelLayout = shapeLabel(c, desiredWeight, maxLabel);
                cachedWeight = desiredWeight;
                cachedMaxLabelWidth = maxLabel;
                cachedFonts = currentFonts;
            }

            Color textColor = disabled ? p.textDisabled()
                    : selected && tokens != null ? tokens.colors().onSecondaryContainer()
                    : selected || hover ? p.textPrimary() : p.textSecondary();

            if (sub != null) {
                float pillW = sub.extent().width() + 10f;
                float pillH = 16f;
                float subX = rtl ? box.x() + 8f : box.maxX() - 8f - pillW;
                var subRect = RoundedRect.of(subX, box.centerY() - pillH * 0.5f, pillW, pillH, 8f);
                Color subBg = tokens != null ? tokens.colors().surfaceContainerHighest() : p.surfaceHover();
                canvas.fillRoundedRect(subRect, Brush.solid(subBg));
                canvas.drawGlyphRuns(sub.glyphRuns(),
                        subX + 5f,
                        box.centerY() - sub.extent().height() * 0.5f,
                        Brush.solid(disabled ? p.textDisabled() : p.textSecondary()));
            }

            var shapedLabel = labelLayout;
            float labelX = rtl
                    ? box.maxX() - startInset - shapedLabel.extent().width()
                    : box.x() + startInset;
            float labelY = box.centerY() - shapedLabel.extent().height() * 0.5f;
            canvas.withClip(pill, clip -> clip.drawGlyphRuns(shapedLabel.glyphRuns(), labelX, labelY, Brush.solid(textColor)));

            if ((mask & PseudoState.FOCUS_VISIBLE.mask()) != 0 && !disabled) {
                var inset = box.inset(1f, 1f);
                canvas.strokeRoundedRect(RoundedRect.of(inset, CornerRadii.all(Math.max(0f, radius - 1f))),
                        2f, Brush.solid(p.focusRing()));
            }
        }
    }

    /// Returns a copy of {@code color} with its alpha channel replaced by {@code alpha}.
    private static Color withAlpha(Color color, float alpha) {
        return Color.of(color.space(), color.c0(), color.c1(), color.c2(), Math.clamp(alpha, 0f, 1f));
    }
}
