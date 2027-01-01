package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.Locale;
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
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.DefaultWidgetSkins;
import org.glavo.oruto.widgets.PinInputWidget;
import org.glavo.oruto.widgets.TagInputWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link TagInputWidget} and {@link PinInputWidget} editing, validation, paste splitting,
/// masking, and completion behaviors.
@NotNullByDefault
final class TagInputAndPinInputTest {
    private static Environment env() {
        return DefaultWidgetSkins.apply(Theme.from(Environment.empty())).environment()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.REDUCED_MOTION, true);
    }

    private static KeyEvent keyDown(PhysicalKey key, String text, int mods) {
        return new KeyEvent(KeyAction.DOWN, key, null, null, false, text, mods, 1L);
    }

    @Test void tagInputSupportsDelimitersPasteDuplicateLimitValidationAndBackspace() {
        var tags = Signal.<@org.jetbrains.annotations.Unmodifiable List<String>>of(List.of("java"));
        var widget = TagInputWidget.controlled(tags, tags::set)
                .delimiters(",;")
                .maxTags(4)
                .validator(t -> t.length() < 2 ? "Too short" : null)
                .suggestions(q -> List.of("vulkan", "metal"));

        try (var h = HeadlessTestPlatform.create(new Size(420f, 240f), 1f, Color.WHITE)) {
            h.mount(FlexWidget.create(FlexDirection.COLUMN).children(widget), env());
            h.commit();

            // Paste splitting commits valid unique tokens cleanly.
            widget.input().requestText("ui, gpu; java, x");
            h.commit();
            assertEquals(List.of("java", "ui", "gpu"), tags.peek());
            assertNotNull(widget.validationError());

            // Enter commits single token up to maxTags.
            widget.input().requestText("desktop");
            h.commit();
            h.runtime().focusManager().requestFocus(new FocusTarget(widget.input()), FocusOrigin.KEYBOARD);
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.ENTER, null, 0));
            h.commit();
            assertEquals(List.of("java", "ui", "gpu", "desktop"), tags.peek());

            // Exceeding maxTags blocks commit with error message.
            widget.input().requestText("extra");
            h.commit();
            widget.commitDraft();
            h.commit();
            assertEquals(4, tags.peek().size());
            assertNotNull(widget.validationError());

            // Clear draft and press Backspace -> removes last tag.
            widget.input().requestText("");
            h.commit();
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.BACKSPACE, null, 0));
            h.commit();
            assertEquals(List.of("java", "ui", "gpu"), tags.peek());

            // Chip remove button deletes the targeted tag.
            var removeUi = h.findByRoleAndName(SemanticRole.BUTTON, "Remove ui");
            assertNotNull(removeUi);
            h.click(removeUi);
            h.commit();
            assertEquals(List.of("java", "gpu"), tags.peek());
        }
    }

    @Test void pinInputFiltersDigitsAutoAdvancesPastesAndMasksPassword() {
        var value = Signal.of("");
        var completed = new AtomicReference<String>();
        var pin = PinInputWidget.controlled(6, value, value::set)
                .masked(true)
                .onComplete(completed::set);

        var clipboard = new org.glavo.oruto.spi.clipboard.ClipboardCapability() {
            private org.glavo.oruto.spi.clipboard.DataTransfer data =
                    org.glavo.oruto.spi.clipboard.DataTransfer.ofText("123456");
            @Override public void write(org.glavo.oruto.spi.clipboard.DataTransfer d) { data = d; }
            @Override public java.util.concurrent.CompletableFuture<org.glavo.oruto.spi.clipboard.DataTransfer> readAsync() {
                return java.util.concurrent.CompletableFuture.completedFuture(data);
            }
            @Override public boolean hasFormat(String mimeType) { return data.hasMime(mimeType); }
        };

        try (var h = HeadlessTestPlatform.create(new Size(420f, 100f), 1f, Color.WHITE)) {
            h.mount(FlexWidget.create(FlexDirection.ROW).children(pin),
                    env().with(Environment.CLIPBOARD, clipboard));
            h.commit();

            var sem = h.findByRoleAndName(SemanticRole.TEXT_FIELD, "Verification code");
            assertNotNull(sem);
            assertTrue(sem.hasFlag(SemanticFlag.PASSWORD));

            h.runtime().focusManager().requestFocus(new FocusTarget(pin), FocusOrigin.KEYBOARD);
            // Non-digit ignored.
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.A, "a", 0));
            h.commit();
            assertEquals("", value.peek());

            // Digits advance active cell.
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.DIGIT_4, "4", 0));
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.DIGIT_8, "8", 0));
            h.commit();
            assertEquals("48", value.peek());
            assertEquals(2, pin.activeCell());

            // Backspace deletes previous digit and retreats.
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.BACKSPACE, null, 0));
            h.commit();
            assertEquals("4", value.peek());
            assertEquals(1, pin.activeCell());

            // Paste full code distributes across all 6 cells and triggers onComplete once.
            h.runtime().inputDispatcher().dispatch(keyDown(PhysicalKey.V, null, KeyEvent.CTRL));
            h.commit();
            assertEquals("123456", value.peek());
            assertEquals("123456", completed.get());
        }
    }
}
