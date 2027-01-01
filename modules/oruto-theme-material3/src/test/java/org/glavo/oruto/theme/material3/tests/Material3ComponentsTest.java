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
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.Box;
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
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.theme.material3.component.M3AdaptiveNavigationScaffoldWidget;
import org.glavo.oruto.theme.material3.component.M3BottomSheet;
import org.glavo.oruto.theme.material3.component.M3BottomSheetWidget;
import org.glavo.oruto.theme.material3.component.M3Card;
import org.glavo.oruto.theme.material3.component.M3CardWidget;
import org.glavo.oruto.theme.material3.component.M3Dialog;
import org.glavo.oruto.theme.material3.component.M3DialogWidget;
import org.glavo.oruto.theme.material3.component.M3ExtendedFabWidget;
import org.glavo.oruto.theme.material3.component.M3FabColorTone;
import org.glavo.oruto.theme.material3.component.M3FabElevationMode;
import org.glavo.oruto.theme.material3.component.M3FabSize;
import org.glavo.oruto.theme.material3.component.M3FabWidget;
import org.glavo.oruto.theme.material3.component.M3ListItemWidget;
import org.glavo.oruto.theme.material3.component.M3NavigationBarWidget;
import org.glavo.oruto.theme.material3.component.M3NavigationDrawerWidget;
import org.glavo.oruto.theme.material3.component.M3NavigationItem;
import org.glavo.oruto.theme.material3.component.M3NavigationRailWidget;
import org.glavo.oruto.theme.material3.component.M3SnackbarWidget;
import org.glavo.oruto.theme.material3.component.M3Text;
import org.glavo.oruto.theme.material3.component.M3TextFieldVariant;
import org.glavo.oruto.theme.material3.component.M3TextFieldWidget;
import org.glavo.oruto.theme.material3.component.M3TopAppBarStyle;
import org.glavo.oruto.theme.material3.component.M3TopAppBarWidget;
import org.glavo.oruto.widgets.PresentationDetent;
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
        var draftText = Signal.of("Keep me");
        var draft = new java.util.concurrent.atomic.AtomicReference<org.glavo.oruto.core.control.TextInput>();
        var bodyBuilds = new java.util.concurrent.atomic.AtomicInteger();
        var scaffold = new M3AdaptiveNavigationScaffoldWidget(
                () -> List.of(
                        M3NavigationItem.of("home", "Home", BoxWidget.create().size(20, 20)),
                        M3NavigationItem.of("explore", "Explore", BoxWidget.create().size(20, 20)),
                        M3NavigationItem.of("settings", "Settings", BoxWidget.create().size(20, 20))),
                selected, selected::set,
                () -> {
                    bodyBuilds.incrementAndGet();
                    var input = org.glavo.oruto.core.control.TextInput.controlled(draftText, draftText::set);
                    draft.set(input);
                    return ColumnWidget.create().children(input, M3CardWidget.elevated(BoxWidget.create().size(120, 60)));
                })
                .topBar(() -> M3TopAppBarWidget.of("Demo"))
                .fab(() -> M3FabWidget.of(BoxWidget.create().size(20, 20), "Add", () -> {}));

        try (var platform = HeadlessTestPlatform.create(new Size(400, 800), 1f, Color.WHITE)) {
            platform.mount(scaffold, env());
            platform.commit();
            assertEquals(WindowSizeClass.COMPACT, scaffold.activeSizeClass());
            var mountId = draft.get().mountId();
            draftText.set("Edited draft");
            platform.commit();
            assertEquals(0, platform.runtime().activeTickers());

            platform.runtime().configureViewport(new Size(700, 800), 1f, Color.WHITE);
            platform.commit();
            platform.commit();
            assertEquals(WindowSizeClass.MEDIUM, scaffold.activeSizeClass());
            assertEquals(1, bodyBuilds.get());
            assertEquals(mountId, draft.get().mountId());
            assertEquals("Edited draft", draft.get().text());

            platform.runtime().configureViewport(new Size(1000, 800), 1f, Color.WHITE);
            platform.commit();
            platform.commit();
            assertEquals(1, bodyBuilds.get());
            assertEquals(mountId, draft.get().mountId());
            assertEquals("Edited draft", draft.get().text());
            assertEquals(WindowSizeClass.EXPANDED, scaffold.activeSizeClass());
            assertEquals(WindowSizeClass.LARGE, WindowSizeClass.forWidth(1200f));
            assertEquals(WindowSizeClass.EXTRA_LARGE, WindowSizeClass.forWidth(1600f));
            try (var pixels = platform.renderPixels(RESOURCES)) {
                assertTrue(pixels.byteSize() > 0);
            }
        }
    }

    /// Modal `M3BottomSheetWidget` delegates detents, drag handle, and Back dismissal to `SheetWidget`.
    @Test
    void bottomSheetDetentsAndBackDismissal() {
        Signal<@org.jetbrains.annotations.Nullable PresentationDetent> detent = Signal.of(null);
        var sheet = M3BottomSheetWidget.modal(BoxWidget.create().size(200, 120), detent, detent::set);
        try (var platform = HeadlessTestPlatform.create(new Size(400, 800), 1f, Color.WHITE)) {
            platform.mount(sheet, env());
            assertFalse(sheet.handleBack());
            assertEquals(0, platform.runtime().activeTickers());

            sheet.requestDetent(PresentationDetent.LARGE);
            settle(platform);
            assertEquals(PresentationDetent.LARGE, detent.peek());
            assertEquals(0.92f, sheet.currentFraction(), 0.02f);
            assertTrue(sheet.isOverlay());

            // Clicking the centered drag handle toggles LARGE <-> MEDIUM.
            float expandedTop = 800f * (1f - sheet.currentFraction());
            platform.click(200f, expandedTop + 14f);
            settle(platform);
            assertEquals(PresentationDetent.MEDIUM, detent.peek());

            assertTrue(sheet.handleBack());
            settle(platform);
            assertNull(detent.peek());
            assertEquals(0f, sheet.currentFraction(), 0.01f);
            assertFalse(sheet.handleBack());
        }

        var content = BoxWidget.create().size(200, 120);
        var noHandleSheet = M3BottomSheetWidget.standard(content, Signal.of(PresentationDetent.MEDIUM), ignored -> {})
                .showDragHandle(false);
        try (var platform = HeadlessTestPlatform.create(new Size(400, 800), 1f, Color.WHITE)) {
            platform.mount(noHandleSheet, env());
            assertEquals(0.5f, noHandleSheet.currentFraction(), 0.02f);
        }
    }

    /// `M3TopAppBarWidget` tracks a bound `ScrollController` to raise its scrolled elevation fraction.
    @Test
    void topAppBarTracksScrollOffset() {
        var controller = new ScrollController();
        var bar = M3TopAppBarWidget.of("Gallery").style(M3TopAppBarStyle.MEDIUM).scrollController(controller);
        var scroll = ScrollViewWidget.of(BoxWidget.create().size(300, 1200)).verticalController(controller);
        var root = ColumnWidget.create().children(bar, scroll);
        try (var platform = HeadlessTestPlatform.create(new Size(360, 400), 1f, Color.WHITE)) {
            platform.mount(root.materialize(), env());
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
        var card = M3CardWidget.outlined(BoxWidget.create().size(100, 40)).onClick(() -> {});
        var item = M3ListItemWidget.of("Title").overline("Over").supporting("Support").divider(true).onClick(() -> {});
        var fab = M3FabWidget.of(BoxWidget.create().size(20, 20), "Create", () -> {});
        var extExpanded = Signal.ofBoolean(true);
        var extFab = new M3ExtendedFabWidget(BoxWidget.create().size(20, 20), "Compose", extExpanded, () -> {});
        var dismissed = Signal.ofBoolean(false);
        var snackbar = M3SnackbarWidget.of("Saved").duration(Duration.ofMillis(120)).onDismiss(() -> dismissed.set(true));
        var dialogOpen = Signal.ofBoolean(true);
        var dialog = M3DialogWidget.controlled("Confirm", BoxWidget.create().size(80, 30), dialogOpen, () -> dialogOpen.set(false));

        assertEquals(SemanticRole.BUTTON, card.semanticRole());
        assertEquals(SemanticRole.LIST_ITEM, item.semanticRole());
        assertEquals(SemanticRole.BUTTON, fab.semanticRole());
        assertEquals(SemanticRole.BUTTON, extFab.semanticRole());
        assertEquals(SemanticRole.STATUS, snackbar.semanticRole());
        assertNotEquals(SemanticRole.DIALOG, dialog.semanticRole(),
                "Outer M3DialogWidget must not duplicate the inner ModalWidget DIALOG role");

        var root = ColumnWidget.create().gap(8f).children(card, item, fab, extFab, snackbar, dialog);
        try (var platform = HeadlessTestPlatform.create(new Size(640, 720), 1f, Color.WHITE)) {
            platform.mount(root, env().with(Environment.REDUCED_MOTION, true));
            try (var ignored = platform.runtime().semanticsBus().subscribe(_ -> {})) {
                platform.runtime().requestCommit(org.glavo.oruto.core.DirtyDomain.SEMANTICS);
                platform.commit();
                var dialogNodes = platform.runtime().semanticsBus().nodes().stream()
                        .filter(n -> n.role() == SemanticRole.DIALOG).toList();
                assertEquals(1, dialogNodes.size(), "Exactly one DIALOG semantic node must exist when open");
                assertTrue(dialogNodes.getFirst().hasFlag(SemanticFlag.MODAL));
            }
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
            var nav = rail ? M3NavigationRailWidget.controlled(items, selected, selected::set)
                    : M3NavigationBarWidget.controlled(items, selected, selected::set);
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
        var expanded = Signal.ofBoolean(true);
        var fab = new M3ExtendedFabWidget(BoxWidget.create().size(24, 24), "Compose", expanded, () -> {});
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

    /// Window-modal M3DialogWidget inherits DialogWidget focus restoration and onCloseRequest vetoing.
    @Test void dialogEntranceSettles() {
        var open = Signal.ofBoolean(false);
        var trigger = org.glavo.oruto.widgets.ActionButtonWidget.of("Open");
        var allowClose = Signal.ofBoolean(false);
        var dialog = M3DialogWidget.controlled("Confirm", TextWidget.of("Continue?"), open, () -> open.set(false))
                .onCloseRequest(allowClose::peek);
        try (var platform = HeadlessTestPlatform.create(new Size(480, 360), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(trigger, dialog), env());
            assertTrue(platform.runtime().focusManager().requestFocus(new FocusTarget(trigger), true));
            open.set(true);
            platform.commit();
            assertTrue(dialog.isOverlay());
            // Veto blocks close request while allowClose is false.
            assertFalse(dialog.close());
            assertTrue(open.peek());
            allowClose.set(true);
            assertTrue(dialog.close());
            platform.commit();
            assertFalse(open.peek());
            assertSame(trigger, Objects.requireNonNull(platform.runtime().focusManager().currentFocus()).widget());
        }
    }

    /// Declarative M3* specs compose cleanly inside Flex.column() / Box.of() and honor M3Text roles.
    @Test void declarativeComponentsComposeCleanly() {
        var open = Signal.ofBoolean(false);
        Signal<@org.jetbrains.annotations.Nullable PresentationDetent> detent = Signal.of(null);
        var root = org.glavo.oruto.core.widgets.Flex.column(
                M3Text.of("Heading"),
                M3Card.elevated(M3Text.of("Card body").muted(true)),
                M3Dialog.controlled(open, () -> open.set(false), "Title", M3Text.of("Body")),
                M3BottomSheet.modal(M3Text.of("Sheet body"), detent, detent::set));
        try (var platform = HeadlessTestPlatform.create(new Size(400, 600), 1f, Color.WHITE)) {
            platform.mount(root.materialize(), env());
            platform.commit();
            assertEquals(0, platform.runtime().activeTickers());
        }
    }

    /// Samples transparent outline gaps (`y = 8`/`63`) and focused filled indicator (`y = 54`/`55`).
    @Test void fieldNotchFocusAndError() {
        for (var variant : M3TextFieldVariant.values()) {
            var error = Signal.of(false);
            var field = M3TextFieldWidget.of(variant, "Title").maxLength(24).supportingText("Optional")
                    .errorText(Signal.computed(() -> error.get() ? "Required" : null));
            try (var platform = HeadlessTestPlatform.create(new Size(280, 86), 1f, Color.TRANSPARENT)) {
                platform.mount(field, env());
                boolean outline = variant == M3TextFieldVariant.OUTLINED;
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

    /// Verifies dialog icon layout, snackbar persistence/height/RTL, and text field clear/disabled/empty-label rules.
    @Test void dialogSnackbarAndTextFieldSpecDetails() {
        var open = Signal.ofBoolean(true);
        var dialogIcon = BoxWidget.create().size(24, 24);
        var dialogBody = TextWidget.of("Body stays start aligned.");
        var dialog = M3DialogWidget.controlled("Alert Title", dialogBody, open, () -> open.set(false))
                .icon(dialogIcon).actions("Confirm", "Cancel");
        try (var platform = HeadlessTestPlatform.create(new Size(480, 360), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(dialog), env());
            var buttons = new java.util.ArrayList<org.glavo.oruto.widgets.ActionButtonWidget>();
            collectActionButtons(dialog, buttons);
            assertEquals(2, buttons.size());
        }

        var singleOpen = Signal.ofBoolean(true);
        var singleDialog = M3DialogWidget.controlled("Info", TextWidget.of("Done"), singleOpen,
                () -> singleOpen.set(false)).actions("OK", null);
        try (var platform = HeadlessTestPlatform.create(new Size(480, 360), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(singleDialog), env());
            var buttons = new java.util.ArrayList<org.glavo.oruto.widgets.ActionButtonWidget>();
            collectActionButtons(singleDialog, buttons);
            assertEquals(1, buttons.size());
            assertEquals("OK", buttons.getFirst().semanticName());
        }

        var actionDismissed = Signal.ofBoolean(false);
        var actionSnackbar = M3SnackbarWidget.of("Archived")
                .action("Undo", () -> {})
                .onDismiss(() -> actionDismissed.set(true));
        var twoLineSnackbar = M3SnackbarWidget.of("First line\nSecond line").dismissible(true);
        try (var platform = HeadlessTestPlatform.create(new Size(360, 200), 1f, Color.WHITE)) {
            platform.mount(ColumnWidget.create().gap(8f).children(actionSnackbar, twoLineSnackbar),
                    env().with(Environment.REDUCED_MOTION, true));
            platform.advanceTime(Duration.ofSeconds(5));
            assertFalse(actionDismissed.peek());
            assertTrue(Objects.requireNonNull(twoLineSnackbar.layoutGeometry()).logicalBounds().height() >= 68f);
        }

        var rtlText = M3SnackbarWidget.of("Hello").dismissible(true);
        try (var platform = HeadlessTestPlatform.create(new Size(360, 80), 1f, Color.WHITE)) {
            platform.mount(rtlText, env().with(Environment.TEXT_DIRECTION, org.glavo.oruto.text.TextDirection.RTL));
            var sbBounds = Objects.requireNonNull(rtlText.layoutGeometry()).logicalBounds();
            var closeBtns = new java.util.ArrayList<org.glavo.oruto.widgets.IconButtonWidget>();
            collectIconButtons(rtlText, closeBtns);
            assertEquals(1, closeBtns.size());
            assertEquals(sbBounds.x() + 4f,
                    Objects.requireNonNull(closeBtns.getFirst().layoutGeometry()).logicalBounds().x(), 1f);
        }

        var rtlField = M3TextFieldWidget.of(M3TextFieldVariant.OUTLINED, "Name").clearable();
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

        var noLabel = M3TextFieldWidget.of(M3TextFieldVariant.OUTLINED, "");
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

    /// Changing a card action updates both pointer and keyboard activation without remounting.
    @Test void cardActivationFollowsCurrentHandler() {
        var clicks = Signal.ofInt(0);
        var card = M3CardWidget.filled(BoxWidget.create().size(80, 40));
        try (var platform = HeadlessTestPlatform.create(new Size(160, 96), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(card), env());
            assertEquals(SemanticRole.GROUP, card.semanticRole());
            card.onClick(clicks::inc);
            platform.commit();
            platform.click(30f, 25f);
            assertEquals(1, clicks.peek());
            card.onClick(() -> clicks.set(clicks.peek() + 10));
            platform.commit();
            var focus = platform.runtime().focusManager();
            focus.requestFocus(new FocusTarget(card), true);
            platform.pressKey(PhysicalKey.SPACE, 0, null);
            assertEquals(11, clicks.peek());
            card.onClick(null);
            platform.commit();
            assertEquals(SemanticRole.GROUP, card.semanticRole());
            platform.click(30f, 25f);
            settle(platform);
            assertEquals(11, clicks.peek());
            assertEquals(0, platform.runtime().activeTickers());
        }
    }

    /// Verifies FAB sizes, tones, flat mode, text-only and RTL extended FAB, card hover/disabled, and list item states.
    @Test
    void cardFabExtendedFabAndListItemSpec() {
        var mediumFab = M3FabWidget.of(BoxWidget.create().size(24, 24), "Medium", () -> {})
                .size(M3FabSize.MEDIUM)
                .tone(M3FabColorTone.SECONDARY)
                .elevationMode(M3FabElevationMode.FLAT);
        var stdFab = M3FabWidget.of(BoxWidget.create().size(24, 24), "Standard", () -> {})
                .tone(M3FabColorTone.TERTIARY);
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

        var textOnlyFab = M3ExtendedFabWidget.of("New", () -> {});
        try (var platform = HeadlessTestPlatform.create(new Size(240, 80), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(textOnlyFab), env());
            var b = Objects.requireNonNull(textOnlyFab.layoutGeometry()).logicalBounds();
            assertTrue(b.width() >= 80f);
            assertEquals(56f, b.height());
        }

        var rtlIcon = BoxWidget.create().size(24, 24);
        var rtlFab = M3ExtendedFabWidget.of(rtlIcon, "Compose", () -> {});
        try (var platform = HeadlessTestPlatform.create(new Size(240, 80), 1f, Color.WHITE)) {
            platform.mount(StackWidget.create().children(rtlFab),
                    env().with(Environment.TEXT_DIRECTION, org.glavo.oruto.text.TextDirection.RTL));
            var fabRect = Objects.requireNonNull(rtlFab.layoutGeometry()).logicalBounds();
            var iconRect = Objects.requireNonNull(rtlIcon.layoutGeometry()).logicalBounds();
            assertEquals(fabRect.maxX() - 16f, iconRect.maxX(), 1f);
        }

        var cardClicks = Signal.ofInt(0);
        var card = M3CardWidget.elevated(BoxWidget.create().size(100, 40)).onClick(cardClicks::inc);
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
        var item = M3ListItemWidget.of("Primary").supporting("Line 1\nLine 2").selected(true)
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
        var navBar = M3NavigationBarWidget.controlled(navItems, selected, selected::set);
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
        var drawer = M3NavigationDrawerWidget.standard(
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
        var built = new java.util.concurrent.atomic.AtomicInteger();
        var selected = Signal.of("home");
        var scaffold = new M3AdaptiveNavigationScaffoldWidget(
                () -> List.of(M3NavigationItem.of("home", "Home", BoxWidget.create().size(20, 20)),
                        M3NavigationItem.of("settings", "Settings", BoxWidget.create().size(20, 20))),
                selected, selected::set, () -> { built.incrementAndGet(); return BoxWidget.create(); });
        var resources = new ResourceLifecycleTracker();
        resources.registerBorrowed(ResourceKey.of(new FontResourceId(1)), () -> {});
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(1280, 800), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (_, _, _, _, _) -> true,
                     resources, RenderThreadingMode.INLINE)) {
            session.mount(scaffold, env());
            assertEquals(WindowSizeClass.LARGE, scaffold.activeSizeClass());
            assertEquals(1, built.get());
        }
    }

    /// Locates the first descendant BoxWidget carrying an explicit corner radius.
    private static @org.jetbrains.annotations.Nullable org.glavo.oruto.base.geometry.CornerRadii
    findCardRadii(org.glavo.oruto.core.component.Widget root) {
        if (root instanceof BoxWidget box) {
            var radii = box.presented(org.glavo.oruto.core.style.StyleKey.CORNER_RADII);
            if (radii != null && radii.topLeft() >= 20f) return radii;
        }
        for (var child : root.children()) {
            var found = findCardRadii(child);
            if (found != null) return found;
        }
        return null;
    }

    /// M3Dialog and M3BottomSheet apply the MD3 28dp extraLarge corner token and bind formal controllers.
    @Test void m3DialogAndBottomSheetUseExtraLargeCornerTokenAndControllers() {
        var dialogController = new org.glavo.oruto.widgets.DialogController();
        var m3Dialog = M3Dialog.of(dialogController, "Settings", M3Text.of("Body"))
                .actions("Save", "Cancel");
        try (var h = HeadlessTestPlatform.create(new Size(640, 480), 1f, Color.WHITE)) {
            var root = m3Dialog.materialize();
            h.mount(StackWidget.create().children(root), env().with(Environment.REDUCED_MOTION, true));
            assertFalse(dialogController.isOpen());
            h.runtime().runEventBatch(dialogController::open);
            h.commit();
            assertTrue(dialogController.isOpen());
            var radii = findCardRadii(root);
            assertNotNull(radii, "Expected MD3 dialog card with extraLarge corner radii");
            assertEquals(28f, radii.topLeft(), 0.01f);
            h.runtime().runEventBatch(dialogController::close);
            h.commit();
            assertFalse(dialogController.isOpen());
        }

        // State-first M3Dialog.controlled signature opens and dismisses cleanly.
        var open = Signal.ofBoolean(true);
        var controlledDialog = M3Dialog.controlled(open, () -> open.set(false), "Confirm", M3Text.of("Proceed?"));
        try (var h = HeadlessTestPlatform.create(new Size(640, 480), 1f, Color.WHITE)) {
            h.mount(StackWidget.create().children(controlledDialog.materialize()),
                    env().with(Environment.REDUCED_MOTION, true));
            assertNotNull(h.findByRoleAndName(SemanticRole.DIALOG, "Confirm"));
            h.pressKey(org.glavo.oruto.core.input.PhysicalKey.ESCAPE, 0, null);
            assertFalse(open.peek());
        }

        // M3BottomSheet binds SheetController and renders a 28dp top-left corner radius (distinct from 12-16dp).
        var sheetController = new org.glavo.oruto.widgets.SheetController();
        var sheet = M3BottomSheet.of(sheetController, Box.create().size(200, 120));
        try (var h = HeadlessTestPlatform.create(new Size(400, 800), 1f, Color.WHITE)) {
            h.mount(StackWidget.create().children(sheet.materialize()),
                    env().with(Environment.REDUCED_MOTION, true));
            h.runtime().runEventBatch(() -> sheetController.open(PresentationDetent.MEDIUM));
            h.commit();
            assertEquals(PresentationDetent.MEDIUM, sheetController.activeDetent());
            int sheetTop = 400;
            int outsideArc = pixel(h, 8, sheetTop + 8);
            int insidePanel = pixel(h, 40, sheetTop + 8);
            assertNotEquals(insidePanel, outsideArc,
                    "Expected (8, 408) to lie outside the 28dp rounded top-left MD3 bottom sheet corner");
            h.runtime().runEventBatch(sheetController::close);
            h.commit();
            assertNull(sheetController.activeDetent());
        }
    }

    /// Verifies M3ListItem merging preserves interactive trailing controls and all M3Interactions widgets execute semantic CLICK.
    @Test void m3InteractiveComponentsExposeAndDispatchSemanticClick() {
        var listClicks = Signal.ofInt(0);
        var cardClicks = Signal.ofInt(0);
        var fabClicks = Signal.ofInt(0);
        var extFabClicks = Signal.ofInt(0);
        var searchClicks = Signal.ofInt(0);

        var trailingSwitch = org.glavo.oruto.widgets.ToggleSwitchWidget.of("Mute");
        trailingSwitch.testTag("row-switch");
        var listItem = M3ListItemWidget.of("Alice")
                .overline("Team")
                .supporting("Online")
                .trailing(trailingSwitch)
                .onClick(listClicks::inc);
        listItem.testTag("m3-item");

        var card = M3CardWidget.outlined(BoxWidget.create().size(100, 40)).onClick(cardClicks::inc);
        card.testTag("m3-card");

        var fab = M3FabWidget.of(BoxWidget.create().size(20, 20), "Create", fabClicks::inc);
        fab.testTag("m3-fab");

        var extFab = M3ExtendedFabWidget.of(BoxWidget.create().size(20, 20), "Compose", extFabClicks::inc);
        extFab.testTag("m3-ext-fab");

        var search = org.glavo.oruto.theme.material3.component.M3SearchBarWidget.trigger("Search", searchClicks::inc);
        search.testTag("m3-search");

        var root = ColumnWidget.create().gap(8f).children(listItem, card, fab, extFab, search);
        try (var h = HeadlessTestPlatform.create(new Size(640, 720), 1f, Color.WHITE)) {
            h.mount(root, env());

            var itemNode = h.requireByTestTag("m3-item");
            assertEquals(SemanticRole.LIST_ITEM, itemNode.role());
            assertEquals("Team, Alice, Online", itemNode.name());
            assertTrue(itemNode.actions().contains(org.glavo.oruto.core.semantics.SemanticAction.CLICK));
            assertEquals(1, itemNode.childIds().size());
            var switchNode = h.runtime().semanticsBus().node(itemNode.childIds().getFirst());
            assertNotNull(switchNode);
            assertEquals("row-switch", switchNode.testTag());
            assertEquals(SemanticRole.SWITCH, switchNode.role());

            assertEquals(org.glavo.oruto.core.semantics.ActionDispatchStatus.EXECUTED,
                    h.performAction(itemNode, org.glavo.oruto.core.semantics.SemanticAction.CLICK));
            assertEquals(1, listClicks.peek());

            assertEquals(org.glavo.oruto.core.semantics.ActionDispatchStatus.EXECUTED,
                    h.performAction(h.requireByTestTag("m3-card"), org.glavo.oruto.core.semantics.SemanticAction.CLICK));
            assertEquals(1, cardClicks.peek());

            assertEquals(org.glavo.oruto.core.semantics.ActionDispatchStatus.EXECUTED,
                    h.performAction(h.requireByTestTag("m3-fab"), org.glavo.oruto.core.semantics.SemanticAction.CLICK));
            assertEquals(1, fabClicks.peek());

            assertEquals(org.glavo.oruto.core.semantics.ActionDispatchStatus.EXECUTED,
                    h.performAction(h.requireByTestTag("m3-ext-fab"), org.glavo.oruto.core.semantics.SemanticAction.CLICK));
            assertEquals(1, extFabClicks.peek());

            assertEquals(org.glavo.oruto.core.semantics.ActionDispatchStatus.EXECUTED,
                    h.performAction(h.requireByTestTag("m3-search"), org.glavo.oruto.core.semantics.SemanticAction.CLICK));
            assertEquals(1, searchClicks.peek());
        }
    }

    /// Verifies M3Indication handles pointer press, keyboard centered splash, same-frame press+release,
    /// reduced-motion suppression, and dynamic ThemeScope switching to StateLayerIndication.
    @Test void m3IndicationUnifiedLifecycleAndThemeSwitching() {
        var source = org.glavo.oruto.core.interaction.MutableInteractionSource.create();
        var target = BoxWidget.create().size(120, 48)
                .use(org.glavo.oruto.core.spec.WidgetDirectives.clickable(source, () -> {}))
                .use(org.glavo.oruto.core.spec.WidgetDirectives.indication(source));
        var activeTheme = Signal.of(Material3Theme.light());
        var root = org.glavo.oruto.theme.ThemeScope.of(activeTheme, () -> target).materialize();

        try (var h = HeadlessTestPlatform.create(new Size(240, 120), 1f, Color.WHITE)) {
            h.mount(root, env());
            assertSame(org.glavo.oruto.theme.material3.M3Indication.INSTANCE,
                    target.environment().get(Environment.INDICATION));
            assertEquals(0, h.runtime().activeTickers());

            // Same-frame keyboard press + release triggers active splash ticker and settles cleanly.
            var kbdPress = new org.glavo.oruto.core.interaction.PressInteraction.Press(0f, 0f, null, true);
            source.emit(kbdPress);
            source.emit(new org.glavo.oruto.core.interaction.PressInteraction.Release(kbdPress));
            assertTrue(h.runtime().activeTickers() > 0);
            settle(h);
            assertEquals(0, h.runtime().activeTickers());

            // Pointer press + release animates origin-anchored splash and settles cleanly.
            var ptrPress = new org.glavo.oruto.core.interaction.PressInteraction.Press(24f, 16f, null, false);
            source.emit(ptrPress);
            assertTrue(h.runtime().activeTickers() > 0);
            source.emit(new org.glavo.oruto.core.interaction.PressInteraction.Release(ptrPress));
            settle(h);
            assertEquals(0, h.runtime().activeTickers());

            // Switching ThemeScope from Material 3 to default theme swaps Environment.INDICATION with zero leaks.
            activeTheme.set(org.glavo.oruto.theme.Themes.light());
            h.advanceTime(Duration.ofMillis(16));
            assertSame(org.glavo.oruto.theme.StateLayerIndication.INSTANCE,
                    target.environment().get(Environment.INDICATION));
            assertEquals(0, h.runtime().activeTickers());
        }

        // Reduced motion suppresses ripple animation tickers completely.
        var reducedSource = org.glavo.oruto.core.interaction.MutableInteractionSource.create();
        var reducedBox = BoxWidget.create().size(120, 48)
                .use(org.glavo.oruto.core.spec.WidgetDirectives.indication(reducedSource));
        var reducedEnv = env().with(Environment.REDUCED_MOTION, true);
        try (var h = HeadlessTestPlatform.create(new Size(240, 120), 1f, Color.WHITE)) {
            h.mount(reducedBox, reducedEnv);
            var press = new org.glavo.oruto.core.interaction.PressInteraction.Press(20f, 20f);
            reducedSource.emit(press);
            assertEquals(0, h.runtime().activeTickers());
            reducedSource.emit(new org.glavo.oruto.core.interaction.PressInteraction.Release(press));
            assertEquals(0, h.runtime().activeTickers());
        }
    }

    /// Dispatches a canonical scroll wheel sample against the current snapshot.
    private static void sendScroll(HeadlessTestPlatform h, float x, float y, float dy, long t) {
        var hits = h.runtime().lastHitTestSnapshot();
        long gen = hits == null ? 1L : hits.surfaceGeneration();
        long ver = hits == null ? 0L : hits.commitVersion();
        h.runtime().inputDispatcher().dispatch(new org.glavo.oruto.core.input.PointerEvent(1,
                org.glavo.oruto.core.input.PointerKind.MOUSE,
                org.glavo.oruto.core.input.StylusTool.NONE,
                org.glavo.oruto.core.input.PointerAction.SCROLL,
                x, y, 0f, 0f, dy,
                org.glavo.oruto.core.input.ScrollSource.WHEEL,
                org.glavo.oruto.core.input.ScrollPhase.NONE,
                true, false, 0, 0, 0, t, gen, ver, 0L, 0L, 1f, 0f));
        h.commit();
    }

    /// Verifies pinned, enterAlways, and exitUntilCollapsed M3TopAppBarScrollBehavior modes via nested scroll.
    @Test void topAppBarScrollBehaviorModesCoordinateWithNestedScroll() {
        // 1. Pinned: height remains 64dp while overlappedFraction updates on scroll.
        var pinnedState = new org.glavo.oruto.theme.material3.component.M3TopAppBarScrollState();
        var pinnedBehavior = org.glavo.oruto.theme.material3.component.M3TopAppBarScrollBehavior.pinned(pinnedState);
        var pinnedBar = M3TopAppBarWidget.of("Pinned").scrollBehavior(pinnedBehavior);
        var pinnedList = ScrollViewWidget.of(BoxWidget.create().size(360, 1200));
        var pinnedRoot = ColumnWidget.create().children(pinnedBar, pinnedList)
                .nestedScrollConnection(pinnedBehavior.nestedScrollConnection());
        try (var h = HeadlessTestPlatform.create(new Size(360, 400), 1f, Color.WHITE)) {
            h.mount(pinnedRoot, env());
            sendScroll(h, 180, 200, 64, 0L);
            h.commit();
            assertEquals(64f, pinnedBar.layoutGeometry().logicalBounds().height(), 0.5f);
            assertEquals(1f, pinnedState.peekOverlappedFraction(), 0.01f);
            assertEquals(0f, pinnedState.peekCollapsedFraction(), 0.01f);
        }

        // 2. enterAlways: collapses first on scroll down, immediately expands on scroll up mid-list, and snaps on fling.
        var enterState = new org.glavo.oruto.theme.material3.component.M3TopAppBarScrollState();
        var enterBehavior = org.glavo.oruto.theme.material3.component.M3TopAppBarScrollBehavior.enterAlways(enterState);
        var enterBar = M3TopAppBarWidget.of("Enter").style(M3TopAppBarStyle.MEDIUM).scrollBehavior(enterBehavior);
        var enterCtrl = new ScrollController();
        var enterList = ScrollViewWidget.of(BoxWidget.create().size(360, 1200)).verticalController(enterCtrl);
        var enterRoot = ColumnWidget.create().children(enterBar, enterList)
                .nestedScrollConnection(enterBehavior.nestedScrollConnection());
        try (var h = HeadlessTestPlatform.create(new Size(360, 400), 1f, Color.WHITE)) {
            h.mount(enterRoot, env());
            assertEquals(112f, enterBar.layoutGeometry().logicalBounds().height(), 0.5f);
            sendScroll(h, 180, 250, 80, 0L);
            h.commit();
            assertEquals(-48f, enterState.peekHeightOffset(), 0.5f);
            assertEquals(64f, enterBar.layoutGeometry().logicalBounds().height(), 0.5f);
            assertEquals(32.0, enterCtrl.offset(), 0.5);

            // Scrolling up mid-list expands bar immediately before list offset drops.
            sendScroll(h, 180, 250, -20, 16_000_000L);
            h.commit();
            assertEquals(-28f, enterState.peekHeightOffset(), 0.5f);
            assertEquals(32.0, enterCtrl.offset(), 0.5);

            // Fling settlement snaps partial offset cleanly to endpoint with zero active tickers.
            enterBehavior.nestedScrollConnection().onPostFling(
                    org.glavo.oruto.core.scroll.NestedScrollVelocity.ZERO,
                    org.glavo.oruto.core.scroll.NestedScrollVelocity.ZERO);
            settle(h);
            assertTrue(enterState.peekHeightOffset() == -48f || enterState.peekHeightOffset() == 0f);
            assertEquals(0, h.runtime().activeTickers());
        }

        // 3. exitUntilCollapsed: collapses first, scrolls list up before expanding at offset 0.
        var exitState = new org.glavo.oruto.theme.material3.component.M3TopAppBarScrollState();
        var exitBehavior = org.glavo.oruto.theme.material3.component.M3TopAppBarScrollBehavior.exitUntilCollapsed(exitState);
        var exitBar = M3TopAppBarWidget.of("Exit").style(M3TopAppBarStyle.MEDIUM).scrollBehavior(exitBehavior);
        var exitCtrl = new ScrollController();
        var exitList = ScrollViewWidget.of(BoxWidget.create().size(360, 1200)).verticalController(exitCtrl);
        var exitRoot = ColumnWidget.create().children(exitBar, exitList)
                .nestedScrollConnection(exitBehavior.nestedScrollConnection());
        try (var h = HeadlessTestPlatform.create(new Size(360, 400), 1f, Color.WHITE)) {
            h.mount(exitRoot, env());
            sendScroll(h, 180, 250, 88, 0L);
            h.commit();
            assertEquals(-48f, exitState.peekHeightOffset(), 0.5f);
            assertEquals(40.0, exitCtrl.offset(), 0.5);

            // Scrolling up by 25 scrolls list first while keeping bar collapsed.
            sendScroll(h, 180, 250, -25, 16_000_000L);
            h.commit();
            assertEquals(-48f, exitState.peekHeightOffset(), 0.5f);
            assertEquals(15.0, exitCtrl.offset(), 0.5);

            // Remaining negative delta past offset 0 expands bar via onPostScroll.
            sendScroll(h, 180, 250, -35, 32_000_000L);
            h.commit();
            assertEquals(0.0, exitCtrl.offset(), 0.5);
            assertEquals(-28f, exitState.peekHeightOffset(), 0.5f);
        }
    }

    /// Monotonic synthetic event timestamp for horizontal drag helpers.
    private long nextPointerTimeNanos;

    /// Simulates a horizontal touch drag against the current hit-test snapshot.
    private void dragHorizontal(HeadlessTestPlatform h, float x0, float x1, float y, int steps) {
        var hits = h.runtime().lastHitTestSnapshot();
        long gen = hits == null ? 1L : hits.surfaceGeneration();
        long ver = hits == null ? 0L : hits.commitVersion();
        long t = nextPointerTimeNanos;
        h.runtime().inputDispatcher().dispatch(new org.glavo.oruto.core.input.PointerEvent(1,
                org.glavo.oruto.core.input.PointerKind.TOUCH, org.glavo.oruto.core.input.StylusTool.NONE,
                org.glavo.oruto.core.input.PointerAction.DOWN, x0, y, 1f, 0f, 0f, false, 1, 1, 0, t, gen, ver));
        h.commit();
        for (int i = 1; i <= steps; i++) {
            float x = x0 + (x1 - x0) * (i / (float) steps);
            t += 16_000_000L;
            h.runtime().inputDispatcher().dispatch(new org.glavo.oruto.core.input.PointerEvent(1,
                    org.glavo.oruto.core.input.PointerKind.TOUCH, org.glavo.oruto.core.input.StylusTool.NONE,
                    org.glavo.oruto.core.input.PointerAction.MOVE, x, y, 1f, 0f, 0f, false, 0, 1, 0, t, gen, ver));
            h.commit();
        }
        t += 16_000_000L;
        h.runtime().inputDispatcher().dispatch(new org.glavo.oruto.core.input.PointerEvent(1,
                org.glavo.oruto.core.input.PointerKind.TOUCH, org.glavo.oruto.core.input.StylusTool.NONE,
                org.glavo.oruto.core.input.PointerAction.UP, x1, y, 0f, 0f, 0f, false, 1, 0, 0, t, gen, ver));
        h.commit();
        nextPointerTimeNanos = t + 32_000_000L;
    }

    /// Modal M3SideSheetWidget supports swipe-to-dismiss in LTR/RTL, respects veto, and restores focus.
    @Test void sideSheetSwipeToDismissHonorsRtlVetoAndFocusRestore() {
        var open = Signal.ofBoolean(false);
        var allowClose = new java.util.concurrent.atomic.AtomicBoolean(false);
        var trigger = org.glavo.oruto.widgets.ActionButtonWidget.of("Open", () -> open.set(true));
        var sheet = org.glavo.oruto.theme.material3.component.M3SideSheetWidget
                .modal("Filters", open, open::set, BoxWidget.create().size(200, 100))
                .side(org.glavo.oruto.widgets.DrawerSide.END)
                .width(280f)
                .onCloseRequest(allowClose::get);
        var root = StackWidget.create().children(trigger, sheet);

        try (var h = HeadlessTestPlatform.create(new Size(480, 400), 1f, Color.WHITE)) {
            h.mount(root, env().with(Environment.REDUCED_MOTION, true));
            h.pressKey(PhysicalKey.TAB, 0, null);
            assertSame(trigger, h.runtime().focusManager().currentFocus().widget());

            h.runtime().runEventBatch(() -> open.set(true));
            h.commit();
            assertTrue(open.peek());

            // Short swipe stays open.
            dragHorizontal(h, 240f, 290f, 200f, 4);
            assertTrue(open.peek());

            // Long swipe while vetoed keeps sheet open.
            dragHorizontal(h, 240f, 460f, 200f, 6);
            assertTrue(open.peek());

            // Long swipe with close allowed dismisses and restores focus to trigger.
            allowClose.set(true);
            dragHorizontal(h, 240f, 460f, 200f, 6);
            h.advanceTime(Duration.ofMillis(200));
            assertFalse(open.peek());
            assertSame(trigger, h.runtime().focusManager().currentFocus().widget());
        }

        // RTL END side sheet docks on left edge and dismisses on swipe left.
        var rtlOpen = Signal.ofBoolean(true);
        var rtlSheet = org.glavo.oruto.theme.material3.component.M3SideSheetWidget
                .modal("Filters", rtlOpen, rtlOpen::set, BoxWidget.create().size(200, 100))
                .side(org.glavo.oruto.widgets.DrawerSide.END)
                .width(280f);
        try (var h = HeadlessTestPlatform.create(new Size(480, 400), 1f, Color.WHITE)) {
            h.mount(rtlSheet, env()
                    .with(Environment.REDUCED_MOTION, true)
                    .with(Environment.TEXT_DIRECTION, org.glavo.oruto.text.TextDirection.RTL));
            dragHorizontal(h, 220f, 20f, 200f, 6);
            h.advanceTime(Duration.ofMillis(200));
            assertFalse(rtlOpen.peek());
        }
    }
}
