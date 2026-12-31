package org.glavo.oruto.example.gallery.tests;

import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.example.gallery.OrutoShowcase;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.terminal.DemoTerminalShell;
import org.glavo.oruto.terminal.TerminalSession;
import org.glavo.oruto.terminal.TerminalWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises the portable guest through the same controls used in desktop and browser builds.
@NotNullByDefault
final class GalleryTerminalTest {
    /// Returns the currently mounted endpoint, independent of its control parts.
    private static TerminalWidget terminal(UIRuntime runtime) {
        return Objects.requireNonNull(runtime.lastHitTestSnapshot()).entries().stream()
                .filter(e -> e.widget() instanceof TerminalWidget).map(e -> (TerminalWidget) e.widget())
                .findFirst().orElseThrow();
    }

    /// Command chips perform a round trip, and navigation releases the active guest.
    @Test void offlineWorkspace() throws IOException {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, 5, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    host.drainPending();
                    platform.commit();
                    var bar = platform.requireByTestTag("gallery.platform.tabs");
                    var tabs = platform.findAll(node -> node.role() == SemanticRole.TAB
                            && node.widgetNodeId() == bar.widgetNodeId());
                    assertTrue(tabs.size() >= 3);
                    platform.click(tabs.get(1));
                    host.drainPending();
                    platform.commit();
                    assertNull(platform.findByTestTag("terminal-native"));
                    assertNull(platform.findByTestTag("terminal-demo"));
                    var view = terminal(runtime);
                    var shell = view.session();
                    assertTrue(shell.isAlive());
                    assertTrue(shell.snapshot().text().contains("Oruto Demo Shell"));
                    platform.click(platform.requireByTestTag("terminal-progress"));
                    host.drainPending();
                    platform.commit();
                    assertEquals(64, shell.progress().peek().percent());
                    assertTrue(Objects.requireNonNull(runtime.lastHitTestSnapshot()).entries().stream()
                            .anyMatch(e -> "terminal-progress-bar".equals(e.widget().testTag())));
                    platform.click(platform.requireByTestTag("terminal-chart"));
                    assertTrue(shell.snapshot().text().contains("CPU"));
                    platform.click(platform.requireByTestTag("gallery.page.0"));
                    assertFalse(shell.isAlive());
                    assertFalse(view.isMounted());
                    assertNull(runtime.lastFailure());
                }
            });
        }
    }

    /// Launches a provided local shell by default without displaying demo command chips.
    @Test void launchesLocalShellByDefault() throws IOException {
        var clock = new AtomicLong();
        var launched = new TerminalSession[]{null};
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, 5, () -> {
                var shell = new DemoTerminalShell().command("localcheck", arg -> "LOCAL-OK");
                launched[0] = new TerminalSession(shell);
                return launched[0];
            }, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    host.drainPending();
                    platform.commit();
                    var bar = platform.requireByTestTag("gallery.platform.tabs");
                    var tabs = platform.findAll(node -> node.role() == SemanticRole.TAB
                            && node.widgetNodeId() == bar.widgetNodeId());
                    platform.click(tabs.get(1));
                    host.drainPending();
                    platform.commit();
                    assertNull(platform.findByTestTag("terminal-native"));
                    assertNull(platform.findByTestTag("terminal-demo"));
                    assertNull(platform.findByTestTag("terminal-progress"));
                    assertNotNull(launched[0]);
                    assertSame(launched[0], terminal(runtime).session());
                    assertTrue(launched[0].isAlive());
                    platform.click(platform.requireByTestTag("gallery.page.0"));
                    assertFalse(launched[0].isAlive());
                    assertNull(runtime.lastFailure());
                }
            });
        }
    }

    /// Falls back transparently to the in-process demo shell when launcher startup fails.
    @Test void failingLauncherFallsBackToDemoShell() throws IOException {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            OrutoShowcase.runHeadless(host, 5, () -> {
                throw new IOException("PTY unavailable");
            }, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    host.drainPending();
                    platform.commit();
                    var bar = platform.requireByTestTag("gallery.platform.tabs");
                    var tabs = platform.findAll(node -> node.role() == SemanticRole.TAB
                            && node.widgetNodeId() == bar.widgetNodeId());
                    platform.click(tabs.get(1));
                    host.drainPending();
                    platform.commit();
                    assertNull(platform.findByTestTag("terminal-native"));
                    assertNull(platform.findByTestTag("terminal-demo"));
                    assertNotNull(platform.findByTestTag("terminal-progress"));
                    assertTrue(terminal(runtime).session().snapshot().text().contains("Oruto Demo Shell"));
                    assertNull(runtime.lastFailure());
                }
            });
        }
    }

    /// The in-process guest accepts UTF-8 and custom handlers without requiring an operating system.
    @Test void customCommand() {
        var demo = new DemoTerminalShell().command("hello", name -> "Hello, " + name);
        try (var session = new TerminalSession(demo)) {
            session.sendInput("hello München\r\n");
            assertTrue(session.snapshot().text().contains("Hello, München"));
            session.sendInput("exit\r");
            assertFalse(demo.isAlive());
        }
    }
}
