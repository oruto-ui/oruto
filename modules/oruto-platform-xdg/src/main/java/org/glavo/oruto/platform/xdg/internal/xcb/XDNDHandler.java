package org.glavo.oruto.platform.xdg.internal.xcb;

import org.glavo.oruto.platform.xdg.internal.XDGURIList;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/// XDND v5 target supporting URI lists and UTF-8 plain text.
@NotNullByDefault
final class XDNDHandler {
    /// Target client window.
    private final XCBSurface surface;
    /// Native channel.
    private final XCBBindings api;
    /// Negotiated atoms.
    private final int uri, text, copy, property;
    /// Current source window, format and accepted action.
    private int source, format, action;
    /// Last logical position.
    private float x, y;

    /// Advertises the highest supported protocol version.
    XDNDHandler(XCBSurface surface) {
        this.surface = surface;
        api = surface.api;
        uri = api.atom(DataTransfer.TEXT_URI_LIST);
        text = api.atom(DataTransfer.TEXT_PLAIN);
        copy = api.atom("XdndActionCopy");
        property = api.atom("_ORUTO_DROP");
        api.words(surface.id, "XdndAware", 4, 5);
    }

    /// Sends drag transitions to the application.
    private int notify(DropAction phase, DataTransfer data) {
        var effect = surface.drop(new HostDropEvent(phase, x, y, data, 0));
        return switch (effect) {
            case COPY -> copy;
            case LINK -> api.atom("XdndActionLink");
            case MOVE -> api.atom("XdndActionMove");
            case NONE -> 0;
        };
    }

    /// Negotiates a type and converts root coordinates to local logical units.
    void message(int type, MemorySegment event) {
        int sender = event.get(JAVA_INT, 12);
        if (type == api.atom("XdndEnter")) {
            source = sender;
            format = action = 0;
            var types = (event.get(JAVA_INT, 16) & 1) != 0
                    ? MemorySegment.ofArray(api.property(source, api.atom("XdndTypeList"), 4, false))
                    : event.asSlice(20, 12);
            for (long at = 0; at + 4 <= types.byteSize(); at += 4) {
                int offered = types.get(JAVA_INT_UNALIGNED, at);
                if (offered == uri || offered == text && format == 0) format = offered;
            }
            notify(DropAction.ENTER, DataTransfer.empty());
        } else if (source != 0 && source == sender) {
            if (type == api.atom("XdndPosition")) {
                int root = event.get(JAVA_INT, 20);
                int local = api.translate(api.root, surface.id, root >> 16, (short) root);
                x = (local >> 16) / surface.metrics().scaleFactor();
                y = (short) local / surface.metrics().scaleFactor();
                action = format == 0 ? 0 : notify(DropAction.OVER, DataTransfer.empty());
                api.message(source, source, "XdndStatus", surface.id, action == 0 ? 2 : 3, 0, 0, action);
            } else if (type == api.atom("XdndLeave")) {
                source = 0;
                notify(DropAction.LEAVE, DataTransfer.empty());
            } else if (type == api.atom("XdndDrop")) {
                if (action == 0) finish(0);
                else api.request("convert_selection", surface.id, api.atom("XdndSelection"), format,
                        property, event.get(JAVA_INT, 20));
            }
        }
    }

    /// Completes the drop after a successful asynchronous conversion.
    void finish(int prop) {
        if (source == 0) return;
        int result = 0;
        try {
            if (prop != property || format == 0) return;
            byte[] bytes = api.property(surface.id, prop, format, true);
            if (bytes.length == 0) return;
            String content = new String(bytes, UTF_8);
            var data = format == uri ? DataTransfer.builder().putBytes(DataTransfer.TEXT_URI_LIST, bytes)
                    .putText(String.join("\n", XDGURIList.parse(content).stream().map(Object::toString).toList())).build()
                    : DataTransfer.ofText(content);
            result = notify(DropAction.DROP, data);
        } finally {
            api.message(source, source, "XdndFinished", surface.id, result == 0 ? 0 : 1, result);
            source = 0;
        }
    }
}
