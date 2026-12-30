package org.glavo.oruto.platform.web.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.platform.web.WebServerConfig;
import org.glavo.oruto.platform.web.WebSessionMode;
import org.glavo.oruto.platform.web.internal.protocol.JSONCodec;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Browser input, permission-dependent capabilities and independent tab lifetimes.
@NotNullByDefault
final class WebCapabilitiesAndLifecycleTest {
    /// Creates a window for control-only tests.
    private static WindowSurface window(WebPlatformHost host) {
        return host.createWindow(new WindowDescriptor("Input", new Size(480, 320), true, true));
    }

    /// Receives a control message using the same JSON contract as a browser tab.
    private static @Unmodifiable Map<?, ?> message(WebProbe tab, String type) {
        return (Map<?, ?>) JSONCodec.parse(tab.await(type));
    }

    /// Skips inactive and previous caret updates in the control stream.
    private static void activeMode(WebProbe tab, String mode) {
        for (int i = 0; i < 32; i++) {
            var state = message(tab, "ime_state");
            if (Boolean.TRUE.equals(state.get("active")) && mode.equals(state.get("mode"))) return;
        }
        fail("No active IME in mode " + mode);
    }

    /// CJK preedit, confirmation, protected input and lazy semantic subscription share one session.
    @Test void compositionAndAccessibility() {
        try (var host = new WebPlatformHost();
             var session = new WindowHostSession(host, window(host), new UIRuntime(), (s, scene, damage) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var clicks = new AtomicInteger();
            var submits = new AtomicInteger();
            var field = TextInput.of("").onSubmit(submits::incrementAndGet);
            var secret = TextInput.of("private-value").passwordMode(true);
            var button = Button.of("Run", clicks::incrementAndGet);
            session.mount(ColumnWidget.create().children(field, secret, button));
            var focus = session.runtime().focusManager();
            var bus = session.runtime().semanticsBus();
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    long id = ((Number) message(tab, "hello").get("surfaceId")).longValue();
                    assertTrue(call(host, () -> focus.requestFocus(new FocusTarget(field), true)).booleanValue());
                    activeMode(tab, "TEXT");
                    tab.send("""
                            {"surfaceId":%d,"type":"ime","kind":"START_COMPOSITION","text":""}
                            """.formatted(id));
                    tab.send("""
                            {"surfaceId":%d,"type":"ime","kind":"UPDATE_PREEDIT","text":"ni",
                             "selectionStartUtf16":2,"selectionEndUtf16":2}
                            """.formatted(id));
                    until(host, field::hasPreedit);
                    tab.send("""
                            {"surfaceId":%d,"type":"ime","kind":"COMMIT","text":"\u4f60",
                             "selectionStartUtf16":1,"selectionEndUtf16":1}
                            """.formatted(id));
                    until(host, () -> field.text().equals("\u4f60"));
                    tab.send("""
                            {"surfaceId":%d,"type":"ime","kind":"UPDATE_PREEDIT","text":"\u597d",
                             "selectionStartUtf16":1,"selectionEndUtf16":1}
                            """.formatted(id));
                    until(host, field::hasPreedit);
                    tab.send("""
                            {"surfaceId":%d,"type":"key","action":"DOWN","virtualKeyCode":13}
                            """.formatted(id));
                    until(host, () -> field.text().equals("\u4f60\u597d") && !field.hasPreedit());
                    assertEquals(0, submits.get());
                    assertTrue(call(host, () -> focus.requestFocus(new FocusTarget(secret), true)).booleanValue());
                    activeMode(tab, "PASSWORD");
                    assertEquals(0L, call(host, bus::projectionCount).longValue());
                    tab.send("""
                            {"surfaceId":%d,"type":"a11y_attach"}
                            """.formatted(id));
                    String tree = tab.await("a11y_tree");
                    assertFalse(tree.contains("private-value"));
                    var nodes = (List<?>) ((Map<?, ?>) JSONCodec.parse(tree)).get("nodes");
                    var password = nodes.stream().map(node -> (Map<?, ?>) node)
                            .filter(node -> (((Number) node.get("flags")).intValue() & 8) != 0)
                            .findFirst().orElseThrow();
                    assertNull(password.get("value"));
                    var runButton = nodes.stream().map(node -> (Map<?, ?>) node)
                            .filter(node -> "BUTTON".equals(node.get("role"))).findFirst().orElseThrow();
                    tab.send("""
                            {"surfaceId":%d,"type":"a11y_action","nodeId":%s,"action":"invoke"}
                            """.formatted(id, runButton.get("id")));
                    until(host, () -> clicks.get() == 1);
                    assertTrue(call(host, bus::isSubscribed).booleanValue());
                    tab.abort();
                    until(host, () -> host.connectedClientCount() == 0 && !bus.isSubscribed());
                }
            });
        }
    }

    /// Cached writes survive a denied or unanswered asynchronous clipboard request.
    @Test void clipboardReplyAndTimeout() {
        var config = WebServerConfig.builder().maxUploadBytes(3).clipboardReadTimeoutMillis(1000).build();
        try (var host = new WebPlatformHost(config); var window = window(host)) {
            var clipboard = Objects.requireNonNull(host.queryCapability(ClipboardCapability.class));
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    assertEquals(window.surfaceId(), message(tab, "hello").get("surfaceId"));
                    host.eventLoop().post(() -> clipboard.write(DataTransfer.builder().putText("local").putBytes(DataTransfer.IMAGE_PNG, new byte[]{1,2,3}).build()));
                    var write = message(tab, "clipboard_write");
                    assertEquals("local", write.get("text"));
                    assertEquals("AQID", write.get("pngBase64"));
                    var reply = call(host, clipboard::readAsync);
                    var id = message(tab, "clipboard_read").get("requestId");
                    tab.send("""
                            {"type":"clipboard_data","requestId":%s,"text":"remote","pngBase64":"AQID","html":"<i>remote</i>"}
                            """.formatted(id));
                    var data = reply.orTimeout(4, TimeUnit.SECONDS).join();
                    assertEquals("remote", data.getText());
                    assertEquals("<i>remote</i>", data.getHTML());
                    assertArrayEquals(new byte[]{1,2,3}, data.getBytes(DataTransfer.IMAGE_PNG));
                    var oversized = call(host, clipboard::readAsync);
                    tab.send("""
                            {"type":"clipboard_data","requestId":%s,"pngBase64":"AQIDBA=="}
                            """.formatted(message(tab, "clipboard_read").get("requestId")));
                    assertFalse(oversized.join().hasMime(DataTransfer.IMAGE_PNG));
                    var fallback = call(host, clipboard::readAsync);
                    assertNotEquals(id, message(tab, "clipboard_read").get("requestId"));
                    assertEquals("local", fallback.orTimeout(4, TimeUnit.SECONDS).join().getText());
                }
            });
        }
    }

    /// Abrupt loss of one client must not invalidate a sibling session.
    @Test void independentTabs() {
        var config = WebServerConfig.builder().sessionMode(WebSessionMode.PER_TAB_INDEPENDENT).build();
        var live = new HashMap<Long, WindowSurface>();
        var disposed = new AtomicInteger();
        try (var host = new WebPlatformHost(config, (owner, surface) -> {
            assertTrue(owner.eventLoop().isPlatformThread());
            live.put(surface.surfaceId(), surface);
            return () -> {
                assertTrue(owner.eventLoop().isPlatformThread());
                assertSame(surface, live.remove(surface.surfaceId()));
                disposed.incrementAndGet();
            };
        })) {
            run(host, () -> {
                try (var first = new WebProbe(host); var second = new WebProbe(host)) {
                    var a = (Long) message(first, "hello").get("surfaceId");
                    var b = (Long) message(second, "hello").get("surfaceId");
                    assertNotEquals(a, b);
                    until(host, () -> host.connectedClientCount() == 2 && live.size() == 2);
                    first.abort();
                    until(host, () -> host.connectedClientCount() == 1 && disposed.get() == 1);
                    host.eventLoop().post(() -> live.get(b).setTitle("Still active"));
                    assertEquals("Still active", message(second, "window_title").get("title"));
                }
                until(host, () -> host.connectedClientCount() == 0 && disposed.get() == 2 && live.isEmpty());
            });
        }
    }

    /// Plain text commits still reach the IME listener in password mode while preedit updates remain blocked.
    @Test void passwordAcceptsPlainCommitOnly() {
        try (var host = new WebPlatformHost(); var surface = window(host)) {
            var ime = Objects.requireNonNull(surface.queryCapability(org.glavo.oruto.spi.ime.IMEInputCapability.class));
            var received = new java.util.concurrent.CopyOnWriteArrayList<org.glavo.oruto.spi.ime.IMEEvent>();
            run(host, () -> {
                ime.setListener(received::add);
                ime.setActive(true, org.glavo.oruto.spi.ime.IMEInputMode.PASSWORD);
                try (var tab = new WebProbe(host)) {
                    long id = ((Number) message(tab, "hello").get("surfaceId")).longValue();
                    tab.send("""
                            {"surfaceId":%d,"type":"ime","kind":"UPDATE_PREEDIT","text":"x",
                             "selectionStartUtf16":1,"selectionEndUtf16":1}
                            """.formatted(id));
                    tab.send("""
                            {"surfaceId":%d,"type":"ime","kind":"COMMIT","text":"p",
                             "selectionStartUtf16":1,"selectionEndUtf16":1}
                            """.formatted(id));
                    until(host, () -> received.size() == 1);
                    assertEquals(org.glavo.oruto.spi.ime.IMEEventKind.COMMIT, received.getFirst().kind());
                    assertEquals("p", received.getFirst().text());
                }
            });
        }
    }

    /// Accessibility tree JSON redacts PASSWORD and SENSITIVE values before leaving the server.
    @Test
    void a11yTreeRedactsSensitiveValues() throws Exception {
        try (var host = new WebPlatformHost(); var window = window(host)) {
            var a11y = Objects.requireNonNull(window.queryCapability(org.glavo.oruto.spi.a11y.AccessibilityCapability.class));
            var secret = new org.glavo.oruto.spi.a11y.A11yNodeSnapshot(1, org.glavo.oruto.spi.a11y.A11yRole.TEXT_FIELD,
                    "Pin", "1234", new org.glavo.oruto.base.geometry.Rect(0, 0, 80, 24),
                    org.glavo.oruto.spi.a11y.A11yFlag.PASSWORD.mask(), java.util.List.of(), 0d, 100d, 42d);
            run(host, () -> {
                a11y.setHandler(new org.glavo.oruto.spi.a11y.AccessibilityBridgeHandler() {
                    @Override public void onClientAttached() {}
                    @Override public void onClientDetached() {}
                    @Override public org.glavo.oruto.spi.a11y.A11yNodeSnapshot root() { return secret; }
                    @Override public org.glavo.oruto.spi.a11y.A11yNodeSnapshot node(long id) { return id == 1 ? secret : null; }
                    @Override public @Nullable Long focusedNodeId() { return 1L; }
                    @Override public @Nullable org.glavo.oruto.spi.a11y.A11yNodeSnapshot hitTest(float x, float y) { return secret; }
                    @Override public boolean setFocus(long id) { return true; }
                    @Override public boolean invokeDefaultAction(long id) { return false; }
                    @Override public boolean setTextValue(long id, String text) { return false; }
                    @Override public boolean setNumericValue(long id, double value) { return false; }
                    @Override public boolean realizeVirtualItem(long id, int index) { return false; }
                });
                try (var tab = new WebProbe(host)) {
                    long id = ((Number) message(tab, "hello").get("surfaceId")).longValue();
                    tab.send("""
                            {"surfaceId":%d,"type":"a11y_attach"}
                            """.formatted(id));
                    var tree = message(tab, "a11y_tree");
                    @SuppressWarnings("unchecked")
                    var nodes = (java.util.List<java.util.Map<String, Object>>) tree.get("nodes");
                    assertNull(nodes.getFirst().get("value"));
                    assertNull(nodes.getFirst().get("valueNow"));
                }
            });
        }
    }
}
