package org.glavo.oruto.tui;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.tui.spi.TerminalSize;
import org.glavo.oruto.tui.spi.TerminalTransport;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// {@link SurfacePresenter} projecting Oruto scenes to incremental synchronized ANSI frames.
@NotNullByDefault
public final class TUISurfacePresenter implements SurfacePresenter {
    /// Target byte transport receiving ANSI frame deltas.
    private final TerminalTransport transport;
    /// Scene-to-cell projector.
    private final TUISceneRenderer renderer;
    /// Retained back buffer reused across frames.
    private final CellBuffer backBuffer;
    /// Retained front buffer and ANSI escape delta emitter.
    private final AnsiCellDiffer differ;
    /// Last viewport size observed during presentation.
    private TerminalSize lastSize;

    /// Creates a presenter writing to {@code transport} with an optional font face lookup.
    public TUISurfacePresenter(TerminalTransport transport,
                               @Nullable Function<FontResourceId, @Nullable FontFace> fontResolver) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.renderer = new TUISceneRenderer(fontResolver);
        this.lastSize = transport.size();
        this.backBuffer = new CellBuffer(lastSize.columns(), lastSize.rows());
        this.differ = new AnsiCellDiffer(lastSize.columns(), lastSize.rows(), transport.colorProfile());
    }

    /// Creates a presenter resolving glyphs via {@link TUIFont#defaultFace()}.
    public TUISurfacePresenter(TerminalTransport transport) {
        this(transport, ignored -> TUIFont.defaultFace());
    }

    /// Invalidates the retained front buffer so the next present emits a full redraw.
    public void invalidateAll() {
        differ.invalidateAll();
    }

    /// Returns the most recently rendered cell buffer (for inspection in diagnostics or tests).
    public CellBuffer lastRenderedBuffer() {
        return backBuffer;
    }

    @Override
    public boolean present(Surface surface, Scene scene,
                           @Nullable org.glavo.oruto.scene.composition.EvaluatedPose pose,
                           @Nullable org.glavo.oruto.base.geometry.DamageRegion logicalDamage,
                           long presentationId) {
        TerminalSize current = transport.size();
        if (!current.equals(lastSize)) {
            lastSize = current;
            backBuffer.resize(current.columns(), current.rows());
            differ.resize(current.columns(), current.rows());
        } else if (logicalDamage == null) {
            differ.invalidateAll();
        }
        renderer.render(scene, backBuffer);
        byte[] delta = differ.diff(backBuffer);
        if (delta.length > 0) {
            try {
                transport.write(delta, 0, delta.length);
            } catch (IOException ex) {
                throw new UncheckedIOException("Failed to write ANSI frame", ex);
            }
        }
        return true;
    }
}
