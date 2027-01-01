package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.TabNavigationMode;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Page navigation bar backed by {@link PaginationModel#computeSlots(int, int, int, int)},
/// supporting controlled and uncontrolled 1-based paging, optional First/Last jump buttons,
/// compact narrow-viewport mode, optional page-size {@link ComboBoxWidget},
/// {@link TabNavigationMode#ONCE} roving arrow navigation, RTL arrow mirroring, and
/// theme-adaptive styling across Spectrum 2, Material 3, and Fluent 2.
@NotNullByDefault
public final class PaginationWidget extends ContainerWidget {
    /// Fixed total page count when not driven by {@link #totalPagesSignal}.
    private int fixedTotalPages;
    /// Optional reactive total page count signal.
    private final @Nullable ReadableIntSignal totalPagesSignal;
    /// Owned 1-based page signal in uncontrolled mode.
    private final @Nullable IntSignal localPage;
    /// Authoritative 1-based current page signal (local or external).
    private final ReadableIntSignal currentPage;
    /// External page change callback.
    private IntConsumer onPageChange;
    /// Sibling page count shown around the active page.
    private int siblingCount = 1;
    /// Pinned boundary page count shown at both ends.
    private int boundaryCount = 1;
    /// Whether First and Last buttons are shown.
    private boolean showFirstLast;
    /// Whether compact {@code < 5 / 20 >} formatting is active.
    private boolean compact;
    /// Optional page-size dropdown choices.
    private @Nullable @Unmodifiable List<Integer> pageSizeOptions;
    /// Optional reactive page-size signal.
    private @Nullable ReadableIntSignal pageSizeSignal;
    /// Optional page-size change listener.
    private @Nullable IntConsumer onPageSizeChange;
    /// Control density size tier.
    private ControlSize size = ControlSize.S;
    /// Cached root row widget.
    private @Nullable Widget contentRoot;
    /// Ordered focusable page/nav buttons for arrow navigation.
    private final List<Widget> navButtons = new ArrayList<>();
    /// Last rendered state tuple preventing redundant rebuilds.
    private int renderedPage = -1;
    private int renderedTotal = -1;
    private boolean renderedRtl;
    private boolean syncedAfterMount;

    /// Constructs a pagination widget.
    private PaginationWidget(int fixedTotalPages, @Nullable ReadableIntSignal totalPagesSignal,
                             @Nullable IntSignal localPage, ReadableIntSignal currentPage,
                             IntConsumer onPageChange) {
        this.fixedTotalPages = Math.max(1, fixedTotalPages);
        this.totalPagesSignal = totalPagesSignal;
        this.localPage = localPage;
        this.currentPage = Objects.requireNonNull(currentPage, "currentPage");
        this.onPageChange = Objects.requireNonNull(onPageChange, "onPageChange");
        semanticRole(SemanticRole.REGION);
        semanticName("Pagination");
        focusScope(FocusScopeConfig.DEFAULT
                .withTabNavigation(TabNavigationMode.ONCE)
                .withRememberLastFocus(true));
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        onKey(EventPhase.BUBBLING, this::handleArrowNavigation);
        rebuild();
    }

    /// Creates an uncontrolled pagination bar with fixed {@code totalPages}.
    public static PaginationWidget of(int totalPages, int initialPage) {
        int clampedTotal = Math.max(1, totalPages);
        var local = Signal.ofInt(Math.clamp(initialPage, 1, clampedTotal));
        return new PaginationWidget(clampedTotal, null, local, local, _ -> {});
    }

    /// Creates a controlled pagination bar with fixed {@code totalPages}.
    public static PaginationWidget of(int totalPages, ReadableIntSignal currentPage, IntConsumer onPageChange) {
        return new PaginationWidget(totalPages, null, null, currentPage, onPageChange);
    }

    /// Creates a controlled pagination bar with reactive {@code totalPages}.
    public static PaginationWidget of(ReadableIntSignal totalPages, ReadableIntSignal currentPage,
                                      IntConsumer onPageChange) {
        return new PaginationWidget(1, Objects.requireNonNull(totalPages, "totalPages"),
                null, currentPage, onPageChange);
    }

    /// Updates fixed total page count (ignored if backed by a reactive signal).
    public PaginationWidget totalPages(int value) {
        checkMutation();
        fixedTotalPages = Math.max(1, value);
        rebuild();
        return this;
    }

    /// Sets sibling page count immediately around the active page.
    public PaginationWidget siblingCount(int value) {
        checkMutation();
        int clamped = Math.max(0, value);
        if (siblingCount != clamped) {
            siblingCount = clamped;
            rebuild();
        }
        return this;
    }

    /// Sets boundary page count pinned at start and end.
    public PaginationWidget boundaryCount(int value) {
        checkMutation();
        int clamped = Math.max(0, value);
        if (boundaryCount != clamped) {
            boundaryCount = clamped;
            rebuild();
        }
        return this;
    }

    /// Shows or hides First and Last jump buttons.
    public PaginationWidget showFirstLast(boolean value) {
        checkMutation();
        if (showFirstLast != value) {
            showFirstLast = value;
            rebuild();
        }
        return this;
    }

    /// Toggles compact {@code < 5 / 20 >} display.
    public PaginationWidget compact(boolean value) {
        checkMutation();
        if (compact != value) {
            compact = value;
            rebuild();
        }
        return this;
    }

    /// Configures an optional trailing page-size selector.
    public PaginationWidget pageSizeOptions(@Nullable List<Integer> options,
                                            @Nullable ReadableIntSignal currentSize,
                                            @Nullable IntConsumer onSizeChange) {
        checkMutation();
        this.pageSizeOptions = options == null || options.isEmpty() ? null : List.copyOf(options);
        this.pageSizeSignal = currentSize;
        this.onPageSizeChange = onSizeChange;
        rebuild();
        return this;
    }

    /// Replaces the page change listener.
    public PaginationWidget onPageChange(IntConsumer listener) {
        checkMutation();
        this.onPageChange = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Sets button size tier.
    public PaginationWidget size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value, "value");
        rebuild();
        return this;
    }

    /// Returns the clamped total page count (`>= 1`).
    public int totalPages() {
        return Math.max(1, totalPagesSignal != null ? totalPagesSignal.peek() : fixedTotalPages);
    }

    /// Returns the clamped 1-based current page.
    public int currentPage() {
        return Math.clamp(currentPage.peek(), 1, totalPages());
    }

    /// Navigates to {@code page}, clamped to {@code [1, totalPages()]}.
    public void goToPage(int page) {
        if (SkinDrawing.isEffectivelyDisabled(this)) return;
        int target = Math.clamp(page, 1, totalPages());
        if (target == currentPage()) return;
        if (localPage != null) localPage.set(target);
        onPageChange.accept(target);
    }

    /// Observes reactive page and total count signals and rebuilds cleanly after commit.
    @Override
    protected void onMount() {
        super.onMount();
        mountScope().effect(() -> {
            int p = currentPage.get();
            int t = totalPagesSignal != null ? totalPagesSignal.get() : fixedTotalPages;
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            int cp = Math.clamp(p, 1, Math.max(1, t));
            if (!syncedAfterMount) {
                syncedAfterMount = true;
                if (cp == renderedPage && Math.max(1, t) == renderedTotal && rtl == renderedRtl) return;
            }
            if (cp != renderedPage || Math.max(1, t) != renderedTotal || rtl != renderedRtl) {
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive()) rebuild();
                });
            }
        });
    }

    /// Resets mount synchronization flag on unmount.
    @Override
    protected void onUnmount() {
        syncedAfterMount = false;
    }

    /// Rebuilds the navigation bar items for current page, total pages, and RTL direction.
    private void rebuild() {
        navButtons.clear();
        int total = totalPages();
        int current = currentPage();
        boolean rtl = isMounted() && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        renderedPage = current;
        renderedTotal = total;
        renderedRtl = rtl;

        var row = FlexWidget.create(FlexDirection.INLINE)
                .gap(4f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        var items = new ArrayList<Widget>();

        if (showFirstLast) {
            var first = ActionButtonWidget.of(rtl ? "»" : "«", () -> goToPage(1))
                    .controlStyle(ControlStyle.QUIET)
                    .size(size)
                    .disabled(current <= 1);
            first.semanticName("First page");
            items.add(first);
            navButtons.add(first);
        }

        var prev = IconButtonWidget.of(rtl ? StandardIcon.CHEVRON_RIGHT : StandardIcon.CHEVRON_LEFT,
                        "Previous page", () -> goToPage(current - 1))
                .controlStyle(ControlStyle.QUIET)
                .size(size)
                .disabled(current <= 1);
        items.add(prev);
        navButtons.add(prev);

        if (compact) {
            var label = TextWidget.of(current + " / " + total).maxLines(1);
            label.style(s -> s.fontSize(13f).fontWeight(500f).paddingInline(8f)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(label.environment()).palette().textPrimary()));
            items.add(label);
        } else {
            var slots = PaginationModel.computeSlots(total, current, siblingCount, boundaryCount);
            for (var slot : slots) {
                if (slot instanceof PaginationModel.PageNumber pn) {
                    boolean active = pn.page() == current;
                    var btn = ActionButtonWidget.of(Integer.toString(pn.page()), () -> goToPage(pn.page()))
                            .controlStyle(active ? ControlStyle.FILL : ControlStyle.QUIET)
                            .variant(active ? ControlVariant.ACCENT : ControlVariant.PRIMARY)
                            .size(size);
                    btn.semanticName("Page " + pn.page());
                    btn.semanticFlagsSupplier(() -> pn.page() == currentPage() ? SemanticFlag.SELECTED.mask() : 0);
                    items.add(btn);
                    navButtons.add(btn);
                } else {
                    var dots = TextWidget.of("…").maxLines(1);
                    dots.style(s -> s.fontSize(13f).paddingInline(4f)
                            .bind(StyleKey.FOREGROUND, () -> Theme.from(dots.environment()).palette().textSecondary()));
                    items.add(dots);
                }
            }
        }

        var next = IconButtonWidget.of(rtl ? StandardIcon.CHEVRON_LEFT : StandardIcon.CHEVRON_RIGHT,
                        "Next page", () -> goToPage(current + 1))
                .controlStyle(ControlStyle.QUIET)
                .size(size)
                .disabled(current >= total);
        items.add(next);
        navButtons.add(next);

        if (showFirstLast) {
            var last = ActionButtonWidget.of(rtl ? "«" : "»", () -> goToPage(total))
                    .controlStyle(ControlStyle.QUIET)
                    .size(size)
                    .disabled(current >= total);
            last.semanticName("Last page");
            items.add(last);
            navButtons.add(last);
        }

        if (pageSizeOptions != null && !pageSizeOptions.isEmpty()) {
            var spacer = BoxWidget.create().width(8f);
            items.add(spacer);
            int initialSize = pageSizeSignal != null ? pageSizeSignal.peek() : pageSizeOptions.getFirst();
            ComboBoxWidget<Integer> combo;
            if (pageSizeSignal != null && onPageSizeChange != null) {
                var boxSignal = Signal.computed(() -> pageSizeSignal.get());
                var callback = onPageSizeChange;
                combo = ComboBoxWidget.controlled(pageSizeOptions, n -> n + " / page", boxSignal,
                        n -> callback.accept(n));
            } else {
                var callback = onPageSizeChange;
                combo = ComboBoxWidget.of(pageSizeOptions, n -> n + " / page", initialSize);
                if (callback != null) combo.onChange(callback::accept);
            }
            combo.semanticName("Rows per page");
            items.add(combo);
        }

        row.children(items.toArray(Widget[]::new));
        contentRoot = row;
        children(contentRoot);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
    }

    /// Handles Left/Right (mirrored in RTL), Home, and End keyboard paging.
    private void handleArrowNavigation(RoutedEventContext<KeyEvent> cx) {
        if (cx.isDefaultPrevented() || cx.event().action() != KeyAction.DOWN
                || SkinDrawing.isEffectivelyDisabled(this)) return;
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        PhysicalKey key = cx.event().physicalKey();
        if (key == PhysicalKey.HOME) {
            goToPage(1);
            cx.preventDefault();
            cx.stopPropagation();
        } else if (key == PhysicalKey.END) {
            goToPage(totalPages());
            cx.preventDefault();
            cx.stopPropagation();
        } else if (key == PhysicalKey.RIGHT) {
            goToPage(currentPage() + (rtl ? -1 : 1));
            cx.preventDefault();
            cx.stopPropagation();
        } else if (key == PhysicalKey.LEFT) {
            goToPage(currentPage() + (rtl ? 1 : -1));
            cx.preventDefault();
            cx.stopPropagation();
        }
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (contentRoot == null) return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        var m = cx.layout(contentRoot, limits, false);
        cx.place(contentRoot, 0f, 0f);
        return m;
    }

    /// Focuses the first enabled button inside this pagination bar (for testing and keyboard access).
    void focusFirstButton() {
        for (var btn : navButtons) {
            if (!SkinDrawing.isEffectivelyDisabled(btn) && btn.isMounted()) {
                focusManager().requestFocus(new FocusTarget(btn), FocusOrigin.KEYBOARD);
                return;
            }
        }
    }
}
