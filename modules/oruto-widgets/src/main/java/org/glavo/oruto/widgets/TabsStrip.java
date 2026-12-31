package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Package-private workspace strip, page panel, and interaction behavior extracted from {@link TabsWidget}.
@NotNullByDefault
final class TabsStrip {
    /// Static helper namespace only.
    private TabsStrip() {}

    /// Reserves trailing space for workspace commands without scrolling them.
    @NotNullByDefault
    static final class Strip<K> extends ContainerWidget {
        /// Owning tab group.
        private final TabsWidget<K> owner;

        /// Replaces overflow commands only when the model changes.
        Strip(TabsWidget<K> owner, @Nullable Runnable add) {
            this.owner = owner;
            var menu = SwitchWidget.of(Signal.computed(() -> {
                var key = owner.selected.get();
                var entries = new ArrayList<MenuItem>();
                for (var item : owner.itemsSource.get()) {
                    entries.add(new MenuItem(item.label(), item.disabled(), () -> select(item.key()),
                            item.key().equals(key), List.of(), ActionRole.DEFAULT, null));
                }
                return List.copyOf(entries);
            }), entries -> entries.isEmpty() ? BoxWidget.create()
                    : MenuWidget.of("", entries).semanticName("All tabs"));
            if (add == null) children(owner.bar, menu);
            else children(owner.bar, menu, IconButtonWidget.of(StandardIcon.PLUS, "New tab", add));
        }

        /// Activates even a fully hidden tab.
        private void select(K key) {
            int i = owner.index(key);
            if (i < 0) return;
            owner.bar.reveal(i);
            owner.selectKey(key);
        }

        /// Lays out the tab list and its trailing buttons in logical coordinates.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var bar = owner.bar;
            var mode = cx.writingMode();
            float side = bar.theme().height(ControlSize.M);
            float full = limits.maxInline(mode);
            if (!Float.isFinite(full)) full = Math.max(1, owner.items.size()) * 160f + side;
            float plus = children().size() == 3 ? Math.min(side, full) : 0;
            float extent = full - plus;
            var measured = cx.layout(bar, BoxConstraints.fromLogical(mode, extent, extent,
                    limits.minBlock(mode), limits.maxBlock(mode)));
            float block = Math.clamp(mode.isVertical() ? measured.width() : measured.height(),
                    limits.minBlock(mode), limits.maxBlock(mode));
            if ((mode.isVertical() ? measured.width() : measured.height()) != block) {
                cx.layout(bar, BoxConstraints.fromLogical(mode, extent, extent, block, block));
            }
            float menu = extent - bar.track;
            boolean rtl = bar.rtl();
            cx.place(bar, rtl ? plus : 0, 0);
            for (int i = 1; i < children().size(); i++) {
                var child = children().get(i);
                float length = i == 1 ? menu : plus;
                if (i == 1) {
                    boolean inert = length <= 0f;
                    if (child.focusScope().inert() != inert) {
                        var guard = mountGuard();
                        runtime().scheduleAfterCommit(() -> {
                            if (guard.isAlive()) child.focusScope(child.focusScope().withInert(inert));
                        });
                    }
                }
                cx.layout(child, BoxConstraints.fromLogical(mode, length, length, block, block));
                float pos = i == 1 ? bar.track : extent;
                if (rtl) pos = full - pos - length;
                cx.place(child, mode.isVertical() ? 0 : pos, mode.isVertical() ? pos : 0);
            }
            return mode.isVertical() ? LayoutMetrics.of(block, full) : LayoutMetrics.of(full, block);
        }
    }

    /// Names the page independently from its descendants.
    @NotNullByDefault
    static final class Panel<K> extends ContainerWidget {
        /// Creates a panel associated with {@code key}.
        Panel(@Nullable K key, TabsWidget<K> owner) {
            if (key != null) {
                onBringIntoView(event -> {
                    if (!key.equals(owner.selectedKey())) {
                        int i = owner.index(key);
                        if (i >= 0) {
                            owner.bar.move(i, true, false);
                            event.markRevealed();
                        }
                    }
                });
            }
        }

        /// Exposes the selected content region.
        @Override public SemanticRole semanticRole() { return SemanticRole.TAB_PANEL; }

        /// Allows a retained page description to return on later selections.
        @Override protected void onUnmount() { clearGenerated(); }
    }

    /// Logical keyboard, pointer, reorder, and assistive activation for {@link TabsWidget.Bar}.
    @NotNullByDefault
    static final class Behavior<K> implements ControlBehavior<TabsWidget.Bar<K>> {
        /// Handles wheel motion, auxiliary clicks, close width-locking, and thresholded drag gestures.
        @Override public void pointer(TabsWidget.Bar<K> c, RoutedEventContext<PointerEvent> cx) {
            var event = cx.event();
            if (event.action() == PointerAction.SCROLL && c.owner.workspace()) {
                float next = Math.clamp(c.offset + (event.scrollDeltaX() == 0 ? event.scrollDeltaY()
                        : event.scrollDeltaX() * (c.rtl() ? -1 : 1)), 0, Math.max(0, c.starts[c.ids.size()] - c.track));
                if (next == c.offset) return;
                c.offset = next;
                c.markDirty(DirtyDomain.LAYOUT);
            } else if (event.action() == PointerAction.DOWN && cx.targetPartId() != null && c.pointer < 0) {
                int close = c.closes.indexOf(cx.targetPartId());
                int i = close < 0 ? c.ids.indexOf(cx.targetPartId()) : close;
                if (i < 0 || c.items().get(i).disabled()) return;
                if ((close >= 0 && event.button() <= 1 || event.button() == 3) && c.isClosable(i)) {
                    float currentWidth = c.owner.workspace()
                            ? c.starts[i + 1] - c.starts[i]
                            : (c.vertical() ? c.world().height() : c.world().width()) / Math.max(1, c.ids.size());
                    c.lockWidthForClose(currentWidth);
                    Objects.requireNonNull(c.owner.close).accept(c.items().get(i).key());
                } else if (event.button() <= 1 && c.owner.reorder != null) {
                    c.pointer = event.pointerId();
                    c.from = c.target = i;
                    c.down = coordinate(c, cx);
                    c.ownerFocusManager().requestFocus(new FocusTarget(c, c.ids.get(i)), false);
                    c.ui().inputDispatcher().setPointerCapture(c.pointer, c, c.ids.get(i),
                            PointerCaptureMode.INTERRUPTIBLE);
                } else if (event.button() <= 1) c.move(i, true, false);
                else return;
            } else if (c.pointer >= 0 && c.pointer == event.pointerId()) {
                if (event.action() == PointerAction.MOVE) {
                    c.ghost = coordinate(c, cx);
                    if (!c.dragging && Math.abs(c.ghost - c.down) > 6) {
                        c.ui().inputDispatcher().setPointerCapture(c.pointer, c, c.ids.get(c.from));
                        c.dragging = true;
                    }
                    if (c.dragging) {
                        int i = c.from;
                        float pos = c.ghost + c.offset;
                        while (i + 1 < c.ids.size() && pos >= (c.starts[i + 1] + c.starts[i + 2]) / 2) i++;
                        while (i > 0 && pos <= (c.starts[i - 1] + c.starts[i]) / 2) i--;
                        c.target = i;
                        c.markDirty(DirtyDomain.PAINT);
                    }
                } else if (event.action() == PointerAction.UP || event.action() == PointerAction.CANCEL) {
                    int from = c.from, to = c.target;
                    boolean drag = c.dragging;
                    c.cancel();
                    if (c.ui().currentPhase() == CommitPhase.STRUCTURAL_RECONCILIATION) return;
                    c.markDirty(DirtyDomain.PAINT);
                    if (event.action() == PointerAction.UP) {
                        if (!drag) c.move(from, true, false);
                        else if (to != from && c.owner.reorder != null) c.owner.reorder.accept(from, to);
                    }
                } else return;
            } else return;
            cx.preventDefault();
            cx.stopPropagation();
        }

        /// Maps the sample into increasing logical tab order.
        private float coordinate(TabsWidget.Bar<K> c, RoutedEventContext<PointerEvent> cx) {
            return c.vertical() ? cx.localY() : c.rtl() ? c.world().width() - cx.localX() : cx.localX();
        }

        /// Wraps on the inline axis and skips unavailable items.
        @Override public void key(TabsWidget.Bar<K> c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() == KeyAction.UP || cx.targetPartId() == null) return;
            if (cx.event().physicalKey() == PhysicalKey.ESCAPE && c.pointer >= 0) {
                c.cancel();
                c.markDirty(DirtyDomain.PAINT);
                cx.preventDefault();
                return;
            }
            int i = c.ids.indexOf(cx.targetPartId());
            int n = c.ids.size();
            int delta = 1;
            switch (cx.event().physicalKey()) {
                case HOME -> i = -1;
                case END -> { i = n; delta = -1; }
                case LEFT, RIGHT -> {
                    if (c.vertical()) return;
                    delta = (cx.event().physicalKey() == PhysicalKey.LEFT) != c.rtl() ? -1 : 1;
                }
                case UP, DOWN -> {
                    if (!c.vertical()) return;
                    delta = cx.event().physicalKey() == PhysicalKey.UP ? -1 : 1;
                }
                case ENTER, SPACE -> {
                    cx.preventDefault();
                    c.move(i, true, true);
                    return;
                }
                default -> { return; }
            }
            cx.preventDefault();
            int next = Navigation.next(n, i, delta, k -> c.owner.items.get(k).disabled());
            c.move(next, c.owner.mode == TabActivationMode.AUTOMATIC, true);
        }

        /// Requests explicit activation.
        @Override public boolean perform(TabsWidget.Bar<K> c, @Nullable PartId id, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || id == null || c.isPartDisabled(id)) return false;
            int close = c.closes.indexOf(id);
            if (close >= 0) Objects.requireNonNull(c.owner.close).accept(c.items().get(close).key());
            else c.move(c.ids.indexOf(id), true, true);
            return true;
        }
    }
}
