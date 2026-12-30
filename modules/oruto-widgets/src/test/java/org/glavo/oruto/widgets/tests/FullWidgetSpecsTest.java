package org.glavo.oruto.widgets.tests;

import static org.glavo.oruto.widgets.UI.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.DisclosureController;
import org.glavo.oruto.widgets.RadioOption;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TeachingTipController;
import org.glavo.oruto.widgets.TextInputController;
import org.junit.jupiter.api.Test;

/// Tests Slice 106D full desktop WidgetSpec suite and repeated materialization.
final class FullWidgetSpecsTest {
    private static Environment env() {
        return Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
    }

    @Test
    void formInputAndNavigationSpecsMaterializeTwiceAndBindReactively() {
        var textCtrl = new TextInputController("hello");
        var number = Signal.of(12.5);
        var check = Signal.of(CheckState.UNCHECKED);
        var toggle = Signal.ofBoolean(true);
        var sliderVal = Signal.of(0.5);
        var comboVal = Signal.of("A");
        var radioVal = Signal.of("one");
        var tabKey = Signal.of("t1");
        var disclosureCtrl = new DisclosureController(false);
        var tipCtrl = new TeachingTipController();
        var numeric = Signal.of("42.0");

        var form = column(
                textField(textCtrl).placeholder("Name").clearable(true),
                numberField(number, number::set).range(0, 100).adaptiveStep(true).evaluateExpressions(true),
                checkbox("Agree", check, check::set),
                toggleSwitch("Enabled", toggle, toggle::set),
                slider(0, 1, 0.1, sliderVal, sliderVal::set),
                comboBox(List.of("A", "B"), s -> s, comboVal, comboVal::set),
                radioGroup(List.of(new RadioOption<>("one", "One"), new RadioOption<>("two", "Two")),
                        radioVal, radioVal::set),
                tabs(List.of(
                        TabItem.of("t1", "Tab 1", () -> text("First").materialize()),
                        TabItem.of("t2", "Tab 2", () -> text("Second").materialize())
                ), tabKey, tabKey::set),
                disclosure(disclosureCtrl, "Details", () -> text("Hidden")),
                numericText(numeric),
                splitHorizontal(text("Left"), text("Right")),
                teachingTip(tipCtrl, "Tip", "Helpful callout")
        ).gap(8);

        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(800, 900), 1f, Color.WHITE);
            runtime.mount(form, env());
            runtime.commitFrame(0);

            assertTrue(textCtrl.isAttached());
            assertTrue(disclosureCtrl.isAttached());
            assertTrue(tipCtrl.isAttached());

            textCtrl.setText("world");
            number.set(25.0);
            toggle.set(false);
            numeric.set("99.5");
            disclosureCtrl.open();
            tipCtrl.open();
            runtime.commitFrame(16_000_000L);

            assertEquals("world", textCtrl.text());
            assertTrue(disclosureCtrl.isOpen());
            assertTrue(tipCtrl.isOpen());
        }

        // Stateless subset can be materialized repeatedly into sibling branches without conflict.
        var reusable = row(
                numberField(10).range(0, 50),
                checkbox("Option", CheckState.CHECKED),
                toggleSwitch("Flag", false),
                slider(0, 10, 1, 5),
                numericText("123")
        );
        var pair = column(reusable, reusable).materialize();
        try (var runtime = new UIRuntime()) {
            runtime.configureViewport(new Size(800, 400), 1f, Color.WHITE);
            runtime.mount(pair, env());
            assertDoesNotThrow(() -> runtime.commitFrame(0));
            assertEquals(2, pair.children().size());
        }
    }
}
