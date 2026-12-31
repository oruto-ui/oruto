package org.glavo.oruto.widgets;

import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stateless pointer, keyboard, and semantic interaction policy for {@link PopupChoice}.
@NotNullByDefault
final class PopupChoiceBehavior<C extends PopupChoice<C>> implements ControlBehavior<C> {
    /// Shared immutable default navigation and activation bindings for popup choices.
    private static final InputMap<PopupChoice<?>> DEFAULT_INPUT_MAP = buildDefaultInputMap();

    /// Builds default popup navigation bindings while leaving Tab/Escape/typeahead to fallback handling.
    private static InputMap<PopupChoice<?>> buildDefaultInputMap() {
        var b = InputMap.<PopupChoice<?>>builder();
        for (var action : new KeyAction[]{KeyAction.DOWN, KeyAction.REPEAT}) {
            b.bind(new KeyPattern(PhysicalKey.DOWN, action, ModifierSpec.NONE), c -> {
                if (!c.isExpanded()) c.open(false, true, null);
                else c.highlight(c.next(c.highlightedIndex(), 1));
            });
            b.bind(new KeyPattern(PhysicalKey.UP, action, ModifierSpec.NONE), c -> {
                if (!c.isExpanded()) c.open(true, true, null);
                else c.highlight(c.next(c.highlightedIndex(), -1));
            });
            b.bind(new KeyPattern(PhysicalKey.HOME, action, ModifierSpec.NONE), c -> {
                if (!c.isExpanded()) c.open(false, true, null);
                c.highlight(c.next(-1, 1));
            });
            b.bind(new KeyPattern(PhysicalKey.END, action, ModifierSpec.NONE), c -> {
                if (!c.isExpanded()) c.open(true, true, null);
                c.highlight(c.next(0, -1));
            });
        }
        for (var key : new PhysicalKey[]{PhysicalKey.ENTER, PhysicalKey.SPACE}) {
            b.bind(KeyPattern.down(key, ModifierSpec.NONE), c -> {
                if (c.isExpanded()) c.accept(c.highlightedIndex());
                else c.open();
            });
        }
        return b.build();
    }

    @Override
    @SuppressWarnings("unchecked")
    public InputMap<C> defaultInputMap() {
        return (InputMap<C>) (InputMap<?>) DEFAULT_INPUT_MAP;
    }

    /// Presses are resolved by stable part identity; hover never recenters the scroll window.
    @Override
    public void pointer(C c, RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        var action = event.action();
        if (event.button() > 1 && (action == PointerAction.DOWN || action == PointerAction.UP)) return;
        if (action == PointerAction.SCROLL) {
            if (!c.isExpanded()) return;
            float delta = c.environment().get(Environment.WRITING_MODE).isVertical()
                    ? (event.scrollDeltaX() != 0 ? event.scrollDeltaX() : event.scrollDeltaY())
                    : event.scrollDeltaY();
            if (delta == 0) return;
            float step = c.theme().height(ControlSize.M);
            int rows = Math.round(delta / step);
            if (rows == 0) rows = delta > 0 ? 1 : -1;
            c.scrollByRows(rows);
            cx.preventDefault();
            cx.stopPropagation();
            return;
        }
        @Nullable var part = cx.targetPartId();
        int i = part == null ? -1 : c.ids.indexOf(part);
        if (action == PointerAction.MOVE && i >= 0 && !c.disabledAt(i)) {
            if (c.branch(i)) c.enter(i);
            else c.highlight(i, false);
        }
        if (action != PointerAction.DOWN) return;
        if (part != null) c.accept(i);
        else if (c.isExpanded()) c.close();
        else c.open(false, false, null);
    }

    /// Arrow keys move the active descendant without changing the value.
    @Override
    public void key(C c, RoutedEventContext<KeyEvent> cx) {
        var event = cx.event();
        if (event.action() == KeyAction.UP) return;
        int active = c.highlightedIndex();
        switch (event.physicalKey()) {
            case TAB -> {
                if (!c.isExpanded()) return;
                c.leave((event.modifiersMask() & KeyEvent.SHIFT) != 0);
            }
            case ESCAPE -> {
                if (!c.isExpanded()) return;
                if (!c.back()) c.close();
            }
            case LEFT -> { if (!c.back() && !c.sibling(-1)) return; }
            case RIGHT -> { if (!c.enter(active) && !c.sibling(1)) return; }
            case ENTER, SPACE -> { if (c.isExpanded()) c.accept(active); else c.open(); }
            case DOWN, UP -> {
                int delta = event.physicalKey() == PhysicalKey.DOWN ? 1 : -1;
                if (!c.isExpanded()) c.open(delta < 0, true, null);
                else c.highlight(c.next(active, delta));
            }
            case HOME, END -> {
                boolean last = event.physicalKey() == PhysicalKey.END;
                if (!c.isExpanded()) c.open(last, true, null);
                c.highlight(c.next(last ? 0 : -1, last ? -1 : 1));
            }
            default -> {
                @Nullable var text = event.text();
                if (text == null || text.isBlank() || (event.modifiersMask() & ~KeyEvent.SHIFT) != 0) return;
                c.search(text, event.timestampNanos());
            }
        }
        cx.preventDefault();
    }

    /// Commands and options use the same validation as physical input.
    @Override
    public boolean perform(C c, @Nullable PartId id, SemanticAction action, @Nullable Object argument) {
        if (action != SemanticAction.CLICK) return false;
        if (id != null) return c.accept(c.ids.indexOf(id));
        if (c.isExpanded()) c.close();
        else c.open();
        return true;
    }
}
