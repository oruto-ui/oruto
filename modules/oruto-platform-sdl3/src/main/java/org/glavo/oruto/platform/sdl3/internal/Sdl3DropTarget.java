package org.glavo.oruto.platform.sdl3.internal;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.spi.clipboard.DataTransfer;

import static java.nio.charset.StandardCharsets.UTF_8;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3Constants.*;

/// Collects a single drop batch in window coordinates.
@NotNullByDefault
public final class Sdl3DropTarget implements DropTargetCapability {
    /// Current client.
    private @Nullable DropTargetHandler handler;
    /// Accumulated local file URIs.
    private final List<String> files = new ArrayList<>();
    /// Accumulated text items.
    private final List<String> text = new ArrayList<>();
    /// Last horizontal position.
    private float x;
    /// Last vertical position.
    private float y;
    /// Whether a session has started.
    private boolean pending;
    /// Whether the client has received ENTER.
    private boolean entered;

    /// Starts without a target.
    public Sdl3DropTarget() {}

    /// Changing the receiver discards any old data.
    @Override public void setDropHandler(@Nullable DropTargetHandler handler) {
        reset();
        this.handler = handler;
    }

    /// Clears state, including the last position.
    private void reset() {
        files.clear();
        text.clear();
        x = y = 0;
        pending = entered = false;
    }

    /// Copies borrowed data before the next SDL poll.
    void dispatch(int type, MemorySegment event, int mods) {
        String data = type == EVENT_DROP_FILE || type == EVENT_DROP_TEXT
                ? Sdl3Bindings.string(event.get(ADDRESS, Sdl3Layouts.offset(Sdl3Layouts.NATIVE.drop, "data"))) : "";
        accept(type, event.get(JAVA_FLOAT, 20), event.get(JAVA_FLOAT, 24), data, mods);
    }

    /// Applies one SDL drop event to this batch.
    public void accept(int type, float px, float py, String data, int mods) {
        @Nullable DropTargetHandler target = handler;
        if (target == null) return;
        if (type == EVENT_DROP_BEGIN) reset();
        if (type == EVENT_DROP_COMPLETE && !pending) return;
        pending = true;
        switch (type) {
            case EVENT_DROP_POSITION -> {
                x = px;
                y = py;
                if (!entered) {
                    entered = true;
                    target.onDropEvent(new HostDropEvent(DropAction.ENTER, x, y, DataTransfer.empty(), mods));
                }
                target.onDropEvent(new HostDropEvent(DropAction.OVER, x, y, DataTransfer.empty(), mods));
            }
            case EVENT_DROP_FILE -> {
                try {
                    if (!data.isEmpty()) files.add(Path.of(data).toUri().toASCIIString());
                } catch (InvalidPathException ignored) {
                    // Keep the remaining files in a partially invalid external batch.
                }
            }
            case EVENT_DROP_TEXT -> {
                if (!data.isEmpty()) text.add(data);
            }
            case EVENT_DROP_COMPLETE -> {
                var transfer = DataTransfer.builder();
                if (!files.isEmpty()) transfer.putBytes(DataTransfer.TEXT_URI_LIST,
                        (String.join("\r\n", files) + "\r\n").getBytes(UTF_8));
                if (!text.isEmpty()) transfer.putText(String.join("\n", text));
                var action = files.isEmpty() && text.isEmpty() ? DropAction.LEAVE : DropAction.DROP;
                var drop = new HostDropEvent(action, x, y, transfer.build(), mods);
                reset();
                target.onDropEvent(drop);
            }
        }
    }
}
