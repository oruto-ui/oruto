package org.glavo.oruto.charts.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.print.PageOptions;
import org.glavo.oruto.print.PdfDocument;
import org.glavo.oruto.print.PdfResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.Themes;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Shared headless harness utilities for chart unit and interaction tests.
@NotNullByDefault
final class ChartTestSupport {
    /// Utility container only.
    private ChartTestSupport() {}

    /// Creates a headless test window with a white background at scale 1.
    static HeadlessTestPlatform host(float width, float height) {
        return HeadlessTestPlatform.create(new Size(width, height), 1f, Color.WHITE);
    }

    /// Wraps {@code child} with the light theme, English locale, and shared test fonts.
    static Widget withEnv(Widget child) {
        return withEnv(child, Themes.light(), TextDirection.LTR, WritingMode.HORIZONTAL_TB);
    }

    /// Wraps {@code child} with an explicit theme and shared test fonts.
    static Widget withEnv(Widget child, Theme theme) {
        return withEnv(child, theme, TextDirection.LTR, WritingMode.HORIZONTAL_TB);
    }

    /// Wraps {@code child} with explicit theme, direction, writing mode, and test fonts.
    static Widget withEnv(Widget child, Theme theme, TextDirection dir, WritingMode mode) {
        var env = Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Theme.KEY, theme)
                .with(Environment.LOCALE, Locale.ENGLISH)
                .with(Environment.TEXT_DIRECTION, dir)
                .with(Environment.WRITING_MODE, mode);
        return new EnvironmentProvider(env, child);
    }

    /// Resolves the committed world bounds of {@code widget}.
    static Rect bounds(HeadlessTestPlatform app, Widget widget) {
        return requireNonNull(requireNonNull(app.runtime().lastHitTestSnapshot()).entry(widget, null)).worldBounds();
    }

    /// Dispatches one mouse pointer event against the committed hit-test snapshot and commits.
    static void pointer(HeadlessTestPlatform app, PointerAction action, float x, float y,
                        float scrollY, int button, int buttonsMask, long nanos) {
        var hits = requireNonNull(app.runtime().lastHitTestSnapshot());
        app.runtime().inputDispatcher().dispatch(new PointerEvent(
                1, PointerKind.MOUSE, StylusTool.NONE, action,
                x, y, action == PointerAction.DOWN ? 1f : 0f,
                0f, scrollY, false, button, buttonsMask, 0, nanos,
                hits.surfaceGeneration(), hits.commitVersion()));
        app.commit();
    }

    /// Exports {@code scene} to PDF 1.7 bytes and validates header, page entry, EOF marker, and size.
    static void assertValidPdf(Scene scene, String label) {
        var resources = new PdfResources(id -> TestFonts.face(), id -> null, id -> null);
        byte[] pdf = PdfDocument.create()
                .addPage(scene, PageOptions.exactViewport(scene.viewportSize()))
                .toByteArray(resources);
        String text = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(text.startsWith("%PDF-1.7"), label + " missing PDF 1.7 header");
        assertTrue(text.contains("/Type /Page"), label + " missing /Type /Page");
        assertTrue(text.endsWith("%%EOF\n"), label + " missing %%EOF");
        assertTrue(pdf.length > 500, label + " PDF unexpectedly tiny: " + pdf.length);
    }
}
