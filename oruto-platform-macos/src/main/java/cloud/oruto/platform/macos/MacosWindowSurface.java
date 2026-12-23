package cloud.oruto.platform.macos;

import org.jetbrains.annotations.*;
import cloud.oruto.spi.host.*;
import cloud.oruto.spi.surface.*;
import cloud.oruto.base.geometry.*;
import java.util.*;
import static java.lang.foreign.MemorySegment.NULL;
import static cloud.oruto.platform.macos.internal.MacosObjc.*;

/// AppKit top-level window.
@NotNullByDefault
@SuppressWarnings("try")
final class MacosWindowSurface extends MacosSurface implements WindowSurface {
    /// Creates a hidden, centered window.
    MacosWindowSurface(MacosPlatformHost host, WindowDescriptor d) {
        super(host,d.initialLogicalSize(),d.decorated() ? (d.resizable()?15L:7L) : 0L,false);
        setTitle(d.title());
        send(window,"center");
    }
    /// Changes the native window title.
    @Override public void setTitle(String title) {
        try (var scope = pool()) { send(window,"setTitle:",str(title)); }
    }
    /// Shows or hides the window without destroying its contents.
    @Override public void setVisible(boolean visible) {
        if (visible) {
            send(window,"makeKeyAndOrderFront:",NULL);
            set(host.loop.app,"activateIgnoringOtherApps:",true);
            resume();
        } else send(window,"orderOut:",NULL);
    }
    /// Adds a nonactivating child panel.
    @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        return new MacosPopupSurface(this,anchor,size);
    }
    /// Detaches children before closing their owner.
    @Override public void close() {
        for (var child : List.copyOf(host.surfaces))
            if (child instanceof MacosPopupSurface panel && panel.owner==this) panel.close();
        super.close();
    }
}
