package com.mes.domain.manufacturer.typesettingResult.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 折好的整张板不可拆分。只需区分 1、2、3、4 层的张数，无需枚举每张板的排列。 */
final class LayerPacking {
    static final int MIN_LAYERS = 4;

    private LayerPacking() {
    }

    /** 返回每箱各层数的张数，下标 0..3 分别对应 1..4 层。 */
    static List<int[]> split(int[] counts, int capacity) {
        Stock stock = new Stock(counts[0], counts[1], counts[2], counts[3]);
        int total = stock.ones + stock.twos * 2 + stock.threes * 3 + stock.fours * 4;
        // 两种箱高必须满足：大箱数 × 大箱层数 + 小箱数 × 小箱层数 = 总层数。
        // 先试最少箱数、最高大箱、最多大箱。尾箱不足时，降低前箱层数再试。
        for (int boxes = Math.ceilDiv(total, capacity); boxes <= total / MIN_LAYERS; boxes++) {
            int spare = total - boxes * MIN_LAYERS;
            for (int high = Math.min(capacity, MIN_LAYERS + spare); high >= Math.ceilDiv(total, boxes); high--) {
                int maxLarge = high == MIN_LAYERS ? boxes : Math.min(boxes, spare / (high - MIN_LAYERS));
                for (int large = maxLarge; large > 0; large--) {
                    int small = boxes - large;
                    int rest = total - high * large;
                    if (small > 0 && (rest % small != 0 || rest / small >= high)) {
                        continue;
                    }
                    int low = small == 0 ? high : rest / small;
                    List<int[]> loads = new ArrayList<>(boxes);
                    if (fill(stock, large, high, small, low, loads, new HashSet<>())) {
                        return loads;
                    }
                }
            }
        }
        throw new IllegalArgumentException("无法将整张板分入最多两种箱高，每箱层数要求 4 至 " + capacity);
    }

    private record Stock(int ones, int twos, int threes, int fours) {
    }

    private static boolean fill(Stock left, int large, int high, int small, int low,
                                List<int[]> loads, Set<Stock> tried) {
        if (large + small == 0) {
            return true;
        }
        // 固定箱高、按大箱在前的顺序装箱，余量相同意味着待装的箱序也相同。
        if (!tried.add(left) || left.fours > large * (high / 4) + small * (low / 4)
                || left.threes > large * (high / 3) + small * (low / 3)
                || left.twos > large * (high / 2) + small * (low / 2)) {
            return false;
        }
        int target = large > 0 ? high : low;
        for (int d = Math.min(left.fours, target / 4); d >= 0; d--) {
            int afterFour = target - d * 4;
            for (int c = Math.min(left.threes, afterFour / 3); c >= 0; c--) {
                int afterThree = afterFour - c * 3;
                for (int b = Math.min(left.twos, afterThree / 2); b >= 0; b--) {
                    int a = afterThree - b * 2;
                    if (a > left.ones) {
                        break;
                    }
                    Stock next = new Stock(left.ones - a, left.twos - b, left.threes - c, left.fours - d);
                    loads.add(new int[]{a, b, c, d});
                    if (fill(next, Math.max(0, large - 1), high, large > 0 ? small : small - 1, low, loads, tried)) {
                        return true;
                    }
                    loads.removeLast();
                }
            }
        }
        return false;
    }
}
