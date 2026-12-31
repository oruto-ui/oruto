package org.glavo.oruto.example.gallery;

import org.glavo.oruto.app.wasm.WasmFontCatalog;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.text.unicode.UnicodeProperties;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Modal;
import org.glavo.oruto.widgets.ModalController;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlVariant;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/// Shares local font access and loaded faces across the three browser selectors.
@NotNullByDefault
final class WasmFontPicker {
    /// Current preferences and text.
    private final GalleryState state;
    /// Rejects late browser callbacks after the canvas closes.
    private final WindowHostSession session;
    /// Window-local font catalog.
    private final DemoFonts fonts;
    /// Trigger highlighted while the picker is open.
    final Signal<@Nullable Widget> active = Signal.of(null);
    /// Content for the current trigger.
    private @Nullable Widget content;
    /// Inline substitute controller for the host popup.
    final ModalController modalController = new ModalController();
    /// Inline substitute for the host popup.
    final Modal modal = Modal.of(modalController, () -> () -> Objects.requireNonNull(content))
            .framed(false)
            .maxWidth(360)
            .maxHeight(408);

    /// Reuses the initial font and the same authorized snapshot throughout the window's lifetime.
    private final WasmFontCatalog catalog;
    /// Prevents duplicate permission requests while the browser is deciding.
    private boolean requesting;
    /// Shows an inline retry after a denied request or an empty catalog.
    private final Signal<Boolean> retry = Signal.of(false);
    /// Retains all missing characters for each in-flight fallback search.
    private final Map<String, Set<Integer>> missing = new HashMap<>();
    /// Concurrent requests for the same family share a single browser read.
    private final Map<String, List<Consumer<Boolean>>> pending = new HashMap<>();
    /// Last selection per role, guarding against out-of-order reads.
    private final Map<FontPicker.Mode, String> choices = new EnumMap<>(FontPicker.Mode.class);

    /// Binds the picker to the lifetime of this window.
    WasmFontPicker(GalleryState state, WindowHostSession session, DemoFonts fonts, WasmFontCatalog catalog) {
        this.state = state;
        this.session = session;
        this.fonts = fonts;
        this.catalog = catalog;
        fonts.manager().onMissingGlyph(this::missingGlyph);
    }

    /// Follows the active room's font preferences.
    void observe(Widget root) {
        root.mountScope().effect(() -> {
            state.fontCatalogRevision.get();
            var locale = state.locale.get();
            prefer(DemoFonts.familyStack(state.uiFontFamily.get()), locale);
            int page = state.page.get();
            if (page == GalleryState.PAGE_TYPOGRAPHY) {
                prefer(DemoFonts.specimenFamilyStack(state.specimenFontFamily.get()), locale);
            } else if (page == GalleryState.PAGE_DATA && state.dataTab.get() == GalleryState.DATA_TAB_EDITOR) {
                prefer(DemoFonts.editorFamilyStack(state.editorFontFamily.get()), locale);
            }
        });
    }

    /// Routes common-script symbols and CJK punctuation to families that can cover them.
    private static String fallbackGroup(int cp) {
        if (UnicodeProperties.isEmojiPresentation(cp) || UnicodeProperties.isExtendedPictographic(cp)) return "emoji";
        if (cp >= 0x3000 && cp <= 0x303f || cp >= 0xff01 && cp <= 0xffef) return "hani";
        if (cp >= 0x2100 && cp <= 0x2bff) return "symbols";
        return UnicodeProperties.openTypeScriptTag(cp).toAscii();
    }

    /// Posts fallback discovery outside the layout that encountered the missing character.
    private void missingGlyph(int cp) {
        String script = fallbackGroup(cp);
        @Nullable var batch = missing.get(script);
        if (batch != null) {
            batch.add(cp);
            return;
        }
        var points = new HashSet<Integer>();
        points.add(cp);
        missing.put(script, points);
        session.platformHost().eventLoop().post(() -> {
            if (session.runtime().isClosed()) return;
            var locale = state.locale.peek();
            var candidates = new ArrayList<String>();
            if (catalog.policy.allowsSystemFonts()) {
                candidates.addAll(switch (script) {
                    case "hani" -> regionalFamilies(switch (locale.getLanguage()) {
                        case "ja", "zh", "ko" -> locale;
                        default -> Locale.SIMPLIFIED_CHINESE;
                    });
                    case "kana" -> regionalFamilies(Locale.JAPANESE);
                    case "hang" -> regionalFamilies(Locale.KOREAN);
                    case "arab" -> List.of("Noto Sans Arabic", "Noto Naskh Arabic", "Tahoma", "Arial", "Geeza Pro");
                    case "mong" -> List.of("Mongolian Baiti", "Noto Sans Mongolian", "Mongolian White");
                    case "emoji" -> SystemFontCatalog.genericFamilies("emoji", locale);
                    default -> List.of();
                });
            }
            if (catalog.policy.allowsSystemFonts() && (script.equals("emoji") || script.equals("symbols"))) {
                if (script.equals("emoji")) candidates.add("Noto Emoji");
                candidates.addAll(List.of("Segoe UI Symbol", "Apple Symbols", "Noto Sans Symbols 2", "Noto Sans Symbols"));
            }
            if (catalog.policy.allowsBundledFonts()) {
                switch (script) {
                    case "hani", "kana" -> candidates.add("Gallery Sans CJK");
                    case "arab" -> candidates.add("Gallery Sans Arabic");
                    case "mong" -> candidates.add("Noto Sans Mongolian");
                    case "emoji" -> candidates.add("Gallery Emoji");
                }
            }
            supplement(script, points, candidates.iterator());
        });
    }

    /// Keeps generic Latin families out of script-specific fallback probes.
    private static @Unmodifiable List<String> regionalFamilies(Locale locale) {
        var names = new ArrayList<>(SystemFontCatalog.genericFamilies("system-ui", locale));
        names.removeAll(SystemFontCatalog.genericFamilies("system-ui", Locale.ROOT));
        return List.copyOf(names);
    }

    /// One matching glyph does not imply coverage of an entire script.
    private void supplement(String script, Set<Integer> points, Iterator<String> candidates) {
        while (candidates.hasNext()) {
            String key = DemoFonts.familyKey(candidates.next());
            @Nullable var face = catalog.face(key);
            if (face == null || catalog.isLoaded(key) || fonts.isCustomFamily(key)) continue;
            if (!catalog.beginAutomaticRead(key) && !pending.containsKey(key)) continue;
            read(key, face, success -> {
                if (success) {
                    var chain = fonts.chain(state.locale.peek());
                    points.removeIf(cp -> chain.resolve(cp).face().glyphId(cp) != 0);
                }
                if (points.isEmpty()) missing.remove(script);
                else supplement(script, points, candidates);
            });
            return;
        }
        missing.remove(script);
    }

    /// Stops at the first usable family for a live text stack. Previews never request the listed files.
    private void prefer(@Unmodifiable List<String> stack, Locale locale) {
        for (String family : stack) {
            var names = SystemFontCatalog.genericFamilies(family, locale);
            for (String name : names.isEmpty() ? List.of(family) : names) {
                if (fonts.isCustomFamily(name)) return;
                String key = DemoFonts.familyKey(name);
                @Nullable var face = catalog.face(key);
                if (face == null) continue;
                if (catalog.isLoaded(key) || pending.containsKey(key)) return;
                if (!catalog.beginAutomaticRead(key)) continue;
                read(key, face, success -> {
                    if (!success) prefer(stack, locale);
                });
                return;
            }
        }
    }

    /// Displays the catalog for the given UI, editor or specimen selector.
    void open(Widget owner, FontPicker.Mode mode, ReadableSignal<String> selected, Consumer<String> onSelect) {
        var view = FontPicker.buildPopupContent(state, fonts, mode, selected,
                name -> select(mode, selected, onSelect, name), () -> load(onSelect),
                accessButton(), modalController::close, () -> session.runtime().scheduleAfterCommit(() -> {
                    if (active.peek() == owner) {
                        active.set(null);
                        content = null;
                    }
                }));
        content = Box.of(() -> view.root()).size(360, 408).materialize();
        active.set(owner);
        modalController.open();
    }

    /// Optional access is always initiated by a user gesture in the picker.
    private @Nullable Widget accessButton() {
        if (!catalog.canRequestAccess()) return null;
        return Switch.of(Signal.computed(() -> {
            state.fontCatalogRevision.get();
            if (!catalog.canRequestAccess()) return "";
            return retry.get() ? state.messages().fontAccessRetry() : state.messages().fontAccess();
        }), label -> label.isEmpty() ? Box.create() : ActionButton.of(label, this::requestAccess)
                .size(ControlSize.S).variant(ControlVariant.ACCENT)).materialize();
    }

    /// Publishes a grant without remounting the gallery or losing manually imported fonts.
    private void requestAccess() {
        if (requesting || !catalog.canRequestAccess()) return;
        requesting = true;
        catalog.query(true, granted -> {
            if (session.runtime().isClosed()) return;
            session.runtime().runEventBatch(() -> {
                requesting = false;
                if (!granted) {
                    retry.set(true);
                    state.notifyUser(state.messages().fontAccessFailed());
                } else {
                    fonts.installLocalFamilies(catalog.localFamilies());
                    state.fontCatalogRevision.inc();
                }
            });
        });
    }

    /// Changes an explicit family only after its face is usable.
    private void select(FontPicker.Mode mode, ReadableSignal<String> selected, Consumer<String> onSelect, String name) {
        choices.put(mode, name);
        String key = DemoFonts.familyKey(name);
        @Nullable var face = catalog.face(key);
        if (face == null || fonts.isCustomFamily(name)) {
            onSelect.accept(name);
            return;
        }
        var previous = selected.peek();
        read(key, face, success -> {
            if (!name.equals(choices.get(mode)) || !previous.equals(selected.peek())) return;
            if (success) onSelect.accept(name);
            else state.notifyUser(state.messages().fontLoadFailed(name));
        });
    }

    /// Shares an in-flight read and retains only successfully registered faces.
    private void read(String key, WasmFontCatalog.Source face, Consumer<Boolean> done) {
        if (catalog.isLoaded(key)) {
            done.accept(true);
            return;
        }
        var waiting = pending.computeIfAbsent(key, _ -> new ArrayList<>());
        waiting.add(done);
        if (waiting.size() == 1) {
            face.load(bytes -> finish(key, face, bytes), () -> finish(key, face, null));
        }
    }

    /// Retains the primary face if the requested family cannot be read.
    private void finish(String key, WasmFontCatalog.Source face, byte @Nullable [] bytes) {
        if (session.runtime().isClosed()) return;
        session.runtime().runEventBatch(() -> {
            var callbacks = Objects.requireNonNull(pending.remove(key));
            boolean success = fonts.isCustomFamily(key);
            if (bytes != null && !success) {
                try {
                    fonts.registerLocalFace(face.family().strip(), face.postScriptName(), bytes);
                    catalog.markLoaded(key);
                    state.fontCatalogRevision.inc();
                    success = true;
                } catch (RuntimeException _) {
                    // Invalid or unsupported font data leaves the current selection intact.
                }
            }
            for (var callback : callbacks) callback.accept(success);
        });
    }

    /// Imports an additional user-selected font file.
    void load(Consumer<String> onLoaded) {
        @Nullable var root = session.runtime().root();
        @Nullable var files = root != null
                ? root.environment().get(org.glavo.oruto.core.environment.Environment.FILE_TRANSFER)
                : null;
        if (files == null) {
            files = session.platformHost().queryCapability(org.glavo.oruto.spi.dialog.FileTransferCapability.class);
        }
        if (files == null) {
            if (!session.runtime().isClosed()) state.notifyUser(state.messages().dkNoPicker());
            return;
        }
        var request = org.glavo.oruto.spi.dialog.FileOpenRequest.of(
                state.messages().appTitle(),
                new org.glavo.oruto.spi.dialog.FileFilter("Fonts", List.of("ttf", "otf", "ttc", "otc")));
        files.openFile(null, request).whenComplete((payload, failure) -> {
            if (session.runtime().isClosed()) return;
            if (failure != null) {
                state.notifyUser(state.messages().fontLoadFailed(""));
                return;
            }
            if (payload == null) return;
            session.runtime().runEventBatch(() -> {
                String name = payload.fileName();
                try {
                    var families = fonts.loadFontBytes(payload.copyBytes(), name);
                    state.fontCatalogRevision.inc();
                    onLoaded.accept(families.getFirst());
                    state.notifyUser(state.messages().fontLoaded(families.getFirst(), families.size()));
                } catch (RuntimeException _) {
                    state.notifyUser(state.messages().fontLoadFailed(name));
                }
            });
        });
    }
}
