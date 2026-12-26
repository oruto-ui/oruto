package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.platform.wasm.WasmLocalFonts;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.text.unicode.UnicodeProperties;
import org.glavo.oruto.widgets.Modal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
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
    /// Inline substitute for the host popup.
    final Modal modal = Modal.of(() -> Objects.requireNonNull(content)).framed(false)
            .maxWidth(360).maxHeight(408);

    /// Reuses the initial font and the same authorized snapshot throughout the window's lifetime.
    private final WasmFontCatalog catalog;
    /// Coalesces missing characters into a single asynchronous request per script.
    private final Set<String> requestedScripts = new HashSet<>();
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
            var locale = state.locale.get();
            prefer(DemoFonts.familyStack(state.uiFontFamily.get()), locale);
            switch (state.page.get()) {
                case GalleryState.PAGE_TYPOGRAPHY ->
                        prefer(DemoFonts.specimenFamilyStack(state.specimenFontFamily.get()), locale);
                case GalleryState.PAGE_EDITOR ->
                        prefer(DemoFonts.editorFamilyStack(state.editorFontFamily.get()), locale);
            }
        });
    }

    /// Posts fallback discovery outside the layout that encountered the missing character.
    private void missingGlyph(int cp) {
        String script = UnicodeProperties.isEmojiPresentation(cp)
                ? "emoji" : UnicodeProperties.openTypeScriptTag(cp).toAscii();
        if (!requestedScripts.add(script)) return;
        session.platformHost().eventLoop().post(() -> {
            if (session.runtime().isClosed()) return;
            var locale = state.locale.peek();
            var names = switch (script) {
                case "hani" -> SystemFontCatalog.genericFamilies("system-ui",
                        switch (locale.getLanguage()) {
                            case "ja", "zh", "ko" -> locale;
                            default -> Locale.SIMPLIFIED_CHINESE;
                        });
                case "kana" -> SystemFontCatalog.genericFamilies("system-ui", Locale.JAPANESE);
                case "hang" -> SystemFontCatalog.genericFamilies("system-ui", Locale.KOREAN);
                case "arab" -> List.of("Noto Sans Arabic", "Noto Naskh Arabic", "Tahoma", "Arial", "Geeza Pro");
                case "mong" -> List.of("Mongolian Baiti", "Noto Sans Mongolian", "Mongolian White");
                case "emoji" -> SystemFontCatalog.genericFamilies("emoji", locale);
                default -> List.<String>of();
            };
            prefer(names, locale);
        });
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
                if (catalog.loaded.contains(key) || pending.containsKey(key)) return;
                if (!catalog.attempted.add(key)) continue;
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
                modal::close, () -> session.runtime().scheduleAfterCommit(() -> {
                    if (active.peek() == owner) {
                        active.set(null);
                        content = null;
                    }
                }));
        content = Box.create().size(360, 408).child(view.root());
        active.set(owner);
        modal.title(state.messages().menuFont()).open();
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
    private void read(String key, WasmLocalFonts.Face face, Consumer<Boolean> done) {
        if (catalog.loaded.contains(key)) {
            done.accept(true);
            return;
        }
        var waiting = pending.computeIfAbsent(key, _ -> new ArrayList<>());
        waiting.add(done);
        if (waiting.size() == 1) {
            face.load(bytes -> finish(key, face, bytes), () -> finish(key, face, null));
        }
    }

    /// Retains the primary system face if the requested family cannot be read.
    private void finish(String key, WasmLocalFonts.Face face, byte @Nullable [] bytes) {
        if (session.runtime().isClosed()) return;
        session.runtime().runEventBatch(() -> {
            var callbacks = Objects.requireNonNull(pending.remove(key));
            boolean success = fonts.isCustomFamily(key);
            if (bytes != null && !success) {
                try {
                    fonts.registerLocalFace(face.family().strip(), face.postScriptName(), bytes);
                    catalog.loaded.add(key);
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
        WasmFilePicker.open(".ttf,.otf,.ttc,.otc", (name, bytes) -> {
            if (session.runtime().isClosed()) return;
            session.runtime().runEventBatch(() -> {
                try {
                    var families = fonts.loadFontBytes(bytes, name);
                    state.fontCatalogRevision.inc();
                    onLoaded.accept(families.getFirst());
                    state.notifyUser(state.messages().fontLoaded(families.getFirst(), families.size()));
                } catch (RuntimeException _) {
                    state.notifyUser(state.messages().fontLoadFailed(name));
                }
            });
        }, () -> {}, name -> {
            if (!session.runtime().isClosed()) state.notifyUser(state.messages().fontLoadFailed(name));
        });
    }
}
