package org.glavo.oruto.platform.xdg.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.platform.xdg.internal.a11y.XdgAtSpiBridge;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusValue;
import org.glavo.oruto.spi.a11y.*;
import java.util.List;
import java.util.concurrent.Executors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies real inbound object calls without a native screen reader.
@NotNullByDefault
final class XdgAtSpiBridgeTest {
    /// Canonical application root.
    private static final String BASE = "/org/a11y/atspi/accessible/";
    /// Accessibility interface namespace.
    private static final String SPI = "org.a11y.atspi.";
    /// Standard property methods.
    private static final String PROPERTIES = "org.freedesktop.DBus.Properties";

    /// Sends a request over the mock bus and checks the reply envelope.
    private static DbusValue query(MockBus bus, String node, String iface, String method, DbusValue... args)
            throws Exception {
        bus.call(BASE + node, iface.equals(PROPERTIES) ? iface : SPI + iface, method, args);
        var reply = bus.take();
        assertEquals(2, reply.type(), reply.toString());
        return reply.body().getFirst();
    }

    /// Exercises registry setup, lazy activation, disclosure policy, actions and close.
    @Test void exportsTreeOnDemand() throws Exception {
        try (var bus = new MockBus();
             var writer = Executors.newSingleThreadExecutor();
             var bridge = new XdgAtSpiBridge(writer, bus.connect())) {
            var tree = writer.submit(Tree::new).get();
            writer.submit(() -> {
                bridge.setHandler(tree);
                bridge.notifyTreeUpdated(1, List.of(1L), null);
            }).get();
            var embed = bus.take();
            assertEquals("Embed", embed.member());
            assertEquals(BASE + "root", embed.body().getFirst().items().get(1).text());
            bus.reply(embed, struct(s(":1.2"), o(BASE + "root")));
            bus.call(BASE + "root", PROPERTIES, "Set", s(SPI + "Application"), s("Id"), v(i(5)));
            assertEquals(2, bus.take().type());
            assertEquals(0, tree.attachments);
            assertEquals(69, query(bus, "root", "Accessible", "GetRole").number().intValue());
            assertEquals(1, tree.attachments);
            assertEquals(4, query(bus, "root", "Accessible", "GetChildren").items().size());
            assertEquals("au", query(bus, "2", "Accessible", "GetState").signature());
            var bounds = query(bus, "2", "Component", "GetExtents", u(1));
            assertEquals(struct(i(4), i(5), i(8), i(9)), bounds);
            assertTrue(query(bus, "2", "Component", "GrabFocus").bool());
            assertTrue(query(bus, "2", "Action", "DoAction", i(0)).bool());
            assertTrue(query(bus, "3", "EditableText", "SetTextContents", s("secret")).bool());
            assertEquals("", query(bus, "3", "Text", "GetText", i(0), i(-1)).text());
            assertTrue(query(bus, "4", "Value", "SetCurrentValue", d(25)).bool());
            assertEquals(25d, query(bus, "4", PROPERTIES, "Get", s(SPI + "Value"), s("CurrentValue"))
                    .unwrap().number().doubleValue());
            assertEquals("a{sv}", query(bus, "4", PROPERTIES, "GetAll", s(SPI + "Value")).signature());
            var row = query(bus, "5", "Accessible", "GetChildAtIndex", i(50_000));
            assertEquals(BASE + "6", row.items().get(1).text());
            assertEquals("Row 50000", query(bus, "6", PROPERTIES, "Get", s(SPI + "Accessible"), s("Name"))
                    .unwrap().text());
            writer.submit(() -> bridge.notifyTreeUpdated(2, List.of(2L), 2L)).get();
            var event = bus.take();
            assertEquals(4, event.type());
            assertEquals(SPI + "Event.Object", event.iface());
            assertEquals("StateChanged", bus.take().member());
            writer.submit(bridge::close).get();
            assertEquals(1, tree.attachments);
            assertEquals(1, tree.detachments);
        }
    }

    /// Small tree with a single on-demand row and a password field.
    @NotNullByDefault
    private static final class Tree implements AccessibilityBridgeHandler {
        /// Expected semantic writer.
        private final Thread writer = Thread.currentThread();
        /// Start count.
        private volatile int attachments;
        /// Stop count.
        private volatile int detachments;
        /// Latest slider value.
        private double value;
        /// Slot occupancy.
        private boolean realized;

        /// Resolves a root node.
        @Override public A11yNodeSnapshot root() { return node(1); }
        /// Provides nodes with stable identifiers.
        @Override public A11yNodeSnapshot node(long id) {
            assertSame(writer, Thread.currentThread());
            A11yRole role = switch ((int) id) {
                case 1 -> A11yRole.WINDOW;
                case 2 -> A11yRole.BUTTON;
                case 3 -> A11yRole.TEXT_FIELD;
                case 4 -> A11yRole.SLIDER;
                case 5 -> A11yRole.LIST;
                case 6 -> A11yRole.LIST_ITEM;
                default -> throw new AssertionError();
            };
            @Unmodifiable List<Long> children = id == 1 ? List.of(2L, 3L, 4L, 5L)
                    : id == 5 && realized ? List.of(6L) : List.of();
            return new A11yNodeSnapshot(id, role, id == 6 ? "Row 50000" : role.name(), "secret",
                    new Rect(4, 5, 8, 9), id == 3 ? A11yFlag.PASSWORD.mask() : A11yFlag.ENABLED.mask(),
                    children, 0d, 100d, id == 4 ? value : null);
        }
        /// Records projection start.
        @Override public void onClientAttached() { assertSame(writer, Thread.currentThread()); attachments++; }
        /// Records projection stop.
        @Override public void onClientDetached() { assertSame(writer, Thread.currentThread()); detachments++; }
        /// Resolves the first button.
        @Override public A11yNodeSnapshot hitTest(float x, float y) { return node(2); }
        /// Current focus.
        @Override public Long focusedNodeId() { return 2L; }
        /// Checks the requested target.
        @Override public boolean invokeDefaultAction(long id) { return id == 2; }
        /// Focuses the button.
        @Override public boolean setFocus(long id) { return id == 2; }
        /// Verifies editable text delivery.
        @Override public boolean setTextValue(long id, String text) { return id == 3 && text.equals("secret"); }
        /// Updates the slider.
        @Override public boolean setNumericValue(long id, double number) { value = number; return id == 4; }
        /// Brings the requested virtual slot into view.
        @Override public boolean realizeVirtualItem(long id, int index) {
            realized = id == 5 && index == 50_000;
            return realized;
        }
        /// Gets the newly exposed item.
        @Override public @Nullable A11yNodeSnapshot virtualItem(long id, int index) {
            return realized && index == 50_000 ? node(6) : null;
        }
    }
}
