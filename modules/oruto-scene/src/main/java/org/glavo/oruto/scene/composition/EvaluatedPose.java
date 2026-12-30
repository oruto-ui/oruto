package org.glavo.oruto.scene.composition;

import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.scene.tree.TransformNode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import java.util.Arrays;
import java.util.HashMap;

/// Dense sample in ascending slot order. Workspace samples are borrowed until the next evaluation.
@NotNullByDefault
public final class EvaluatedPose {
    /// No overrides.
    public static final EvaluatedPose EMPTY = new EvaluatedPose(0);
    /// Affine transform discriminator.
    private static final byte KIND_TRANSFORM = 1;
    /// Layer opacity discriminator.
    private static final byte KIND_OPACITY = 2;
    /// Rectangular or uniformly rounded clip discriminator.
    private static final byte KIND_CLIP = 3;
    /// Sorted identities.
    private final long[] slotIds;
    /// Value discriminators.
    private final byte[] kind;
    /// Final samples of finite traversals.
    private final boolean[] settled;
    /// Matrix components and alpha in slot order.
    private final float[] m00, m01, m02, m10, m11, m12, opacity;
    /// Local clip geometry in slot order.
    private final float[] clipX, clipY, clipW, clipH, clipRadius;
    /// Whether any traversal still needs sampling.
    private boolean active;

    /// Allocates storage for one table size.
    private EvaluatedPose(int size) {
        slotIds = new long[size];
        kind = new byte[size];
        settled = new boolean[size];
        m00 = new float[size];
        m01 = new float[size];
        m02 = new float[size];
        m10 = new float[size];
        m11 = new float[size];
        m12 = new float[size];
        opacity = new float[size];
        clipX = new float[size];
        clipY = new float[size];
        clipW = new float[size];
        clipH = new float[size];
        clipRadius = new float[size];
    }

    /// Detaches all channels from the alternating presentation workspaces.
    private EvaluatedPose(EvaluatedPose source) {
        slotIds = source.slotIds.clone();
        kind = source.kind.clone();
        settled = source.settled.clone();
        m00 = source.m00.clone();
        m01 = source.m01.clone();
        m02 = source.m02.clone();
        m10 = source.m10.clone();
        m11 = source.m11.clone();
        m12 = source.m12.clone();
        opacity = source.opacity.clone();
        clipX = source.clipX.clone();
        clipY = source.clipY.clone();
        clipW = source.clipW.clone();
        clipH = source.clipH.clone();
        clipRadius = source.clipRadius.clone();
        active = source.active;
    }

    /// Returns a snapshot safe to publish after the sampling workspace is reused.
    public EvaluatedPose copyImmutable() {
        return isEmpty() ? EMPTY : new EvaluatedPose(this);
    }

    /// Independently retained snapshot evaluated against an empty scroll lookup.
    public static EvaluatedPose sample(CompositionTrackTable table, long nowNanos) {
        return table.isEmpty() ? EMPTY
                : new EvaluatedPose(table.size()).evaluate(table, ScrollStateLookup.EMPTY, nowNanos, false);
    }

    /// Independently retained snapshot evaluating both timed and scroll-driven tracks against {@code scene}.
    public static EvaluatedPose sample(Scene scene, long nowNanos) {
        var table = scene.compositionTracks();
        if (table.isEmpty()) return EMPTY;
        var scroll = table.hasScrollTracks() ? collectScrollState(scene.root()) : ScrollStateLookup.EMPTY;
        return new EvaluatedPose(table.size()).evaluate(table, scroll, nowNanos, false);
    }

    /// Settles finite motions at their targets and repeating motions at their origins.
    public static EvaluatedPose sampleEndpoints(CompositionTrackTable table) {
        return table.isEmpty() ? EMPTY
                : new EvaluatedPose(table.size()).evaluate(table, ScrollStateLookup.EMPTY, 0, true);
    }

    /// Walks {@code root} once to index live {@link ScrollNode} offsets for scroll-driven tracks.
    private static ScrollStateLookup collectScrollState(SceneNode root) {
        var map = new HashMap<Long, double[]>();
        collectScrollNodes(root, map);
        if (map.isEmpty()) return ScrollStateLookup.EMPTY;
        return (id, field) -> {
            @Nullable double[] pair = map.get(id);
            if (pair == null) return 0f;
            return (float) (field == ScrollSourceField.OFFSET_X || field == ScrollSourceField.PROGRESS_X
                    ? pair[0] : pair[1]);
        };
    }

    /// Recursively visits scene nodes collecting {@link ScrollNode} translations.
    private static void collectScrollNodes(SceneNode node, HashMap<Long, double[]> out) {
        switch (node) {
            case ScrollNode s -> {
                out.put(s.nodeId(), new double[]{s.scrollX(), s.scrollY()});
                collectScrollNodes(s.child(), out);
            }
            case GroupNode g -> {
                for (var child : g.children()) collectScrollNodes(child, out);
            }
            case ClipNode c -> collectScrollNodes(c.child(), out);
            case TransformNode t -> collectScrollNodes(t.child(), out);
            case LayerNode l -> collectScrollNodes(l.child(), out);
            default -> {}
        }
    }

    /// Single-consumer storage for synchronous presentation.
    @NotNullByDefault
    public static final class Workspace {
        /// Reused while the number of tracks remains stable.
        private EvaluatedPose pose = EMPTY;

        /// Starts without storage.
        public Workspace() {}

        /// Returns a borrowed sample valid until this workspace is reused.
        public EvaluatedPose sample(CompositionTrackTable table, long nowNanos) {
            if (table.isEmpty()) return EMPTY;
            if (pose.size() != table.size()) pose = new EvaluatedPose(table.size());
            return pose.evaluate(table, ScrollStateLookup.EMPTY, nowNanos, false);
        }

        /// Returns a borrowed sample evaluating both timed and scroll-driven tracks against {@code scene}.
        public EvaluatedPose sample(Scene scene, long nowNanos) {
            var table = scene.compositionTracks();
            if (table.isEmpty()) return EMPTY;
            if (pose.size() != table.size()) pose = new EvaluatedPose(table.size());
            var scroll = table.hasScrollTracks() ? collectScrollState(scene.root()) : ScrollStateLookup.EMPTY;
            return pose.evaluate(table, scroll, nowNanos, false);
        }
    }

    /// Samples without boxing or constructing geometry.
    private EvaluatedPose evaluate(CompositionTrackTable table, ScrollStateLookup scroll, long now, boolean endpoints) {
        active = false;
        for (int i = 0; i < size(); i++) {
            var track = table.tracks().get(i);
            slotIds[i] = track.slotId();
            settled[i] = endpoints || !track.isActiveAt(now);
            active |= !settled[i];
            kind[i] = KIND_TRANSFORM;
            switch (track) {
                case MotionClipTrack c -> {
                    kind[i] = KIND_CLIP;
                    clipX[i] = value(c.left(), now, endpoints);
                    clipY[i] = value(c.top(), now, endpoints);
                    clipW[i] = Math.max(0, value(c.right(), now, endpoints) - clipX[i]);
                    clipH[i] = Math.max(0, value(c.bottom(), now, endpoints) - clipY[i]);
                    clipRadius[i] = Math.max(0, value(c.cornerRadius(), now, endpoints));
                }
                case MotionOpacityTrack o -> {
                    kind[i] = KIND_OPACITY;
                    opacity[i] = Math.clamp(value(o.opacity(), now, endpoints), 0f, 1f);
                }
                case MotionTransformTrack m -> {
                    float tx = value(m.translateX(), now, endpoints), ty = value(m.translateY(), now, endpoints);
                    float sx = value(m.scaleX(), now, endpoints), sy = value(m.scaleY(), now, endpoints);
                    float angle = value(m.rotationRadians(), now, endpoints);
                    float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
                    float a00 = c * sx, a01 = -s * sy, a10 = s * sx, a11 = c * sy;
                    float px = m.pivotX(), py = m.pivotY();
                    matrix(i, a00, a01, tx + px - (a00 * px + a01 * py),
                            a10, a11, ty + py - (a10 * px + a11 * py));
                }
                case ScrollOpacityTrack so -> {
                    kind[i] = KIND_OPACITY;
                    opacity[i] = Math.clamp(so.opacity().evaluate(scroll), 0f, 1f);
                }
                case ScrollTransformTrack st -> {
                    float tx = st.translateX().evaluate(scroll);
                    float ty = st.translateY().evaluate(scroll);
                    float sx = st.scaleX().evaluate(scroll);
                    float sy = st.scaleY().evaluate(scroll);
                    float angle = st.rotationRadians().evaluate(scroll);
                    float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
                    float a00 = c * sx, a01 = -s * sy, a10 = s * sx, a11 = c * sy;
                    float px = st.pivotX(), py = st.pivotY();
                    matrix(i, a00, a01, tx + px - (a00 * px + a01 * py),
                            a10, a11, ty + py - (a10 * px + a11 * py));
                }
                case OpacityTrack o -> {
                    float t = progress(o, now, endpoints);
                    kind[i] = KIND_OPACITY;
                    opacity[i] = Math.clamp(mix(o.fromOpacity(), o.toOpacity(), t), 0f, 1f);
                }
                case TranslationTrack v -> {
                    float t = progress(v, now, endpoints);
                    matrix(i, 1, 0, mix(v.fromX(), v.toX(), t), 0, 1, mix(v.fromY(), v.toY(), t));
                }
                case ScaleTrack s -> {
                    float t = progress(s, now, endpoints);
                    float x = mix(s.fromScaleX(), s.toScaleX(), t);
                    float y = mix(s.fromScaleY(), s.toScaleY(), t);
                    matrix(i, x, 0, s.pivotX() - x * s.pivotX(), 0, y, s.pivotY() - y * s.pivotY());
                }
                case RotationTrack r -> {
                    float angle = mix(r.fromRadians(), r.toRadians(), progress(r, now, endpoints));
                    float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
                    float x = r.pivotX(), y = r.pivotY();
                    matrix(i, c, -s, x - (c * x - s * y), s, c, y - (s * x + c * y));
                }
            }
        }
        return this;
    }

    /// Reads the requested pose of one independent channel.
    private static float value(ScalarMotion motion, long now, boolean endpoints) {
        return endpoints ? motion.endpointValue() : motion.sample(now);
    }

    /// Resolves a single-timeline track without adding its duration to its clock origin.
    private static float progress(CompositionTrack track, long now, boolean endpoints) {
        if (!endpoints) return track.progressAt(now);
        return track.repeat() == CompositionRepeat.ONCE ? 1f : track.curve().sample(0f);
    }

    /// Interpolates with exact endpoints.
    private static float mix(float a, float b, float t) {
        return t == 1 ? b : (float) (a + ((double) b - a) * t);
    }

    /// Stores a pivot-adjusted matrix.
    private void matrix(int i, float a, float b, float x, float c, float d, float y) {
        m00[i] = a;
        m01[i] = b;
        m02[i] = x;
        m10[i] = c;
        m11[i] = d;
        m12[i] = y;
    }

    /// Number of sampled slots.
    public int size() {
        return slotIds.length;
    }

    /// Whether this sample has no overrides.
    public boolean isEmpty() {
        return size() == 0;
    }

    /// Dense index or negative one for an absent slot.
    public int indexOf(long id) {
        if (size() <= 8) {
            for (int i = 0; i < size(); i++) if (slotIds[i] == id) return i;
            return -1;
        }
        return Math.max(-1, Arrays.binarySearch(slotIds, id));
    }

    /// Whether further traversal is pending.
    public boolean hasActiveAnimations() {
        return active;
    }

    /// Whether the endpoint has been reached.
    public boolean settled(int i) {
        return settled[i];
    }

    /// Whether the slot contains a matrix.
    public boolean isTransform(int i) {
        return kind[i] == KIND_TRANSFORM;
    }

    /// Whether the slot contains alpha.
    public boolean isOpacity(int i) {
        return kind[i] == KIND_OPACITY;
    }

    /// Whether the slot contains clip geometry.
    public boolean isClip(int i) {
        return kind[i] == KIND_CLIP;
    }

    /// Sampled left edge.
    public float clipX(int i) {
        return clipX[i];
    }

    /// Sampled top edge.
    public float clipY(int i) {
        return clipY[i];
    }

    /// Non-negative sampled width.
    public float clipWidth(int i) {
        return clipW[i];
    }

    /// Non-negative sampled height.
    public float clipHeight(int i) {
        return clipH[i];
    }

    /// Non-negative uniform radius before fitting it to the clip bounds.
    public float clipRadius(int i) {
        return clipRadius[i];
    }

    /// Sampled m00 component.
    public float m00(int i) {
        return m00[i];
    }

    /// Sampled m01 component.
    public float m01(int i) {
        return m01[i];
    }

    /// Sampled m02 component.
    public float m02(int i) {
        return m02[i];
    }

    /// Sampled m10 component.
    public float m10(int i) {
        return m10[i];
    }

    /// Sampled m11 component.
    public float m11(int i) {
        return m11[i];
    }

    /// Sampled m12 component.
    public float m12(int i) {
        return m12[i];
    }

    /// Sampled opacity component.
    public float opacity(int i) {
        return opacity[i];
    }

    /// Compares only visible values, independent of timeline state.
    public boolean valuesEqual(EvaluatedPose other) {
        if (this == other) return true;
        if (!Arrays.equals(slotIds, other.slotIds)) return false;
        for (int i = 0; i < size(); i++) if (!equal(i, other, i)) return false;
        return true;
    }

    /// Whether the slot appeared, disappeared or changed its value.
    public boolean hasSlotChanged(long slotId, @Nullable EvaluatedPose previous) {
        int i = indexOf(slotId);
        int j = previous == null ? -1 : previous.indexOf(slotId);
        return i < 0 || j < 0 ? i != j : !equal(i, previous, j);
    }

    /// Ignores unused components of each variant.
    private boolean equal(int i, EvaluatedPose other, int j) {
        if (kind[i] != other.kind[j]) return false;
        if (isOpacity(i)) return Float.compare(opacity[i], other.opacity[j]) == 0;
        if (isClip(i)) {
            return Float.compare(clipX[i], other.clipX[j]) == 0
                    && Float.compare(clipY[i], other.clipY[j]) == 0
                    && Float.compare(clipW[i], other.clipW[j]) == 0
                    && Float.compare(clipH[i], other.clipH[j]) == 0
                    && Float.compare(clipRadius[i], other.clipRadius[j]) == 0;
        }
        return Float.compare(m00[i], other.m00[j]) == 0
                && Float.compare(m01[i], other.m01[j]) == 0
                && Float.compare(m02[i], other.m02[j]) == 0
                && Float.compare(m10[i], other.m10[j]) == 0
                && Float.compare(m11[i], other.m11[j]) == 0
                && Float.compare(m12[i], other.m12[j]) == 0;
    }
}
