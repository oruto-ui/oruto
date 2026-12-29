package org.glavo.oruto.theme.material3.color;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Temperature-based hue harmony calculator ported from Material Color Utilities.
///
/// Used by `FIDELITY` and `CONTENT` dynamic schemes to pick complementary and analogous
/// tertiary accents that remain perceptually balanced relative to the seed color.
@NotNullByDefault
final class TemperatureCache {
    /// Seed color whose temperature relationships are analyzed.
    private final Hct input;
    /// Lazily computed complement color.
    private @Nullable Hct precomputedComplement;
    /// Lazily computed 360-entry list of equal-chroma, equal-tone colors indexed by rounded hue.
    private @Nullable List<Hct> precomputedHctsByHue;
    /// Lazily computed list of colors sorted from coldest to warmest.
    private @Nullable List<Hct> precomputedHctsByTemp;
    /// Lazily computed raw temperature map for every analyzed color.
    private @Nullable Map<Hct, Double> precomputedTempsByHct;

    /// Creates a cache scoped to `input`.
    TemperatureCache(Hct input) {
        this.input = input;
    }

    /// Computes raw perceptual warmth/coolness for an HCT color (negative = cool, positive = warm).
    static double rawTemperature(Hct color) {
        double[] lab = ColorMath.labFromArgb(color.toArgb());
        double hue = ColorMath.sanitizeDegreesDouble(Math.toDegrees(Math.atan2(lab[2], lab[1])));
        double chroma = Math.hypot(lab[1], lab[2]);
        return -0.5 + 0.02 * Math.pow(chroma, 1.07)
                * Math.cos(Math.toRadians(ColorMath.sanitizeDegreesDouble(hue - 50.0)));
    }

    /// Returns the color on the opposite half of the hue wheel with mirrored relative temperature.
    Hct getComplement() {
        Hct cached = precomputedComplement;
        if (cached != null) {
            return cached;
        }
        double coldestHue = getColdest().hue();
        double coldestTemp = getTempsByHct().getOrDefault(getColdest(), 0.0);
        double warmestHue = getWarmest().hue();
        double warmestTemp = getTempsByHct().getOrDefault(getWarmest(), 0.0);
        double range = warmestTemp - coldestTemp;
        boolean startHueIsColdestToWarmest = isBetween(input.hue(), coldestHue, warmestHue);
        double startHue = startHueIsColdestToWarmest ? warmestHue : coldestHue;
        double endHue = startHueIsColdestToWarmest ? coldestHue : warmestHue;
        double directionOfRotation = 1.0;
        double smallestError = 1000.0;
        List<Hct> byHue = getHctsByHue();
        Hct answer = byHue.get(Math.floorMod((int) Math.round(input.hue()), 360));
        double complementRelativeTemp = 1.0 - getRelativeTemperature(input);
        // Search the opposite temperature arc in 1-degree steps for the closest temperature match.
        for (double delta = 0.0; delta <= 360.0; delta += 1.0) {
            double hue = ColorMath.sanitizeDegreesDouble(startHue + directionOfRotation * delta);
            if (!isBetween(hue, startHue, endHue)) {
                continue;
            }
            Hct possibleAnswer = byHue.get(Math.floorMod((int) Math.round(hue), 360));
            double temp = getTempsByHct().getOrDefault(possibleAnswer, coldestTemp);
            double relativeTemp = range == 0.0 ? 0.5 : (temp - coldestTemp) / range;
            double error = Math.abs(complementRelativeTemp - relativeTemp);
            if (error < smallestError) {
                smallestError = error;
                answer = possibleAnswer;
            }
        }
        precomputedComplement = answer;
        return answer;
    }

    /// Returns `count` analogous colors evenly spaced in temperature across `divisions` buckets.
    @Unmodifiable List<Hct> getAnalogousColors(int count, int divisions) {
        int startHue = Math.floorMod((int) Math.round(input.hue()), 360);
        List<Hct> byHue = getHctsByHue();
        Hct startHct = byHue.get(startHue);
        double lastTemp = getRelativeTemperature(startHct);

        List<Hct> allColors = new ArrayList<>();
        allColors.add(startHct);

        double absoluteTotalTempDelta = 0.0;
        for (int i = 0; i < 360; i++) {
            int hue = Math.floorMod(startHue + i, 360);
            Hct hct = byHue.get(hue);
            double temp = getRelativeTemperature(hct);
            double tempDelta = Math.abs(temp - lastTemp);
            lastTemp = temp;
            absoluteTotalTempDelta += tempDelta;
        }

        int hueAddend = 1;
        double tempStep = absoluteTotalTempDelta / divisions;
        double totalTempDelta = 0.0;
        lastTemp = getRelativeTemperature(startHct);
        while (allColors.size() < divisions) {
            int hue = Math.floorMod(startHue + hueAddend, 360);
            Hct hct = byHue.get(hue);
            double temp = getRelativeTemperature(hct);
            double tempDelta = Math.abs(temp - lastTemp);
            totalTempDelta += tempDelta;

            double desiredTotalTempDeltaForIndex = allColors.size() * tempStep;
            boolean indexSatisfied = totalTempDelta >= desiredTotalTempDeltaForIndex;
            int indexAddend = 1;
            while (indexSatisfied && allColors.size() < divisions) {
                allColors.add(hct);
                desiredTotalTempDeltaForIndex = (allColors.size() + indexAddend) * tempStep;
                indexSatisfied = totalTempDelta >= desiredTotalTempDeltaForIndex;
                indexAddend++;
            }
            lastTemp = temp;
            hueAddend++;
            if (hueAddend > 360) {
                while (allColors.size() < divisions) {
                    allColors.add(hct);
                }
                break;
            }
        }

        List<Hct> answers = new ArrayList<>(count);
        answers.add(input);
        int ccwCount = (int) Math.floor((count - 1.0) / 2.0);
        for (int i = 1; i <= ccwCount; i++) {
            int index = Math.floorMod(-i, allColors.size());
            answers.addFirst(allColors.get(index));
        }
        int cwCount = count - ccwCount - 1;
        for (int i = 1; i <= cwCount; i++) {
            int index = Math.floorMod(i, allColors.size());
            answers.add(allColors.get(index));
        }
        return List.copyOf(answers);
    }

    /// Returns the normalized temperature of `hct` within `[0, 1]` between coldest and warmest.
    double getRelativeTemperature(Hct hct) {
        Map<Hct, Double> temps = getTempsByHct();
        double coldestTemp = temps.getOrDefault(getColdest(), 0.0);
        double warmestTemp = temps.getOrDefault(getWarmest(), 0.0);
        double range = warmestTemp - coldestTemp;
        if (range == 0.0) {
            return 0.5;
        }
        return (temps.getOrDefault(hct, coldestTemp) - coldestTemp) / range;
    }

    /// Returns the coldest color at input chroma and tone.
    private Hct getColdest() {
        return getHctsByTemp().getFirst();
    }

    /// Returns the warmest color at input chroma and tone.
    private Hct getWarmest() {
        return getHctsByTemp().getLast();
    }

    /// Returns equal-chroma, equal-tone colors for every integer hue `0..359`.
    private List<Hct> getHctsByHue() {
        List<Hct> cached = precomputedHctsByHue;
        if (cached != null) {
            return cached;
        }
        List<Hct> hcts = new ArrayList<>(360);
        for (int hue = 0; hue < 360; hue++) {
            hcts.add(Hct.from(hue, input.chroma(), input.tone()));
        }
        precomputedHctsByHue = List.copyOf(hcts);
        return precomputedHctsByHue;
    }

    /// Returns all sampled hue colors plus `input`, sorted from coldest to warmest.
    private List<Hct> getHctsByTemp() {
        List<Hct> cached = precomputedHctsByTemp;
        if (cached != null) {
            return cached;
        }
        List<Hct> hcts = new ArrayList<>(getHctsByHue());
        hcts.add(input);
        Map<Hct, Double> temps = getTempsByHct();
        hcts.sort(Comparator.comparingDouble(h -> temps.getOrDefault(h, 0.0)));
        precomputedHctsByTemp = List.copyOf(hcts);
        return precomputedHctsByTemp;
    }

    /// Returns raw temperatures keyed by HCT color.
    private Map<Hct, Double> getTempsByHct() {
        Map<Hct, Double> cached = precomputedTempsByHct;
        if (cached != null) {
            return cached;
        }
        List<Hct> byHue = getHctsByHue();
        Map<Hct, Double> temps = new HashMap<>(byHue.size() + 1);
        for (Hct hct : byHue) {
            temps.put(hct, rawTemperature(hct));
        }
        temps.put(input, rawTemperature(input));
        precomputedTempsByHct = temps;
        return temps;
    }

    /// Returns whether `angle` lies on the counter-clockwise arc from `a` to `b`.
    private static boolean isBetween(double angle, double a, double b) {
        if (a < b) {
            return a <= angle && angle <= b;
        }
        return a <= angle || angle <= b;
    }
}
