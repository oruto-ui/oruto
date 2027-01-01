package org.glavo.oruto.widgets.tests;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.HyperlinkButton;
import org.glavo.oruto.widgets.HyperlinkButtonWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.NumberField;
import org.glavo.oruto.widgets.NumberFieldSpinMode;
import org.glavo.oruto.widgets.NumberFieldWidget;
import org.glavo.oruto.widgets.SplitButton;
import org.glavo.oruto.widgets.SplitButtonWidget;
import org.glavo.oruto.widgets.ToggleButton;
import org.glavo.oruto.widgets.ToggleButtonWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link HyperlinkButtonWidget}, {@link ToggleButtonWidget}, {@link SplitButtonWidget},
/// and {@link NumberFieldSpinMode} behaviors, semantics, and non-focus-stealing steppers.
@NotNullByDefault
final class ButtonsAndNumberSpinTest {
    @Test
    void hyperlinkLaunchesUriRespectsCustomClickAndVisitedState() {
        var launched = new AtomicReference<URI>();
        var customClicks = new AtomicInteger();
        var visited = Signal.ofBoolean(false);
        var uri = URI.create("https://oruto.dev/docs");
        DesktopLaunchCapability launcher = new DesktopLaunchCapability() {
            @Override public CompletableFuture<Boolean> openURI(URI target) {
                launched.set(target);
                return CompletableFuture.completedFuture(true);
            }
            @Override public CompletableFuture<Boolean> openPath(Path path) {
                return CompletableFuture.completedFuture(false);
            }
            @Override public CompletableFuture<Boolean> revealInFileManager(Path path) {
                return CompletableFuture.completedFuture(false);
            }
        };
        var uriLink = (HyperlinkButtonWidget) HyperlinkButton.of("Docs", uri)
                .underlineOnHoverOnly(false)
                .materialize();
        var customLink = HyperlinkButtonWidget.of("Custom", uri)
                .onClick(customClicks::incrementAndGet)
                .visited(visited);
        var hybrid = (HyperlinkButtonWidget) HyperlinkButton.of("Hybrid Link", Box.create().size(64, 18),
                customClicks::incrementAndGet).materialize();

        var root = ColumnWidget.create().children(uriLink, customLink, hybrid);
        try (var app = HeadlessTestPlatform.create(new Size(320, 200), 1f, Color.WHITE)) {
            app.mount(root, Themes.light().environment().with(Environment.DESKTOP_LAUNCH, launcher));
            var docsNode = requireNonNull(app.findByRoleAndName(SemanticRole.LINK, "Docs"));
            assertTrue(docsNode.actions().contains(SemanticAction.CLICK));

            app.performAction(docsNode, SemanticAction.CLICK);
            assertEquals(uri, launched.get());
            assertTrue(uriLink.isVisited());

            launched.set(null);
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.LINK, "Custom")));
            assertNull(launched.get(), "Custom onClick must override automatic URI launch");
            assertEquals(1, customClicks.get());
            assertFalse(customLink.isVisited(), "External visited signal must not be mutated automatically");
            visited.set(true);
            app.commit();
            assertTrue(customLink.isVisited());

            var hybridNode = requireNonNull(app.findByRoleAndName(SemanticRole.LINK, "Hybrid Link"));
            app.runtime().focusManager().requestFocus(new FocusTarget(hybrid), FocusOrigin.KEYBOARD);
            app.runtime().inputDispatcher().dispatchConsumed(
                    new KeyEvent(KeyAction.DOWN, PhysicalKey.ENTER, null, null, false, null, 0, 0L));
            app.runtime().inputDispatcher().dispatchConsumed(
                    new KeyEvent(KeyAction.UP, PhysicalKey.ENTER, null, null, false, null, 0, 0L));
            assertEquals(2, customClicks.get());
            assertNotNull(hybridNode);

            try (var pixels = app.renderPixels(SceneRenderResources.EMPTY)) {
                assertTrue(pixels.byteSize() > 0);
            }
        }
    }

    @Test
    void toggleButtonSupportsBooleanTriStateAndHybridContent() {
        var controlledState = Signal.ofBoolean(false);
        var triState = Signal.of(CheckState.INDETERMINATE);
        var toggled = new AtomicInteger();

        var uncontrolled = (ToggleButtonWidget) ToggleButton.of("Pin", false, _ -> toggled.incrementAndGet())
                .materialize();
        var controlled = (ToggleButtonWidget) ToggleButton.controlled(
                controlledState, controlledState::set, "Bold").materialize();
        var tri = (ToggleButtonWidget) ToggleButton.triStateControlled(
                "Filter", triState, triState::set).materialize();
        var hybrid = (ToggleButtonWidget) ToggleButton.of("Star", Box.create().size(48, 18), false, _ -> {})
                .materialize();

        var root = ColumnWidget.create().children(uncontrolled, controlled, tri, hybrid);
        try (var app = HeadlessTestPlatform.create(new Size(320, 260), 1f, Color.WHITE)) {
            app.mount(root, Themes.light().environment());

            var pinNode = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Pin"));
            assertFalse(pinNode.hasFlag(SemanticFlag.CHECKED));
            app.click(pinNode);
            assertTrue(uncontrolled.isChecked());
            assertEquals(1, toggled.get());
            assertTrue(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Pin")).hasFlag(SemanticFlag.CHECKED));

            var boldNode = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Bold"));
            app.performAction(boldNode, SemanticAction.CLICK);
            app.commit();
            assertTrue(controlledState.peek());
            assertTrue(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Bold")).hasFlag(SemanticFlag.CHECKED));

            var filterNode = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Filter"));
            assertTrue(filterNode.hasFlag(SemanticFlag.MIXED));
            app.click(filterNode);
            app.commit();
            assertEquals(CheckState.CHECKED, triState.peek());
            assertTrue(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Filter")).hasFlag(SemanticFlag.CHECKED));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Filter")));
            app.commit();
            assertEquals(CheckState.UNCHECKED, triState.peek());

            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Star")));
            assertTrue(hybrid.isChecked());

            try (var pixels = app.renderPixels(SceneRenderResources.EMPTY)) {
                assertTrue(pixels.byteSize() > 0);
            }
        }
    }

    @Test
    void splitButtonSupportsPrimaryMenuToggleAltDownEscapeAndOutsideDismiss() {
        var primaryClicks = new AtomicInteger();
        var itemClicks = new AtomicInteger();
        var checked = Signal.ofBoolean(false);
        var expanded = Signal.ofBoolean(false);

        var split = (SplitButtonWidget) SplitButton.controlled(
                        expanded, expanded::set, "Run", primaryClicks::incrementAndGet,
                        List.of(MenuItem.of("Run Debug", itemClicks::incrementAndGet)))
                .checked(checked, checked::set)
                .trailingAccessibleName("Run options")
                .materialize();
        var outside = Box.create().size(120, 40).materialize();
        var root = ColumnWidget.create().children(split, outside);

        try (var app = HeadlessTestPlatform.create(new Size(360, 260), 1f, Color.WHITE)) {
            app.mount(root, Themes.light().environment());

            var primaryNode = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Run"));
            var menuNode = requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Run options"));
            assertTrue(primaryNode.actions().contains(SemanticAction.CLICK));
            assertTrue(menuNode.actions().contains(SemanticAction.CLICK));

            app.click(primaryNode);
            app.commit();
            assertEquals(1, primaryClicks.get());
            assertTrue(checked.peek());
            assertTrue(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Run")).hasFlag(SemanticFlag.CHECKED));
            assertFalse(expanded.peek());

            // Open via Alt+Down while focused on primary segment, then dismiss with Escape restoring focus.
            app.runtime().focusManager().requestFocus(new FocusTarget(split.bar(), SplitButtonWidget.PRIMARY_PART),
                    FocusOrigin.KEYBOARD);
            app.runtime().inputDispatcher().dispatchConsumed(
                    new KeyEvent(KeyAction.DOWN, PhysicalKey.DOWN, null, null, false, null, KeyEvent.ALT, 0L));
            app.commit();
            assertTrue(expanded.peek());
            assertTrue(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Run options"))
                    .hasFlag(SemanticFlag.EXPANDED));
            app.runtime().inputDispatcher().dispatchConsumed(
                    new KeyEvent(KeyAction.DOWN, PhysicalKey.ESCAPE, null, null, false, null, 0, 0L));
            app.commit();
            assertFalse(expanded.peek());
            assertEquals(split.bar(), requireNonNull(app.runtime().focusManager().currentFocus()).widget());
            assertEquals(SplitButtonWidget.PRIMARY_PART, requireNonNull(app.runtime().focusManager().currentFocus()).partId());

            // Re-open via semantic CLICK on MENU_PART and select menu item.
            app.performAction(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Run options")),
                    SemanticAction.CLICK);
            app.commit();
            assertTrue(expanded.peek());
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Run Debug")));
            app.commit();
            assertEquals(1, itemClicks.get());
            assertFalse(expanded.peek());

            // Re-open and dismiss via outside click.
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Run options")));
            app.commit();
            assertTrue(expanded.peek());
            var outsidePos = requireNonNull(outside.layoutGeometry()).snappedLogicalBounds();
            app.click(outsidePos.centerX(), outsidePos.centerY());
            app.commit();
            assertFalse(expanded.peek());

            try (var pixels = app.renderPixels(SceneRenderResources.EMPTY)) {
                assertTrue(pixels.byteSize() > 0);
            }
        }
    }

    @Test
    void numberFieldSpinModesPreserveTextInputFocus() {
        var inline = (NumberFieldWidget) NumberField.of(5).range(0, 10).step(1)
                .spinMode(NumberFieldSpinMode.INLINE).materialize();
        var compact = (NumberFieldWidget) NumberField.of(5).range(0, 10).step(1)
                .spinMode(NumberFieldSpinMode.COMPACT).materialize();
        var hidden = (NumberFieldWidget) NumberField.of(5).range(0, 10).step(1)
                .spinMode(NumberFieldSpinMode.HIDDEN).materialize();

        try (var app = HeadlessTestPlatform.create(new Size(300, 120), 1f, Color.WHITE)) {
            app.mount(inline, Themes.light().environment());
            app.runtime().focusManager().requestFocus(new FocusTarget(inline.input()), FocusOrigin.KEYBOARD);
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Increment")));
            assertEquals(6.0, inline.value(), 1e-6);
            assertEquals(inline.input(), requireNonNull(app.runtime().focusManager().currentFocus()).widget(),
                    "INLINE stepper must not steal keyboard focus from TextInput");
        }

        try (var app = HeadlessTestPlatform.create(new Size(300, 120), 1f, Color.WHITE)) {
            app.mount(compact, Themes.light().environment());
            app.runtime().focusManager().requestFocus(new FocusTarget(compact.input()), FocusOrigin.KEYBOARD);
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Increment")));
            assertEquals(6.0, compact.value(), 1e-6);
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Decrement")));
            assertEquals(5.0, compact.value(), 1e-6);
            assertEquals(compact.input(), requireNonNull(app.runtime().focusManager().currentFocus()).widget(),
                    "COMPACT stepper must not steal keyboard focus from TextInput");
            try (var pixels = app.renderPixels(SceneRenderResources.EMPTY)) {
                assertTrue(pixels.byteSize() > 0);
            }
        }

        try (var app = HeadlessTestPlatform.create(new Size(300, 120), 1f, Color.WHITE)) {
            app.mount(hidden, Themes.light().environment());
            assertNull(app.findByRoleAndName(SemanticRole.BUTTON, "Increment"));
            assertNull(app.findByRoleAndName(SemanticRole.BUTTON, "Decrement"));
            app.runtime().focusManager().requestFocus(new FocusTarget(hidden.input()), FocusOrigin.KEYBOARD);
            app.runtime().inputDispatcher().dispatchConsumed(
                    new KeyEvent(KeyAction.DOWN, PhysicalKey.UP, null, null, false, null, 0, 0L));
            assertEquals(6.0, hidden.value(), 1e-6);
        }
    }
}
