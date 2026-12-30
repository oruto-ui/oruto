package org.glavo.oruto.theme.material3.tests;

import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.component.M3AdaptiveNavigationScaffold;
import org.glavo.oruto.theme.material3.component.M3BottomSheet;
import org.glavo.oruto.theme.material3.component.M3Card;
import org.glavo.oruto.theme.material3.component.M3Dialog;
import org.glavo.oruto.theme.material3.component.M3ExtendedFab;
import org.glavo.oruto.theme.material3.component.M3Fab;
import org.glavo.oruto.theme.material3.component.M3ListItem;
import org.glavo.oruto.theme.material3.component.M3NavigationBar;
import org.glavo.oruto.theme.material3.component.M3NavigationItem;
import org.glavo.oruto.theme.material3.component.M3NavigationRail;
import org.glavo.oruto.theme.material3.component.M3Snackbar;
import org.glavo.oruto.theme.material3.component.M3TextField;
import org.glavo.oruto.theme.material3.component.M3TopAppBar;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies adaptive navigation breakpoints, bottom sheet detents/back dismissal, scroll-tinted app bar,
/// accessibility roles, and zero idle wakeups for signature MD3 components.
@NotNullByDefault
final class Material3ComponentsTest {
    /// Blank glyph resolver for font-independent layout and render checks.
    private static final SceneRenderResources RESOURCES =
            new SceneRenderResources(ImageResourceResolver.EMPTY, (font, glyph, size, sink) -> false);
    /// Deterministic in-memory TrueType fallback chain for mounting `TextWidget`s without host fonts.
    private static final FontFallbackChain TEST_FONTS = buildTestFonts();

    /// Builds a minimal ASCII TrueType font fixture in memory.
    private static FontFallbackChain buildTestFonts() {
        int count = 128;
        Map<String, byte[]> tables = new TreeMap<>();
        tables.put("head", ByteBuffer.allocate(54).putInt(0x10000).putInt(0x10000).putInt(0)
                .putInt(0x5f0f3cf5).put(words(0, 1000)).position(36)
                .put(words(0, 0, 500, 700, 0, 8, 2, 0, 0)).array());
        tables.put("maxp", cat(ints(0x10000), words(count, 4, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0)));
        tables.put("post", ByteBuffer.allocate(32).putInt(0x30000).putInt(12, 1).array());
        tables.put("hhea", ByteBuffer.allocate(36).putInt(0x10000).put(words(800, -200, 0, 600))
                .putShort(34, (short) 1).array());
        tables.put("hmtx", cat(words(600), new byte[count * 2]));
        byte[] rect = cat(words(1, 0, 0, 500, 700, 3, 0), new byte[]{49, 33, 17, 33}, words(500, -500, 700));
        ByteBuffer points = ByteBuffer.allocate(count * rect.length);
        ByteBuffer locations = ByteBuffer.allocate((count + 1) * 2);
        for (int i = 0; i < count; i++) {
            locations.putShort((short) (points.position() / 2));
            if (i != ' ') points.put(rect);
        }
        locations.putShort((short) (points.position() / 2));
        tables.put("loca", locations.array());
        tables.put("glyf", points.array());
        tables.put("cmap", cat(words(0, 1, 3, 1), ints(12),
                words(4, 32, 0, 4, 4, 1, 0, 126, 65535, 0, 32, 65535, 0, 1, 0, 0)));
        int n = tables.size();
        int power = Integer.highestOneBit(n);
        int offset = 12 + n * 16;
        int size = offset;
        for (byte[] bytes : tables.values()) size += (bytes.length + 3) & ~3;
        ByteBuffer file = ByteBuffer.allocate(size).putInt(0x10000)
                .put(words(n, power * 16, Integer.numberOfTrailingZeros(power), (n - power) * 16));
        int head = 0;
        for (var entry : tables.entrySet()) {
            if ("head".equals(entry.getKey())) head = offset;
            byte[] bytes = entry.getValue();
            file.put(offset, bytes).putInt(TableTag.of(entry.getKey()).value())
                    .putInt(checksum(file, offset, offset + bytes.length)).putInt(offset).putInt(bytes.length);
            offset += (bytes.length + 3) & ~3;
        }
        file.putInt(head + 8, 0xb1b0afba - checksum(file, 0, size));
        FontFace face = FontFace.parse(MemorySegment.ofArray(file.array()));
        return FontFallbackChain.of(new FontEntry(new FontResourceId(1), face));
    }

    /// Packs big-endian 16-bit table words.
    private static byte[] words(int... values) {
        ByteBuffer b = ByteBuffer.allocate(2 * values.length);
        for (int v : values) b.putShort((short) v);
        return b.array();
    }

    /// Packs big-endian 32-bit table words.
    private static byte[] ints(int... values) {
        ByteBuffer b = ByteBuffer.allocate(4 * values.length);
        for (int v : values) b.putInt(v);
        return b.array();
    }

    /// Concatenates byte slices sequentially.
    private static byte[] cat(byte[]... parts) {
        int len = 0;
        for (byte[] p : parts) len += p.length;
        ByteBuffer b = ByteBuffer.allocate(len);
        for (byte[] p : parts) b.put(p);
        return b.array();
    }

    /// Computes SFNT 32-bit table checksum.
    private static int checksum(ByteBuffer bytes, int start, int end) {
        int sum = 0;
        for (int i = start; i < end; i += 4) sum += bytes.getInt(i);
        return sum;
    }

    /// Creates a baseline Material 3 environment with the in-memory test font chain.
    private static Environment env() {
        return Material3Theme.light().environment().with(TextWidget.FONTS, TEST_FONTS);
    }

    /// Switches across Compact (`400`), Medium (`700`), and Expanded (`1000`) breakpoints without attachment errors.
    @Test
    void adaptiveScaffoldSwitchesBreakpointsCleanly() {
        var selected = Signal.of("home");
        var scaffold = new M3AdaptiveNavigationScaffold(
                () -> List.of(
                        M3NavigationItem.of("home", "Home", BoxWidget.create().size(20, 20)),
                        M3NavigationItem.of("explore", "Explore", BoxWidget.create().size(20, 20)),
                        M3NavigationItem.of("settings", "Settings", BoxWidget.create().size(20, 20))),
                selected, selected::set,
                () -> BoxWidget.create().child(M3Card.elevated(BoxWidget.create().size(120, 60))))
                .topBar(() -> M3TopAppBar.of("Demo"))
                .fab(() -> M3Fab.of(BoxWidget.create().size(20, 20), "Add", () -> {}));

        try (var platform = HeadlessTestPlatform.create(new Size(400, 800), 1f, Color.WHITE)) {
            platform.mount(scaffold, env());
            platform.commit();
            assertEquals(M3AdaptiveNavigationScaffold.WindowSizeClass.COMPACT, scaffold.activeSizeClass());
            assertEquals(0, platform.runtime().activeTickers());

            platform.runtime().configureViewport(new Size(700, 800), 1f, Color.WHITE);
            platform.commit();
            platform.commit();
            assertEquals(M3AdaptiveNavigationScaffold.WindowSizeClass.MEDIUM, scaffold.activeSizeClass());

            platform.runtime().configureViewport(new Size(1000, 800), 1f, Color.WHITE);
            platform.commit();
            platform.commit();
            assertEquals(M3AdaptiveNavigationScaffold.WindowSizeClass.EXPANDED, scaffold.activeSizeClass());
            assertEquals(M3AdaptiveNavigationScaffold.WindowSizeClass.LARGE,
                    M3AdaptiveNavigationScaffold.WindowSizeClass.forWidth(1200f));
            assertEquals(M3AdaptiveNavigationScaffold.WindowSizeClass.EXTRA_LARGE,
                    M3AdaptiveNavigationScaffold.WindowSizeClass.forWidth(1600f));
            try (var pixels = platform.renderPixels(RESOURCES)) {
                assertTrue(pixels.byteSize() > 0);
            }
        }
    }

    /// Modal `M3BottomSheet` settles springs to zero active tickers and consumes Back when open.
    @Test
    void bottomSheetDetentsAndBackDismissal() {
        var detent = Signal.of(M3BottomSheet.Detent.HIDDEN);
        var sheet = M3BottomSheet.modal(BoxWidget.create().size(200, 120), detent, detent::set);
        try (var platform = HeadlessTestPlatform.create(new Size(400, 800), 1f, Color.WHITE)) {
            platform.mount(sheet, env());
            assertFalse(sheet.handleBack());
            assertEquals(0, platform.runtime().activeTickers());

            sheet.requestDetent(M3BottomSheet.Detent.EXPANDED);
            for (int i = 0; i < 60; i++) {
                platform.advanceTime(Duration.ofMillis(20));
            }
            assertEquals(M3BottomSheet.Detent.EXPANDED, detent.peek());
            assertEquals(0.91f, sheet.currentFraction(), 0.02f);
            assertEquals(0, platform.runtime().activeTickers());
            assertTrue(sheet.isOverlay());

            // Clicking the 48x48 centered drag handle toggles EXPANDED <-> PARTIAL.
            float expandedTop = 800f * (1f - sheet.currentFraction());
            platform.click(200f, expandedTop + 24f);
            settle(platform);
            assertEquals(M3BottomSheet.Detent.PARTIAL, detent.peek());
            float partialTop = 800f * (1f - sheet.currentFraction());
            platform.click(200f, partialTop + 24f);
            settle(platform);
            assertEquals(M3BottomSheet.Detent.EXPANDED, detent.peek());

            assertTrue(sheet.handleBack());
            for (int i = 0; i < 60; i++) {
                platform.advanceTime(Duration.ofMillis(20));
            }
            assertEquals(M3BottomSheet.Detent.HIDDEN, detent.peek());
            assertEquals(0f, sheet.currentFraction(), 0.01f);
            assertEquals(0, platform.runtime().activeTickers());
            assertFalse(sheet.handleBack());
            sheet.requestDetent(M3BottomSheet.Detent.PARTIAL);
            platform.commit();
            settle(platform);
            float start = 800f * (1f - sheet.currentFraction()) + 18f;
            platform.drag(200f, start, 200f, start - 280f, 12, org.glavo.oruto.core.input.PointerKind.TOUCH);
            settle(platform);
            assertEquals(M3BottomSheet.Detent.EXPANDED, detent.peek());
        }

        var content = BoxWidget.create().size(200, 120);
        var noHandleSheet = M3BottomSheet.standard(content, Signal.of(M3BottomSheet.Detent.PARTIAL), ignored -> {})
                .showDragHandle(false);
        try (var platform = HeadlessTestPlatform.create(new Size(400, 800), 1f, Color.WHITE)) {
            platform.mount(noHandleSheet, env());
            float sheetTop = 800f * 0.5f;
            assertEquals(sheetTop + 16f, Objects.requireNonNull(content.layoutGeometry()).logicalBounds().y(), 1f);
        }
    }

    /// `M3TopAppBar` tracks a bound `ScrollController` to raise its scrolled elevation fraction.
    @Test
    void topAppBarTracksScrollOffset() {
        var controller = new ScrollController();
        var bar = M3TopAppBar.of("Gallery").style(M3TopAppBar.Style.MEDIUM).scrollController(controller);
        var scroll = ScrollViewWidget.of(BoxWidget.create().size(300, 1200)).verticalController(controller);
        var root = ColumnWidget.create().children(bar, scroll);
        try (var platform = HeadlessTestPlatform.create(new Size(360, 400), 1f, Color.WHITE)) {
            platform.mount(root, env());
            assertEquals(0f, bar.scrolledFraction(), 0.001f);
            controller.jumpTo(64.0);
            platform.commit();
            assertEquals(1f, bar.scrolledFraction(), 0.01f);
            assertEquals(SemanticRole.TOOLBAR, bar.semanticRole());
        }
    }

    /// Verifies semantic roles, dialog modal flags, and snackbar deadline dismissal with zero idle tickers.
    @Test
    void surfacesActionsSnackbarAndDialogContracts() {
        var card = M3Card.outlined(BoxWidget.create().size(100, 40)).onClick(() -> {});
        var item = M3ListItem.of("Title").overline("Over").supporting("Support").divider(true).onClick(() -> {});
        var fab = M3Fab.of(BoxWidget.create().size(20, 20), "Create", () -> {});
        var extExpanded = Signal.of(true);
        var extFab = new M3ExtendedFab(BoxWidget.create().size(20, 20), "Compose", extExpanded, () -> {});
        var dismissed = Signal.ofBoolean(false);
        var snackbar = M3Snackbar.of("Saved").duration(Duration.ofMillis(120)).onDismiss(() -> dismissed.set(true));
        var dialogOpen = Signal.ofBoolean(true);
        var dialog = M3Dialog.controlled("Confirm", BoxWidget.create().size(80, 30), dialogOpen, () -> dialogOpen.set(false));

        assertEquals(SemanticRole.BUTTON, card.semanticRole());
        assertEquals(SemanticRole.LIST_ITEM, item.semanticRole());
        assertEquals(SemanticRole.BUTTON, fab.semanticRole());
        assertEquals(SemanticRole.BUTTON, extFab.semanticRole());
        assertEquals(SemanticRole.STATUS, snackbar.semanticRole());
        assertEquals(SemanticRole.DIALOG, dialog.semanticRole());
        assertEquals(SemanticFlag.MODAL.mask(), dialog.semanticFlags(null));

        var root = ColumnWidget.create().gap(8f).children(card, item, fab, extFab, snackbar, dialog);
        try (var platform = HeadlessTestPlatform.create(new Size(640, 720), 1f, Color.WHITE)) {
            platform.mount(root, env().with(Environment.REDUCED_MOTION, true));
            assertEquals(0, platform.runtime().activeTickers());
            platform.advanceTime(Duration.ofMillis(200));
            assertTrue(dismissed.peek());
            assertEquals(0, platform.runtime().activeTickers());
        }
    }

    /// Advances the virtual clock until spatial and effects springs have had time to settle.
    private static void settle(HeadlessTestPlatform platform) {
        for (int i = 0; i < 60; i++) platform.advanceTime(Duration.ofMillis(20));
        assertNull(platform.runtime().lastFailure());
        assertEquals(0, platform.runtime().activeTickers());
    }

    /// Overlay badges leave the selected icon centered and both navigation variants settle at rest.
    @Test void destinationBadgeAndSelection() {
        for (boolean rail : List.of(false, true)) {
            var selected = Signal.of("one");
            var icon = BoxWidget.create().size(20, 20);
            var next = BoxWidget.create().size(24, 24);
            var items = List.of(M3NavigationItem.of("one", "One", icon, "99"),
                    new M3NavigationItem("two", "Two", BoxWidget.create().size(20, 20), next, ""));
            var nav = rail ? M3NavigationRail.controlled(items, selected, selected::set)
                    : M3NavigationBar.controlled(items, selected, selected::set);
            try (var platform = HeadlessTestPlatform.create(new Size(rail ? 80 : 416, rail ? 280 : 80), 1f, Color.WHITE)) {
                platform.mount(nav, env());
                if (platform.runtime().lastFailure() != null) {
                    throw new AssertionError("Cannot mount navigation", platform.runtime().lastFailure());
                }
                var pill = Objects.requireNonNull(icon.parent());
                var rect = Objects.requireNonNull(pill.layoutGeometry()).logicalBounds();
                assertEquals(rail ? 56f : 64f, rect.width());
                assertEquals(rail ? 40f : 104f, rect.centerX(), 1f);
                assertEquals(rect.centerX(), Objects.requireNonNull(icon.layoutGeometry()).logicalBounds().centerX());
                selected.set("two");
                platform.commit();
                assertTrue(next.isMounted());
                assertTrue(platform.runtime().activeTickers() > 0);
                settle(platform);
            }
        }
    }

    /// Extended action width and label animate to the compact square and back.
    @Test void extendedActionSettles() {
        var expanded = Signal.of(true);
        var fab = new M3ExtendedFab(BoxWidget.create().size(24, 24), "Compose", expanded, () -> {});
        try (var platform = HeadlessTestPlatform.create(new Size(400, 120), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(fab), env());
            float w = Objects.requireNonNull(fab.layoutGeometry()).logicalBounds().width();
            assertTrue(w > 56f);
            expanded.set(false);
            platform.commit();
            assertTrue(platform.runtime().activeTickers() > 0);
            settle(platform);
            assertEquals(56f, Objects.requireNonNull(fab.layoutGeometry()).logicalBounds().width());
            expanded.set(true);
            platform.commit();
            settle(platform);
            assertEquals(w, Objects.requireNonNull(fab.layoutGeometry()).logicalBounds().width());
        }
    }

    /// Window-modal entrance must cover the loose stack and stop requesting frames.
    @Test void dialogEntranceSettles() {
        var open = Signal.ofBoolean(false);
        var dialog = M3Dialog.controlled("Confirm", TextWidget.of("Continue?"), open, () -> open.set(false));
        try (var platform = HeadlessTestPlatform.create(new Size(480, 360), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(dialog), env());
            open.set(true);
            platform.commit();
            assertEquals(480f, Objects.requireNonNull(dialog.layoutGeometry()).logicalBounds().width());
            assertTrue(platform.runtime().activeTickers() > 0);
            settle(platform);
            platform.click(8, 8);
            platform.commit();
            assertFalse(open.peek());
            open.set(true);
            platform.commit();
            settle(platform);
            platform.click(240f, 180f);
            assertTrue(open.peek());
        }
    }

    /// Samples transparent outline gaps (`y = 8`/`63`) and focused filled indicator (`y = 54`/`55`).
    @Test void fieldNotchFocusAndError() {
        for (var variant : M3TextField.Variant.values()) {
            var error = Signal.of(false);
            var field = M3TextField.of(variant, "Title").maxLength(24).supportingText("Optional")
                    .errorText(Signal.computed(() -> error.get() ? "Required" : null));
            try (var platform = HeadlessTestPlatform.create(new Size(280, 86), 1f, Color.TRANSPARENT)) {
                platform.mount(field, env());
                boolean outline = variant == M3TextField.Variant.OUTLINED;
                int before = pixel(platform, 13, outline ? 8 : 54);
                assertTrue(platform.runtime().focusManager().requestFocus(new FocusTarget(field.input(), null), true));
                platform.commit();
                assertTrue(platform.runtime().activeTickers() > 0);
                settle(platform);
                int active = pixel(platform, 13, outline ? 8 : 54);
                assertNotEquals(before, active);
                if (outline) assertEquals(0, active);
                int validStroke = pixel(platform, 200, outline ? 63 : 55);
                field.input().requestText("Demo");
                error.set(true);
                platform.commit();
                settle(platform);
                assertNotEquals(validStroke, pixel(platform, 200, outline ? 63 : 55));
                if (outline) assertEquals(0, pixel(platform, 13, 8));
            }
        }
    }

    /// Verifies dialog icon layout and quiet confirm, snackbar persistence/height/RTL, and text field clear/disabled/empty-label rules.
    @Test void dialogSnackbarAndTextFieldSpecDetails() {
        var open = Signal.ofBoolean(true);
        var dialogIcon = BoxWidget.create().size(24, 24);
        var dialogBody = TextWidget.of("Body stays start aligned.");
        var dialog = M3Dialog.controlled("Alert Title", dialogBody, open, () -> open.set(false))
                .icon(dialogIcon).actions("Confirm", "Cancel");
        try (var platform = HeadlessTestPlatform.create(new Size(480, 360), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(dialog), env());
            var bodyBounds = Objects.requireNonNull(dialogBody.layoutGeometry()).logicalBounds();
            var iconBounds = Objects.requireNonNull(dialogIcon.layoutGeometry()).logicalBounds();
            assertEquals(240f, iconBounds.centerX(), 2f);
            assertTrue(bodyBounds.x() < iconBounds.x());
            var buttons = new java.util.ArrayList<org.glavo.oruto.widgets.ActionButtonWidget>();
            collectActionButtons(dialog, buttons);
            assertEquals(2, buttons.size());
            for (var btn : buttons) {
                assertEquals(org.glavo.oruto.theme.ControlStyle.QUIET, btn.controlStyle());
            }
        }

        var actionDismissed = Signal.ofBoolean(false);
        var actionSnackbar = M3Snackbar.of("Archived")
                .action("Undo", () -> {})
                .onDismiss(() -> actionDismissed.set(true));
        var twoLineSnackbar = M3Snackbar.of("First line\nSecond line").dismissible(true);
        try (var platform = HeadlessTestPlatform.create(new Size(360, 200), 1f, Color.WHITE)) {
            platform.mount(ColumnWidget.create().gap(8f).children(actionSnackbar, twoLineSnackbar),
                    env().with(Environment.REDUCED_MOTION, true));
            platform.advanceTime(Duration.ofSeconds(5));
            assertFalse(actionDismissed.peek());
            assertTrue(Objects.requireNonNull(twoLineSnackbar.layoutGeometry()).logicalBounds().height() >= 68f);
        }

        var rtlText = M3Snackbar.of("Hello").dismissible(true);
        try (var platform = HeadlessTestPlatform.create(new Size(360, 80), 1f, Color.WHITE)) {
            platform.mount(rtlText, env().with(Environment.TEXT_DIRECTION, org.glavo.oruto.text.TextDirection.RTL));
            var sbBounds = Objects.requireNonNull(rtlText.layoutGeometry()).logicalBounds();
            var closeBtns = new java.util.ArrayList<org.glavo.oruto.widgets.IconButtonWidget>();
            collectIconButtons(rtlText, closeBtns);
            assertEquals(1, closeBtns.size());
            assertEquals(sbBounds.x() + 4f,
                    Objects.requireNonNull(closeBtns.getFirst().layoutGeometry()).logicalBounds().x(), 1f);
        }

        var rtlField = M3TextField.of(M3TextField.Variant.OUTLINED, "Name").clearable();
        try (var platform = HeadlessTestPlatform.create(new Size(280, 86), 1f, Color.TRANSPARENT)) {
            platform.mount(rtlField, env().with(Environment.TEXT_DIRECTION, org.glavo.oruto.text.TextDirection.RTL));
            var clears = new java.util.ArrayList<org.glavo.oruto.widgets.IconButtonWidget>();
            collectIconButtons(rtlField, clears);
            assertEquals(1, clears.size());
            assertEquals(0f, Objects.requireNonNull(clears.getFirst().layoutGeometry()).logicalBounds().width());
            rtlField.input().requestText("Ada");
            platform.commit();
            var clearBounds = Objects.requireNonNull(clears.getFirst().layoutGeometry()).logicalBounds();
            assertEquals(40f, clearBounds.width());
            assertEquals(4f, clearBounds.x(), 1f);
            int enabledBorder = pixel(platform, 200, 63);
            rtlField.disabled(true);
            platform.commit();
            int disabledBorder = pixel(platform, 200, 63);
            platform.commit();
            assertNotEquals(enabledBorder, disabledBorder);
            assertEquals(0f, Objects.requireNonNull(clears.getFirst().layoutGeometry()).logicalBounds().width());
        }

        var noLabel = M3TextField.of(M3TextField.Variant.OUTLINED, "");
        try (var platform = HeadlessTestPlatform.create(new Size(280, 86), 1f, Color.TRANSPARENT)) {
            platform.mount(noLabel, env());
            int topBorderRest = pixel(platform, 13, 8);
            assertTrue(platform.runtime().focusManager().requestFocus(new FocusTarget(noLabel.input(), null), true));
            platform.commit();
            settle(platform);
            assertNotEquals(0, pixel(platform, 13, 8));
            assertNotEquals(topBorderRest, pixel(platform, 13, 8));
        }
    }

    /// Recursively collects mounted `ActionButton` instances under [root].
    private static void collectActionButtons(org.glavo.oruto.core.component.Widget root,
                                             java.util.List<org.glavo.oruto.widgets.ActionButtonWidget> out) {
        if (root instanceof org.glavo.oruto.widgets.ActionButtonWidget btn) out.add(btn);
        for (var child : root.children()) collectActionButtons(child, out);
    }

    /// Recursively collects mounted `IconButton` instances under [root].
    private static void collectIconButtons(org.glavo.oruto.core.component.Widget root,
                                           java.util.List<org.glavo.oruto.widgets.IconButtonWidget> out) {
        if (root instanceof org.glavo.oruto.widgets.IconButtonWidget btn) out.add(btn);
        for (var child : root.children()) collectIconButtons(child, out);
    }

    /// Verifies FAB sizes, tones, flat mode, text-only and RTL extended FAB, card hover/disabled, and list item states.
    @Test
    void cardFabExtendedFabAndListItemSpec() {
        var mediumFab = M3Fab.of(BoxWidget.create().size(24, 24), "Medium", () -> {})
                .size(M3Fab.FabSize.MEDIUM)
                .tone(M3Fab.ColorTone.SECONDARY)
                .elevationMode(M3Fab.ElevationMode.FLAT);
        var stdFab = M3Fab.of(BoxWidget.create().size(24, 24), "Standard", () -> {})
                .tone(M3Fab.ColorTone.TERTIARY);
        try (var platform = HeadlessTestPlatform.create(new Size(120, 120), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(mediumFab), env());
            var mediumBounds = Objects.requireNonNull(mediumFab.layoutGeometry()).logicalBounds();
            assertEquals(80f, mediumBounds.width());
            assertEquals(80f, mediumBounds.height());
            assertEquals(0xFFFFFFFF, pixel(platform, 40, 82));
        }
        try (var platform = HeadlessTestPlatform.create(new Size(120, 120), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(stdFab), env());
            var stdBounds = Objects.requireNonNull(stdFab.layoutGeometry()).logicalBounds();
            assertEquals(56f, stdBounds.width());
            assertEquals(56f, stdBounds.height());
            assertNotEquals(0xFFFFFFFF, pixel(platform, 28, 58));
        }

        var textOnlyFab = M3ExtendedFab.of("New", () -> {});
        try (var platform = HeadlessTestPlatform.create(new Size(240, 80), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(textOnlyFab), env());
            var b = Objects.requireNonNull(textOnlyFab.layoutGeometry()).logicalBounds();
            assertTrue(b.width() >= 80f);
            assertEquals(56f, b.height());
        }

        var rtlIcon = BoxWidget.create().size(24, 24);
        var rtlFab = M3ExtendedFab.of(rtlIcon, "Compose", () -> {});
        try (var platform = HeadlessTestPlatform.create(new Size(240, 80), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(rtlFab),
                    env().with(Environment.TEXT_DIRECTION, org.glavo.oruto.text.TextDirection.RTL));
            var fabRect = Objects.requireNonNull(rtlFab.layoutGeometry()).logicalBounds();
            var iconRect = Objects.requireNonNull(rtlIcon.layoutGeometry()).logicalBounds();
            assertEquals(fabRect.maxX() - 16f, iconRect.maxX(), 1f);
        }

        var cardClicks = Signal.ofInt(0);
        var card = M3Card.elevated(BoxWidget.create().size(100, 40)).onClick(cardClicks::inc);
        try (var platform = HeadlessTestPlatform.create(new Size(200, 120), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(card), env());
            int restShadow = pixel(platform, 50, 74);
            platform.movePointer(50f, 36f, org.glavo.oruto.core.input.PointerKind.MOUSE);
            settle(platform);
            assertNotEquals(restShadow, pixel(platform, 50, 74));
            card.disabled(true);
            platform.commit();
            platform.click(50f, 36f);
            platform.commit();
            assertEquals(0, cardClicks.peek());
        }

        var listClicks = Signal.ofInt(0);
        var item = M3ListItem.of("Primary").supporting("Line 1\nLine 2").selected(true)
                .insetDivider(true).divider(true).onClick(listClicks::inc);
        try (var platform = HeadlessTestPlatform.create(new Size(320, 120), 1f, Color.WHITE)) {
            platform.mount(item, env());
            var bounds = Objects.requireNonNull(item.layoutGeometry()).logicalBounds();
            assertTrue(bounds.height() >= 88f);
            assertEquals(SemanticFlag.SELECTED.mask(), item.semanticFlags(null));
            int selectedBg = pixel(platform, 4, 40);
            assertEquals(selectedBg, pixel(platform, 8, (int) bounds.maxY() - 1));
            assertNotEquals(selectedBg, pixel(platform, 160, (int) bounds.maxY() - 1));
            item.selected(false);
            platform.commit();
            assertNotEquals(selectedBg, pixel(platform, 4, 40));
            item.disabled(true);
            platform.commit();
            platform.click(40f, 40f);
            platform.commit();
            assertEquals(0, listClicks.peek());
        }
    }

    /// Verifies HoverBoundary triggers hover state layers and settles cleanly on inactive navigation bar and drawer items.
    @Test void navigationHoverTracksHoverBoundary() {
        var selected = Signal.of("one");
        var navIcon = BoxWidget.create().size(20, 20);
        var navItems = List.of(
                M3NavigationItem.of("one", "One", BoxWidget.create().size(20, 20)),
                M3NavigationItem.of("two", "Two", navIcon));
        var navBar = M3NavigationBar.controlled(navItems, selected, selected::set);
        try (var platform = HeadlessTestPlatform.create(new Size(416, 80), 1f, Color.WHITE)) {
            platform.mount(navBar, env());
            var pillBounds = Objects.requireNonNull(Objects.requireNonNull(navIcon.parent()).layoutGeometry())
                    .logicalBounds();
            int sampleX = (int) pillBounds.x() + 4;
            int sampleY = (int) pillBounds.centerY();
            int before = pixel(platform, sampleX, sampleY);
            platform.movePointer(pillBounds.centerX(), pillBounds.centerY(),
                    org.glavo.oruto.core.input.PointerKind.MOUSE);
            settle(platform);
            assertNotEquals(before, pixel(platform, sampleX, sampleY));
        }

        var drawerSelected = Signal.of("one");
        var drawerIcon = BoxWidget.create().size(20, 20);
        var drawerItems = List.of(
                M3NavigationItem.of("one", "One", BoxWidget.create().size(20, 20)),
                M3NavigationItem.of("two", "Two", drawerIcon));
        var drawer = org.glavo.oruto.theme.material3.component.M3NavigationDrawer.standard(
                drawerItems, drawerSelected, drawerSelected::set);
        try (var platform = HeadlessTestPlatform.create(new Size(360, 200), 1f, Color.WHITE)) {
            platform.mount(drawer, env());
            var rowBounds = Objects.requireNonNull(
                    Objects.requireNonNull(Objects.requireNonNull(Objects.requireNonNull(
                            drawerIcon.parent()).parent()).parent()).parent().layoutGeometry()).logicalBounds();
            int sampleX = (int) rowBounds.maxX() - 8;
            int sampleY = (int) rowBounds.centerY();
            int before = pixel(platform, sampleX, sampleY);
            platform.movePointer(rowBounds.maxX() - 8f, rowBounds.centerY(),
                    org.glavo.oruto.core.input.PointerKind.MOUSE);
            settle(platform);
            assertNotEquals(before, pixel(platform, sampleX, sampleY));
        }
    }

    /// Reads an unconverted CPU pixel.
    private static int pixel(HeadlessTestPlatform platform, int x, int y) {
        try (var pixels = platform.renderPixels(RESOURCES)) {
            return pixels.segment().get(ValueLayout.JAVA_INT_UNALIGNED, pixels.rowOffset(y) + x * 4L);
        }
    }

    /// An owner-sized desktop scaffold creates the correct navigation branch on its first mount.
    @Test void initialDesktopNavigation() {
        for (var size : M3AdaptiveNavigationScaffold.WindowSizeClass.values())
            assertEquals(size, M3AdaptiveNavigationScaffold.WindowSizeClass.fromCore(size.toCore()));
        var built = new java.util.concurrent.atomic.AtomicInteger();
        var selected = Signal.of("home");
        var scaffold = new M3AdaptiveNavigationScaffold(
                () -> List.of(M3NavigationItem.of("home", "Home", BoxWidget.create().size(20, 20)),
                        M3NavigationItem.of("settings", "Settings", BoxWidget.create().size(20, 20))),
                selected, selected::set, () -> { built.incrementAndGet(); return BoxWidget.create(); });
        var resources = new ResourceLifecycleTracker();
        resources.registerBorrowed(ResourceKey.of(new FontResourceId(1)), () -> {});
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(1280, 800), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, damage) -> true,
                     resources, RenderThreadingMode.INLINE)) {
            session.mount(scaffold, env());
            assertEquals(M3AdaptiveNavigationScaffold.WindowSizeClass.LARGE, scaffold.activeSizeClass());
            assertEquals(1, built.get());
        }
    }
}
