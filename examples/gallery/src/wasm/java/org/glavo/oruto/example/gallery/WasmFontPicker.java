package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.platform.wasm.WasmLocalFonts;
import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Modal;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.glavo.oruto.widgets.theme.ControlVariant;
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

    /// Preferred normal face for each available local family.
    private final Map<String, WasmLocalFonts.Face> faces = new HashMap<>();
    /// Families already registered for the lifetime of this canvas.
    private final Set<String> loaded = new HashSet<>();
    /// Automatic matches are attempted once. Explicit selections can retry a failed read.
    private final Set<String> attempted = new HashSet<>();
    /// Concurrent requests for the same family share a single browser read.
    private final Map<String, List<Consumer<Boolean>>> pending = new HashMap<>();
    /// Last selection per role, guarding against out-of-order reads.
    private final Map<FontPicker.Mode, String> choices = new EnumMap<>(FontPicker.Mode.class);
    /// Whether an explicit request is awaiting the browser's decision.
    private boolean requesting;
    /// Whether the catalog is ready for matching.
    private final Signal<Boolean> available = Signal.of(false);
    /// Whether the picker should offer a retry.
    private final Signal<Boolean> retry = Signal.of(false);

    /// Binds the picker to the lifetime of this window.
    WasmFontPicker(GalleryState state, WindowHostSession session, DemoFonts fonts) {
        this.state = state;
        this.session = session;
        this.fonts = fonts;
    }

    /// Checks existing permission without prompting and follows the active room's font preferences.
    void observe(Widget root) {
        if (!WasmLocalFonts.isSupported()) return;
        query(false);
        root.mountScope().effect(() -> {
            if (!available.get()) return;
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

    /// Publishes metadata only. The permission request must start inside the button action.
    private void query(boolean prompt) {
        if (requesting || available.peek()) return;
        requesting = prompt;
        WasmLocalFonts.query(prompt, result -> {
            if (session.runtime().isClosed() || available.peek() || requesting != prompt) return;
            session.runtime().runEventBatch(() -> {
                requesting = false;
                if (result.isEmpty()) {
                    if (prompt) retry.set(true);
                    return;
                }
                for (var face : result) {
                    faces.merge(DemoFonts.familyKey(face.family()), face,
                            (a, b) -> rank(a) <= rank(b) ? a : b);
                }
                fonts.installLocalFamilies(result.stream().map(WasmLocalFonts.Face::family).toList());
                state.fontCatalogRevision.inc();
                available.set(true);
            });
        });
    }

    /// Prefers a regular upright face even when the browser lists bold or italic first.
    private static int rank(WasmLocalFonts.Face face) {
        return switch (face.style().strip().toLowerCase(Locale.ROOT)) {
            case "regular", "normal", "roman" -> 0;
            case "book", "medium", "standard" -> 1;
            default -> face.postScriptName().toLowerCase(Locale.ROOT).endsWith("-regular") ? 0 : 2;
        };
    }

    /// Reads at most one local match for a live text stack. Picker previews never request files.
    private void prefer(@Unmodifiable List<String> stack, Locale locale) {
        for (String family : stack) {
            var names = SystemFontCatalog.genericFamilies(family, locale);
            for (String name : names.isEmpty() ? List.of(family) : names) {
                if (fonts.isCustomFamily(name)) return;
                String key = DemoFonts.familyKey(name);
                @Nullable var face = faces.get(key);
                if (face == null) continue;
                if (attempted.add(key)) read(key, face, _ -> {});
                return;
            }
        }
    }

    /// Displays the catalog for the given UI, editor or specimen selector.
    void open(Widget owner, FontPicker.Mode mode, ReadableSignal<String> selected, Consumer<String> onSelect) {
        var view = FontPicker.buildPopupContent(state, fonts, mode, selected,
                name -> select(mode, selected, onSelect, name), () -> load(onSelect),
                accessButton(), modal::close, () -> session.runtime().scheduleAfterCommit(() -> {
                    if (active.peek() == owner) {
                        active.set(null);
                        content = null;
                    }
                }));
        content = Box.create().size(360, 408).child(view.root());
        active.set(owner);
        modal.title(state.messages().menuFont()).open();
    }

    /// Offers local access only when the browser supports it and no catalog is available.
    private @Nullable Widget accessButton() {
        if (!WasmLocalFonts.isSupported() || available.peek()) return null;
        return Switch.of(Signal.computed(() -> available.get() ? "" :
                retry.get() ? state.messages().fontAccessRetry() : state.messages().fontAccess()), label ->
                label.isEmpty() ? Box.create() : ActionButton.of(label, () -> query(true))
                        .size(ControlSize.S).variant(ControlVariant.ACCENT));
    }

    /// Changes an explicit family only after its face is usable.
    private void select(FontPicker.Mode mode, ReadableSignal<String> selected, Consumer<String> onSelect, String name) {
        choices.put(mode, name);
        String key = DemoFonts.familyKey(name);
        @Nullable var face = faces.get(key);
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
        if (loaded.contains(key)) {
            done.accept(true);
            return;
        }
        var waiting = pending.computeIfAbsent(key, _ -> new ArrayList<>());
        waiting.add(done);
        if (waiting.size() == 1) {
            face.load(bytes -> finish(key, face, bytes), () -> finish(key, face, null));
        }
    }

    /// Completes the read on the browser thread with the bundled fallbacks still available.
    private void finish(String key, WasmLocalFonts.Face face, byte @Nullable [] bytes) {
        if (session.runtime().isClosed()) return;
        session.runtime().runEventBatch(() -> {
            var callbacks = Objects.requireNonNull(pending.remove(key));
            boolean success = fonts.isCustomFamily(key);
            if (bytes != null && !success) {
                try {
                    fonts.registerLocalFace(face.family().strip(), face.postScriptName(), bytes);
                    loaded.add(key);
                    state.fontCatalogRevision.inc();
                    success = true;
                } catch (RuntimeException _) {
                    // Invalid or unsupported font data leaves the current selection intact.
                }
            }
            for (var callback : callbacks) callback.accept(success);
        });
    }

    /// Imports a font file independently of system font permission.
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
