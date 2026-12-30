package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.*;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.theme.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.glavo.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises composed controls through the same input and semantics paths as desktop hosts.
@NotNullByDefault
final class FeedbackAndOverlayWidgetsTest {
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(420, 360), 1, Color.WHITE);
    }

    private static SemanticNode button(HeadlessTestPlatform app, String title) {
        return requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, title), title);
    }

    @Test void popoverDismissalAndFocus() {
        try (var app = host()) {
            var calls = new AtomicInteger();
            var anchor = ActionButtonWidget.of("Open");
            var outside = ActionButtonWidget.of("Elsewhere");
            var inner = ActionButtonWidget.of("Apply", calls::incrementAndGet);
            var popup = PopoverWidget.of(anchor, inner);
            anchor.onClick(popup::toggle);
            app.mount(RowWidget.create().gap(175).children(popup, outside));
            app.click(button(app, "Open"));
            assertTrue(popup.isOpen());
            var focus = app.runtime().focusManager();
            assertEquals(new FocusTarget(inner), focus.currentFocus());
            app.click(button(app, "Apply"));
            assertEquals(1, calls.get());
            assertTrue(popup.isOpen());
            app.pressKey(ESCAPE, 0, null);
            assertFalse(popup.isOpen());
            assertEquals(new FocusTarget(anchor), focus.currentFocus());
            app.click(button(app, "Open"));
            app.click(button(app, "Elsewhere"));
            assertFalse(popup.isOpen());
            assertEquals(new FocusTarget(outside), focus.currentFocus());
            app.click(button(app, "Open"));
            app.click(button(app, "Open"));
            assertFalse(popup.isOpen());
        }
    }

    @Test void initiallyOpenAndNestedChoice() {
        try (var app = host()) {
            var choice = ComboBoxWidget.of(List.of("Red", "Green"), "Red");
            var popup = PopoverWidget.of(ActionButtonWidget.of("Open"), choice);
            popup.open();
            app.mount(ColumnWidget.create().children(popup));
            app.commit();
            assertEquals(new FocusTarget(choice), app.runtime().focusManager().currentFocus());
            app.pressKey(ENTER, 0, null);
            assertTrue(choice.isExpanded());
            app.pressKey(ESCAPE, 0, null);
            assertFalse(choice.isExpanded());
            assertTrue(popup.isOpen());
            app.pressKey(ESCAPE, 0, null);
            assertFalse(popup.isOpen());
        }
    }

    @Test void controlledAndFlipped() {
        for (var mode : WritingMode.values()) try (var app = host()) {
            var open = Signal.ofBoolean(false);
            var calls = new AtomicInteger();
            var popup = PopoverWidget.controlled(ActionButtonWidget.of("Open"), open, value -> {
                calls.incrementAndGet();
                open.set(value);
            }, () -> ActionButtonWidget.of("Inside")).padding(12, 12);
            app.mount(ColumnWidget.create().mainAxisAlignment(MainAxisAlignment.END)
                    .crossAxisAlignment(CrossAxisAlignment.END).children(popup),
                    Environment.empty().with(Environment.WRITING_MODE, mode).with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            open.set(true);
            app.commit();
            var a = button(app, "Open").bounds();
            var r = button(app, "Inside").bounds();
            assertTrue(r.x() >= 8 && r.y() >= 8 && r.maxX() <= 412 && r.maxY() <= 352, r::toString);
            if (!mode.isVertical()) assertTrue(r.maxY() < a.y());
            app.pressKey(ESCAPE, 0, null);
            assertFalse(open.peek());
            assertEquals(1, calls.get());
        }
    }

    @Test void badgeAndDivider() {
        for (var mode : WritingMode.values()) try (var app = host()) {
            var count = Signal.ofInt(120);
            var badge = BadgeWidget.count(count, 99);
            var divider = DividerWidget.auto().label("Group").inset(4);
            app.mount(FlexWidget.create(FlexDirection.BLOCK).children(divider, badge),
                    Environment.empty().with(Environment.WRITING_MODE, mode));
            var rect = requireNonNull(app.findByRoleAndName(SemanticRole.SEPARATOR, "Group")).bounds();
            assertEquals(mode.isVertical(), rect.height() > rect.width());
            assertNotNull(app.findByRoleAndName(SemanticRole.STATUS, "99+"));
            count.set(0);
            app.commit();
            assertNull(app.findByRoleAndName(SemanticRole.STATUS, "99+"));
            assertEquals(0, requireNonNull(badge.layoutGeometry()).snappedLogicalBounds().width());
        }
    }

    @Test void tagActionsAndWrapping() {
        try (var app = host()) {
            var removed = new AtomicInteger();
            var first = TagWidget.of("Alpha").selectable(false, ignored -> {}).removable(removed::incrementAndGet);
            var second = TagWidget.of("Beta").selectable(true, ignored -> {});
            app.mount(ColumnWidget.create().children(BoxWidget.create().width(90).child(TagGroupWidget.of(first, second))));
            var alpha = requireNonNull(app.findByRoleAndName(SemanticRole.CHECKBOX, "Alpha"));
            var beta = requireNonNull(app.findByRoleAndName(SemanticRole.CHECKBOX, "Beta"));
            assertTrue(beta.bounds().y() >= alpha.bounds().maxY());
            app.click(alpha);
            assertTrue(requireNonNull(app.findByRoleAndName(SemanticRole.CHECKBOX, "Alpha")).hasFlag(SemanticFlag.CHECKED));
            app.pressKey(SPACE, 0, null);
            assertFalse(requireNonNull(app.findByRoleAndName(SemanticRole.CHECKBOX, "Alpha")).hasFlag(SemanticFlag.CHECKED));
            app.pressKey(DELETE, 0, null);
            app.pressKey(BACKSPACE, 0, null);
            app.click(button(app, "Remove Alpha"));
            assertEquals(3, removed.get());
        }
    }

    @Test void logicalWrapping() {
        for (var mode : WritingMode.values()) try (var app = host()) {
            var tags = TagGroupWidget.of(TagWidget.of("First"), TagWidget.of("Second"), TagWidget.of("Third"));
            var box = mode.isVertical() ? BoxWidget.create().height(84) : BoxWidget.create().width(84);
            app.mount(ColumnWidget.create().children(box.child(tags)), Environment.empty()
                    .with(Environment.WRITING_MODE, mode).with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            var a = requireNonNull(app.findByRoleAndName(SemanticRole.TEXT, "First")).bounds();
            var b = requireNonNull(app.findByRoleAndName(SemanticRole.TEXT, "Second")).bounds();
            switch (mode) {
                case VERTICAL_LR -> assertTrue(b.x() >= a.maxX());
                case VERTICAL_RL -> assertTrue(b.maxX() <= a.x());
                case HORIZONTAL_TB -> {
                    assertTrue(b.y() >= a.maxY());
                    assertEquals(a.maxX(), b.maxX());
                }
            }
        }
    }

    @Test void notifications() {
        for (var tone : Tone.values()) try (var app = host()) {
            var calls = new AtomicInteger();
            var alert = InlineAlertWidget.of(tone, "Update", "Check settings").action("Details", calls::incrementAndGet)
                    .dismissible(calls::incrementAndGet);
            app.mount(ColumnWidget.create().children(alert));
            var role = tone == Tone.NEGATIVE || tone == Tone.WARNING ? SemanticRole.ALERT : SemanticRole.STATUS;
            assertNotNull(app.findByRoleAndName(role, "Update"));
            app.click(button(app, "Details"));
            app.click(button(app, "Dismiss"));
            assertEquals(2, calls.get());
        }
    }

    @Test void collapsedPath() {
        try (var app = host()) {
            var calls = new AtomicInteger();
            app.mount(ColumnWidget.create().children(BreadcrumbWidget.of(BreadcrumbItem.of("Root", calls::incrementAndGet),
                    BreadcrumbItem.of("Hidden", calls::incrementAndGet), BreadcrumbItem.current("Here")).maxVisible(2)));
            app.click(button(app, "Root"));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.MENU, "...")));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "Hidden")));
            assertEquals(2, calls.get());
        }
    }

    private static List<AccordionItem> items() {
        return List.of(AccordionItem.of("a", "Alpha", () -> ActionButtonWidget.of("First")),
                AccordionItem.of("b", "Beta", BoxWidget.create()).disabled(true),
                AccordionItem.of("c", "Gamma", () -> ActionButtonWidget.of("Last")));
    }

    @Test void accordionNavigation() {
        try (var app = host()) {
            app.mount(AccordionWidget.of(items()).initiallyExpanded("a").allowCollapseAll(false));
            app.click(button(app, "Alpha"));
            assertTrue(button(app, "Alpha").hasFlag(SemanticFlag.EXPANDED));
            app.pressKey(DOWN, 0, null);
            app.pressKey(ENTER, 0, null);
            assertFalse(button(app, "Alpha").hasFlag(SemanticFlag.EXPANDED));
            assertTrue(button(app, "Gamma").hasFlag(SemanticFlag.EXPANDED));
            for (var key : List.of(UP, END, HOME)) {
                app.pressKey(key, 0, null);
                var target = requireNonNull(app.runtime().focusManager().currentFocus());
                assertEquals(key == END ? "Gamma" : "Alpha", target.widget().semanticName());
            }
        }
        try (var app = host()) {
            var open = Signal.of(Set.of("a"));
            app.mount(AccordionWidget.controlled(items(), open, open::set).allowMultiple(true).keepMounted(true));
            app.click(button(app, "Gamma"));
            assertEquals(Set.of("a", "c"), open.peek());
        }
    }

    @Test void verticalHeaderNavigation() {
        for (var mode : List.of(WritingMode.VERTICAL_LR, WritingMode.VERTICAL_RL)) try (var app = host()) {
            app.mount(AccordionWidget.of(items()), Environment.empty().with(Environment.WRITING_MODE, mode));
            app.click(button(app, "Alpha"));
            app.pressKey(mode == WritingMode.VERTICAL_LR ? RIGHT : LEFT, 0, null);
            assertEquals("Gamma", requireNonNull(app.runtime().focusManager().currentFocus()).widget().semanticName());
            app.pressKey(SPACE, 0, null);
            assertTrue(button(app, "Gamma").hasFlag(SemanticFlag.EXPANDED));
            assertFalse(button(app, "Alpha").hasFlag(SemanticFlag.EXPANDED));
        }
    }

    @Test void renderAcrossThemesAndAxes() {
        for (var theme : List.of(Themes.dark(), Themes.light(), Themes.highContrast())) {
            for (var mode : WritingMode.values()) try (var app = host()) {
                app.mount(FlexWidget.create(FlexDirection.BLOCK).gap(6).children(
                        BadgeWidget.dot(Tone.POSITIVE), BadgeWidget.of("Ready", Tone.ACCENT).variant(BadgeVariant.SOLID),
                        BadgeWidget.of("Info").variant(BadgeVariant.OUTLINE), DividerWidget.auto(),
                        TagGroupWidget.of(TagWidget.of("Mode").selectable(true, ignored -> {}), TagWidget.of("Filter")),
                        InlineAlertWidget.of(Tone.WARNING, "Alert"), AccordionWidget.of(items())),
                        Environment.empty().with(Theme.KEY, theme).with(Environment.WRITING_MODE, mode));
                assertTrue(app.renderPNG(SceneRenderResources.EMPTY).length > 100);
            }
        }
    }
}
