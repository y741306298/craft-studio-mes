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
        Board secondAddition = board("second", 7, false, "acrylic", "material", "1200", "259.5");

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
    void supportsEachSourceHeightThatFitsIncludingTheGap(int sourceHeight) {
        Board anchor = board("anchor", 1, false, "acrylic", "material", "1200", "900");
        Board other = board("other", 2, false, "acrylic", "material", "1200", String.valueOf(sourceHeight - 905));

        Combination match = RemainderBoardGangingPlanner.plan(List.of(anchor, other), SOURCE_HEIGHTS).getFirst();

        assertEquals(sourceHeight, match.sourceHeightMm());
        assertEquals(BigDecimal.valueOf(sourceHeight), match.combinedHeightMm());
    }

    @Test
    void equalGapsPreferTheSmallerSourceAndTheGapCannotOverflowTheLargestSource() {
        Board anchor = board("anchor", 1, false, "acrylic", "material", "1200", "1210");
        Board nearlyMedium = board("medium", 2, false, "acrylic", "material", "1200", "584");
        Board nearlyLarge = board("large", 3, false, "acrylic", "material", "1200", "1184");
        Board overLimit = board("over", 4, false, "acrylic", "material", "1200", "1185.01");

        Combination match = RemainderBoardGangingPlanner.plan(
                List.of(anchor, nearlyMedium, nearlyLarge, overLimit), SOURCE_HEIGHTS).getFirst();

        assertEquals(List.of(anchor, nearlyMedium), match.boards());
        assertEquals(1800, match.sourceHeightMm());
        assertEquals(BigDecimal.ONE, match.remainingHeightMm());
        assertTrue(RemainderBoardGangingPlanner.plan(List.of(anchor, overLimit), SOURCE_HEIGHTS).isEmpty());
    }

    @Test
    void singleBoardsCanBePartnersAndEachBoardIsUsedOnlyOnce() {
        Board oldestSingle = board("single", 1, true, "acrylic", "material", "1200", "800");
        Board anchor = board("anchor", 2, false, "acrylic", "material", "1200", "795");
        Board secondAnchor = board("next-anchor", 3, false, "acrylic", "material", "1200", "795");
        Board secondSingle = board("next-single", 4, true, "acrylic", "material", "1200", "800");

        List<Combination> matches = RemainderBoardGangingPlanner.plan(
                List.of(oldestSingle, secondAnchor, secondSingle, anchor), SOURCE_HEIGHTS);

        assertEquals(List.of(List.of(anchor, oldestSingle), List.of(secondAnchor, secondSingle)),
                matches.stream().map(Combination::boards).toList());
        assertTrue(RemainderBoardGangingPlanner.plan(List.of(oldestSingle, secondSingle), SOURCE_HEIGHTS).isEmpty());
    }

    private static Board board(String id, int orderTime, boolean singleBoard, String type, String materialId,
                               String width, String height) {
        return new Board(id, "order-" + id, new Date(orderTime), new Date(100 - orderTime), singleBoard,
                type, materialId, new BigDecimal(width), new BigDecimal(height), id + ".svg");
    }
}
