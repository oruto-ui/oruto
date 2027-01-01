package org.glavo.oruto.app.swing.tests;

import org.glavo.oruto.app.swing.*;

import org.glavo.oruto.app.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.platform.swing.*;
import org.glavo.oruto.platform.swing.internal.SwingPixelStore;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.theme.ThemeAppearance;
import java.awt.GraphicsEnvironment;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.*;
import javax.swing.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/// Exercises full Oruto commits and Swing paints on the real event dispatch thread.
@NotNullByDefault
@Timeout(60)
class SwingEmbeddingTest {
    /// Initial logical panel size.
    private static final Size SIZE = new Size(300, 200);
    /// Popup positioned below a small owner rectangle.
    private static final PopupAnchor ANCHOR = new PopupAnchor(new Rect(1, 2, 30, 20),
            new Point(0, 0), PopupFlipRule.FLIP_BOTH);

    /// Selects the software presenter independently of installed platform modules.
    static AppLaunchConfig config() {
        return AppLaunchConfig.builder("Embedding", SIZE).backend("cpu").build();
    }

    /// Captures one synchronous Swing paint.
    private static BufferedImage paint(OrutoPanel panel) {
        var image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            panel.paint(graphics);
        } finally {
            graphics.dispose();
        }
        assertNull(panel.managedWindow().runtime().lastFailure());
        return image;
    }

    /// Returns the retained software buffer of one panel.
    private static SwingPixelStore store(OrutoPanel panel) {
        return (SwingPixelStore) Objects.requireNonNull(
                panel.managedWindow().surface().queryCapability(SoftwarePresentCapability.class));
    }

    /// Clicks a button in logical component coordinates.
    private static void click(OrutoPanel panel, Button button) {
        var bounds = button.layoutGeometry().logicalBounds();
        int x = Math.round(bounds.x() + bounds.width() / 2);
        int y = Math.round(bounds.y() + bounds.height() / 2);
        panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
                MouseEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1));
        panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(),
                0, x, y, 1, false, MouseEvent.BUTTON1));
    }

    /// Swing callbacks and two Oruto roots observe the same state before returning to the event queue.
    @Test void siblings() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var label = new JLabel();
            var count = Signal.of(0);
            var button = Button.of("Count", () -> {
                assertTrue(SwingUtilities.isEventDispatchThread());
                count.set(count.get() + 1);
                label.setText("Clicked");
            });
            try (var context = OrutoSwingContext.create(config())) {
                var first = context.createPanel(ctx -> ColumnWidget.create().children(button,
                        TextWidget.bind(() -> "First " + count.get())));
                var second = context.createPanel(ctx -> TextWidget.bind(() -> "Second " + count.get()));
                assertSame(context.context(), first.context());
                assertSame(first.context(), second.context());
                var a = paint(first);
                var b = paint(second);
                click(first, button);
                assertEquals(1, count.get());
                assertEquals("Clicked", label.getText());
                assertFalse(Arrays.equals(a.getRGB(0, 0, 300, 200, null, 0, 300),
                        paint(first).getRGB(0, 0, 300, 200, null, 0, 300)));
                assertFalse(Arrays.equals(b.getRGB(0, 0, 300, 200, null, 0, 300),
                        paint(second).getRGB(0, 0, 300, 200, null, 0, 300)));
                first.dispose();
                assertFalse(first.managedWindow().isOpen());
                assertTrue(second.managedWindow().isOpen());
                context.setSystemAppearance(new SystemAppearance(ColorScheme.LIGHT, false, false, null, 1.0f, true, false));
                assertEquals(ThemeAppearance.LIGHT, second.context().theme().peek().appearance());
                context.setSystemAppearance(new SystemAppearance(ColorScheme.DARK, false, false, null, 1.0f, true, false));
                assertEquals(ThemeAppearance.DARK, second.context().theme().peek().appearance());
                count.set(2);
                paint(second);
            }
        });
    }

    /// The first paint following a resize has the new backing extent, including the far corner.
    @Test void resize() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var panel = OrutoPanel.standalone(config(), ctx -> TextWidget.of("Resize"));
            try (panel) {
                var pixels = store(panel);
                int background = paint(panel).getRGB(299, 199);
                assertEquals(255, background >>> 24);
                assertEquals(300, pixels.width());
                assertEquals(200, pixels.height());
                panel.setSize(480, 320);
                var resized = paint(panel);
                assertEquals(480, pixels.width());
                assertEquals(320, pixels.height());
                assertEquals(background, resized.getRGB(479, 319));
                try (var popup = panel.managedWindow().session().openPopup(ANCHOR, new Size(90, 40),
                        TextWidget.of("Menu"))) {
                    assertNull(popup.runtime().lastFailure());
                }
            }
            assertFalse(panel.managedWindow().isOpen());
        });
    }

    /// Alternating worker frames repair only differences outside the new damage.
    @Test void dedicated() throws Exception {
        var worker = new CompletableFuture<Thread>();
        SwingUtilities.invokeAndWait(() -> {
            try (var context = OrutoSwingContext.create(config())) {
                var panel = context.createPanel(ctx -> TextWidget.of("Worker"), RenderThreadingMode.DEDICATED_RENDER_THREAD);
                var store = store(panel);
                panel.managedWindow().session().runOnPresentBarrier(() -> {
                    worker.complete(Thread.currentThread());
                    assertFalse(SwingUtilities.isEventDispatchThread());
                    assertEquals(300, store.width());
                    var word = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
                    try (var frame = Objects.requireNonNull(store.acquireFrame(300, 200))) {
                        frame.pixels().fill((byte) -1);
                        frame.present();
                    }
                    for (int x = 0; x < 3; x++) {
                        try (var frame = Objects.requireNonNull(store.acquireFrame(300, 200))) {
                            frame.pixels().set(word, x * 4L, 0xff112233 + x);
                            frame.presentExact(IntDamageRegion.of(new IntRect(x, 0, 1, 1)));
                            if (x > 0) assertEquals(4L, frame.lastSyncedBytes());
                        }
                    }
                });
                var result = new BufferedImage(300, 200, BufferedImage.TYPE_INT_ARGB);
                var graphics = result.createGraphics();
                try {
                    store.draw(graphics, 300, 200);
                } finally {
                    graphics.dispose();
                }
                for (int x = 0; x < 3; x++) assertEquals(0xff112233 + x, result.getRGB(x, 0));
                assertEquals(0xffffffff, result.getRGB(299, 199));
                assertNull(panel.managedWindow().runtime().lastFailure());
            }
        });
        assertTrue(worker.get(2, TimeUnit.SECONDS).join(Duration.ofSeconds(2)));
    }

    /// A caller-owned render pool survives panel retirement and can be reused by another sibling.
    @Test void mixedModes() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try (var pool = RenderExecutor.sharedPool(1); var context = OrutoSwingContext.create(config())) {
                var inline = context.createPanel(ctx -> TextWidget.of("Inline"));
                inline.managedWindow().session().runOnPresentBarrier(() ->
                        assertTrue(SwingUtilities.isEventDispatchThread()));
                for (int i = 0; i < 2; i++) {
                    try (var pooled = context.createPanel(ctx -> TextWidget.of("Pooled"), pool)) {
                        var pixels = store(pooled);
                        pooled.managedWindow().session().runOnPresentBarrier(() -> {
                            assertFalse(SwingUtilities.isEventDispatchThread());
                            assertEquals(300, pixels.width());
                        });
                        assertNull(pooled.managedWindow().runtime().lastFailure());
                    }
                }
                assertTrue(inline.managedWindow().isOpen());
                paint(inline);
            }
        });
    }

    /// Shared assets outlive the Swing application when another UI writer is still attached.
    @Test void sharedAssets() throws Exception {
        try (var shared = new SharedAppAssets(null, org.glavo.oruto.image.ImageCodecRegistry.createDefault());
             var executor = Executors.newSingleThreadExecutor()) {
            var config = AppLaunchConfig.builder("Shared", SIZE).sharedAssets(shared).build();
            var background = executor.submit(() -> {
                var text = Signal.of("Background");
                try (var host = new VirtualOutputHost();
                     var session = OrutoApp.attach(host, config, ctx -> TextWidget.bind(text::get))) {
                    var other = session.context();
                    assertSame(shared.fontManager(), other.assets().fontManager());
                    var window = other.primaryWindow();
                    long before = window.session().presentationCount();
                    SwingUtilities.invokeAndWait(() -> {
                        try (var context = OrutoSwingContext.create(config)) {
                            assertNotSame(other, context.context());
                            assertSame(shared.fontManager(), context.context().assets().fontManager());
                            paint(context.createPanel(ctx -> TextWidget.of("Swing")));
                        }
                    });
                    text.set("Still running");
                    session.commitAll();
                    assertTrue(window.session().presentationCount() > before);
                    assertNull(window.runtime().lastFailure());
                }
                return null;
            });
            background.get(45, TimeUnit.SECONDS);
        }
    }

    /// A native popup does not take keyboard focus from the embedding frame.
    @Test void nativePopup() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            var frame = new JFrame();
            try (var panel = OrutoPanel.standalone(config(), ctx -> TextWidget.of("Owner"))) {
                frame.setContentPane(panel);
                frame.pack();
                frame.setVisible(true);
                try (var popup = panel.managedWindow().surface().createPopup(ANCHOR, new Size(80, 40))) {
                    assertEquals(ANCHOR, popup.anchor());
                    assertTrue(Arrays.stream(frame.getOwnedWindows()).anyMatch(window ->
                            window instanceof JWindow && window.isShowing() && !window.getFocusableWindowState()));
                }
                panel.setVisible(false);
                assertEquals(SurfaceLifecycleState.OCCLUDED, panel.managedWindow().surface().lifecycleState());
            } finally {
                frame.dispose();
            }
        });
    }
}
