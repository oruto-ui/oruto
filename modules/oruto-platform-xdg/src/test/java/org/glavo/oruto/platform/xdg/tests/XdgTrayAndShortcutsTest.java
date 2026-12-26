package org.glavo.oruto.platform.xdg.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.xdg.internal.*;
import org.glavo.oruto.platform.xdg.internal.dbus.*;
import org.glavo.oruto.platform.xdg.internal.portal.PortalGlobalShortcuts;
import org.glavo.oruto.spi.shortcut.*;
import org.glavo.oruto.spi.tray.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.*;
import static org.junit.jupiter.api.Assertions.*;

/// Status notifier and shortcut portal over an isolated Unix socket.
@NotNullByDefault
class XdgTrayAndShortcutsTest {
    /// Tray object path.
    private static final String PATH="/StatusNotifierItem/test";

    /// Callback marshaling and deterministic export removal.
    @Test void tray() throws Exception {
        var tasks=new LinkedBlockingQueue<Runnable>();
        try (var bus=new MockBus(); var db=bus.connect(); var tray=new StatusNotifierTray(db,tasks::add)) {
            var image=new TrayIconImage(1,1,new byte[]{1,2,3,4});
            assertArrayEquals(new byte[]{4,1,2,3},XdgTrayPixmap.argb(image));
            var count=new AtomicInteger();
            try (var icon=tray.createTrayIcon(new TrayIconSpec("test","Test",image,List.of(
                    new TrayMenuItem.Action("run","Run",true,null,count::incrementAndGet)),count::incrementAndGet))) {
                var register=bus.take();
                assertEquals("RegisterStatusNotifierItem",register.member());
                assertEquals(PATH,register.body().getFirst().text());
                bus.reply(register);
                assertTrue(icon.ready().get(5,TimeUnit.SECONDS));
                String item="org.kde.StatusNotifierItem";
                for (var field:List.of("IconPixmap","ToolTip")) {
                    bus.call(PATH,"org.freedesktop.DBus.Properties","Get",s(item),s(field));
                    var value=bus.take().body().getFirst().unwrap();
                    if (field.equals("ToolTip")) assertEquals("Test",value.items().get(2).text());
                    else assertEquals(List.of(y(4),y(1),y(2),y(3)),value.items().getFirst().items().getLast().items());
                }
                bus.call(PATH,"org.freedesktop.DBus.Properties","Get",s(item),s("IconThemePath"));
                assertEquals(2,bus.take().type());
                bus.call(PATH,item,"Activate",i(10),i(20));
                assertEquals(2,bus.take().type());
                assertEquals(0,count.get());
                tasks.remove().run();
                assertEquals(1,count.get());
                bus.call(PATH+"/Menu","com.canonical.dbusmenu","Event",i(1),s("clicked"),v(i(0)),u(0));
                assertEquals(2,bus.take().type());
                tasks.remove().run();
                assertEquals(2,count.get());
                icon.setTooltip("Changed");
                assertEquals("NewToolTip",bus.take().member());
                assertEquals("NewTitle",bus.take().member());
            }
            assertEquals("NewStatus",bus.take().member());
            bus.call(PATH,"org.kde.StatusNotifierItem","Activate",i(10),i(10));
            assertEquals(3,bus.take().type());
        }
    }

    /// Completes an asynchronous portal request.
    private static void respond(MockBus bus,DbusMessage call,int status,DbusValue result) {
        var token=call.body().getLast().items().getFirst().items().getLast().unwrap().text();
        String path="/org/freedesktop/portal/desktop/request/1_42/"+token;
        bus.reply(call,o(path));
        bus.signal(path,"org.freedesktop.portal.Request","Response",u(status),array("{sv}",List.of(result)));
    }

    /// Session authorization, activation and revocation.
    @Test void shortcuts() throws Exception {
        var tasks=new LinkedBlockingQueue<Runnable>();
        var count=new AtomicInteger();
        var spec=new GlobalShortcut("capture","Capture",6,ShortcutKey.A);
        assertEquals("CTRL+ALT+a",XdgShortcutMapper.trigger(spec));
        assertEquals("LOGO+SHIFT+F1",XdgShortcutMapper.trigger(new GlobalShortcut("test","Test",9,ShortcutKey.F1)));
        assertEquals("Print",XdgShortcutMapper.trigger(new GlobalShortcut("test","Test",0,ShortcutKey.PRINT_SCREEN)));
        try (var bus=new MockBus(); var db=bus.connect(); var portal=new PortalGlobalShortcuts(db,tasks::add,null)) {
            String path="/org/freedesktop/portal/desktop/session/test";
            var future=portal.registerShortcut(spec,count::incrementAndGet);
            var create=bus.take();
            assertEquals("CreateSession",create.member());
            respond(bus,create,0,entry(s("session_handle"),v(s(path))));
            var bind=bus.take();
            assertEquals("BindShortcuts",bind.member());
            var options=bind.body().get(1).items().getFirst().items().getLast().items();
            assertEquals("CTRL+ALT+a",options.getLast().items().getLast().unwrap().text());
            respond(bus,bind,0,entry(s("shortcuts"),v(bind.body().get(1))));
            var handle=Objects.requireNonNull(future.get(5,TimeUnit.SECONDS));
            assertTrue(handle.isActive());
            bus.signal("/org/freedesktop/portal/desktop","org.freedesktop.portal.GlobalShortcuts",
                    "Activated",o(path),s("capture"),t(0),array("{sv}",List.of()));
            Objects.requireNonNull(tasks.poll(5,TimeUnit.SECONDS)).run();
            assertEquals(1,count.get());
            handle.close();
            assertEquals("Close",bus.take().member());
            assertFalse(handle.isActive());
        }
    }

    /// Explicit refusal must never result in an X11 grab.
    @Test void fallbackOnlyOnMissingPortal() throws Exception {
        var calls=new AtomicInteger();
        GlobalShortcutCapability fallback=(key,action)->{
            calls.incrementAndGet();
            return CompletableFuture.completedFuture(null);
        };
        try (var bus=new MockBus(); var db=bus.connect(); var portal=new PortalGlobalShortcuts(db,Runnable::run,fallback)) {
            var spec=new GlobalShortcut("test","Test",1,ShortcutKey.F9);
            var denied=portal.registerShortcut(spec,()->{});
            respond(bus,bus.take(),1,entry(s("session_handle"),v(s("/denied"))));
            assertNull(denied.get(5,TimeUnit.SECONDS));
            assertEquals(0,calls.get());
            var missing=portal.registerShortcut(spec,()->{});
            bus.error(bus.take(),"org.freedesktop.DBus.Error.UnknownMethod");
            assertNull(missing.get(5,TimeUnit.SECONDS));
            assertEquals(1,calls.get());
        }
    }

    /// SettingChanged must still apply when initial portal Reads fail (NotFound) and GetNameOwner supplies the sender.
    @Test void portalAppearanceTracksOwnerAcrossNotFound() throws Exception {
        var events = new LinkedBlockingQueue<org.glavo.oruto.spi.host.SystemAppearance>();
        try (var bus = new MockBus(); var db = bus.connect()) {
            var appearance = new org.glavo.oruto.platform.xdg.internal.portal.PortalAppearance(db, Runnable::run);
            appearance.setListener(events::add);
            // Answer GetNameOwner (matching MockBus sender ":1.7") and initial ReadOne calls in arrival order.
            for (int k = 0; k < 4; k++) {
                var call = bus.take();
                if (call.member().equals("GetNameOwner")) {
                    bus.reply(call, s(":1.7"));
                } else {
                    bus.error(call, "org.freedesktop.portal.Error.NotFound");
                }
            }
            bus.signal("/org/freedesktop/portal/desktop", "org.freedesktop.portal.Settings",
                    "SettingChanged", s("org.freedesktop.appearance"), s("color-scheme"), v(u(1)));
            var next = Objects.requireNonNull(events.poll(5, TimeUnit.SECONDS));
            assertEquals(org.glavo.oruto.spi.host.ColorScheme.DARK, next.colorScheme());
        }
    }
}
