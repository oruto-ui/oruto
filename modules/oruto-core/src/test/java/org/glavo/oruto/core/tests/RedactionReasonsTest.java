package org.glavo.oruto.core.tests;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.RedactionReason;
import org.glavo.oruto.core.environment.RedactionReasons;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.ImageWidget;
import org.glavo.oruto.core.widgets.RichTextWidget;
import org.glavo.oruto.core.widgets.TextSpan;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.TransformNode;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link RedactionReasons}, zero-layout-shift masking, opt-out, and host privacy flags.
@NotNullByDefault
final class RedactionReasonsTest {
    /// Collects all {@link DisplayList}s inside a scene tree.
    private static void collectLists(SceneNode node, List<DisplayList> out) {
        switch (node) {
            case GroupNode g -> g.children().forEach(c -> collectLists(c, out));
            case TransformNode t -> collectLists(t.child(), out);
            case ClipNode c -> collectLists(c.child(), out);
            case LayerNode l -> collectLists(l.child(), out);
            case ScrollNode s -> collectLists(s.child(), out);
            case DisplayListNode d -> out.add(d.displayList());
        }
    }

    /// PLACEHOLDER redacts text, rich text, and images with zero layout shift and zero glyph/image references.
    @Test void placeholderPreservesLayoutAndDropsResources() {
        var imgId = new ImageResourceId(99);
        var env = Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH);

        var plainText = TextWidget.of("Hello");
        var plainRich = RichTextWidget.of(TextSpan.builder("Secret").build());
        var plainImg = ImageWidget.of(imgId, new Size(64, 32));
        var redText = TextWidget.of("Hello");
        var redRich = RichTextWidget.of(TextSpan.builder("Secret").build());
        var redImg = ImageWidget.of(imgId, new Size(64, 32));

        try (var plainUI = new UIRuntime(); var redUI = new UIRuntime()) {
            plainUI.configureViewport(new Size(240, 200), 1f, Color.WHITE);
            plainUI.mount(ColumnWidget.create().children(plainText, plainRich, plainImg), env);
            plainUI.commitFrame(1L);

            redUI.configureViewport(new Size(240, 200), 1f, Color.WHITE);
            redUI.mount(EnvironmentProvider.redact(RedactionReasons.PLACEHOLDER,
                    ColumnWidget.create().children(redText, redRich, redImg)), env);
            redUI.commitFrame(1L);

            assertEquals(Objects.requireNonNull(plainText.layoutGeometry()).logicalBounds(),
                    Objects.requireNonNull(redText.layoutGeometry()).logicalBounds());
            assertEquals(Objects.requireNonNull(plainRich.layoutGeometry()).logicalBounds(),
                    Objects.requireNonNull(redRich.layoutGeometry()).logicalBounds());
            assertEquals(Objects.requireNonNull(plainImg.layoutGeometry()).logicalBounds(),
                    Objects.requireNonNull(redImg.layoutGeometry()).logicalBounds());

            var plainScene = Objects.requireNonNull(plainUI.lastScene());
            var redScene = Objects.requireNonNull(redUI.lastScene());
            assertFalse(plainScene.imageDependencies().isEmpty());
            assertFalse(plainScene.fontDependencies().isEmpty());
            assertTrue(redScene.imageDependencies().isEmpty(), "Redacted image must not reference ImageResourceId");
            assertTrue(redScene.fontDependencies().isEmpty(), "Redacted text must not reference FontResourceId");
        }
    }

    /// PRIVACY redacts only sensitive widgets and respects unredacted(true) opt-out.
    @Test void privacyRespectsSensitiveAndUnredacted() {
        var publicId = new ImageResourceId(1);
        var secretId = new ImageResourceId(2);
        var optedOutId = new ImageResourceId(3);

        var env = Environment.empty().with(Environment.REDACTION_REASONS, RedactionReasons.PRIVACY);
        var publicImg = ImageWidget.of(publicId, new Size(20, 20));
        var secretImg = ImageWidget.of(secretId, new Size(20, 20));
        secretImg.sensitive(true);
        var optedOutImg = ImageWidget.of(optedOutId, new Size(20, 20));
        optedOutImg.sensitive(true).unredacted(true);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(120, 120), 1f, Color.WHITE);
            ui.mount(ColumnWidget.create().children(publicImg, secretImg, optedOutImg), env);
            ui.commitFrame(1L);

            var deps = Objects.requireNonNull(ui.lastScene()).imageDependencies();
            assertTrue(deps.contains(publicId));
            assertFalse(deps.contains(secretId));
            assertTrue(deps.contains(optedOutId));
        }
    }

    /// WindowHostSession toggles REDACTION_REASONS reactively for explicit privacy and focus loss.
    @Test void windowHostSessionPrivacyAndUnfocusedAutoRedact() {
        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(new org.glavo.oruto.spi.resource.ResourceKey(
                org.glavo.oruto.spi.resource.ResourceKind.FONT, 1), () -> {});
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Privacy", new Size(320, 200), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, damage) -> true,
                     tracker, RenderThreadingMode.INLINE)) {
            var root = TextWidget.of("Token");
            root.sensitive(true);
            session.mount(root, Environment.empty()
                    .with(TextWidget.FONTS, TestFonts.chain())
                    .with(Environment.LOCALE, Locale.ENGLISH));
            window.setFocused(true);
            assertFalse(root.environment().get(Environment.REDACTION_REASONS).contains(RedactionReason.PRIVACY));

            session.setPrivacyRedacted(true);
            assertTrue(session.isPrivacyRedacted());
            assertTrue(root.environment().get(Environment.REDACTION_REASONS).contains(RedactionReason.PRIVACY));

            session.setPrivacyRedacted(false);
            assertFalse(root.environment().get(Environment.REDACTION_REASONS).contains(RedactionReason.PRIVACY));

            session.setAutoRedactWhenUnfocused(true);
            assertTrue(session.autoRedactWhenUnfocused());
            window.setFocused(false);
            assertTrue(root.environment().get(Environment.REDACTION_REASONS).contains(RedactionReason.PRIVACY));
            window.setFocused(true);
            assertFalse(root.environment().get(Environment.REDACTION_REASONS).contains(RedactionReason.PRIVACY));
        }
    }
}
