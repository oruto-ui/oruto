package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.AnchoredOverlayLayout;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 Search View supporting Docked (`28dp` elevated card) and Full-Screen modal search
/// with IME-safe input, virtualized suggestions, active-descendant keyboard navigation, and Escape dismissal.
@NotNullByDefault
public final class M3SearchViewWidget<T> extends ContainerWidget {
    /// Presentation mode.
    @NotNullByDefault
    public enum Mode {
        /// Floating `28dp` rounded card anchored over the search bar.
        DOCKED,
        /// Full-viewport modal search screen.
        FULL_SCREEN,
        /// Switches to `FULL_SCREEN` at {@link WindowSizeClass#COMPACT}, otherwise `DOCKED`.
        AUTO
    }

    /// Authoritative active/open state signal.
    private final ReadableBooleanSignal active;
    /// Open state change listener.
    private final Consumer<Boolean> onActiveChange;
    /// Controlled query text signal.
    private final ReadableSignal<String> query;
    /// Query text change handler.
    private final Consumer<String> onQueryChange;
    /// Resting anchor bar rendered when inactive (and positioned under docked overlay).
    private final Widget anchorBar;
    /// Presentation mode (`AUTO` default).
    private Mode mode = Mode.AUTO;
    /// Placeholder text inside the active query input.
    private String placeholder = "Search";
    /// Reactive suggestion rows.
    private ReadableSignal<List<M3SearchSuggestion<T>>> suggestions = Signal.of(List.of());
    /// Callback invoked when committing a suggestion.
    private Consumer<T> onSelect = _ -> {};
    /// Optional empty-state widget shown when suggestions are empty.
    private @Nullable Widget emptyState;
    /// Optional trailing slot in the search header.
    private @Nullable Widget trailing;
    /// Optional raw query submission handler.
    private @Nullable Consumer<String> onSubmit;
    /// Preferred docked card width in dp (capped to `720dp`).
    private float dockedWidth = 480f;
    /// Maximum docked card height in dp.
    private float dockedMaxHeight = 420f;
    /// Highlighted suggestion index (`-1` = none).
    private final IntSignal highlightedIndex = Signal.ofInt(-1);
    /// Active overlay node.
    private final ShowWidget overlay;
    /// Live query editor while mounted inside the open view.
    private @Nullable TextInput editor;
    /// Last measured viewport width used for `AUTO` resolution.
    private float lastViewportWidth = 1024f;

    /// Constructs a search view bound to {@code active}, {@code query}, and {@code anchorBar}.
    public M3SearchViewWidget(ReadableBooleanSignal active, Consumer<Boolean> onActiveChange,
                              ReadableSignal<String> query, Consumer<String> onQueryChange,
                              Widget anchorBar) {
        this.active = Objects.requireNonNull(active, "active");
        this.onActiveChange = Objects.requireNonNull(onActiveChange, "onActiveChange");
        this.query = Objects.requireNonNull(query, "query");
        this.onQueryChange = Objects.requireNonNull(onQueryChange, "onQueryChange");
        this.anchorBar = Objects.requireNonNull(anchorBar, "anchorBar");
        this.overlay = ShowWidget.when(active, this::buildOverlay);
        children(anchorBar, overlay);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    /// Sets the presentation mode.
    public M3SearchViewWidget<T> mode(Mode value) {
        checkMutation();
        mode = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets placeholder text inside the search view input.
    public M3SearchViewWidget<T> placeholder(String value) {
        checkMutation();
        placeholder = Objects.requireNonNull(value, "value");
        return this;
    }

    /// Binds reactive suggestions and their selection handler.
    public M3SearchViewWidget<T> suggestions(ReadableSignal<List<M3SearchSuggestion<T>>> signal,
                                             Consumer<T> onSelect) {
        checkMutation();
        this.suggestions = Objects.requireNonNull(signal, "signal");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        return this;
    }

    /// Sets an optional widget displayed when the suggestion list is empty.
    public M3SearchViewWidget<T> emptyState(@Nullable Widget widget) {
        checkMutation();
        emptyState = widget;
        return this;
    }

    /// Sets an optional trailing header widget.
    public M3SearchViewWidget<T> trailing(@Nullable Widget widget) {
        checkMutation();
        trailing = widget;
        return this;
    }

    /// Sets an optional raw query submit callback.
    public M3SearchViewWidget<T> onSubmit(@Nullable Consumer<String> handler) {
        checkMutation();
        onSubmit = handler;
        return this;
    }

    /// Sets preferred docked width in dp (capped to `720dp`).
    public M3SearchViewWidget<T> dockedWidth(float dp) {
        checkMutation();
        dockedWidth = Math.clamp(dp, 240f, 720f);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets maximum docked height in dp.
    public M3SearchViewWidget<T> dockedMaxHeight(float dp) {
        checkMutation();
        dockedMaxHeight = Math.max(160f, dp);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Reports whether the search view overlay is currently open.
    public boolean isActive() {
        return active.peek();
    }

    /// Returns the currently highlighted suggestion index (`-1` if none).
    public int highlightedIndex() {
        return highlightedIndex.peek();
    }

    /// Returns the active editor input when open.
    public @Nullable TextInput activeInput() {
        return editor;
    }

    /// Restores prior focus when the search view dismisses.
    private final org.glavo.oruto.widgets.OverlayFocusRestorer focusRestorer =
            new org.glavo.oruto.widgets.OverlayFocusRestorer();
    /// Active LIFO Back handler registration while active.
    private @Nullable Runnable backUnsubscribe;

    /// Dismisses the search view and restores prior focus (falling back to {@code anchorBar}).
    public void dismiss() {
        if (!isActive()) return;
        highlightedIndex.set(-1);
        onActiveChange.accept(false);
        if (isMounted()) {
            if (focusRestorer.hasSavedFocus()) {
                focusRestorer.restoreAfterCommit(this, () -> !isActive());
            } else if (anchorBar.isMounted()) {
                runtime().scheduleAfterCommit(() -> {
                    if (anchorBar.isMounted()) {
                        focusManager().requestFocus(new FocusTarget(anchorBar), FocusOrigin.KEYBOARD);
                    }
                });
            }
        }
    }

    /// Resolves whether the current view should render full-screen.
    private boolean isFullScreen() {
        return mode == Mode.FULL_SCREEN
                || (mode == Mode.AUTO && WindowSizeClass.forWidth(lastViewportWidth) == WindowSizeClass.COMPACT);
    }

    @Override
    public void onOutsidePress() {
        if (isActive() && !isFullScreen()) dismiss();
    }

    @Override
    public boolean isOverlay() {
        return isActive();
    }

    @Override
    public int overlayPriority() {
        return 3;
    }

    /// Clears the highlighted suggestion when the query changes and manages focus/Back while active.
    @Override protected void onMount() {
        super.onMount();
        postWatch(query, (_, _) -> highlightedIndex.set(-1));
        mountScope().effect(() -> {
            if (active.get()) {
                if (!focusRestorer.hasSavedFocus()) focusRestorer.capture(this);
                registerBack();
            } else {
                unregisterBack();
            }
        });
    }

    /// Releases Back handler and focus snapshot on unmount.
    @Override protected void onUnmount() {
        unregisterBack();
        focusRestorer.clear();
        super.onUnmount();
    }

    /// Registers a LIFO Back handler with the enclosing window host session.
    private void registerBack() {
        if (backUnsubscribe != null || !isMounted()) return;
        @Nullable var session = environment().get(org.glavo.oruto.core.host.WindowHostSession.CURRENT);
        if (session != null) {
            backUnsubscribe = session.pushBackHandler(() -> {
                if (!isActive()) return false;
                dismiss();
                return true;
            });
        }
    }

    /// Unregisters the active Back handler, if any.
    private void unregisterBack() {
        if (backUnsubscribe != null) {
            backUnsubscribe.run();
            backUnsubscribe = null;
        }
    }

    /// Builds the active search view overlay (docked card or full-screen modal).
    private Widget buildOverlay() {
        boolean full = isFullScreen();
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        var backBtn = IconButtonWidget.of(
                rtl ? StandardIcon.CHEVRON_RIGHT : StandardIcon.CHEVRON_LEFT,
                "Back", this::dismiss).controlStyle(ControlStyle.QUIET).size(ControlSize.S);
        var input = TextInput.controlled(query, onQueryChange)
                .chromeless(true)
                .placeholder(placeholder);
        input.semanticName(placeholder);
        input.use(WidgetDirectives.autoFocus(FocusOrigin.KEYBOARD, false));
        input.style(s -> s
                .bind(StyleKey.FONT_SIZE, () -> Material3Tokens.from(environment()).typography().bodyLarge().fontSize())
                .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment()).colors().onSurface()));
        input.onKey(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() != KeyAction.DOWN || input.hasPreedit()) return;
            var key = cx.event().physicalKey();
            var list = suggestions.peek();
            if (key == PhysicalKey.DOWN && !list.isEmpty()) {
                cx.preventDefault();
                cx.stopPropagation();
                highlightedIndex.set(Math.floorMod(highlightedIndex.peek() + 1, list.size()));
            } else if (key == PhysicalKey.UP && !list.isEmpty()) {
                cx.preventDefault();
                cx.stopPropagation();
                int cur = highlightedIndex.peek();
                highlightedIndex.set(cur <= 0 ? list.size() - 1 : cur - 1);
            } else if (key == PhysicalKey.ENTER) {
                cx.preventDefault();
                cx.stopPropagation();
                int idx = highlightedIndex.peek();
                if (idx >= 0 && idx < list.size()) {
                    var picked = list.get(idx).value();
                    onSelect.accept(picked);
                    dismiss();
                } else if (onSubmit != null) {
                    onSubmit.accept(query.peek());
                }
            } else if (key == PhysicalKey.ESCAPE) {
                cx.preventDefault();
                cx.stopPropagation();
                if (!query.peek().isEmpty()) {
                    onQueryChange.accept("");
                } else {
                    dismiss();
                }
            }
        });
        this.editor = input;

        var clearBtn = IconButtonWidget.of(StandardIcon.CLOSE, "Clear", () -> onQueryChange.accept(""))
                .controlStyle(ControlStyle.QUIET).size(ControlSize.S);
        clearBtn.focusable(false);

        var headerItems = new java.util.ArrayList<Widget>(4);
        headerItems.add(backBtn);
        headerItems.add(FlexLayoutData.grow(1f).applyTo(input));
        headerItems.add(ShowWidget.when(() -> !query.get().isEmpty(), () -> clearBtn));
        if (trailing != null) headerItems.add(trailing);

        var headerRow = FlexWidget.create(FlexDirection.INLINE)
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(headerItems.toArray(Widget[]::new));
        float headerBlockPad = full ? 16f : 8f;
        var headerBox = BoxWidget.create().child(headerRow)
                .style(s -> s.paddingInline(12f).paddingBlock(headerBlockPad));

        var divider = new HairlineRule();
        var listWidget = VirtualListWidget.of(suggestions, M3SearchSuggestion::value,
                (itemSignal, indexSignal) -> buildSuggestionRow(itemSignal, indexSignal), 56f);
        Widget body;
        if (emptyState == null) {
            body = listWidget;
        } else {
            var emptyNode = emptyState;
            var stack = new org.glavo.oruto.core.widgets.StackWidget();
            stack.children(
                    ShowWidget.when(() -> !suggestions.get().isEmpty(), () -> listWidget),
                    ShowWidget.when(() -> suggestions.get().isEmpty(), () -> emptyNode));
            body = stack;
        }
        var column = ColumnWidget.create()
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(headerBox, divider, FlexLayoutData.grow(1f).applyTo(body));

        var surface = new ViewSurface(column, full);
        surface.onKey(EventPhase.BUBBLING, cx -> {
            if (cx.event().action() == KeyAction.DOWN && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
                cx.preventDefault();
                cx.stopPropagation();
                dismiss();
            }
        });
        var transition = PresenceTransition.fade()
                .combinedWith(PresenceTransition.scale(0.96f))
                .withTransition(new TweenTransition(180_000_000L, Material3MotionScheme.EASING_EMPHASIZED_DECELERATE));
        surface.transition(transition, transition);
        if (full) {
            surface.focusScope(new FocusScopeConfig(true, 0));
            surface.hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
        }
        return surface;
    }

    /// Builds one reactive suggestion row highlighting the keyboard-selected index.
    private Widget buildSuggestionRow(ReadableSignal<M3SearchSuggestion<T>> itemSignal,
                                      org.glavo.oruto.base.reactive.ReadableIntSignal indexSignal) {
        var row = new BoxWidget();
        var item = itemSignal.peek();
        var leadSlot = ShowWidget.when(() -> itemSignal.get().leadingIcon() != null, () -> {
            var glyph = new SuggestionGlyph(() -> itemSignal.get().leadingIcon());
            return glyph;
        });
        var title = TextWidget.bind(() -> itemSignal.get().headline()).maxLines(1);
        M3Typography.apply(title, t -> t.bodyLarge());
        title.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(environment()).colors().onSurface()));
        var supportSlot = ShowWidget.when(() -> {
            var sup = itemSignal.get().supportingText();
            return sup != null && !sup.isEmpty();
        }, () -> {
            var sup = TextWidget.bind(() -> Objects.requireNonNullElse(itemSignal.get().supportingText(), "")).maxLines(1);
            M3Typography.apply(sup, t -> t.bodyMedium());
            sup.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
            return sup;
        });
        var textCol = ColumnWidget.create()
                .gap(2f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(title, supportSlot);
        var trailSlot = ShowWidget.when(() -> {
            var tr = itemSignal.get().trailingText();
            return tr != null && !tr.isEmpty();
        }, () -> {
            var tr = TextWidget.bind(() -> Objects.requireNonNullElse(itemSignal.get().trailingText(), "")).maxLines(1);
            M3Typography.apply(tr, t -> t.labelMedium());
            tr.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
            return tr;
        });
        var inner = FlexWidget.create(FlexDirection.INLINE)
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(leadSlot, FlexLayoutData.grow(1f).applyTo(textCol), trailSlot);
        row.child(inner);
        row.style(s -> s.paddingInline(16f).paddingBlock(12f)
                .bind(StyleKey.BACKGROUND, () -> {
                    boolean hi = highlightedIndex.get() == indexSignal.get();
                    var colors = Material3Tokens.from(environment()).colors();
                    return Brush.solid(hi ? colors.secondaryContainer() : org.glavo.oruto.base.color.Color.TRANSPARENT);
                }));
        row.semanticName(item.headline());
        row.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                cx.preventDefault();
                cx.stopPropagation();
                onSelect.accept(itemSignal.peek().value());
                dismiss();
            }
        });
        return row;
    }

    /// Lightweight vector icon slot rendered inside a search suggestion row.
    @NotNullByDefault
    private static final class SuggestionGlyph extends Widget implements org.glavo.oruto.core.scene.OverlayPainter {
        /// Reactive icon supplier.
        private final java.util.function.Supplier<@Nullable StandardIcon> icon;

        SuggestionGlyph(java.util.function.Supplier<@Nullable StandardIcon> icon) {
            this.icon = icon;
            focusable(false);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(24f, 24f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            var std = icon.get();
            if (std != null && !bounds.isEmpty()) {
                var ink = Material3Tokens.from(environment()).colors().onSurfaceVariant();
                VectorIcons.paint(canvas, std, bounds.inset(2f, 2f), ink, 1.8f);
            }
        }
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var anchorMetrics = cx.layout(anchorBar, limits, false);
        cx.place(anchorBar, 0f, 0f);
        var snapshot = runtime().lastHitTestSnapshot();
        var viewport = snapshot == null ? new Size(1024f, 768f) : snapshot.viewportSize();
        lastViewportWidth = viewport.width();
        var ac = AnchoredOverlayLayout.resolveAnchorAndClip(this, snapshot, anchorMetrics.width(), anchorMetrics.height());
        if (isFullScreen()) {
            cx.layout(overlay, BoxConstraints.tightFor(viewport.width(), viewport.height()), false);
            cx.place(overlay, -ac.anchor().x(), -ac.anchor().y());
        } else {
            float w = Math.min(Math.max(anchorMetrics.width(), Math.min(dockedWidth, 720f)),
                    Math.max(240f, viewport.width() - 16f));
            float h = Math.min(dockedMaxHeight, Math.max(160f, viewport.height() - ac.anchor().y() - 16f));
            var m = cx.layout(overlay, BoxConstraints.loose(new Size(w, h)), false);
            float relX = Math.clamp(ac.anchor().x(), 8f, Math.max(8f, viewport.width() - m.width() - 8f)) - ac.anchor().x();
            float relY = Math.clamp(ac.anchor().y(), 8f, Math.max(8f, viewport.height() - m.height() - 8f)) - ac.anchor().y();
            cx.place(overlay, relX, relY);
        }
        return anchorMetrics;
    }

    /// `1dp` horizontal rule colored with `colors().outline()`.
    @NotNullByDefault
    private static final class HairlineRule extends Widget implements org.glavo.oruto.core.scene.OverlayPainter {
        HairlineRule() {
            focusable(false);
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 0f;
            var size = limits.constrain(new Size(w, 1f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (!bounds.isEmpty()) {
                canvas.fillRect(bounds, Brush.solid(Material3Tokens.from(environment()).colors().outline()));
            }
        }
    }

    /// Elevated `surfaceContainerHigh` search view container (`28dp` docked, `0dp` full-screen).
    @NotNullByDefault
    private static final class ViewSurface extends ContainerWidget implements UnderlayPainter {
        /// Whether full-screen modal mode is active.
        private final boolean fullScreen;

        ViewSurface(Widget content, boolean fullScreen) {
            this.fullScreen = fullScreen;
            children(content);
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            float r = fullScreen ? 0f : tokens.shapes().extraLarge();
            var shape = RoundedRect.of(bounds, CornerRadii.all(r));
            if (!fullScreen) {
                Material3Elevation.drawElevation(canvas, shape, tokens.colors(), Material3Elevation.LEVEL_3, 1f);
            }
            canvas.fillRoundedRect(shape, Brush.solid(tokens.colors().surfaceContainerHigh()));
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var m = cx.layout(children().getFirst(), limits, false);
            cx.place(children().getFirst(), 0f, 0f);
            return m;
        }
    }
}
