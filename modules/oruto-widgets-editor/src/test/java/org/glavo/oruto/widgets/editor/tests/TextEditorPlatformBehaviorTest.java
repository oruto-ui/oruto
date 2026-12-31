package org.glavo.oruto.widgets.editor.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.spi.host.PlatformBehavior;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link TextEditorWidget} word-boundary navigation follows {@link Environment#PLATFORM_BEHAVIOR}.
@NotNullByDefault
final class TextEditorPlatformBehaviorTest {
    /// Verifies `moveWordRight` stops at the next word start on Windows and word end on Linux/macOS.
    @Test
    void wordRightFollowsPlatformBehavior() {
        try (var h = HeadlessTestPlatform.create(new Size(300, 100), 1, Color.WHITE)) {
            var editor = TextEditorWidget.of("alpha   beta").fonts(TestFonts.chain());
            h.mount(editor, Environment.empty().with(Environment.PLATFORM_BEHAVIOR, PlatformBehavior.WINDOWS));
            h.runtime().focusManager().requestFocus(new FocusTarget(editor), FocusOrigin.KEYBOARD);
            editor.select(0, 0);
            h.commit();
            h.pressKey(PhysicalKey.RIGHT, KeyEvent.CTRL, null);
            assertEquals(8, editor.selectionEndUTF16());
        }

        try (var h = HeadlessTestPlatform.create(new Size(300, 100), 1, Color.WHITE)) {
            var editor = TextEditorWidget.of("alpha   beta").fonts(TestFonts.chain());
            h.mount(editor, Environment.empty().with(Environment.PLATFORM_BEHAVIOR, PlatformBehavior.LINUX_GNOME));
            h.runtime().focusManager().requestFocus(new FocusTarget(editor), FocusOrigin.KEYBOARD);
            editor.select(0, 0);
            h.commit();
            h.pressKey(PhysicalKey.RIGHT, KeyEvent.CTRL, null);
            assertEquals(5, editor.selectionEndUTF16());
        }
    }
}
