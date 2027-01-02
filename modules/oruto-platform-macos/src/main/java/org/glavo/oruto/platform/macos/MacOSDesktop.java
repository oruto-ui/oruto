package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.spi.clipboard.*;
import org.glavo.oruto.spi.dialog.*;
import org.glavo.oruto.spi.storage.*;
import org.glavo.oruto.platform.macos.internal.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.*;
import java.nio.file.Path;
import static java.lang.foreign.ValueLayout.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;

/// Main-thread pasteboard, appearance and asynchronous panel services.
@NotNullByDefault
@SuppressWarnings({"try","restricted"})
final class MacOSDesktop implements DesktopLaunchCapability, ClipboardCapability, SystemAppearanceCapability, FileDialogCapability {
    /// Main application.
    private final MacOSPlatformHost host;
    /// Last known preference snapshot.
    private SystemAppearance appearance = SystemAppearance.DEFAULT;
    /// Active session observer.
    private @Nullable Consumer<SystemAppearance> listener;
    /// Last known interaction hints snapshot.
    private InteractionHints interactionHints = InteractionHints.DEFAULT;
    /// Active interaction-hints observer.
    private @Nullable Consumer<InteractionHints> interactionHintsListener;
    /// Capability adapter exposing live macOS interaction hints.
    final InteractionHintsCapability interactionHintsCapability = new InteractionHintsCapability() {
        /// Returns the latest observed macOS interaction hints.
        @Override public InteractionHints currentHints() { return interactionHints; }
        /// Replaces or clears the platform-thread observer.
        @Override public void setListener(@Nullable Consumer<InteractionHints> value) { interactionHintsListener = value; }
    };
    /// Outstanding native panels, keyed by the captured block identifier.
    private static final Map<Long,RunnableDialog> PENDING = new ConcurrentHashMap<>();
    /// Process-unique block capture identifier.
    private static final AtomicLong NEXT_ID = new AtomicLong();
    /// Keeps the panel alive until completion.
    @NotNullByDefault
    private record RunnableDialog(MacOSDesktop owner, MemorySegment panel, boolean save,
                                  CompletableFuture<@Unmodifiable List<Path>> result) {}
    /// Block descriptor and invoke pointer remain valid for all copied blocks.
    private static final MemorySegment DESCRIPTOR = Arena.global().allocateFrom(JAVA_LONG,0,40);
    /// Exceptions must not escape the Objective-C block.
    private static final MemorySegment INVOKE = stub("vpl",args -> {
        try {
            long id = ((MemorySegment)args[0]).reinterpret(40).get(JAVA_LONG,32);
            @Nullable var dialog = PENDING.remove(id);
            if (dialog != null) {
                try { complete(dialog,(long)args[1] == 1); }
                catch (Throwable error) { dialog.result.completeExceptionally(error); dialog.owner.host.report(error); }
                finally { send(dialog.panel,"release"); }
            }
        } catch (Throwable ignored) { /* Never cross the block ABI. */ }
        return NULL;
    });
    /// Captures the startup appearance.
    MacOSDesktop(MacOSPlatformHost host) { this.host = host; power = new MacOSPower(host); refresh(); refreshInteractionHints(); }
    /// Refreshes on workspace, system-color, or view appearance notifications.
    void refresh() {
        try (var scope = pool()) {
            var workspace = ptr(cls("NSWorkspace"), "sharedWorkspace");
            var name = responds(host.loop.app, "effectiveAppearance")
                    ? text(ptr(ptr(host.loop.app, "effectiveAppearance"), "name")) : "NSAppearanceNameAqua";
            var next = MacOSAppearanceParser.parse(name,
                    responds(workspace, "accessibilityDisplayShouldIncreaseContrast")
                            && flag(workspace, "accessibilityDisplayShouldIncreaseContrast"),
                    responds(workspace, "accessibilityDisplayShouldReduceMotion")
                            && flag(workspace, "accessibilityDisplayShouldReduceMotion"),
                    readAccentColor());
            if (!next.equals(appearance)) {
                appearance = next;
                if (listener != null) listener.accept(next);
            }
            refreshInteractionHints();
        }
    }

    /// Refreshes macOS double-click, key-repeat, and caret-blink hints without polling.
    void refreshInteractionHints() {
        try (var scope = pool()) {
            var eventClass = cls("NSEvent");
            double doubleClick = eventClass.address() != 0 && responds(eventClass, "doubleClickInterval")
                    ? (double) msg("d", eventClass, "doubleClickInterval") : 0.0;
            var defaults = ptr(cls("NSUserDefaults"), "standardUserDefaults");
            long initialRepeat = readLongDefault(defaults, "InitialKeyRepeat");
            long keyRepeat = readLongDefault(defaults, "KeyRepeat");
            double blinkOn = readDoubleDefault(defaults, "NSTextInsertionPointBlinkPeriodOn");
            double blinkOff = readDoubleDefault(defaults, "NSTextInsertionPointBlinkPeriodOff");
            var next = MacOSInteractionHintsParser.parse(doubleClick, initialRepeat, keyRepeat, blinkOn, blinkOff);
            if (!next.equals(interactionHints)) {
                interactionHints = next;
                if (interactionHintsListener != null) interactionHintsListener.accept(next);
            }
        }
    }

    /// Reads an optional integer default via `objectForKey:` to avoid extra Objective-C message signatures.
    private static long readLongDefault(MemorySegment defaults, String key) {
        if (defaults.address() == 0) return 0L;
        var obj = ptr(defaults, "objectForKey:", str(key));
        return obj.address() != 0 && responds(obj, "integerValue") ? (long) msg("l", obj, "integerValue") : 0L;
    }

    /// Reads an optional floating-point default via `objectForKey:` to avoid extra Objective-C message signatures.
    private static double readDoubleDefault(MemorySegment defaults, String key) {
        if (defaults.address() == 0) return 0.0;
        var obj = ptr(defaults, "objectForKey:", str(key));
        return obj.address() != 0 && responds(obj, "doubleValue") ? (double) msg("d", obj, "doubleValue") : 0.0;
    }

    /// Reads `NSColor.controlAccentColor` converted to sRGB using existing Objective-C signatures.
    private static @Nullable Color readAccentColor() {
        var nsColor = cls("NSColor");
        if (nsColor.address() == 0 || !responds(nsColor, "controlAccentColor")) {
            return null;
        }
        var accent = ptr(nsColor, "controlAccentColor");
        if (accent.address() == 0) {
            return null;
        }
        var srgbSpace = ptr(cls("NSColorSpace"), "sRGBColorSpace");
        if (srgbSpace.address() == 0) {
            return null;
        }
        var converted = ptr(accent, "colorUsingColorSpace:", srgbSpace);
        if (converted.address() == 0) {
            return null;
        }
        double r = (double) msg("d", converted, "redComponent");
        double g = (double) msg("d", converted, "greenComponent");
        double b = (double) msg("d", converted, "blueComponent");
        if (!Double.isFinite(r) || !Double.isFinite(g) || !Double.isFinite(b)) {
            return null;
        }
        return Color.srgb(Math.clamp((float) r, 0f, 1f),
                Math.clamp((float) g, 0f, 1f), Math.clamp((float) b, 0f, 1f));
    }
    /// Current system settings.
    @Override public SystemAppearance currentAppearance() { return appearance; }
    /// Replaces the active observer.
    @Override public void setListener(@Nullable Consumer<SystemAppearance> value) { listener = value; }
    /// General system pasteboard.
    private static MemorySegment board() { return ptr(cls("NSPasteboard"),"generalPasteboard"); }
    /// Writes PNG, Unicode and HTML representations.
    @Override public void write(DataTransfer data) {
        try (var scope = pool()) {
            var pb = board();
            number(pb,"clearContents");
            byte @Nullable [] bytes = data.getBytes(DataTransfer.IMAGE_PNG);
            if (bytes != null) try (var arena = Arena.ofConfined()) {
                var png = msg("ppl",cls("NSData"),"dataWithBytes:length:",arena.allocateFrom(JAVA_BYTE,bytes),(long)bytes.length);
                msg("bpp",pb,"setData:forType:",png,str("public.png"));
            }
            if (data.getText()!=null) msg("bpp",pb,"setString:forType:",str(data.getText()),str("public.utf8-plain-text"));
            if (data.getHTML()!=null) msg("bpp",pb,"setString:forType:",str(data.getHTML()),str("public.html"));
            checkClipboard();
        }
    }
    /// Reads all supported representations, including file lists during drag operations.
    static DataTransfer read(MemorySegment pb, boolean files) {
        var builder = DataTransfer.builder();
        var png = ptr(pb,"dataForType:",str("public.png"));
        if (png.address() != 0) {
            long length = number(png,"length");
            if (length > 0 && length <= Integer.MAX_VALUE)
                builder.putBytes(DataTransfer.IMAGE_PNG,ptr(png,"bytes").reinterpret(length).toArray(JAVA_BYTE));
        }
        var plain = ptr(pb,"stringForType:",str("public.utf8-plain-text"));
        var html = ptr(pb,"stringForType:",str("public.html"));
        if (plain.address()!=0) builder.putText(text(plain));
        if (html.address()!=0) builder.putHTML(text(html));
        if (files) {
            var items = ptr(pb,"pasteboardItems");
            var urls = new StringBuilder();
            for (long i=0;i<number(items,"count");i++) {
                var item = (MemorySegment)msg("pl",items,"objectAtIndex:",i);
                var raw = ptr(item,"stringForType:",str("public.file-url"));
                if (raw.address()==0) continue;
                var nsUrl = ptr(cls("NSURL"),"URLWithString:",raw);
                if (nsUrl.address()==0) continue;
                var fileUrl = ptr(nsUrl,"filePathURL");
                var url = text(ptr(fileUrl.address()!=0 ? fileUrl : nsUrl,"absoluteString"));
                if (url.startsWith("file:")) urls.append(url).append("\r\n");
            }
            if (!urls.isEmpty()) builder.putBytes(DataTransfer.TEXT_URI_LIST,
                    urls.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return builder.build();
    }
    /// Pasteboard snapshot.
    @Override public CompletableFuture<DataTransfer> readAsync() {
        try (var scope = pool()) { return CompletableFuture.completedFuture(read(board(),false)); }
    }
    /// Enumerates {@code NSPasteboardItem} UTIs immediately and fetches requested formats asynchronously.
    @Override public CompletableFuture<AsyncDataTransfer> readItemsAsync() {
        var future = new CompletableFuture<AsyncDataTransfer>();
        Runnable task = () -> {
            try (var scope = pool()) {
                var pb = board();
                long gen = number(pb, "changeCount");
                var rawItems = ptr(pb, "pasteboardItems");
                long count = rawItems.address() == 0 ? 0L : number(rawItems, "count");
                var itemUTIs = new ArrayList<@Unmodifiable List<String>>((int) Math.max(0L, count));
                for (long i = 0; i < count; i++) {
                    var item = (MemorySegment) msg("pl", rawItems, "objectAtIndex:", i);
                    var types = ptr(item, "types");
                    long typeCount = types.address() == 0 ? 0L : number(types, "count");
                    var utis = new ArrayList<String>((int) Math.max(0L, typeCount));
                    for (long t = 0; t < typeCount; t++) {
                        utis.add(text((MemorySegment) msg("pl", types, "objectAtIndex:", t)));
                    }
                    itemUTIs.add(List.copyOf(utis));
                }
                future.complete(MacOSPasteboardMapper.buildLazyTransfer(itemUTIs,
                        (index, uti) -> readItemFormatAsync(gen, index, uti), null));
            } catch (Throwable failure) {
                future.completeExceptionally(failure);
            }
        };
        if (host.loop.isPlatformThread()) task.run();
        else host.loop.post(task);
        return future;
    }

    /// Reads strictly one UTI from pasteboard item {@code itemIndex} if {@code changeCount} still matches.
    private CompletableFuture<byte @Nullable []> readItemFormatAsync(long expectedChangeCount, int itemIndex, String uti) {
        var result = new CompletableFuture<byte @Nullable []>();
        Runnable task = () -> {
            if (result.isCancelled()) return;
            try (var scope = pool()) {
                var pb = board();
                if (number(pb, "changeCount") != expectedChangeCount) {
                    result.complete(null);
                    return;
                }
                var rawItems = ptr(pb, "pasteboardItems");
                if (rawItems.address() == 0 || itemIndex >= number(rawItems, "count")) {
                    result.complete(null);
                    return;
                }
                var item = (MemorySegment) msg("pl", rawItems, "objectAtIndex:", (long) itemIndex);
                if (MacOSPasteboardMapper.UTI_FILE_URL.equals(uti)) {
                    var raw = ptr(item, "stringForType:", str(uti));
                    if (raw.address() == 0) {
                        result.complete(null);
                        return;
                    }
                    var nsUrl = ptr(cls("NSURL"), "URLWithString:", raw);
                    var fileUrl = nsUrl.address() == 0 ? NULL : ptr(nsUrl, "filePathURL");
                    var resolved = fileUrl.address() != 0 ? fileUrl : nsUrl;
                    result.complete(resolved.address() == 0 ? null
                            : text(ptr(resolved, "absoluteString")).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    return;
                }
                var data = ptr(item, "dataForType:", str(uti));
                if (data.address() == 0) {
                    var strVal = ptr(item, "stringForType:", str(uti));
                    result.complete(strVal.address() == 0 ? null
                            : text(strVal).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    return;
                }
                long length = number(data, "length");
                if (length < 0 || length > Integer.MAX_VALUE) {
                    result.complete(null);
                    return;
                }
                result.complete(length == 0 ? new byte[0]
                        : ptr(data, "bytes").reinterpret(length).toArray(JAVA_BYTE));
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        };
        if (host.loop.isPlatformThread()) task.run();
        else host.loop.post(task);
        return result;
    }

    /// Lazy macOS storage capability with security-scoped bookmark support.
    private @Nullable LocalStorageCapability storage;

    /// Returns the macOS {@link StorageCapability} backed by AppKit panels and security-scoped bookmarks.
    StorageCapability storage() {
        if (storage == null) {
            storage = new MacOSStorage(this);
        }
        return storage;
    }

    /// {@link LocalStorageCapability} subclass managing macOS security-scoped {@code NSURL} bookmarks.
    @NotNullByDefault
    private static final class MacOSStorage extends LocalStorageCapability {
        /// Owning desktop host.
        private final MacOSDesktop desktop;

        /// Creates a macOS storage capability delegating pickers to {@code desktop}.
        MacOSStorage(MacOSDesktop desktop) {
            super(desktop);
            this.desktop = desktop;
        }

        /// Saves a security-scoped {@code NSURL} bookmark when supported, falling back to an in-process token.
        @Override
        protected CompletableFuture<@Nullable String> saveBookmarkForPathAsync(Path path) {
            var result = new CompletableFuture<@Nullable String>();
            Runnable task = () -> {
                try (var scope = pool(); var a = Arena.ofConfined()) {
                    var url = ptr(cls("NSURL"), "fileURLWithPath:", str(path.toAbsolutePath().toString()));
                    if (url.address() == 0) {
                        result.complete(null);
                        return;
                    }
                    var errOut = a.allocate(ADDRESS);
                    errOut.set(ADDRESS, 0, NULL);
                    var data = (MemorySegment) msg("plppp", url,
                            "bookmarkDataWithOptions:includingResourceValuesForKeys:relativeToURL:error:",
                            MacOSPasteboardMapper.BOOKMARK_CREATION_SECURITY_SCOPE, NULL, NULL, errOut);
                    if (data.address() == 0) {
                        result.complete(super.saveBookmarkForPathAsync(path).join());
                        return;
                    }
                    long length = number(data, "length");
                    if (length <= 0 || length > Integer.MAX_VALUE) {
                        result.complete(null);
                        return;
                    }
                    byte[] bytes = ptr(data, "bytes").reinterpret(length).toArray(JAVA_BYTE);
                    result.complete(MacOSPasteboardMapper.encodeBookmark(bytes));
                } catch (Throwable failure) {
                    result.complete(super.saveBookmarkForPathAsync(path).join());
                }
            };
            if (desktop.host.loop.isPlatformThread()) task.run();
            else desktop.host.loop.post(task);
            return result;
        }

        /// Resolves a security-scoped bookmark token and ties {@code stopAccessingSecurityScopedResource} to close.
        @Override
        public CompletableFuture<@Nullable StorageItem> openBookmarkAsync(String bookmarkToken) {
            byte @Nullable [] decoded = MacOSPasteboardMapper.decodeBookmark(bookmarkToken);
            if (decoded == null) {
                return super.openBookmarkAsync(bookmarkToken);
            }
            var result = new CompletableFuture<@Nullable StorageItem>();
            Runnable task = () -> {
                try (var scope = pool(); var a = Arena.ofConfined()) {
                    var nsData = (MemorySegment) msg("ppl", cls("NSData"), "dataWithBytes:length:",
                            a.allocateFrom(JAVA_BYTE, decoded), (long) decoded.length);
                    if (nsData.address() == 0) {
                        result.complete(null);
                        return;
                    }
                    var staleOut = a.allocate(JAVA_BYTE);
                    staleOut.set(JAVA_BYTE, 0, (byte) 0);
                    var errOut = a.allocate(ADDRESS);
                    errOut.set(ADDRESS, 0, NULL);
                    var url = (MemorySegment) msg("pplppp", cls("NSURL"),
                            "URLByResolvingBookmarkData:options:relativeToURL:bookmarkDataIsStale:error:",
                            nsData, MacOSPasteboardMapper.BOOKMARK_RESOLUTION_SECURITY_SCOPE, NULL, staleOut, errOut);
                    if (url.address() == 0) {
                        result.complete(null);
                        return;
                    }
                    String resolvedPath = text(ptr(url, "path"));
                    if (resolvedPath.isBlank()) {
                        result.complete(null);
                        return;
                    }
                    boolean accessing = flag(url, "startAccessingSecurityScopedResource");
                    MemorySegment retained = accessing ? ptr(url, "retain") : NULL;
                    @Nullable Runnable onClose = accessing ? () -> {
                        Runnable stop = () -> {
                            try (var closePool = pool()) {
                                send(retained, "stopAccessingSecurityScopedResource");
                                send(retained, "release");
                            }
                        };
                        if (desktop.host.loop.isPlatformThread()) stop.run();
                        else desktop.host.loop.post(stop);
                    } : null;
                    Path path = Path.of(resolvedPath).toAbsolutePath().normalize();
                    result.complete(java.nio.file.Files.isDirectory(path)
                            ? wrapFolder(path, onClose)
                            : wrapFile(path, onClose));
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                }
            };
            if (desktop.host.loop.isPlatformThread()) task.run();
            else desktop.host.loop.post(task);
            return result;
        }
    }
    /// Checks the supported representations.
    @Override public boolean hasFormat(String mime) { return readAsync().join().hasMime(mime); }
    /// Starts a modeless panel with a copied, fixed-layout Objective-C completion block.
    @Override public CompletableFuture<@Unmodifiable List<Path>> showFileDialog(@Nullable WindowSurface owner,
                                                                               FileDialogRequest request) {
        var result = new CompletableFuture<@Unmodifiable List<Path>>();
        try (var scope = pool(); var a = Arena.ofConfined()) {
            boolean save = request.mode()==FileDialogMode.SAVE_FILE;
            var panel = save ? ptr(cls("NSSavePanel"),"savePanel") : ptr(cls("NSOpenPanel"),"openPanel");
            send(panel,"setTitle:",str(request.title()));
            if (!save) {
                boolean dirs = request.mode()==FileDialogMode.SELECT_DIRECTORY;
                set(panel,"setCanChooseDirectories:",dirs);
                set(panel,"setCanChooseFiles:",!dirs);
                set(panel,"setAllowsMultipleSelection:",request.mode()==FileDialogMode.OPEN_MULTIPLE);
            }
            if (request.defaultFileName()!=null) send(panel,"setNameFieldStringValue:",str(request.defaultFileName()));
            if (request.initialDirectory()!=null) send(panel,"setDirectoryURL:",
                    ptr(cls("NSURL"),"fileURLWithPath:",str(request.initialDirectory().toAbsolutePath().toString())));
            var extensions = ptr(cls("NSMutableArray"),"array");
            request.filters().forEach(f -> f.extensions().forEach(ext -> send(extensions,"addObject:",str(ext))));
            if (number(extensions,"count")>0) send(panel,"setAllowedFileTypes:",extensions);
            var block = a.allocate(40,8);
            block.set(ADDRESS,0,symbol("_NSConcreteStackBlock"));
            block.set(ADDRESS,16,INVOKE);
            block.set(ADDRESS,24,DESCRIPTOR);
            long id = NEXT_ID.incrementAndGet();
            block.set(JAVA_LONG, 32, id);
            PENDING.put(id,new RunnableDialog(this,ptr(panel,"retain"),save,result));
            try {
                if (owner instanceof MacOSWindowSurface window)
                    send(panel,"beginSheetModalForWindow:completionHandler:",window.window,block);
                else send(panel,"beginWithCompletionHandler:",block);
            } catch (RuntimeException | Error failure) {
                if (PENDING.remove(id)!=null) send(panel,"release");
                throw failure;
            }
        }
        return result;
    }
    /// Resolves native URLs before the callback pool drains.
    private static void complete(RunnableDialog dialog, boolean ok) {
        var paths = new ArrayList<Path>();
        if (ok) {
            var urls = dialog.save ? ptr(cls("NSArray"),"arrayWithObject:",ptr(dialog.panel,"URL")) : ptr(dialog.panel,"URLs");
            for (long i=0;i<number(urls,"count");i++)
                paths.add(Path.of(text(ptr((MemorySegment)msg("pl",urls,"objectAtIndex:",i),"path"))));
        }
        dialog.result.complete(List.copyOf(paths));
    }
    /// Cancels panels before host disposal.
    void close() {
        setChangeListener(null);
        power.setListener(null);
        listener = null;
        interactionHintsListener = null;
        try (var scope = pool()) {
            for (long id : List.copyOf(PENDING.keySet())) {
                @Nullable var d = PENDING.get(id);
                if (d != null && d.owner == this) {
                    PENDING.remove(id);
                    send(d.panel,"cancel:",NULL);
                    send(d.panel,"release");
                    d.result.complete(List.of());
                }
            }
        }
    }

    /// Separate callback type from appearance preferences.
    final MacOSPower power;
    /// Active clipboard observer.
    private @Nullable Runnable changeListener;
    /// Run-loop timer retained only for the subscription.
    private MemorySegment timer = NULL;
    /// Last notified pasteboard generation.
    private long changeCount;

    /// Watch changes while active and refresh immediately on application activation.
    @Override public void setChangeListener(@Nullable Runnable next) {
        if ((changeListener == null) != (next == null)) {
            var center = ptr(cls("NSNotificationCenter"), "defaultCenter");
            var name = notificationName("NSApplicationDidBecomeActiveNotification");
            if (next != null) {
                changeCount = number(board(), "changeCount");
                var action = sel("clipboardChanged:");
                timer = ptr((MemorySegment) msg("pdpppb", cls("NSTimer"),
                        "scheduledTimerWithTimeInterval:target:selector:userInfo:repeats:",
                        0.5, host.screenObserver, action, NULL, (byte) 1), "retain");
                send(center, "addObserver:selector:name:object:", host.screenObserver, action, name, NULL);
            } else {
                send(timer, "invalidate");
                send(timer, "release");
                timer = NULL;
                send(center, "removeObserver:name:object:", host.screenObserver, name, NULL);
            }
        }
        changeListener = next;
    }

    /// Coalesces local writes and external generation changes.
    void checkClipboard() {
        if (changeListener == null) return;
        long next = number(board(), "changeCount");
        if (next == changeCount) return;
        changeCount = next;
        changeListener.run();
    }

    /// Dispatches workspace calls on the AppKit thread.
    private CompletableFuture<Boolean> launch(String value, boolean file, boolean reveal) {
        var result = new CompletableFuture<Boolean>();
        Runnable task = () -> {
            try (var scope = pool()) {
                var url = ptr(cls("NSURL"), file ? "fileURLWithPath:" : "URLWithString:", str(value));
                var workspace = ptr(cls("NSWorkspace"), "sharedWorkspace");
                if (url.address() == 0) result.complete(false);
                else if (!reveal) result.complete((byte) msg("bp", workspace, "openURL:", url) != 0);
                else {
                    send(workspace, "activateFileViewerSelectingURLs:", ptr(cls("NSArray"), "arrayWithObject:", url));
                    result.complete(true);
                }
            } catch (RuntimeException error) { result.completeExceptionally(error); }
        };
        if (host.loop.isPlatformThread()) task.run();
        else host.loop.post(task);
        return result;
    }

    /// Handles safe external URIs.
    @Override public CompletableFuture<Boolean> openURI(java.net.URI uri) {
        return launch(DesktopLaunchCapability.validateExternalURI(uri).toASCIIString(), false, false);
    }
    /// Opens local files.
    @Override public CompletableFuture<Boolean> openPath(Path path) { return local(path, false); }
    /// Selects items in Finder.
    @Override public CompletableFuture<Boolean> revealInFileManager(Path path) { return local(path, true); }
    /// Avoids launching Finder for missing items.
    private CompletableFuture<Boolean> local(Path path, boolean reveal) {
        var p = DesktopLaunchCapability.validateLocalPath(path);
        return java.nio.file.Files.exists(p) ? launch(p.toString(), true, reveal) : CompletableFuture.completedFuture(false);
    }
}
