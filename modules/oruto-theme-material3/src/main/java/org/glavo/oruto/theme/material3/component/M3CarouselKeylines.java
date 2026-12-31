package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Package-private pure-value keyline solver implementing Material Design 3 Carousel dynamic masking,
/// focal/medium/small sizing, and boundary keyline shifting so both item `0` and item `N - 1` reach full focal size.
@NotNullByDefault
final class M3CarouselKeylines {
    /// Default minimum small peek extent in dp.
    static final float MIN_SMALL_EXTENT = 40f;
    /// Default maximum small peek extent in dp.
    static final float MAX_SMALL_EXTENT = 56f;

    /// One keyline slot along the main axis.
    @NotNullByDefault
    record Keyline(float offset, float maskSize, boolean focal, boolean anchor) {}

    /// Solved layout profile containing ordered keylines spanning the viewport.
    @NotNullByDefault
    record KeylineState(
            @Unmodifiable List<Keyline> keylines,
            float largeExtent,
            float smallExtent,
            float spacing,
            float viewportExtent,
            int focalStartIndex,
            int focalEndIndex) {
        /// Effective scroll step between consecutive items (`largeExtent + spacing`).
        float step() {
            return Math.max(1f, largeExtent + spacing);
        }

        /// Returns the offset of the first focal keyline center.
        float firstFocalOffset() {
            return keylines.get(focalStartIndex).offset();
        }
    }

    /// Evaluated placement and dynamic mask geometry for one item index.
    @NotNullByDefault
    record ItemPlacement(
            int index,
            float maskedStart,
            float maskedExtent,
            float unmaskedExtent,
            float revealFraction,
            boolean focal) {}

    /// Utility only.
    private M3CarouselKeylines() {}

    /// Solves the canonical resting keyline state for the requested viewport and strategy.
    static KeylineState solve(float viewportExtent, float spacing, M3CarouselStrategy strategy,
                              float preferredItemExtent, float minSmallExtent, float maxSmallExtent) {
        float vw = Math.max(1f, viewportExtent);
        float gap = strategy == M3CarouselStrategy.FULL_SCREEN ? Math.max(0f, spacing) : Math.max(0f, spacing);
        float minSmall = Math.min(minSmallExtent, vw);
        float maxSmall = Math.min(maxSmallExtent, vw);

        return switch (strategy) {
            case FULL_SCREEN -> new KeylineState(
                    List.of(new Keyline(vw * 0.5f, vw, true, false)),
                    vw, vw, gap, vw, 0, 0);
            case UNCONTAINED -> solveUncontained(vw, gap, preferredItemExtent);
            case HERO -> solveHero(vw, gap, maxSmall);
            case CENTER_ALIGNED_HERO -> solveCenterAlignedHero(vw, gap, maxSmall);
            case MULTI_BROWSE -> solveMultiBrowse(vw, gap, preferredItemExtent, minSmall, maxSmall);
        };
    }

    /// Uniform item keylines filling the viewport with partial trailing overflow.
    private static KeylineState solveUncontained(float vw, float gap, float preferred) {
        float itemW = Math.clamp(preferred, Math.min(64f, vw), vw);
        float step = itemW + gap;
        int count = Math.max(1, (int) Math.ceil((vw + gap) / Math.max(1f, step)));
        var list = new ArrayList<Keyline>(count + 1);
        for (int i = 0; i < count; i++) {
            float center = i * step + itemW * 0.5f;
            list.add(new Keyline(center, itemW, true, false));
        }
        return new KeylineState(List.copyOf(list), itemW, itemW, gap, vw, 0, Math.max(0, count - 1));
    }

    /// One dominant hero item paired with a single trailing small peek item.
    private static KeylineState solveHero(float vw, float gap, float small) {
        if (vw <= small + gap + 32f) {
            return new KeylineState(List.of(new Keyline(vw * 0.5f, vw, true, false)),
                    vw, vw, gap, vw, 0, 0);
        }
        float smallW = Math.min(small, vw * 0.25f);
        float largeW = Math.max(1f, vw - smallW - gap);
        var list = List.of(
                new Keyline(largeW * 0.5f, largeW, true, false),
                new Keyline(largeW + gap + smallW * 0.5f, smallW, false, false));
        return new KeylineState(list, largeW, smallW, gap, vw, 0, 0);
    }

    /// Centered hero flanked symmetrically by leading and trailing small peek items.
    private static KeylineState solveCenterAlignedHero(float vw, float gap, float small) {
        if (vw <= (small + gap) * 2f + 40f) {
            return solveHero(vw, gap, small);
        }
        float smallW = Math.min(small, vw * 0.2f);
        float largeW = Math.max(1f, vw - 2f * (smallW + gap));
        float midStart = smallW + gap;
        var list = List.of(
                new Keyline(smallW * 0.5f, smallW, false, false),
                new Keyline(midStart + largeW * 0.5f, largeW, true, false),
                new Keyline(midStart + largeW + gap + smallW * 0.5f, smallW, false, false));
        return new KeylineState(list, largeW, smallW, gap, vw, 1, 1);
    }

    /// Balanced large + medium + small keyline layout fitting `viewportExtent`.
    private static KeylineState solveMultiBrowse(float vw, float gap, float preferred,
                                                 float minSmall, float maxSmall) {
        float targetLarge = Math.clamp(preferred, Math.min(100f, vw), vw);
        if (vw <= targetLarge + minSmall + gap) {
            return solveHero(vw, gap, maxSmall);
        }
        float smallW = Math.clamp((minSmall + maxSmall) * 0.5f, minSmall, Math.min(maxSmall, vw * 0.2f));
        int largeCount = 1;
        // Fit as many large items as possible while keeping room for one medium and one small item.
        float maxMediumBase = (targetLarge + smallW) * 0.5f;
        while ((largeCount + 1) * targetLarge + maxMediumBase + smallW + (largeCount + 2) * gap <= vw) {
            largeCount++;
        }
        float fixedGaps = (largeCount + 1) * gap;
        float remaining = Math.max(0f, vw - fixedGaps - smallW);
        // Solve largeW and mediumW = (largeW + smallW) * 0.5 so largeCount * largeW + mediumW = remaining.
        float largeW = Math.clamp((remaining - smallW * 0.5f) / (largeCount + 0.5f),
                Math.min(80f, vw), Math.min(targetLarge, remaining));
        float mediumW = Math.max(smallW, Math.min(largeW, remaining - largeCount * largeW));
        float actualSmallW = Math.max(1f, vw - fixedGaps - largeCount * largeW - mediumW);

        var list = new ArrayList<Keyline>(largeCount + 2);
        float cursor = 0f;
        for (int i = 0; i < largeCount; i++) {
            list.add(new Keyline(cursor + largeW * 0.5f, largeW, true, false));
            cursor += largeW + gap;
        }
        list.add(new Keyline(cursor + mediumW * 0.5f, mediumW, false, false));
        cursor += mediumW + gap;
        list.add(new Keyline(cursor + actualSmallW * 0.5f, actualSmallW, false, false));
        return new KeylineState(List.copyOf(list), largeW, actualSmallW, gap, vw, 0, largeCount - 1);
    }

    /// Computes a boundary-shifted keyline state moving the focal slots toward the trailing edge so item `N-1`
    /// reaches full focal size cleanly at `maxScrollOffset`.
    static KeylineState shiftForEnd(KeylineState base) {
        if (base.keylines.size() <= 1 || base.focalEndIndex == base.keylines.size() - 1) return base;
        var reversed = new ArrayList<Keyline>(base.keylines.size());
        float cursor = base.viewportExtent;
        for (int i = 0; i < base.keylines.size(); i++) {
            var k = base.keylines.get(i);
            float w = k.maskSize();
            reversed.add(new Keyline(cursor - w * 0.5f, w, k.focal(), k.anchor()));
            cursor -= w + base.spacing;
        }
        java.util.Collections.reverse(reversed);
        int n = reversed.size();
        int newFocalStart = n - 1 - base.focalEndIndex;
        int newFocalEnd = n - 1 - base.focalStartIndex;
        return new KeylineState(List.copyOf(reversed), base.largeExtent, base.smallExtent,
                base.spacing, base.viewportExtent, newFocalStart, newFocalEnd);
    }

    /// Computes a boundary-shifted keyline state moving the focal slots to the leading edge (used for
    /// `CENTER_ALIGNED_HERO` at `scrollOffset == 0` so item `0` sits full-size at start).
    static KeylineState shiftForStart(KeylineState base) {
        if (base.keylines.size() <= 1 || base.focalStartIndex == 0) return base;
        var shifted = new ArrayList<Keyline>(base.keylines.size());
        float cursor = 0f;
        for (int i = base.focalStartIndex; i <= base.focalEndIndex; i++) {
            var k = base.keylines.get(i);
            shifted.add(new Keyline(cursor + k.maskSize() * 0.5f, k.maskSize(), true, false));
            cursor += k.maskSize() + base.spacing;
        }
        int focalEnd = shifted.size() - 1;
        for (int i = 0; i < base.keylines.size(); i++) {
            if (i >= base.focalStartIndex && i <= base.focalEndIndex) continue;
            var k = base.keylines.get(i);
            shifted.add(new Keyline(cursor + k.maskSize() * 0.5f, k.maskSize(), false, false));
            cursor += k.maskSize() + base.spacing;
        }
        return new KeylineState(List.copyOf(shifted), base.largeExtent, base.smallExtent,
                base.spacing, base.viewportExtent, 0, focalEnd);
    }

    /// Linearly interpolates two compatible keyline states at fraction `t` in `[0, 1]`.
    static KeylineState interpolate(KeylineState a, KeylineState b, float t) {
        float clamped = Math.clamp(t, 0f, 1f);
        if (clamped <= 0f || a.keylines.size() != b.keylines.size()) return a;
        if (clamped >= 1f) return b;
        var list = new ArrayList<Keyline>(a.keylines.size());
        for (int i = 0; i < a.keylines.size(); i++) {
            var ka = a.keylines.get(i);
            var kb = b.keylines.get(i);
            float off = ka.offset() + (kb.offset() - ka.offset()) * clamped;
            float size = ka.maskSize() + (kb.maskSize() - ka.maskSize()) * clamped;
            list.add(new Keyline(off, size, size >= a.largeExtent - 1f, ka.anchor()));
        }
        return new KeylineState(List.copyOf(list), a.largeExtent, a.smallExtent,
                a.spacing, a.viewportExtent,
                clamped < 0.5f ? a.focalStartIndex : b.focalStartIndex,
                clamped < 0.5f ? a.focalEndIndex : b.focalEndIndex);
    }

    /// Computes maximum scroll offset for `itemCount` items given `base`.
    static float maxScrollOffset(KeylineState base, int itemCount) {
        if (itemCount <= 1) return 0f;
        int focalCount = Math.max(1, base.focalEndIndex - base.focalStartIndex + 1);
        int scrollableItems = Math.max(0, itemCount - focalCount);
        return Math.max(0f, scrollableItems * base.step());
    }

    /// Evaluates visible masked item placements in O(visible) time around `scrollOffset`.
    static @Unmodifiable List<ItemPlacement> evaluate(KeylineState base, M3CarouselStrategy strategy,
                                                      int itemCount, float scrollOffset) {
        if (itemCount <= 0 || base.keylines.isEmpty()) return List.of();
        float maxScroll = maxScrollOffset(base, itemCount);
        float scroll = Math.clamp(scrollOffset, 0f, maxScroll);
        float step = base.step();

        if (strategy == M3CarouselStrategy.UNCONTAINED || strategy == M3CarouselStrategy.FULL_SCREEN) {
            float itemW = base.largeExtent;
            float totalW = itemCount * itemW + Math.max(0, itemCount - 1) * base.spacing;
            float effMax = Math.max(0f, totalW - base.viewportExtent);
            float effScroll = Math.clamp(scrollOffset, 0f, effMax);
            int first = Math.max(0, (int) Math.floor(effScroll / step) - 1);
            int last = Math.min(itemCount - 1, (int) Math.ceil((effScroll + base.viewportExtent) / step) + 1);
            var out = new ArrayList<ItemPlacement>(Math.max(1, last - first + 1));
            for (int i = first; i <= last; i++) {
                float start = i * step - effScroll;
                float visStart = Math.max(0f, start);
                float visEnd = Math.min(base.viewportExtent, start + itemW);
                float reveal = Math.clamp((visEnd - visStart) / Math.max(1f, itemW), 0f, 1f);
                boolean focal = start >= -1f && start + itemW <= base.viewportExtent + 1f;
                out.add(new ItemPlacement(i, start, itemW, itemW, reveal, focal));
            }
            return List.copyOf(out);
        }

        // Interpolate boundary keyline states at start (item 0) and end (item N-1).
        KeylineState active = base;
        float focalSlotShift = base.focalStartIndex;
        float blendSpan = Math.min(step, maxScroll * 0.5f);
        if (maxScroll > 0f && blendSpan > 0f) {
            if (strategy == M3CarouselStrategy.CENTER_ALIGNED_HERO && scroll < blendSpan) {
                float t = scroll / blendSpan;
                active = interpolate(shiftForStart(base), base, t);
                focalSlotShift = base.focalStartIndex * t;
            } else if (scroll > maxScroll - blendSpan) {
                float t = (scroll - (maxScroll - blendSpan)) / blendSpan;
                var endState = shiftForEnd(base);
                active = interpolate(base, endState, t);
                focalSlotShift = base.focalStartIndex + (endState.focalStartIndex - base.focalStartIndex) * t;
            }
        }

        // Map virtual index progress onto active keylines sequentially without gaps or boundary dead space.
        float virtualStart = Math.max(0f, scroll / step - focalSlotShift);
        int countSlots = active.keylines.size();
        int first = Math.max(0, (int) Math.floor(virtualStart) - 1);
        int last = Math.min(itemCount - 1, (int) Math.ceil(virtualStart + countSlots) + 1);

        var out = new ArrayList<ItemPlacement>(Math.max(1, last - first + 1));
        float denom = Math.max(1f, base.largeExtent - base.smallExtent);
        float firstExtent = extentAtSlot(active, first - virtualStart);
        // Compute leading edge offset of the first realized item using cumulative keyline spans.
        float cursor = offsetStartForSlot(active, first - virtualStart);
        for (int i = first; i <= last; i++) {
            float slot = i - virtualStart;
            float maskedW = i == first ? firstExtent : extentAtSlot(active, slot);
            float reveal = Math.clamp((maskedW - base.smallExtent) / denom, 0f, 1f);
            boolean focal = maskedW >= base.largeExtent - 1.5f;
            out.add(new ItemPlacement(i, cursor, maskedW, base.largeExtent, reveal, focal));
            cursor += maskedW + base.spacing;
        }
        return List.copyOf(out);
    }

    /// Interpolates the masked extent of an item sitting at fractional keyline index `slot`.
    private static float extentAtSlot(KeylineState state, float slot) {
        var ks = state.keylines;
        int n = ks.size();
        if (slot <= 0f) {
            return Math.max(state.smallExtent * 0.6f, ks.getFirst().maskSize() + slot * 0f);
        }
        if (slot >= n - 1) {
            return Math.max(state.smallExtent * 0.6f, ks.getLast().maskSize());
        }
        int lo = (int) Math.floor(slot);
        float frac = slot - lo;
        float a = ks.get(lo).maskSize();
        float b = ks.get(lo + 1).maskSize();
        return a + (b - a) * frac;
    }

    /// Computes the main-axis start coordinate of an item at fractional keyline slot `slot`.
    private static float offsetStartForSlot(KeylineState state, float slot) {
        var ks = state.keylines;
        int n = ks.size();
        if (slot <= 0f) {
            var k0 = ks.getFirst();
            float start0 = k0.offset() - k0.maskSize() * 0.5f;
            return start0 + slot * (k0.maskSize() + state.spacing);
        }
        if (slot >= n - 1) {
            var kn = ks.getLast();
            float startN = kn.offset() - kn.maskSize() * 0.5f;
            return startN + (slot - (n - 1)) * (kn.maskSize() + state.spacing);
        }
        int lo = (int) Math.floor(slot);
        float frac = slot - lo;
        var ka = ks.get(lo);
        var kb = ks.get(lo + 1);
        float startA = ka.offset() - ka.maskSize() * 0.5f;
        float startB = kb.offset() - kb.maskSize() * 0.5f;
        return startA + (startB - startA) * frac;
    }

    /// Returns the snap scroll offset corresponding to focal item `index`.
    static float scrollOffsetForItem(KeylineState base, M3CarouselStrategy strategy, int itemCount, int index) {
        if (itemCount <= 1) return 0f;
        int clamped = Math.clamp(index, 0, itemCount - 1);
        if (strategy == M3CarouselStrategy.UNCONTAINED || strategy == M3CarouselStrategy.FULL_SCREEN) {
            float totalW = itemCount * base.largeExtent + Math.max(0, itemCount - 1) * base.spacing;
            float maxS = Math.max(0f, totalW - base.viewportExtent);
            return Math.clamp(clamped * base.step(), 0f, maxS);
        }
        float maxScroll = maxScrollOffset(base, itemCount);
        return Math.clamp(clamped * base.step(), 0f, maxScroll);
    }

    /// Returns the focal item index nearest `scrollOffset`.
    static int activeIndex(KeylineState base, int itemCount, float scrollOffset) {
        if (itemCount <= 0) return 0;
        return Math.clamp(Math.round(scrollOffset / base.step()), 0, itemCount - 1);
    }
}
