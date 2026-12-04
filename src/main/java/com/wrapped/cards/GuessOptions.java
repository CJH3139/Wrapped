package com.wrapped.cards;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public final class GuessOptions {
    private GuessOptions() {
    }

    // The real answer lands lowest, middle or highest with equal odds, so its position gives nothing away.
    public static List<Integer> of(int realHours, long seed) {
        int real = Math.max(1, realHours);
        Random random = new Random(seed);
        int position = random.nextInt(3);
        double[] factors = switch (position) {
            case 0 -> new double[] {between(random, 1.3, 1.6), between(random, 1.8, 2.4)};
            case 1 -> new double[] {between(random, 0.45, 0.7), between(random, 1.4, 2.0)};
            default -> new double[] {between(random, 0.4, 0.55), between(random, 0.62, 0.8)};
        };
        Set<Integer> values = new LinkedHashSet<>();
        values.add(real);
        for (double f : factors) {
            values.add(Math.max(1, (int) Math.round(real * f)));
        }
        int next = real + 1;
        while (values.size() < 3) {
            values.add(next++);
        }
        List<Integer> list = new ArrayList<>(values);
        Collections.shuffle(list, random);
        return List.copyOf(list);
    }

    private static double between(Random random, double low, double high) {
        return low + random.nextDouble() * (high - low);
    }
}
