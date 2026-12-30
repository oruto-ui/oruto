package org.glavo.oruto.scene.tree;

import org.glavo.oruto.scene.SceneColorFlags;
import org.glavo.oruto.scene.composition.CompositionTrackTable;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.ImageResourceId;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable logical frame with the complete resource footprint of its tree.
@NotNullByDefault
public final class Scene {
    /// Independent animation descriptors.
    private final CompositionTrackTable compositionTracks;
    /// Nonnegative commit version.
    private final long commitVersion;
    /// Viewport dimensions in logical units.
    private final Size viewportSize;
    /// Device pixels per logical unit.
    private final float scaleFactor;
    /// Viewport clear color.
    private final Color backgroundColor;
    /// Root of the immutable tree.
    private final SceneNode root;
    /// Reachable image resources.
    private final @Unmodifiable Set<ImageResourceId> imageDependencies;
    /// Enables dependency propagation only for scenes containing lenses.
    private final boolean hasGlass;
    /// Reachable font faces.
    private final @Unmodifiable Set<FontResourceId> fontDependencies;
    /// Aggregated {@link SceneColorFlags} across background and tree.
    private final int colorFlags;
    /// Maximum conservative luminance multiplier relative to diffuse white (`>= 1.0`).
    private final float peakLuminance;

    /// Mutable summary accumulated during tree construction without extra allocations.
    @NotNullByDefault
    static final class Summary {
        /// Whether any visited node reads its backdrop.
        boolean glass;
        /// Union of {@link SceneColorFlags}.
        int colorFlags;
        /// Maximum conservative luminance multiplier (`>= 1.0`).
        float peakLuminance = 1.0f;
    }

    /// Collects dependencies once, including clipped and scrolled content.
    private Scene(long commitVersion, Size viewportSize, float scaleFactor, Color backgroundColor, SceneNode root,
                  CompositionTrackTable compositionTracks) {
        this.compositionTracks = Objects.requireNonNull(compositionTracks);
        if (commitVersion < 0 || !Float.isFinite(scaleFactor) || scaleFactor <= 0) {
            throw new IllegalArgumentException("Invalid commit version or scale factor");
        }
        this.commitVersion = commitVersion;
        this.viewportSize = Objects.requireNonNull(viewportSize);
        this.scaleFactor = scaleFactor;
        this.backgroundColor = Objects.requireNonNull(backgroundColor);
        this.root = Objects.requireNonNull(root);
        var images = new HashSet<ImageResourceId>();
        var fonts = new HashSet<FontResourceId>();
        var summary = new Summary();
        int bgFlags = SceneColorFlags.flagsOf(backgroundColor);
        if (bgFlags != SceneColorFlags.NONE) {
            summary.colorFlags |= bgFlags;
            if ((bgFlags & SceneColorFlags.HDR) != 0) {
                summary.peakLuminance = Math.max(summary.peakLuminance, SceneColorFlags.peakLuminanceOf(backgroundColor));
            }
        }
        collect(root, images, fonts, summary);
        hasGlass = summary.glass;
        colorFlags = summary.colorFlags;
        peakLuminance = summary.peakLuminance;
        imageDependencies = Set.copyOf(images);
        fontDependencies = Set.copyOf(fonts);
    }

    /// Visits references without expanding the command tapes.
    static void collect(SceneNode node, Set<ImageResourceId> images, Set<FontResourceId> fonts, Summary summary) {
        switch (node) {
            case GroupNode group -> {
                var children = (GroupNode.Children) group.children();
                if (!children.images.isEmpty()) images.addAll(children.images);
                if (!children.fonts.isEmpty()) fonts.addAll(children.fonts);
                summary.glass |= children.glass;
                summary.colorFlags |= children.colorFlags;
                if (children.peakLuminance > summary.peakLuminance) summary.peakLuminance = children.peakLuminance;
            }
            case TransformNode n -> collect(n.child(), images, fonts, summary);
            case ClipNode n -> collect(n.child(), images, fonts, summary);
            case LayerNode n -> {
                collect(n.child(), images, fonts, summary);
                if (n.spec().backdropBlurRadius() > 0) summary.glass = true;
            }
            case ScrollNode n -> collect(n.child(), images, fonts, summary);
            case DisplayListNode leaf -> {
                var dl = leaf.displayList();
                if (!dl.imageDependencies().isEmpty()) images.addAll(dl.imageDependencies());
                if (!dl.fontDependencies().isEmpty()) fonts.addAll(dl.fontDependencies());
                if (!dl.lensArea().isEmpty() || dl.hasUnboundedLens()) summary.glass = true;
                summary.colorFlags |= dl.colorFlags();
                if (dl.peakLuminance() > summary.peakLuminance) summary.peakLuminance = dl.peakLuminance();
            }
        }
    }

    /// Creates a snapshot with a positive finite scale and a nonnegative version.
    public static Scene of(long commitVersion, Size viewportSize, float scaleFactor,
                           Color backgroundColor, SceneNode root) {
        return new Scene(commitVersion, viewportSize, scaleFactor, backgroundColor, root, CompositionTrackTable.EMPTY);
    }

    /// Creates a snapshot with independent animation descriptors.
    public static Scene of(long commitVersion, Size viewportSize, float scaleFactor, Color backgroundColor,
                           SceneNode root, CompositionTrackTable compositionTracks) {
        return new Scene(commitVersion, viewportSize, scaleFactor, backgroundColor, root, compositionTracks);
    }

    /// Independent animation descriptors.
    public CompositionTrackTable compositionTracks() {
        return compositionTracks;
    }

    /// Whether the snapshot has any animation descriptors.
    public boolean hasCompositionTracks() {
        return !compositionTracks.isEmpty();
    }

    /// Nonnegative commit version.
    public long commitVersion() {
        return commitVersion;
    }

    /// Viewport dimensions in logical units.
    public Size viewportSize() {
        return viewportSize;
    }

    /// Device pixels per logical unit.
    public float scaleFactor() {
        return scaleFactor;
    }

    /// Viewport clear color.
    public Color backgroundColor() {
        return backgroundColor;
    }

    /// Root of the immutable tree.
    public SceneNode root() {
        return root;
    }

    /// Whether the recorded tree contains an optical lens or backdrop blur.
    public boolean hasBackdropEffects() {
        return hasGlass;
    }

    /// Reachable image resources.
    public @Unmodifiable Set<ImageResourceId> imageDependencies() {
        return imageDependencies;
    }

    /// Reachable font faces.
    public @Unmodifiable Set<FontResourceId> fontDependencies() {
        return fontDependencies;
    }

    /// Bitmask of {@link SceneColorFlags} across background and recorded scene commands.
    public int colorFlags() {
        return colorFlags;
    }

    /// Whether the scene contains wide-gamut colors or out-of-gamut primaries.
    public boolean hasWideGamutContent() {
        return (colorFlags & SceneColorFlags.WIDE_GAMUT) != 0;
    }

    /// Whether the scene contains HDR colors or luminance exceeding diffuse white (`1.0`).
    public boolean hasHDRContent() {
        return (colorFlags & SceneColorFlags.HDR) != 0;
    }

    /// Conservative peak luminance multiplier relative to diffuse white (`>= 1.0`).
    public float peakLuminance() {
        return peakLuminance;
    }
}
