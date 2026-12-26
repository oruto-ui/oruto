package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.macos.internal.*;
import java.lang.foreign.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacosObjc.*;
import static org.glavo.oruto.platform.macos.internal.MacosStructs.*;

/// Nonactivating floating child panel.
@NotNullByDefault
final class MacosPopupSurface extends MacosSurface implements PopupSurface {
    /// Coordinate origin and lifetime owner.
    final MacosWindowSurface owner;
    /// Current placement request.
    private PopupAnchor anchor;
    /// Orders above the owner without taking key status.
    MacosPopupSurface(MacosWindowSurface owner, PopupAnchor anchor, Size size) {
        super(owner.host,size,128L,true);
        this.owner = owner;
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
            var r = MacosPopupPositioner.position(value,size,rect(owner.screen(a,bounds)),work);
            msg("vRb",window,"setFrame:display:",box(a,r.x(),r.y(),r.width(),r.height()),(byte)1);
        }
    }
    /// Removes the panel relationship before either window is destroyed.
    @Override public void close() {
        if (lifecycleState()!=SurfaceLifecycleState.CLOSED) send(owner.window,"removeChildWindow:",window);
        super.close();
    }
}
