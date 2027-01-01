package org.glavo.oruto.core.control;

import java.util.Objects;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stateless pointer, keyboard, and semantic interaction behavior for {@link TextInput}.
@NotNullByDefault
final class TextInputBehavior implements ControlBehavior<TextInput> {
    /// Projects a window pointer sample onto a committed grapheme offset.
    private static int hitOffset(TextInput c, RoutedEventContext<PointerEvent> cx) {
        var box = c.hitEntry().worldBounds();
        var layout = Objects.requireNonNull(c.lastLayoutResult());
        boolean vertical = layout.writingMode().isVertical();
        float x = cx.logicalX(), y = cx.logicalY();
        int hit = layout.hitTest(vertical ? x - box.centerX() + layout.extent().width() / 2
                        : x - box.x() - TextInputSkin.INSET + c.inlineScroll(),
                vertical ? y - box.y() - TextInputSkin.INSET + c.inlineScroll()
                        : y - box.centerY() + layout.extent().height() / 2).utf16Offset();
        return c.unmask(hit);
    }

    /// Maps local hit coordinates through the exact painted paragraph with drag and multi-click selection.
    @Override
    public void pointer(TextInput c, RoutedEventContext<PointerEvent> cx) {
        var event = cx.event();
        var action = event.action();
        if ((event.button() == 4 || event.button() == 3) && action == PointerAction.DOWN) {
            if (!c.editable()) return;
            var env = c.environment();
            if (!env.get(Environment.PLATFORM_BEHAVIOR).primarySelectionEnabled()) return;
            @Nullable var primary = env.get(Environment.PRIMARY_SELECTION);
            if (primary == null) return;
            c.runtime().focusManager().requestFocus(new FocusTarget(c, null), false);
            int caret = c.lastLayoutResult() == null || c.hasPreedit() ? c.selectionStartUTF16() : hitOffset(c, cx);
            c.select(caret, caret);
            var guard = c.mountGuard();
            var executor = c.environment().get(Environment.UI_EXECUTOR);
            primary.readPrimaryAsync().thenAccept(text -> {
                if (text == null || text.isEmpty()) return;
                executor.execute(() -> {
                    if (!guard.isAlive() || !c.editable()) return;
                    c.replace(c.selectionStartUTF16(), c.selectionEndUTF16(), text);
                });
            });
            cx.preventDefault();
            return;
        }
        if (event.button() > 1 && (action == PointerAction.DOWN || action == PointerAction.UP)) return;
        var dispatcher = c.runtime().inputDispatcher();
        if (action == PointerAction.DOWN) {
            c.runtime().focusManager().requestFocus(new FocusTarget(c, null), false);
            if (c.lastLayoutResult() == null || c.hasPreedit()) return;
            int caret = hitOffset(c, cx);
            int clickCount = c.recordClick(event);
            if (clickCount == 3) {
                c.select(0, c.documentLength());
            } else if (clickCount == 2 && !c.isPassword()) {
                TextInputEditing.selectWordAt(c, caret);
            } else if ((event.modifiersMask() & KeyEvent.SHIFT) != 0) {
                c.selectDirectional(c.selectionAnchor(), caret);
            } else {
                c.select(caret, caret);
            }
            c.setDragPointer(event.pointerId());
            dispatcher.setPointerCapture(event.pointerId(), c, null);
            c.ensureCaretVisible(c.inlineExtent(c.hitEntry().worldBounds()));
        } else if (c.dragPointer() == event.pointerId()) {
            if (action == PointerAction.MOVE || action == PointerAction.UP) {
                if (c.lastLayoutResult() != null && !c.hasPreedit() && c.clickCount() == 1) {
                    c.selectDirectional(c.selectionAnchor(), hitOffset(c, cx));
                    c.ensureCaretVisible(c.inlineExtent(c.hitEntry().worldBounds()));
                }
            }
            if (action == PointerAction.UP || action == PointerAction.CANCEL) {
                dispatcher.releasePointerCapture(c.dragPointer());
                c.setDragPointer(-1);
            }
        }
    }

    /// Exposes the shared immutable standard CUA bindings for {@link TextInput}.
    @Override
    public InputMap<TextInput> defaultInputMap() {
        return TextInput.DEFAULT_INPUT_MAP;
    }

    /// Exposes platform or editor presets for {@link TextInput}.
    @Override
    public @Nullable InputMap<TextInput> presetInputMap(KeymapPreset preset) {
        return switch (preset) {
            case STANDARD -> null;
            case MACOS -> TextInput.MACOS_INPUT_MAP;
            case EMACS_TEXT -> TextInput.EMACS_INPUT_MAP;
        };
    }

    /// Handles composition keys before the enclosing submit command.
    @Override
    public void key(TextInput c, RoutedEventContext<KeyEvent> cx) {
        var event = cx.event();
        if (event.action() == KeyAction.UP) return;
        var key = event.physicalKey();
        if (c.environment().get(Environment.WRITING_MODE).isVertical()) {
            key = switch (key) {
                case DOWN -> PhysicalKey.RIGHT;
                case UP -> PhysicalKey.LEFT;
                case LEFT, RIGHT -> PhysicalKey.UP;
                default -> key;
            };
        }
        if (c.hasPreedit()) {
            if (key == PhysicalKey.SPACE || key == PhysicalKey.ENTER || key == PhysicalKey.ESCAPE) {
                cx.preventDefault();
                cx.stopPropagation();
                if (key == PhysicalKey.ESCAPE) c.cancelPreedit();
                else c.commitPreedit();
            }
            return;
        }
        int mods = event.modifiersMask();
        boolean shift = (mods & KeyEvent.SHIFT) != 0;
        boolean alt = (mods & KeyEvent.ALT) != 0;
        boolean primary = (mods & (KeyEvent.CTRL | KeyEvent.META)) != 0;
        if (alt && !primary) return;
        if (primary && !alt) {
            int a = c.selectionStartUTF16(), b = c.selectionEndUTF16();
            switch (key) {
                case A -> c.select(0, c.documentLength());
                case HOME, END -> {
                    int target = key == PhysicalKey.HOME ? 0 : c.documentLength();
                    c.selectDirectional(shift ? c.selectionAnchor() : target, target);
                }
                case LEFT -> {
                    if (shift) TextInputEditing.selectWordLeft(c);
                    else TextInputEditing.moveWordLeft(c);
                }
                case RIGHT -> {
                    if (shift) TextInputEditing.selectWordRight(c);
                    else TextInputEditing.moveWordRight(c);
                }
                case BACKSPACE -> TextInputEditing.deleteWordLeft(c);
                case DELETE -> TextInputEditing.deleteWordRight(c);
                default -> { return; }
            }
            cx.preventDefault();
            return;
        }
        if (primary && alt) return;
        String doc = c.text();
        int a = c.selectionStartUTF16(), b = c.selectionEndUTF16();
        switch (key) {
            case ENTER -> {
                if (event.action() == KeyAction.DOWN) {
                    c.applyValidatorFixup();
                    c.runSubmit();
                }
            }
            case HOME -> {
                if (shift) c.selectDirectional(c.selectionAnchor(), 0);
                else c.select(0, 0);
            }
            case END -> {
                if (shift) c.selectDirectional(c.selectionAnchor(), doc.length());
                else c.select(doc.length(), doc.length());
            }
            case LEFT -> {
                if (shift) TextInputEditing.selectCharLeft(c);
                else TextInputEditing.moveCharLeft(c);
            }
            case RIGHT -> {
                if (shift) TextInputEditing.selectCharRight(c);
                else TextInputEditing.moveCharRight(c);
            }
            case BACKSPACE -> TextInputEditing.deleteCharLeft(c);
            case DELETE -> TextInputEditing.deleteCharRight(c);
            case TAB, ESCAPE -> { return; }
            default -> {
                @Nullable String text = event.text();
                if (text == null && key == PhysicalKey.SPACE) text = " ";
                if (text == null || text.isEmpty()) return;
                text = TextInputEditing.stripControls(text);
                if (text.isEmpty()) return;
                c.replace(a, b, text);
            }
        }
        cx.preventDefault();
    }

    /// Replaces the entire committed document via the ordinary validation path.
    @Override
    public boolean perform(TextInput c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
        if (!c.editable() || action != SemanticAction.SET_TEXT || !(arg instanceof String value) || part != null) {
            return false;
        }
        c.replace(0, c.documentLength(), value);
        return true;
    }
}
