package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.spi.clipboard.*;
import org.glavo.oruto.platform.macos.internal.*;
import java.lang.foreign.*;
import java.util.*;
import static java.lang.foreign.ValueLayout.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;
import static org.glavo.oruto.platform.macos.internal.MacOSStructs.*;

/// Routes NSEvent, drag destination and NSTextInputClient messages.
@NotNullByDefault
final class MacOSInput {
    /// Tool reported by the last tablet proximity event.
    private boolean eraser;
    /// Owner of the input context.
    private final MacOSSurface surface;
    /// Editor connection.
    final MacOSIMEState ime;
    /// True when AppKit routed the active keystroke through doCommandBySelector:.
    private boolean command;
    /// Aggregate callback return slots outlive the native invocation.
    private final MemorySegment range, candidate;
    /// Allocates bounded result slots.
    MacOSInput(MacOSSurface surface) {
        this.surface=surface;
        ime=new MacOSIMEState(this::discardMarkedText);
        range=surface.lifetime.allocate(RANGE);
        candidate=surface.lifetime.allocate(RECT);
    }
    /// Clears AppKit's buffered marked text on deactivation or cancellation.
    private void discardMarkedText() {
        var ctx = ptr(surface.view, "inputContext");
        if (ctx.address() != 0) send(ctx, "discardMarkedText");
    }
    /// Converts NSNotFound and document indices.
    private static int index(MemorySegment span) {
        long n = span.get(JAVA_LONG,0);
        return n<0 || n>Integer.MAX_VALUE ? -1 : (int)n;
    }
    /// Extracts plain text from attributed or plain strings.
    private static String plain(MemorySegment value) {
        return text(responds(value, "string") ? ptr(value,"string") : value);
    }
    /// Returns native carriers matching each installed selector.
    Object dispatch(String name,Object[] args) {
        var event = args.length>2 ? (MemorySegment)args[2] : NULL;
        switch (name) {
            case "hasMarkedText" -> { return (byte)(ime.marked.isEmpty()?0:1); }
            case "markedRange","selectedRange" -> {
                boolean marked = name.equals("markedRange");
                range.set(JAVA_LONG,0,marked ? ime.marked.isEmpty()?Long.MAX_VALUE:ime.origin : ime.start);
                range.set(JAVA_LONG,8,marked ? ime.marked.length() : ime.end-ime.start);
                return range;
            }
            case "validAttributesForMarkedText" -> { return ptr(cls("NSArray"),"array"); }
            case "attributedSubstringForProposedRange:actualRange:" -> { return NULL; }
            case "doCommandBySelector:" -> { command = true; return NULL; }
            case "characterIndexForPoint:" -> { return (long)ime.start; }
            case "firstRectForCharacterRange:actualRange:" -> {
                try (var a = Arena.ofConfined()) { return candidate.copyFrom(surface.screen(a,ime.caret)); }
            }
            case "setMarkedText:selectedRange:replacementRange:" -> {
                var selection = (MemorySegment)args[3];
                var replacement = (MemorySegment)args[4];
                ime.setMarkedText(plain(event),index(selection),(int)selection.get(JAVA_LONG,8),
                        index(replacement),(int)replacement.get(JAVA_LONG,8));
            }
            case "insertText:replacementRange:" -> {
                var replacement = (MemorySegment)args[3];
                ime.insertText(plain(event),index(replacement),(int)replacement.get(JAVA_LONG,8));
            }
            case "unmarkText" -> ime.unmarkFromNative();
            case "keyDown:", "keyUp:", "flagsChanged:" -> key(event,name);
            case "cut:", "copy:", "paste:", "selectAll:" -> {
                int key = switch (name) { case "cut:" -> 88; case "copy:" -> 67; case "paste:" -> 86; default -> 65; };
                for (var action : List.of(HostKeyAction.DOWN,HostKeyAction.UP))
                    surface.listener.onKeyEvent(new HostKeyEvent(action,key,0,null,8,System.nanoTime(),0,null,null,false));
            }
            case "draggingEntered:", "draggingUpdated:", "draggingExited:", "performDragOperation:" -> {
                return drag(name,event);
            }
            case "tabletProximity:" -> eraser = number(event, "pointingDeviceType") == 3;
            default -> pointer(event,name);
        }
        return NULL;
    }
    /// Sends committed text once, retaining physical control keys for shortcuts.
    private void key(MemorySegment event,String name) {
        int scan = Short.toUnsignedInt((short)msg("s",event,"keyCode"));
        if (scan == 53 && surface instanceof MacOSWindowSurface top) top.lock(false);
        int code = MacOSKeymap.key(scan);
        long rawFlags = number(event,"modifierFlags");
        int mods = MacOSKeymap.modifiers(rawFlags);
        boolean flags = name.equals("flagsChanged:");
        boolean down = flags ? (code == 20 ? (rawFlags & (1L << 16)) != 0 : (mods & switch (code) {
            case 16 -> 1; case 17 -> 2; case 18 -> 4; default -> 8;
        })!=0) : name.equals("keyDown:");
        @Nullable String chars = null;
        if (down && !flags && (mods & 10)==0) {
            if (ime.enabled) {
                ime.consumed=false;
                command=false;
                send(surface.view,"interpretKeyEvents:",ptr(cls("NSArray"),"arrayWithObject:",event));
                if (ime.consumed || !command) return;
            } else {
                var value = text(ptr(event,"characters"));
                if (!value.isEmpty() && !Character.isISOControl(value.charAt(0))
                        && (value.charAt(0)<0xf700 || value.charAt(0)>0xf8ff)) chars=value;
            }
        }
        var action = !down ? HostKeyAction.UP : !flags && flag(event,"isARepeat") ? HostKeyAction.REPEAT : HostKeyAction.DOWN;
        @Nullable String logical = null;
        if (!flags) {
            String raw = text(ptr(event, "charactersIgnoringModifiers"));
            if (raw.codePointCount(0, raw.length()) == 1) {
                int cp = raw.codePointAt(0);
                if (!Character.isISOControl(cp) && (cp < 0xf700 || cp > 0xf8ff)) logical = raw;
            }
        }
        boolean altGraph = (rawFlags & 0x40L) != 0 && (mods & 10) == 0; // Right Option (NX_DEVICERALTKEYMASK)
        surface.listener.onKeyEvent(new HostKeyEvent(action,code,scan,chars,mods,System.nanoTime(),
                MacOSKeymap.hidUsage(scan),logical,null,altGraph));
    }
    /// Transforms AppKit window coordinates to flipped logical points.
    private MemorySegment local(Arena a,MemorySegment event,String selector) {
        return (MemorySegment)msg("PPp",surface.view,"convertPoint:fromView:",a,msg("P",event,selector,a),NULL);
    }
    /// Accepts standard drag operations according to the application handler.
    private Object drag(String name,MemorySegment event) {
        var action = switch (name) {
            case "draggingEntered:" -> DropAction.ENTER;
            case "draggingUpdated:" -> DropAction.OVER;
            case "draggingExited:" -> DropAction.LEAVE;
            default -> DropAction.DROP;
        };
        var effect = DropEffect.NONE;
        try (var a = Arena.ofConfined()) {
            if (surface.drop!=null) {
                var point = event.address()==0 ? box(a,0,0) : local(a,event,"draggingLocation");
                var data = event.address()==0 ? DataTransfer.empty() : MacOSDesktop.read(ptr(event,"draggingPasteboard"),true);
                effect=surface.drop.onDropEvent(new HostDropEvent(action,(float)at(point,0),(float)at(point,1),data,
                        MacOSKeymap.modifiers(number(cls("NSEvent"),"modifierFlags"))));
            }
        }
        if (action==DropAction.DROP) return (byte)(effect==DropEffect.NONE ? 0 : 1);
        if (action==DropAction.LEAVE) return NULL;
        return switch (effect) { case NONE -> 0L; case COPY -> 1L; case LINK -> 2L; case MOVE -> 16L; };
    }
    /// Preserves high-resolution trackpad deltas in logical points.
    private void pointer(MemorySegment event,String name) {
        try (var a = Arena.ofConfined()) {
            var point = local(a,event,"locationInWindow");
            float x=(float)at(point,0), y=(float)at(point,1);
            var action = switch (name) {
                case "mouseEntered:" -> HostPointerAction.ENTER;
                case "mouseExited:" -> HostPointerAction.LEAVE;
                case "magnifyWithEvent:" -> HostPointerAction.MAGNIFY;
                case "rotateWithEvent:" -> HostPointerAction.ROTATE;
                case "scrollWheel:" -> HostPointerAction.SCROLL;
                default -> name.endsWith("Down:") ? HostPointerAction.DOWN :
                        name.endsWith("Up:") ? HostPointerAction.UP : HostPointerAction.MOVE;
            };
            if (action!=HostPointerAction.LEAVE && action!=HostPointerAction.UP && !surface.accepts(x,y)) return;
            if (action==HostPointerAction.ENTER || action==HostPointerAction.LEAVE)
                surface.applyCursor(action==HostPointerAction.ENTER);
            if (name.equals("mouseDown:") && surface.titlebarMode()==TitlebarMode.MERGED && surface.hit!=null &&
                    surface.hit.apply(x,y)==NonClientHitRegion.DRAG_AREA && responds(surface.window, "performWindowDragWithEvent:")) {
                send(surface.window,"performWindowDragWithEvent:",event);
                return;
            }
            int button = action==HostPointerAction.DOWN || action==HostPointerAction.UP ?
                    1<<(int)number(event,"buttonNumber") : 0;
            int buttons = (int) number(cls("NSEvent"), "pressedMouseButtons");
            int modifiers = MacOSKeymap.modifiers(number(event, "modifierFlags"));
            if (action == HostPointerAction.MAGNIFY || action == HostPointerAction.ROTATE) {
                boolean magnify = action == HostPointerAction.MAGNIFY;
                float scale = magnify ? (float) Math.clamp(1.0 + (double) msg("d", event, "magnification"), 0.05, 20.0) : 1f;
                float rotation = magnify ? 0f : (float) -Math.toRadians(floatVal(event, "rotation"));
                surface.listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y,
                        0, 0, 0, buttons, modifiers, System.nanoTime(), HostScrollSource.TRACKPAD,
                        MacOSKeymap.scrollPhase((int) number(event, "phase")), true, false, scale, rotation,
                        HostStylusTool.NONE, buttons == 0 ? 0f : 1f, 0, 0, 0, 0, 0));
            } else if (action == HostPointerAction.SCROLL) {
                boolean precise = flag(event, "hasPreciseScrollingDeltas");
                int momentum = (int) number(event, "momentumPhase");
                int phase = momentum != 0 ? momentum : (int) number(event, "phase");
                float scale = precise ? -1 : -40;
                float dx = scale * (float) (double) msg("d", event, "scrollingDeltaX");
                float dy = scale * (float) (double) msg("d", event, "scrollingDeltaY");
                surface.listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y,
                        dx, dy, button, buttons, modifiers, System.nanoTime(),
                        precise ? HostScrollSource.TRACKPAD : HostScrollSource.WHEEL,
                        MacOSKeymap.scrollPhase(phase), precise, momentum != 0));
            } else {
                boolean tablet = name.equals("tabletPoint:") || (action != HostPointerAction.ENTER
                        && action != HostPointerAction.LEAVE && (short) msg("s", event, "subtype") == 1);
                if (tablet) {
                    var tilt = (MemorySegment) msg("P", event, "tilt", a);
                    var sample = new HostPointerEvent(2, HostPointerKind.PEN, action, x, y, 0, 0,
                            button, buttons, modifiers, System.nanoTime());
                    surface.listener.onPointerEvent(MacOSWindowPolicy.tablet(sample, eraser, floatVal(event, "pressure"),
                            at(tilt, 0), at(tilt, 1), floatVal(event, "rotation")));
                } else {
                    var sample = new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y,
                            0, 0, button, buttons, modifiers, System.nanoTime());
                    if (surface instanceof MacOSWindowSurface top && top.locked() && action == HostPointerAction.MOVE) {
                        sample = sample.withRelativeDelta((float) (double) msg("d", event, "deltaX"),
                                (float) (double) msg("d", event, "deltaY"));
                    }
                    surface.listener.onPointerEvent(sample);
                }
            }
        }
    }
}
