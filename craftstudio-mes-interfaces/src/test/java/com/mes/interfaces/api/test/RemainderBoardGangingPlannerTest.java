package com.mes.interfaces.api.test;

import com.mes.interfaces.api.test.RemainderBoardGangingPlanner.Board;
import com.mes.interfaces.api.test.RemainderBoardGangingPlanner.Combination;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemainderBoardGangingPlannerTest {
    private static final List<Integer> SOURCE_HEIGHTS = List.of(2400, 1800, 1600);

    @Test
    void oldestOrderFindsTheClosestCombinationAcrossAllEligibleBoards() {
        Board anchor = board("anchor", 1, false, "acrylic", "material", "1200", "700.5");
        Board wrongWidth = board("other-width", 2, false, "acrylic", "material", "1000", "894.5");
        Board wrongMaterial = board("other-material", 3, false, "acrylic", "different", "1200", "894.5");
        Board wrongType = board("other-type", 4, false, "glass", "material", "1200", "894.5");
        Board closestPair = board("pair", 5, false, "acrylic", "material", "1200", "847");
        Board firstAddition = board("first", 6, false, "acrylic", "material", "1200.00", "630");
        Board secondAddition = board("second", 7, false, "acrylic", "material", "1200", "269.5");

        List<Combination> matches = RemainderBoardGangingPlanner.plan(
                List.of(secondAddition, wrongWidth, closestPair, wrongMaterial, firstAddition, wrongType, anchor),
                SOURCE_HEIGHTS);

        assertEquals(1, matches.size());
        assertEquals(List.of(anchor, firstAddition, secondAddition), matches.getFirst().boards());
        assertEquals(1600, matches.getFirst().sourceHeightMm());
        assertEquals(0, new BigDecimal("1600").compareTo(matches.getFirst().combinedHeightMm()));
    }

    @ParameterizedTest
    @ValueSource(ints = {1600, 1800, 2400})
    void supportsEachSourceHeightWithNoGap(int sourceHeight) {
        Board anchor = board("anchor", 1, false, "acrylic", "material", "1200", "900");
        Board other = board("other", 2, false, "acrylic", "material", "1200", String.valueOf(sourceHeight - 900));

        Combination match = RemainderBoardGangingPlanner.plan(List.of(anchor, other), SOURCE_HEIGHTS).getFirst();

        assertEquals(sourceHeight, match.sourceHeightMm());
        assertEquals(BigDecimal.valueOf(sourceHeight), match.combinedHeightMm());
    }

    @Test
    void equalRemainingHeightsPreferTheSmallerSourceAndCannotOverflowTheLargestSource() {
        Board anchor = board("anchor", 1, false, "acrylic", "material", "1200", "1210");
        Board nearlyMedium = board("medium", 2, false, "acrylic", "material", "1200", "589");
        Board nearlyLarge = board("large", 3, false, "acrylic", "material", "1200", "1189");
        Board overLimit = board("over", 4, false, "acrylic", "material", "1200", "1190.01");

        Combination match = RemainderBoardGangingPlanner.plan(
                List.of(anchor, nearlyMedium, nearlyLarge, overLimit), SOURCE_HEIGHTS).getFirst();

        assertEquals(List.of(anchor, nearlyMedium), match.boards());
        assertEquals(1800, match.sourceHeightMm());
        assertEquals(BigDecimal.ONE, match.remainingHeightMm());
        assertTrue(RemainderBoardGangingPlanner.plan(List.of(anchor, overLimit), SOURCE_HEIGHTS).isEmpty());
    }

    @Test
    void oldestBoardCanStartAMatchEvenWhenSingleAndEachBoardIsUsedOnlyOnce() {
        Board oldestSingle = board("single", 1, true, "acrylic", "material", "1200", "800");
        Board anchor = board("anchor", 2, false, "acrylic", "material", "1200", "795");
        Board secondAnchor = board("next-anchor", 3, false, "acrylic", "material", "1200", "795");
        Board secondSingle = board("next-single", 4, true, "acrylic", "material", "1200", "800");

        List<Combination> matches = RemainderBoardGangingPlanner.plan(
                List.of(oldestSingle, secondAnchor, secondSingle, anchor), SOURCE_HEIGHTS);

        assertEquals(List.of(List.of(oldestSingle, secondSingle), List.of(anchor, secondAnchor)),
                matches.stream().map(Combination::boards).toList());
    }

    @Test
    void unmatchedOldestBoardDoesNotBlockLaterBoardsOfTheSameWidth() {
        Board oldest = board("oldest", 1, false, "WIDE", "material", "1000", "1900");
        Board second = board("second", 2, true, "WIDE", "material", "1000", "700");
        Board third = board("third", 3, true, "WIDE", "material", "1000", "900");

        List<Combination> matches = RemainderBoardGangingPlanner.plan(List.of(third, oldest, second), SOURCE_HEIGHTS);

        assertEquals(1, matches.size());
        assertEquals(List.of(second, third), matches.getFirst().boards());
        assertEquals(1600, matches.getFirst().sourceHeightMm());
    }

    @Test
    void threeSingleBoardsFillOneSheetWhileTheOtherWidthWaits() {
        Board first = board("a", 1, true, "WIDE", "material", "1000", "600.0");
        Board otherWidth = board("b", 2, false, "WIDE", "material", "1200", "800.0");
        Board second = board("c", 3, true, "WIDE", "material", "1000", "600.0");
        Board third = board("d", 4, true, "WIDE", "material", "1000", "600.0");

        List<Combination> matches = RemainderBoardGangingPlanner.plan(
                List.of(first, otherWidth, second, third), SOURCE_HEIGHTS);

        assertEquals(1, matches.size());
        assertEquals(List.of(first, second, third), matches.getFirst().boards());
        assertEquals(1800, matches.getFirst().sourceHeightMm());
        assertEquals(0, matches.getFirst().remainingHeightMm().signum());
    }

    private static Board board(String id, int orderTime, boolean singleBoard, String type, String materialId,
                               String width, String height) {
        return new Board(id, "order-" + id, new Date(orderTime), new Date(100 - orderTime), singleBoard,
                type, materialId, new BigDecimal(width), new BigDecimal(height), id + ".svg");
    }
}
