package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.component.M3Dialog;
import org.glavo.oruto.theme.material3.component.M3DialogWidget;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies M3 Full-Screen Dialog viewport coverage, top bar close/save actions, veto handling,
/// adaptive switching at 600dp, focus restoration, and DIALOG/MODAL semantics.
@NotNullByDefault
final class M3FullScreenDialogTest {

    private static Environment env() {
        return Material3Theme.light().environment().with(TextWidget.FONTS, M3TestFonts.chain());
    }

    @Test void fullScreenCoversViewportHandlesCloseVetoSaveAndFocusRestoration() {
        var open = Signal.ofBoolean(false);
        var allowClose = new AtomicBoolean(false);
        var confirmed = new AtomicInteger();
        var dismissed = new AtomicInteger();
        var trigger = ActionButtonWidget.of("Open", () -> open.set(true));

        var dialog = (M3DialogWidget) M3Dialog.controlledFullScreen(
                        open,
                        () -> {
                            dismissed.incrementAndGet();
                            open.set(false);
                        },
                        "Create Event",
                        Text.of("Body content"))
                .saveLabel("Create")
                .topBarActions(List.of(IconButton.of(StandardIcon.INFO, "Help", () -> {})))
                .onConfirm(confirmed::incrementAndGet)
                .onCloseRequest(allowClose::get)
                .materialize();

        try (var p = HeadlessTestPlatform.create(new Size(420f, 700f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(StackWidget.create().children(trigger, dialog), env());
            p.advanceTime(Duration.ofMillis(16));
            p.runtime().focusManager().requestFocus(new FocusTarget(trigger, null), FocusOrigin.KEYBOARD, true);

            open.set(true);
            p.advanceTime(Duration.ofMillis(50));

            // Verify inner full-screen frame exposes DIALOG + MODAL semantics without duplicating on outer wrapper.
            assertNotEquals(SemanticRole.DIALOG, dialog.semanticRole());
            try (var ignored = p.runtime().semanticsBus().subscribe(_ -> {})) {
                p.runtime().requestCommit(org.glavo.oruto.core.DirtyDomain.SEMANTICS);
                p.commit();
                var dialogNodes = p.runtime().semanticsBus().nodes().stream()
                        .filter(n -> n.role() == SemanticRole.DIALOG).toList();
                assertEquals(1, dialogNodes.size(), "Exactly one DIALOG semantic node must exist when open");
                assertTrue(dialogNodes.getFirst().hasFlag(SemanticFlag.MODAL));
            }
            var fullBounds = dialog.layoutGeometry().snappedLogicalBounds();
            assertEquals(420f, fullBounds.width(), 0.5f);
            assertEquals(700f, fullBounds.height(), 0.5f);

            // Veto blocks close.
            assertFalse(dialog.close());
            assertTrue(open.peek());
            assertEquals(0, dismissed.get());

            // Clicking Save invokes onConfirm and closes.
            var saveBtn = findButtonByName(dialog, "Create");
            assertNotNull(saveBtn, "Save button should be present in full-screen top bar");
            var saveRect = saveBtn.layoutGeometry().snappedLogicalBounds();
            p.click(saveRect.centerX(), saveRect.centerY());
            p.advanceTime(Duration.ofMillis(50));
            assertEquals(1, confirmed.get());
            assertEquals(1, dismissed.get());
            assertFalse(open.peek());
            assertEquals(trigger, p.runtime().focusManager().currentFocus().widget(),
                    "Focus should restore to opener after closing full-screen dialog");

            // Allow close and verify leading CLOSE icon dismisses.
            open.set(true);
            p.advanceTime(Duration.ofMillis(50));
            allowClose.set(true);
            var closeBtn = findButtonByName(dialog, "Close");
            assertNotNull(closeBtn);
            var closeRect = closeBtn.layoutGeometry().snappedLogicalBounds();
            p.click(closeRect.centerX(), closeRect.centerY());
            p.advanceTime(Duration.ofMillis(50));
            assertFalse(open.peek());
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }

    @Test void adaptiveFullScreenSwitchesAt600dp() {
        var open = Signal.ofBoolean(true);
        var dialogCompact = (M3DialogWidget) M3Dialog.controlled(
                        open, () -> open.set(false), "Edit", Text.of("Details"))
                .adaptiveFullScreen(true)
                .materialize();
        try (var p = HeadlessTestPlatform.create(new Size(480f, 640f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(StackWidget.create().children(dialogCompact), env());
            p.advanceTime(Duration.ofMillis(32));
            assertTrue(dialogCompact.isShowingFullScreen(), "Adaptive dialog should be full-screen below 600dp");
        }

        var dialogMedium = (M3DialogWidget) M3Dialog.controlled(
                        open, () -> open.set(false), "Edit", Text.of("Details"))
                .adaptiveFullScreen(true)
                .materialize();
        try (var p = HeadlessTestPlatform.create(new Size(720f, 640f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(StackWidget.create().children(dialogMedium), env());
            p.advanceTime(Duration.ofMillis(32));
            assertFalse(dialogMedium.isShowingFullScreen(), "Adaptive dialog should use centered modal at >= 600dp");
        }
    }

    private static Widget findButtonByName(Widget root, String name) {
        if ((root instanceof ActionButtonWidget || root instanceof IconButtonWidget)
                && root.semanticName().equals(name)) {
            return root;
        }
        for (var child : root.children()) {
            var found = findButtonByName(child, name);
            if (found != null) return found;
        }
        return null;
    }
}
