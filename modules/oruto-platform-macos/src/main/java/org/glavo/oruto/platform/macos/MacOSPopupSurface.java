package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.ime.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.macos.internal.*;
import java.lang.foreign.*;
import java.util.function.Consumer;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;
import static org.glavo.oruto.platform.macos.internal.MacOSStructs.*;

/// Nonactivating floating child panel.
@NotNullByDefault
final class MacOSPopupSurface extends MacOSSurface implements PopupSurface {
    /// Coordinate origin and lifetime owner.
    final MacOSWindowSurface owner;
    /// Bridges IME requests from the nonactivating panel to the key owner window.
    private final MacOSPopupIME popupIme;
    /// Current placement request.
    private PopupAnchor anchor;
    /// Popup top-left offset relative to the owner's flipped logical content origin.
    private float ownerOffsetX;
    /// Popup top-left vertical offset relative to the owner's flipped logical content origin.
    private float ownerOffsetY;
    /// Orders above the owner without taking key status.
    MacOSPopupSurface(MacOSWindowSurface owner, PopupAnchor anchor, Size size) {
        super(owner.host,size,128L,true);
        this.owner = owner;
        this.popupIme = new MacOSPopupIME(owner, this);
        try {
            reposition(anchor,size);
            msg("vpl",owner.window,"addChildWindow:ordered:",window,1L);
            send(window,"orderFront:",NULL);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }
    /// Current placement.
    @Override public PopupAnchor anchor() { return anchor; }
    /// Recomputes against the current screen work area.
    @Override public void reposition(PopupAnchor value, Size size) {
        anchor = value;
        try (var a = Arena.ofConfined()) {
            var screen = ptr(owner.window,"screen");
            if (screen.address()==0) screen = ptr(cls("NSScreen"),"mainScreen");
            var work = rect((MemorySegment)msg("R",screen,"visibleFrame",a));
            var bounds = rect((MemorySegment)msg("R",owner.view,"bounds",a));
            var ownerScreen = rect(owner.screen(a,bounds));
            var r = PopupPositioner.position(value, size, ownerScreen, work, true);
            // AppKit screen Y grows upward, while Oruto view coordinates are flipped downward.
            ownerOffsetX = r.x() - ownerScreen.x();
            ownerOffsetY = (ownerScreen.y() + ownerScreen.height()) - (r.y() + r.height());
            msg("vRb",window,"setFrame:display:",box(a,r.x(),r.y(),r.width(),r.height()),(byte)1);
        }
    }
    /// Routes IME capability lookups to the key owner window bridge.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == IMEInputCapability.class) return type.cast(popupIme);
        return super.queryCapability(type);
    }
    /// Removes the panel relationship before either window is destroyed.
    @Override public void close() {
        if (lifecycleState()!=SurfaceLifecycleState.CLOSED) send(owner.window,"removeChildWindow:",window);
        super.close();
    }

    /// Forwards popup IME calls to the key owner window's `NSTextInputClient` state.
    @NotNullByDefault
    private static final class MacOSPopupIME implements IMEInputCapability {
        /// Key owner window receiving AppKit text input callbacks.
        private final MacOSWindowSurface owner;
        /// Nonactivating panel hosting the focused editor.
        private final MacOSPopupSurface popup;

        /// Connects [popup] IME state to [owner].
        MacOSPopupIME(MacOSWindowSurface owner, MacOSPopupSurface popup) {
            this.owner = owner;
            this.popup = popup;
        }

        /// Activates or deactivates the owner's IME state.
        @Override public void setActive(boolean active, IMEInputMode mode) {
            if (owner.lifecycleState() == SurfaceLifecycleState.CLOSED) return;
            owner.input.ime.setActive(active, mode);
        }

        /// Activates or deactivates the owner's IME state with platform options.
        @Override public void setActive(boolean active, IMEInputOptions options) {
            if (owner.lifecycleState() == SurfaceLifecycleState.CLOSED) return;
            owner.input.ime.setActive(active, options);
        }

        /// Reports whether the owner's IME state requests surrounding text.
        @Override public boolean needsSurroundingText() {
            return owner.lifecycleState() != SurfaceLifecycleState.CLOSED && owner.input.ime.needsSurroundingText();
        }

        /// Forwards surrounding text updates to the owner's IME state.
        @Override public void updateSurroundingText(String text, int offset, int selectionStart, int selectionEnd) {
            if (owner.lifecycleState() == SurfaceLifecycleState.CLOSED) return;
            owner.input.ime.updateSurroundingText(text, offset, selectionStart, selectionEnd);
        }

        /// Translates popup-relative caret and clause bounds into the owner's flipped view coordinates.
        @Override public void updateAnchor(IMEAnchor anchor) {
            if (owner.lifecycleState() == SurfaceLifecycleState.CLOSED) return;
            var translated = new IMEAnchor(
                    translateRect(anchor.targetClauseLogical(), popup.ownerOffsetX, popup.ownerOffsetY),
                    translateRect(anchor.caretLogical(), popup.ownerOffsetX, popup.ownerOffsetY),
                    anchor.orientation());
            owner.input.ime.updateAnchor(translated);
        }

        /// Cancels active composition on the owner's IME state.
        @Override public void cancelComposition() {
            if (owner.lifecycleState() == SurfaceLifecycleState.CLOSED) return;
            owner.input.ime.cancelComposition();
        }

        /// Installs or clears the composition listener on the owner's IME state.
        @Override public void setListener(@Nullable Consumer<IMEEvent> listener) {
            if (owner.lifecycleState() == SurfaceLifecycleState.CLOSED) return;
            owner.input.ime.setListener(listener);
        }

        /// Offsets a non-empty popup-local rectangle into owner view coordinates.
        private static Rect translateRect(Rect rect, float dx, float dy) {
            if (rect.isEmpty()) return rect;
            return new Rect(rect.x() + dx, rect.y() + dy, rect.width(), rect.height());
        }
    }
}
