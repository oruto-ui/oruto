package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.AccordionWidget;
import org.glavo.oruto.widgets.AccordionItem;
import org.glavo.oruto.widgets.DialogWidget;
import org.glavo.oruto.widgets.DisclosureWidget;
import org.glavo.oruto.widgets.DrawerWidget;
import org.glavo.oruto.widgets.DrawerSide;
import org.glavo.oruto.widgets.ModalWidget;
import org.glavo.oruto.widgets.NumberFieldWidget;
import org.glavo.oruto.widgets.PopoverWidget;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.junit.jupiter.api.Test;

/// Verifies Slice 106D retained-widget mutability contract (zero silent post-mount drops).
final class WidgetMutabilityContractTest {
    private static Environment env() {
        return Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
    }

    @Test
    void preMountOnlySettersRejectPostMountMutation() {
        var popover = PopoverWidget.of(TextWidget.of("anchor"), TextWidget.of("body"));
        var dialog = DialogWidget.of("Title", TextWidget.of("body"));
        var disclosure = DisclosureWidget.of("More", TextWidget.of("body"));
        var drawer = DrawerWidget.of("Side", TextWidget.of("body"));
        var modal = ModalWidget.of(TextWidget.of("body"));
        var accordion = AccordionWidget.of(List.of(AccordionItem.of("a", "A", TextWidget.of("body"))));
        var number = NumberFieldWidget.of(5);

        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(640, 480), 1f, Color.WHITE);
            var root = org.glavo.oruto.core.widgets.ColumnWidget.create()
                    .children(popover, dialog, disclosure, drawer, modal, accordion, number);
            runtime.mount(root, env());
            runtime.commitFrame(0);

            assertThrows(IllegalStateException.class, () -> popover.placement(PopoverPlacement.TOP_START));
            assertThrows(IllegalStateException.class, () -> popover.padding(8, 8));
            assertThrows(IllegalStateException.class, () -> dialog.actions("Yes", "No"));
            assertThrows(IllegalStateException.class, () -> dialog.autoFocusCancel(true));
            assertThrows(IllegalStateException.class, () -> disclosure.keepMounted(true));
            assertThrows(IllegalStateException.class, () -> drawer.side(DrawerSide.END));
            assertThrows(IllegalStateException.class, () -> drawer.extent(300));
            assertThrows(IllegalStateException.class, () -> modal.framed(false));
            assertThrows(IllegalStateException.class, () -> modal.maxWidth(200));
            assertThrows(IllegalStateException.class, () -> accordion.allowMultiple(true));
            assertThrows(IllegalStateException.class, () -> number.suffix("px"));
            assertThrows(IllegalStateException.class, () -> number.size(ControlSize.S));

            // Live-mutable setters succeed in IDLE phase without throwing.
            assertDoesNotThrow(() -> number.range(0, 100));
            assertDoesNotThrow(() -> number.step(2));
            assertDoesNotThrow(() -> popover.dismissOnEscape(false));
            assertDoesNotThrow(() -> modal.dismissOnBackdropClick(false));
        }
    }
}
