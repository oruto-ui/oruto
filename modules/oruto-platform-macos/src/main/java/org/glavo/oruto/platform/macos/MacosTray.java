package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.tray.*;
import java.lang.foreign.*;
import java.util.*;
import static org.glavo.oruto.platform.macos.internal.MacosObjc.*;
import static org.glavo.oruto.platform.macos.internal.MacosStructs.box;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// AppKit status bar items and responder-chain commands.
@NotNullByDefault
@SuppressWarnings("try")
final class MacosTray implements TrayCapability, AutoCloseable {
    /// Copies the RGBA image into AppKit storage at the requested point size.
    static void applyImage(MemorySegment target, String selector, TrayIconImage image, int width, int height) {
        try (var a=Arena.ofConfined(); var scope=pool()) {
            var rgba=a.allocateFrom(JAVA_BYTE,image.rgba8Pixels());
            var data = NULL;
            var provider = NULL;
            var space = NULL;
            try {
                data=(MemorySegment)call("CFDataCreate",NULL,rgba,rgba.byteSize());
                if (data.address()==0) throw new IllegalStateException("Invalid icon CFData");
                provider=(MemorySegment)call("CGDataProviderCreateWithCFData",data);
                if (provider.address()==0) throw new IllegalStateException("Invalid icon data provider");
                space=(MemorySegment)call("CGColorSpaceCreateDeviceRGB");
                if (space.address()==0) throw new IllegalStateException("Invalid icon color space");
                var cg=(MemorySegment)call("CGImageCreate",(long)image.width(),(long)image.height(),8L,32L,
                        4L*image.width(),space,3,provider,NULL,(byte)0,0);
                if (cg.address()==0) throw new IllegalStateException("Invalid CGImage");
                try {
                    var icon=(MemorySegment)msg("ppP",ptr(cls("NSImage"),"alloc"),"initWithCGImage:size:",cg,box(a,width,height));
                    try { send(target,selector,icon); }
                    finally { send(icon,"release"); }
                } finally { call("CGImageRelease",cg); }
            } finally {
                if (space.address()!=0) call("CGColorSpaceRelease",space);
                if (provider.address()!=0) call("CGDataProviderRelease",provider);
                if (data.address()!=0) call("CFRelease",data);
            }
        }
    }

    /// Owning application.
    private final MacosPlatformHost host;
    /// Retained action target.
    private final MemorySegment target = ptr(cls("OrutoScreenObserver"),"new");
    /// System-owned bar.
    private final MemorySegment bar = ptr(cls("NSStatusBar"),"systemStatusBar");
    /// Sender actions, including menu commands.
    private final Map<Long,Runnable> actions = new HashMap<>();
    /// Live item ownership.
    private final Set<Item> items = new HashSet<>();

    /// Probes the instance method without adding an empty item to the status bar.
    static boolean isSupported() {
        var type = cls("NSStatusItem");
        return type.address() != 0 && (byte) msg("bp", type, "instancesRespondToSelector:", sel("button")) != 0;
    }

    /// Routes native callbacks to this host.
    MacosTray(MacosPlatformHost host) {
        this.host=host;
        MacosClasses.TRAYS.put(target.address(),this);
    }

    /// AppKit callbacks cannot propagate Java exceptions.
    void dispatch(MemorySegment sender) {
        try {
            @Nullable var action=actions.get(sender.address());
            if (action!=null) action.run();
        } catch (Throwable failure) { host.report(failure); }
    }

    /// Configures a variable-width status item.
    @Override public TrayHandle createTrayIcon(TrayIconSpec spec) {
        if (!MacosClasses.TRAYS.containsKey(target.address())) throw new IllegalStateException("Closed tray");
        try (var scope=pool()) {
            var item=new Item();
            items.add(item);
            try {
                if (item.button.address() == 0) throw new UnsupportedOperationException("Status button unavailable");
                item.setIcon(spec.icon());
                item.setTooltip(spec.tooltip());
                item.setMenu(spec.menu());
                send(item.button,"setTarget:",target);
                send(item.button,"setAction:",sel("trayAction:"));
                msg("ll",item.button,"sendActionOn:",(1L<<2)|(1L<<4));
                actions.put(item.button.address(),() -> {
                    var event=ptr(host.loop.app,"currentEvent");
                    if (spec.onPrimaryClick()==null || number(event,"type")==4)
                        send(item.status,"popUpStatusItemMenu:",item.menu);
                    else spec.onPrimaryClick().run();
                });
                return item;
            } catch (Throwable error) { item.close(); throw error; }
        }
    }

    /// Releases targets after all menu callbacks have been removed.
    @Override public void close() {
        List.copyOf(items).forEach(Item::close);
        if (MacosClasses.TRAYS.remove(target.address())!=null) send(target,"release");
    }

    /// One retained NSStatusItem and its context menu.
    @NotNullByDefault
    private final class Item implements TrayHandle {
        /// Retained status item.
        final MemorySegment status=ptr((MemorySegment)msg("pd",bar,"statusItemWithLength:",-1d),"retain");
        /// Borrowed button.
        final MemorySegment button = responds(status, "button") ? ptr(status, "button") : NULL;
        /// Retained menu.
        final MemorySegment menu=ptr(cls("NSMenu"),"new");
        /// Sender routes invalidated on rebuild.
        final List<Long> senders=new ArrayList<>();

        /// Sets the status button tooltip.
        @Override public void setTooltip(String text) {
            if (items.contains(this)) try (var scope=pool()) { send(button,"setToolTip:",str(text)); }
        }

        /// Copies RGBA bytes into a CoreGraphics-owned image at 18 logical points.
        @Override public void setIcon(TrayIconImage image) {
            if (!items.contains(this)) return;
            applyImage(button, "setImage:", image, 18, 18);
        }

        /// Rebuilds the menu, retaining enabled and checked states.
        @Override public void setMenu(@Unmodifiable List<TrayMenuItem> entries) {
            entries = TrayMenuItem.flattened(entries);
            if (!items.contains(this)) return;
            try (var scope=pool()) {
                senders.forEach(actions::remove);
                senders.clear();
                send(menu,"removeAllItems");
                set(menu,"setAutoenablesItems:",false);
                for (var entry : entries) {
                    if (entry instanceof TrayMenuItem.Action action) {
                        var item=ptr(menu,"addItemWithTitle:action:keyEquivalent:",str(action.label()),sel("trayAction:"),str(""));
                        send(item,"setTarget:",target);
                        set(item,"setEnabled:",action.enabled());
                        msg("vl",item,"setState:",Boolean.TRUE.equals(action.checked())?1L:0L);
                        senders.add(item.address());
                        if (action.enabled()) actions.put(item.address(),action.onAction());
                    } else send(menu,"addItem:",ptr(cls("NSMenuItem"),"separatorItem"));
                }
            }
        }

        /// Unhooks the target before removal.
        @Override public void close() {
            if (!items.remove(this)) return;
            actions.remove(button.address());
            senders.forEach(actions::remove);
            send(button,"setTarget:",NULL);
            send(bar,"removeStatusItem:",status);
            send(menu,"release");
            send(status,"release");
        }
    }
}
