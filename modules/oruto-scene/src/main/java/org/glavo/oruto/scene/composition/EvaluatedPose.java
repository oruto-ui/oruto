package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import java.util.Arrays;

/// Dense sample in ascending slot order. Workspace samples are borrowed until the next evaluation.
@SuppressWarnings("exports")
@NotNullByDefault
public final class EvaluatedPose {
    /// No overrides.
    public static final EvaluatedPose EMPTY = new EvaluatedPose(0);
    /// Affine transform discriminator.
    private static final byte KIND_TRANSFORM = 1;
    /// Layer opacity discriminator.
    private static final byte KIND_OPACITY = 2;
    /// Sorted identities.
    private final long[] slotIds;
    /// Value discriminators.
    private final byte[] kind;
    /// Final samples of finite traversals.
    private final boolean[] settled;
    /// Matrix components and alpha in slot order.
    private final float[] m00, m01, m02, m10, m11, m12, opacity;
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
    }

    /// Independently retained snapshot.
    public static EvaluatedPose sample(CompositionTrackTable table, long nowNanos) {
        return table.isEmpty() ? EMPTY : new EvaluatedPose(table.size()).evaluate(table, nowNanos);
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
            return pose.evaluate(table, nowNanos);
        }
    }

    /// Samples without boxing or constructing geometry.
    private EvaluatedPose evaluate(CompositionTrackTable table, long now) {
        active = false;
        for (int i = 0; i < size(); i++) {
            var track = table.tracks().get(i);
            slotIds[i] = track.slotId();
            settled[i] = !track.isActiveAt(now);
            active |= !settled[i];
            float t = track.progressAt(now);
            kind[i] = KIND_TRANSFORM;
            switch (track) {
                case OpacityTrack o -> {
                    kind[i] = KIND_OPACITY;
                    opacity[i] = Math.clamp(mix(o.fromOpacity(), o.toOpacity(), t), 0f, 1f);
                }
                case TranslationTrack v -> matrix(i, 1, 0, mix(v.fromX(), v.toX(), t),
                        0, 1, mix(v.fromY(), v.toY(), t));
                case ScaleTrack s -> {
                    float x = mix(s.fromScaleX(), s.toScaleX(), t);
                    float y = mix(s.fromScaleY(), s.toScaleY(), t);
                    matrix(i, x, 0, s.pivotX() - x * s.pivotX(), 0, y, s.pivotY() - y * s.pivotY());
                }
                case RotationTrack r -> {
                    float angle = mix(r.fromRadians(), r.toRadians(), t);
                    float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
                    float x = r.pivotX(), y = r.pivotY();
                    matrix(i, c, -s, x - (c * x - s * y), s, c, y - (s * x + c * y));
                }
            }
        }
        return this;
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
        return Float.compare(m00[i], other.m00[j]) == 0
                && Float.compare(m01[i], other.m01[j]) == 0
                && Float.compare(m02[i], other.m02[j]) == 0
                && Float.compare(m10[i], other.m10[j]) == 0
                && Float.compare(m11[i], other.m11[j]) == 0
                && Float.compare(m12[i], other.m12[j]) == 0;
    }
}
