package com.mes.interfaces.api.test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

final class RemainderBoardGangingPlanner {
    private static final Comparator<Date> DATE_ASCENDING = Comparator.nullsLast(Comparator.naturalOrder());
    private static final Comparator<Board> OLDEST_FIRST = Comparator
            .comparing(Board::orderTime, DATE_ASCENDING)
            .thenComparing(Board::resultTime, DATE_ASCENDING)
            .thenComparing(Board::id);

    private RemainderBoardGangingPlanner() {
    }

    static List<Combination> plan(List<Board> boards, List<Integer> sourceHeightsMm) {
        List<BigDecimal> sourceHeights = sourceHeightsMm.stream()
                .map(height -> BigDecimal.valueOf(height)).sorted().toList();
        List<Board> ordered = boards.stream().sorted(OLDEST_FIRST).toList();
        Map<MaterialWidth, List<Board>> candidatesByMaterialWidth = ordered.stream()
                .collect(Collectors.groupingBy(Board::materialWidth));
        Set<String> used = new HashSet<>();
        List<Combination> combinations = new ArrayList<>();
        // 单板也按订单时间尝试发起拼版，未匹配的板留待下轮，不影响本轮后续板。
        for (Board anchor : ordered) {
            if (used.contains(anchor.id())) {
                continue;
            }
            Combination combination = bestCombination(anchor, candidatesByMaterialWidth.get(anchor.materialWidth()),
                    used, sourceHeights);
            if (combination != null) {
                combinations.add(combination);
                combination.boards().forEach(board -> used.add(board.id()));
            }
        }
        return combinations;
    }

    private static Combination bestCombination(Board anchor, List<Board> candidates, Set<String> used,
                                               List<BigDecimal> sourceHeights) {
        BigDecimal maxHeight = sourceHeights.getLast();
        BigDecimal smallestHeight = sourceHeights.getFirst();
        NavigableMap<BigDecimal, Selection> reachable = new TreeMap<>();
        reachable.put(anchor.heightMm(), new Selection(anchor, null));
        for (Board candidate : candidates) {
            if (candidate.id().equals(anchor.id()) || used.contains(candidate.id())) {
                continue;
            }
            BigDecimal extraHeight = candidate.heightMm();
            Map<BigDecimal, Selection> additions = new HashMap<>();
            // 每张候选版仅从加入该版前的组合扩展一次。同高度保留最先找到的组合。
            reachable.headMap(maxHeight.subtract(extraHeight), true).forEach((height, previous) -> {
                BigDecimal combined = height.add(extraHeight);
                if (!reachable.containsKey(combined)) {
                    additions.put(combined, new Selection(candidate, previous));
                }
            });
            reachable.putAll(additions);
            Selection exact = reachable.get(smallestHeight);
            if (exact != null && exact.previous() != null) {
                return combination(exact, smallestHeight, smallestHeight);
            }
        }

        Combination best = null;
        for (BigDecimal sourceHeight : sourceHeights) {
            Map.Entry<BigDecimal, Selection> fit = reachable.floorEntry(sourceHeight);
            if (fit == null || fit.getValue().previous() == null) {
                continue;
            }
            BigDecimal remaining = sourceHeight.subtract(fit.getKey());
            if (best == null || remaining.compareTo(best.remainingHeightMm()) < 0) {
                best = combination(fit.getValue(), sourceHeight, fit.getKey());
            }
        }
        return best;
    }

    private static Combination combination(Selection selection, BigDecimal sourceHeight, BigDecimal combinedHeight) {
        List<Board> boards = new ArrayList<>();
        for (Selection current = selection; current != null; current = current.previous()) {
            boards.add(current.board());
        }
        Collections.reverse(boards);
        return new Combination(List.copyOf(boards), sourceHeight.intValueExact(),
                combinedHeight, sourceHeight.subtract(combinedHeight));
    }

    record Board(String id, String orderId, Date orderTime, Date resultTime, boolean singleBoard,
                 String materialType, String materialId, BigDecimal widthMm, BigDecimal heightMm, String svgPath,
                 String mirrorSvgPath) {
        Board(String id, String orderId, Date orderTime, Date resultTime, boolean singleBoard, String materialType,
              String materialId, BigDecimal widthMm, BigDecimal heightMm, String svgPath) {
            this(id, orderId, orderTime, resultTime, singleBoard, materialType, materialId, widthMm, heightMm, svgPath, null);
        }

        boolean hasMirror() {
            return mirrorSvgPath != null && !mirrorSvgPath.isBlank();
        }

        private MaterialWidth materialWidth() {
            return new MaterialWidth(materialType, materialId, widthMm.stripTrailingZeros());
        }
    }

    record Combination(List<Board> boards, int sourceHeightMm, BigDecimal combinedHeightMm, BigDecimal remainingHeightMm) {
    }

    private record MaterialWidth(String materialType, String materialId, BigDecimal widthMm) {
    }

    private record Selection(Board board, Selection previous) {
    }
}
