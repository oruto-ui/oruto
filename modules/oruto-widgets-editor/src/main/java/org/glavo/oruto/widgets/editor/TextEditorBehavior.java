package org.glavo.oruto.widgets.editor;

import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.KeymapPreset;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stateless pointer, keyboard, and semantic interaction behavior for {@link TextEditorWidget}.
@NotNullByDefault
final class TextEditorBehavior implements ControlBehavior<TextEditorWidget> {
    /// Exposes the shared immutable standard CUA bindings for {@link TextEditorWidget}.
    @Override
    public InputMap<TextEditorWidget> defaultInputMap() {
        return TextEditorWidget.DEFAULT_INPUT_MAP;
    }

    /// Exposes platform or editor presets for {@link TextEditorWidget}.
    @Override
    public @Nullable InputMap<TextEditorWidget> presetInputMap(KeymapPreset preset) {
        return switch (preset) {
            case STANDARD -> null;
            case MACOS -> TextEditorWidget.MACOS_INPUT_MAP;
            case EMACS_TEXT -> TextEditorWidget.EMACS_INPUT_MAP;
        };
    }

    /// Consumes handled keys, including IME-owned transitions.
    @Override
    public void key(TextEditorWidget c, RoutedEventContext<KeyEvent> cx) {
        if (cx.event().action() == KeyAction.UP || c.effectivelyDisabled()) return;
        if (c.hasPreedit()) cx.stopPropagation();
        if (handleKey(c, cx.event())) cx.preventDefault();
    }

    /// Extends the directional selection until release or cancellation.
    @Override
    public void pointer(TextEditorWidget c, RoutedEventContext<PointerEvent> cx) {
        var e = cx.event();
        if (e.button() > 1 && (e.action() == PointerAction.DOWN || e.action() == PointerAction.UP)) return;
        var dispatcher = c.runtime().inputDispatcher();
        var columns = c.columns();
        switch (e.action()) {
            case SCROLL -> {
                if (columns != null) {
                    float delta = e.scrollDeltaX() != 0 ? e.scrollDeltaX() : e.scrollDeltaY();
                    if (columns.writingMode() == WritingMode.VERTICAL_RL && e.scrollDeltaX() == 0) delta = -delta;
                    float next = Math.clamp(c.scrollX() + delta, 0, c.maxScrollX());
                    if (next == c.scrollX()) return;
                    c.setScrollX(next);
                    c.clearReveal();
                    c.markEditorDirty(DirtyDomain.PAINT);
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
                double maxY = Math.max(0d, c.document().snapshot().lineCount() * (double) c.lineHeight() - c.viewportHeight());
                float nextX = Math.clamp(c.scrollX() + e.scrollDeltaX(), 0f, c.maxScrollX());
                double nextY = Math.clamp(c.scrollY() + e.scrollDeltaY(), 0d, maxY);
                if (nextX == c.scrollX() && nextY == c.scrollY()) return;
                c.setScrollX(nextX);
                c.scrollTo(nextY);
                cx.preventDefault();
                cx.stopPropagation();
                return;
            }
            case DOWN -> {
                if (c.dragPointer() != -1 || c.hasPreedit() || cx.localX() < c.gutter()) return;
                c.runtime().focusManager().requestFocus(new FocusTarget(c, null), false);
                c.setDragPointer(e.pointerId());
                dispatcher.setPointerCapture(e.pointerId(), c, null);
            }
            case MOVE, UP, CANCEL -> {
                if (c.dragPointer() != e.pointerId()) return;
                if (e.action() != PointerAction.MOVE) {
                    c.setDragPointer(-1);
                    dispatcher.releasePointerCapture(e.pointerId());
                }
                if (e.action() == PointerAction.CANCEL) return;
            }
            default -> { return; }
        }
        float x = cx.localX(), y = cx.localY();
        int line = Math.clamp((int) Math.floor((y + c.scrollY()) / c.lineHeight()),
                0, c.document().snapshot().lineCount() - 1);
        int hit = columns != null
                ? c.boundary(columns.hitTest(x - TextEditorVerticalLayout.columnOrigin(c, columns, c.viewportWidth()),
                        y - TextEditorWidget.TEXT_INSET).utf16Offset())
                : c.hit(line, x - c.gutter() - TextEditorWidget.TEXT_INSET + c.scrollX());
        boolean extend = e.action() != PointerAction.DOWN || (e.modifiersMask() & KeyEvent.SHIFT) != 0;
        c.select(extend ? c.anchorOffset() : hit, hit);
    }

    /// Replaces all text as a single undoable operation.
    @Override
    public boolean perform(TextEditorWidget c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
        if (action != SemanticAction.SET_TEXT || !(arg instanceof String value) || c.isReadOnly()) return false;
        c.replaceRange(0, c.document().snapshot().length(), value);
        return true;
    }

    /// Keyboard movement and text edits.
    private static boolean handleKey(TextEditorWidget c, KeyEvent event) {
        var key = event.physicalKey();
        boolean shift = (event.modifiersMask() & KeyEvent.SHIFT) != 0;
        if (c.hasPreedit()) {
            if (key == PhysicalKey.ESCAPE) c.document().clearPreedit();
            return true;
        }
        int mods = event.modifiersMask();
        int primary = PlatformEtiquette.from(c.environment()).primaryModifierMask();
        boolean altGr = (mods & (KeyEvent.CTRL | KeyEvent.ALT)) == (KeyEvent.CTRL | KeyEvent.ALT);
        var columns = c.columns();
        if (c.environment().get(Environment.WRITING_MODE).isVertical() && !altGr) {
            if (columns != null && TextEditorVerticalLayout.columnKey(c, columns, key, shift, mods)) return true;
            key = switch (key) {
                case DOWN -> PhysicalKey.RIGHT;
                case UP -> PhysicalKey.LEFT;
                case LEFT -> PhysicalKey.UP;
                case RIGHT -> PhysicalKey.DOWN;
                default -> key;
            };
        }
        boolean mac = primary == KeyEvent.META;
        boolean wordMod = !altGr && ((mods & primary) != 0 && !mac
                || mac && (mods & KeyEvent.ALT) != 0 && (mods & primary) == 0);
        boolean lineMod = mac && !altGr && (mods & primary) != 0;
        var s = c.document().snapshot();
        int a = c.selectionStartUTF16(), b = c.selectionEndUTF16();
        if ((mods & primary) != 0 && !altGr) {
            if (c.shortcut(key, shift)) return true;
            if (lineMod) {
                switch (key) {
                    case LEFT -> {
                        int target = s.lineStartOffset(c.position().line());
                        c.select(shift ? c.anchorOffset() : target, target);
                        return true;
                    }
                    case RIGHT -> {
                        int target = s.lineEndOffset(c.position().line());
                        c.select(shift ? c.anchorOffset() : target, target);
                        return true;
                    }
                    case UP -> {
                        c.select(shift ? c.anchorOffset() : 0, 0);
                        return true;
                    }
                    case DOWN -> {
                        int target = s.length();
                        c.select(shift ? c.anchorOffset() : target, target);
                        return true;
                    }
                    case BACKSPACE -> {
                        int start = a == b ? s.lineStartOffset(c.position().line()) : a;
                        if (start != b) c.replaceRange(start, b, "");
                        return true;
                    }
                    case DELETE -> {
                        int end = a == b ? s.lineEndOffset(c.position().line()) : b;
                        if (a != end) c.replaceRange(a, end, "");
                        return true;
                    }
                    default -> {}
                }
            }
            if (!wordMod) {
                return switch (key) {
                    case LEFT, RIGHT, UP, DOWN, HOME, END -> true;
                    default -> false;
                };
            }
        }
        if (wordMod) {
            switch (key) {
                case LEFT -> {
                    int target = wordLeft(s, c.caretOffset());
                    c.select(shift ? c.anchorOffset() : target, target);
                    return true;
                }
                case RIGHT -> {
                    var style = c.environment().get(Environment.PLATFORM_BEHAVIOR).wordBoundaryStyle();
                    int target = wordRight(s, c.caretOffset(), style);
                    c.select(shift ? c.anchorOffset() : target, target);
                    return true;
                }
                case HOME -> {
                    c.select(shift ? c.anchorOffset() : 0, 0);
                    return true;
                }
                case END -> {
                    int target = s.length();
                    c.select(shift ? c.anchorOffset() : target, target);
                    return true;
                }
                case BACKSPACE -> {
                    if (a == b) a = wordLeft(s, a);
                    if (a != b) c.replaceRange(a, b, "");
                    return true;
                }
                case DELETE -> {
                    var style = c.environment().get(Environment.PLATFORM_BEHAVIOR).wordBoundaryStyle();
                    if (a == b) b = wordRight(s, b, style);
                    if (a != b) c.replaceRange(a, b, "");
                    return true;
                }
                case UP, DOWN -> {
                    return true;
                }
                default -> {
                    return false;
                }
            }
        }
        if ((mods & (KeyEvent.CTRL | KeyEvent.META | KeyEvent.ALT)) != 0 && !altGr) return false;
        int target;
        switch (key) {
            case LEFT -> target = !shift && a != b ? a : s.previousGraphemeOffset(c.caretOffset());
            case RIGHT -> target = !shift && a != b ? b : s.nextGraphemeOffset(c.caretOffset());
            case HOME -> target = s.lineStartOffset(c.position().line());
            case END -> target = s.lineEndOffset(c.position().line());
            case UP, DOWN -> {
                c.moveVertical(key == PhysicalKey.UP ? -1 : 1, shift);
                return true;
            }
            case PAGE_UP, PAGE_DOWN -> {
                int page = Math.max(1, (int) (c.viewportHeight() / c.lineHeight()));
                c.moveVertical(key == PhysicalKey.PAGE_UP ? -page : page, shift);
                return true;
            }
            default -> {
                @Nullable String value = event.text();
                switch (key) {
                    case BACKSPACE, DELETE -> {
                        if (a == b) {
                            if (key == PhysicalKey.BACKSPACE) a = s.previousGraphemeOffset(a);
                            else b = s.nextGraphemeOffset(b);
                        }
                        if (a != b) c.replaceRange(a, b, "");
                        return true;
                    }
                    case ENTER -> {
                        if (c.submitOnEnter() && (mods & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META | KeyEvent.SHIFT)) == 0) {
                            if (!c.isReadOnly() && event.action() == KeyAction.DOWN) c.runSubmit();
                            return true;
                        }
                        value = "\n";
                    }
                    case SPACE -> value = " ";
                    default -> {
                        if (value == null || value.isEmpty() || Character.isISOControl(value.charAt(0))) return false;
                    }
                }
                c.replaceRange(a, b, value);
                return true;
            }
        }
        c.select(shift ? c.anchorOffset() : target, target);
        return true;
    }

    /// Finds the preceding word boundary offset in committed text.
    static int wordLeft(DocumentSnapshot s, int offset) {
        int p = offset;
        while (p > 0) {
            int prev = s.previousGraphemeOffset(p);
            if (!Character.isWhitespace(Character.codePointAt(s, prev))) break;
            p = prev;
        }
        while (p > 0) {
            int prev = s.previousGraphemeOffset(p);
            int cp = Character.codePointAt(s, prev);
            if (Character.isWhitespace(cp) || !Character.isLetterOrDigit(cp)) {
                if (p == offset) return prev;
                break;
            }
            p = prev;
        }
        return p;
    }

    /// Finds the following word boundary offset using {@link org.glavo.oruto.spi.host.WordBoundaryStyle#NEXT_WORD_START}.
    static int wordRight(DocumentSnapshot s, int offset) {
        return wordRight(s, offset, org.glavo.oruto.spi.host.WordBoundaryStyle.NEXT_WORD_START);
    }

    /// Finds the following word boundary offset using the supplied {@link org.glavo.oruto.spi.host.WordBoundaryStyle}.
    static int wordRight(DocumentSnapshot s, int offset, org.glavo.oruto.spi.host.WordBoundaryStyle style) {
        int p = offset, len = s.length();
        if (style == org.glavo.oruto.spi.host.WordBoundaryStyle.WORD_END) {
            while (p < len && Character.isWhitespace(Character.codePointAt(s, p))) {
                p = s.nextGraphemeOffset(p);
            }
            if (p < len) {
                int cp = Character.codePointAt(s, p);
                if (!Character.isLetterOrDigit(cp)) {
                    return s.nextGraphemeOffset(p);
                }
                while (p < len) {
                    int next = Character.codePointAt(s, p);
                    if (Character.isWhitespace(next) || !Character.isLetterOrDigit(next)) break;
                    p = s.nextGraphemeOffset(p);
                }
            }
            return p;
        }
        while (p < len) {
            int cp = Character.codePointAt(s, p);
            if (Character.isWhitespace(cp) || !Character.isLetterOrDigit(cp)) {
                if (p == offset) p = s.nextGraphemeOffset(p);
                break;
            }
            p = s.nextGraphemeOffset(p);
        }
        while (p < len && Character.isWhitespace(Character.codePointAt(s, p))) {
            p = s.nextGraphemeOffset(p);
        }
        return p;
    }
}
