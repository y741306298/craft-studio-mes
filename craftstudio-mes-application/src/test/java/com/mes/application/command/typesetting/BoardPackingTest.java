package com.mes.application.command.typesetting;

import com.alibaba.fastjson2.JSON;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningItem;
import com.mes.domain.delivery.packagingBox.entity.PackagingBox;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.vo.BoardParcel;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.mes.infra.base.BasePO;
import com.mes.infra.dal.manufacurer.typesettingResult.po.TypesettingResultPo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.FULL_BOARD;
import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.REMAINDER_BOARD;
import static com.mes.domain.manufacturer.typesettingResult.enums.BackFold.*;
import static org.junit.jupiter.api.Assertions.*;

class BoardPackingTest {
    @Test
    void allStandardSizesAndCounts() {
        // 宽、原高、多张折数、标准箱长、单箱上限、单张四折标准箱长。
        int[][] cases = {{1000,1600,2,800,20,400}, {1000,1800,2,900,10,450}, {1000,2400,3,800,13,600},
                {1200,1600,3,535,17,400}, {1200,1800,3,600,13,450}, {1200,2400,4,600,10,600}};
        for (int[] c : cases) {
            for (int n = 1; n <= 100; n++) {
                var boards = full(c[0], c[1], n);
                var boxes = pack(boards);
                assertEquals(Math.ceilDiv(n, c[4]), boxes.size());
                assertEquals(n == 1 ? c[5] : c[3], boxes.getFirst().lengthMm());
                int expected = n == 1 ? 4 : c[2];
                assertTrue(boards.stream().allMatch(b -> b.getBackFold().layers() == expected));
            }
        }
    }

    @Test
    void fillFirstAndBorrowButNeverUseThreeBoxHeights() {
        assertEquals(List.of(9, 2), fullCounts(11));
        assertEquals(List.of(10, 2), fullCounts(12));
        assertEquals(List.of(10, 10), fullCounts(20));
        assertEquals(List.of(9, 9, 3), fullCounts(21));
    }

    private List<Integer> fullCounts(int n) {
        return pack(full(1000, 1800, n)).stream().map(BoardParcel::fullCount).toList();
    }

    @Test
    void wholeRemaindersAndFullBoardsShareAtMostTwoHeights() {
        var boards = full(1000, 1800, 21);
        boards.add(remainder(1000, "500"));
        // 43 层不能拆成 19 + 19 + 5，只有一张奇数层的残版。
        assertEquals(List.of(95, 60, 60), pack(boards).stream().map(BoardParcel::heightMm).toList());
        boards.add(remainder(1000, "1000"));
        boards.add(remainder(1000, "1700"));
        assertEquals(List.of(100, 100, 40), pack(boards).stream().map(BoardParcel::heightMm).toList());
        assertEquals(List.of(NONE, TWO, THREE), boards.subList(21, 24).stream()
                .map(TypesettingResultInfo::getBackFold).toList());
    }

    @Test
    void remainderUsesActualOriginalHeightAndCeiling() {
        // 满版折后 598；残版 598 不折、598.001 二折、1196.001 三折，三张分别计厚。
        var boards = full(1200, 2400, 1);
        boards.add(remainder(1200, "598"));
        boards.add(remainder(1200, "598.001"));
        boards.add(remainder(1200, "1196.001"));
        assertEquals(List.of(new BoardParcel(1, 1, 600, 1200, 50, 1, 3, "id-50")), pack(boards));
        assertEquals(List.of(FOUR, NONE, TWO, THREE), boards.stream().map(TypesettingResultInfo::getBackFold).toList());
        var small = full(1200, 1600, 2);
        small.add(remainder(1000, "1700"));
        assertEquals(50, pack(small).getFirst().heightMm());
        assertEquals(FOUR, small.getLast().getBackFold());
    }

    @Test
    void onlyOneFullBoardCanShareTheRequiredFourLayersWithRemainders() {
        var two = full(1000, 1600, 1);
        two.add(remainder(1000, "500"));
        assertEquals(20, pack(two).getFirst().heightMm());
        assertEquals(TWO, two.getFirst().getBackFold());
        assertEquals(TWO, two.getLast().getBackFold());

        var three = full(1000, 2400, 1);
        three.addFirst(remainder(1000, "700"));
        assertEquals(20, pack(three).getFirst().heightMm());
        assertEquals(NONE, three.getFirst().getBackFold());
        assertEquals(THREE, three.getLast().getBackFold());
    }

    @Test
    void remainderCanForceAnotherBoxAndFillAvailableSpaceInFirstBox() {
        var boards = full(1200, 2400, 10);
        boards.add(remainder(1200, "700"));
        assertEquals(List.of(new BoardParcel(1, 2, 600, 1200, 190, 9, 1, "id-190"),
                new BoardParcel(2, 2, 600, 1200, 20, 1, 0, "id-20")), pack(boards));
        assertEquals(1, boards.getLast().getParcelNumber());
    }

    @Test
    void tailParcelSurvivesRetryAndGanging() {
        var boards = full(1200, 2400, 11);
        var tail = remainder(1200, "700");
        boards.add(tail);
        assertEquals(List.of(new BoardParcel(1, 2, 600, 1200, 200, 10, 0, "id-200"),
                new BoardParcel(2, 2, 600, 1200, 30, 1, 1, "id-30")), pack(boards));
        assertEquals(2, tail.getParcelNumber());
        var retry = full(1200, 2400, 11);
        retry.add(remainder(1200, "700"));
        NormalizedBoardPacking.assign(retry, List.of(tail, boards.get(3)), () -> fail("重试不应重新领号"),
                p -> "id-" + p.heightMm(), () -> fail());
        assertEquals(1, retry.getFirst().getParcelNumber());
        assertEquals(2, retry.getLast().getParcelNumber());
        assertEquals("id-30", retry.getLast().getBoardParcel().packagingBoxId());

        var entity = new TypesettingResult();
        BeanUtils.copyProperties(tail, entity);
        var stored = BasePO.fromDO(entity, TypesettingResultPo.class).toDO();
        assertEquals(tail.getBoardParcel(), stored.getBoardParcel());
        assertEquals(TWO, stored.getBackFold());
        var section = new GangedFormeSection(tail.getId(), "g", new BigDecimal("800.003"),
                BigDecimal.valueOf(680), "order", stored.getParcelNumber(), "12/12", stored.getBoardParcel());
        var slots = NormalizedBackSlot.ganged(new GlobalMachining(), List.of(section), List.of(tail), BigDecimal.valueOf(20));
        assertEquals("SP12", slots.getItems().getFirst().getKnife());
        var line = slots.getItems().getLast().getParams().getFirst().getLines().getFirst();
        assertEquals(new BigDecimal("1150.003"), line.getStart().getY());
        assertEquals(BigDecimal.valueOf(20), line.getStart().getX());
        assertEquals(BigDecimal.valueOf(1220), line.getEnd().getX());
    }

    @Test
    void rejectsMixedFullSizesAndExcessWidthBeforeIssuingNumbers() {
        var boards = full(1000, 1600, 1);
        boards.add(remainder(1200, "500"));
        assertThrows(IllegalArgumentException.class, () -> NormalizedBoardPacking.assign(
                boards, List.of(), () -> fail(), p -> fail(), () -> fail()));
        boards.set(1, full(1000, 1800, 1).getFirst());
        assertThrows(IllegalArgumentException.class, () -> pack(boards));
        assertThrows(IllegalArgumentException.class, () -> pack(full(1100, 1600, 2)));
        assertThrows(IllegalArgumentException.class, () -> pack(full(1000, 1700, 1)));
    }

    @Test
    void noMaterialConfigNeededAndNoRoundingUpOfSlots() {
        assertEquals(List.of(new BigDecimal("798.333333"), new BigDecimal("803.333333"),
                new BigDecimal("1601.666667")), THREE.slotOffsetsMm(BigDecimal.valueOf(2400)));
        var board = full(1200, 2400, 1).getFirst();
        board.setSingleBoard(true);
        pack(List.of(board));
        var slots = NormalizedBackSlot.full(new GlobalMachining(), board, BigDecimal.ZERO);
        assertEquals("SP12", slots.getItems().getFirst().getKnife());
        var lines = slots.getItems().getFirst().getParams().getFirst().getLines();
        assertEquals(List.of(597.5,1195.0,1205.0,1802.5),
                lines.stream().map(l -> l.getStart().getY().doubleValue()).toList());
    }

    @Test
    void everyFoldUsesGlobalSp12Cutting() {
        var board = full(1200, 2400, 1).getFirst();
        for (var fold : List.of(TWO, THREE, FOUR, FOUR_VERTICAL)) {
            board.setBackFold(fold);
            var item = NormalizedBackSlot.full(new GlobalMachining(), board, BigDecimal.valueOf(20)).getItems().getFirst();
            assertEquals("CUTTING", item.getMachiningType(), fold.name());
            assertEquals("SP12", item.getKnife());
            assertEquals("LINES", item.getParams().getFirst().getType());
        }
    }

    @Test
    void keepsConfiguredItemsAndNeverUsesBoardFlowForBackSlots() {
        var configured = new GlobalMachining();
        var existing = new GlobalMachiningItem();
        existing.setKnife("configured");
        configured.setItems(List.of(existing));
        var first = remainder(1000, "800.003");
        first.setBackFold(NONE);
        var second = remainder(1000, "1000");
        second.setBackFold(TWO);
        second.setProcedureFlow(JSON.parseObject("""
                {"nodes":[{"nodeName":"反面开槽","paramConfigs":[
                  {"param":{"type":"LINES","lines":[{"start":{"x":25,"y":0},"end":{"x":25,"y":49.99}}]}},
                  {"param":{"type":"LINES","lines":[{"start":{"x":12.5,"y":1},"end":{"x":12.5,"y":2}}]}}
                ]}]}
                """, ProcedureFlow.class));
        var sections = List.of(
                new GangedFormeSection(first.getId(), "a", BigDecimal.ZERO, first.getElement().getHeight(), "o1", 1, "1/1"),
                new GangedFormeSection(second.getId(), "b", new BigDecimal("800.003"), second.getElement().getHeight(), "o2", 2, "1/1"));

        var items = NormalizedBackSlot.ganged(configured, sections, List.of(second, first), BigDecimal.ZERO).getItems();
        assertEquals(List.of("configured", "SP12"), items.stream().map(GlobalMachiningItem::getKnife).toList());
        assertEquals(List.of(existing), configured.getItems());
        assertEquals("CUTTING", items.getLast().getMachiningType());
        assertEquals(new BigDecimal("1300.003"), items.get(1).getParams().getFirst().getLines().getFirst().getStart().getY());
        assertSame(configured, NormalizedBackSlot.full(configured, first, BigDecimal.valueOf(20)));

        var piece = new ProductionPiece();
        piece.setId("part");
        piece.setProcedureFlow(second.getProcedureFlow());
        var slots = NormalizedBackSlot.procedureSlots(List.of(piece));
        assertEquals(1, slots.size());
        assertEquals("part", slots.getFirst().getCompId());
        var lines = slots.getFirst().getParam().getLines();
        assertEquals(2, lines.size());
        assertEquals(new BigDecimal("499.9"), lines.getFirst().getEnd().getY());
        assertEquals(BigDecimal.TEN, lines.getLast().getStart().getY());
    }

    @Test
    void onlyBackSlotNodesContributeAndMissingCoordinatesNeverDefaultToZero() {
        var piece = new ProductionPiece();
        piece.setId("invalid-part");
        var flow = JSON.parseObject("""
                {"nodes":[{"nodeName":"反面划切","paramConfigs":[{"param":{
                  "type":"LINES","lines":[{"start":{"x":25,"y":0},"end":{"x":25}}]
                }}]}]}
                """, ProcedureFlow.class);
        piece.setProcedureFlow(flow);
        assertTrue(NormalizedBackSlot.procedureSlots(List.of(piece)).isEmpty());
        flow.getNodes().getFirst().setNodeName("反面开槽");
        var error = assertThrows(IllegalArgumentException.class, () -> NormalizedBackSlot.procedureSlots(List.of(piece)));
        assertTrue(error.getMessage().contains(piece.getId()));
    }

    @Test
    void singleRemainderChoosesSmallestBoxBeforeDirectionAndReusesParcelNumber() {
        var small = box("small", 400, 1000, 20);
        var large = box("large", 400, 1200, 20);
        var boxes = List.of(large, small, box("too-narrow", 297, 1000, 20), box("too-high", 300, 800, 25));
        var wide = single(1200, "800");
        NormalizedBoardPacking.assign(List.of(wide), List.of(), () -> 37, p -> fail(), () -> boxes);
        assertEquals(new BoardParcel(1, 1, 400, 1000, 20, 0, 1, "small"), wide.getBoardParcel());
        assertEquals(FOUR_VERTICAL, wide.getBackFold());
        assertEquals(37, wide.getParcelNumber());

        var tall = single(1000, "1200");
        NormalizedBoardPacking.assign(List.of(tall), List.of(), () -> 38, p -> fail(), () -> boxes);
        assertEquals(FOUR, tall.getBackFold());
        assertEquals(wide.getBoardParcel(), tall.getBoardParcel());

        var retry = single(1200, "800");
        NormalizedBoardPacking.assign(List.of(retry), List.of(wide), () -> fail("重复领号"), p -> fail(), () -> boxes);
        assertEquals(wide.getParcelNumber(), retry.getParcelNumber());
        assertEquals(wide.getBoardParcel(), retry.getBoardParcel());
        assertEquals(wide.getBackFold(), retry.getBackFold());
    }

    @Test
    void sameBoxPrefersVerticalAndGangedSp12FollowsEachSourceCanvas() {
        var vertical = single(1000, "800.003");
        var horizontal = single(1000, "1200.001");
        var boxes = List.of(box("box", 400, 1000, 20));
        NormalizedBoardPacking.assign(List.of(vertical), List.of(), () -> 1, p -> fail(), () -> boxes);
        NormalizedBoardPacking.assign(List.of(horizontal), List.of(), () -> 2, p -> fail(), () -> boxes);
        assertEquals(FOUR_VERTICAL, vertical.getBackFold());
        assertEquals(FOUR, horizontal.getBackFold());
        var sections = List.of(
                new GangedFormeSection(horizontal.getId(), "a", BigDecimal.ZERO, BigDecimal.valueOf(1190),
                        "order-a", 2, "1/1", horizontal.getBoardParcel()),
                new GangedFormeSection(vertical.getId(), "b", new BigDecimal("1200.001"), BigDecimal.valueOf(790),
                        "order-b", 1, "1/1", vertical.getBoardParcel()));
        var left = new BigDecimal("20.125");
        var items = NormalizedBackSlot.ganged(new GlobalMachining(), sections,
                List.of(vertical, horizontal), left).getItems();
        assertEquals(1, items.size());
        assertEquals("SP12", items.getFirst().getKnife());
        var lines = items.getFirst().getParams().getFirst().getLines();
        assertEquals(8, lines.size());
        assertEquals(List.of(297.50025, 595.0005, 605.0005, 902.50075),
                lines.subList(0, 4).stream().map(l -> l.getStart().getY().doubleValue()).toList());
        for (var line : lines.subList(0, 4)) {
            assertEquals(left, line.getStart().getX());
            assertEquals(new BigDecimal("1020.125"), line.getEnd().getX());
            assertEquals(line.getStart().getY(), line.getEnd().getY());
        }
        assertEquals(List.of(267.625, 515.125, 525.125, 772.625),
                lines.subList(4, 8).stream().map(l -> l.getStart().getX().doubleValue()).toList());
        for (var line : lines.subList(4, 8)) {
            assertEquals(line.getStart().getX(), line.getEnd().getX());
            assertEquals(new BigDecimal("1200.001"), line.getStart().getY());
            assertEquals(new BigDecimal("2000.004"), line.getEnd().getY());
        }
    }

    @Test
    void singleRequiresOneValidFourLayerBoxBeforeIssuingANumber() {
        var board = single(1200, "800.001");
        for (var boxes : List.of(
                List.of(box("short", 298, 800, 20), box("over-limit", 781, 1200, 20)),
                List.of(box("one", 400, 1000, 20), box("two", 400, 1000, 20)))) {
            assertThrows(IllegalArgumentException.class, () -> NormalizedBoardPacking.assign(
                    List.of(board), List.of(), () -> fail("不能提前领号"), p -> fail(), () -> boxes));
            assertNull(board.getBoardParcel());
            assertNull(board.getParcelNumber());
            assertNull(board.getBackFold());
        }
    }

    private TypesettingResultInfo single(int width, String height) {
        var board = remainder(width, height);
        board.setSingleBoard(true);
        board.setTemplateCode("1/1");
        return board;
    }

    private PackagingBox box(String id, int length, int width, int height) {
        var box = new PackagingBox();
        box.setId(id);
        box.setBoxLength(BigDecimal.valueOf(length));
        box.setBoxWidth(BigDecimal.valueOf(width));
        box.setHeight(BigDecimal.valueOf(height));
        return box;
    }

    @Test
    void oneResultWithSeveralPiecesUsesFourFoldsEvenWhenExpandedAlone() {
        var board = remainder(1200, "800");
        board.setSingleBoard(false);
        board.setTemplateCode("1/1");
        NormalizedBoardPacking.assign(List.of(board), List.of(), () -> 42, p -> fail(),
                () -> List.of(box("s", 400, 1000, 20)));
        assertEquals(FOUR_VERTICAL, board.getBackFold());
        assertEquals(42, board.getParcelNumber());
        var section = new GangedFormeSection(board.getId(), "piece", BigDecimal.ZERO, BigDecimal.valueOf(780),
                "order", 42, "1/1", board.getBoardParcel());
        // 超时扩到 1600 后只切原板的 800 mm。正反面的左边距不同。
        for (var fold : new BackFold[]{FOUR_VERTICAL, NONE, TWO, null}) {
            board.setBackFold(fold);
            for (int left : List.of(20, 30)) {
                var items = NormalizedBackSlot.ganged(new GlobalMachining(), List.of(section),
                        List.of(board), BigDecimal.valueOf(left)).getItems();
                assertEquals(1, items.size());
                assertEquals("SP12", items.getFirst().getKnife());
                var lines = items.getFirst().getParams().getFirst().getLines();
                assertEquals(List.of(left + 297.5, left + 595.0, left + 605.0, left + 902.5),
                        lines.stream().map(line -> line.getStart().getX().doubleValue()).toList());
                for (var line : lines) {
                    assertEquals(0, line.getStart().getY().signum());
                    assertEquals(800, line.getEnd().getY().intValueExact());
                }
            }
        }
    }

    @Test
    void multiBoardTailExpandedAloneKeepsItsOriginalFold() {
        var board = remainder(1200, "600");
        board.setTemplateCode("2/2");
        board.setBackFold(NONE);
        var section = new GangedFormeSection(board.getId(), "part", BigDecimal.ZERO,
                BigDecimal.valueOf(600), "order", 7, "2/2");
        assertTrue(NormalizedBackSlot.ganged(new GlobalMachining(), List.of(section),
                List.of(board), BigDecimal.ZERO).getItems().isEmpty());
    }

    @Test
    void resolvesAllSizesBeforeIssuingParcelNumbers() {
        var boards = full(1000, 1800, 21);
        assertThrows(IllegalArgumentException.class, () -> NormalizedBoardPacking.assign(
                boards, List.of(), () -> fail("不能提前领号"), p -> {
                    if (p.heightMm() == 30) throw new IllegalArgumentException("未配置包装箱");
                    return "large";
                }, () -> fail()));
        assertTrue(boards.stream().allMatch(b -> b.getBoardParcel() == null && b.getParcelNumber() == null));
    }

    private List<BoardParcel> pack(List<TypesettingResultInfo> boards) {
        var sequence = new AtomicInteger();
        var lookedUp = new HashSet<Integer>();
        NormalizedBoardPacking.assign(boards, List.of(), sequence::incrementAndGet, parcel -> {
            assertTrue(lookedUp.add(parcel.heightMm()), "同一规格应只查询一次");
            return "id-" + parcel.heightMm();
        }, () -> fail("含满版的批次应精确匹配箱规"));
        var grouped = boards.stream().collect(Collectors.groupingBy(TypesettingResultInfo::getParcelNumber));
        var sizes = new HashSet<Integer>();
        var result = new ArrayList<BoardParcel>();
        assertEquals(sequence.get(), grouped.size());
        for (int number = 1; number <= grouped.size(); number++) {
            var box = grouped.get(number);
            var p = box.getFirst().getBoardParcel();
            assertEquals("id-" + p.heightMm(), p.packagingBoxId());
            if (!result.isEmpty()) {
                assertEquals(result.getFirst().widthMm(), p.widthMm());
                assertEquals(result.getFirst().lengthMm(), p.lengthMm());
            }
            assertEquals(number, p.boxIndex());
            assertEquals(grouped.size(), p.boxCount());
            assertEquals(box.stream().filter(b -> FULL_BOARD.equals(b.getBoardType())).count(), p.fullCount());
            assertEquals(box.size(), p.fullCount() + p.remainderCount());
            assertTrue(p.lengthMm() + p.widthMm() + p.heightMm() <= 2000);
            assertTrue(p.heightMm() >= 20);
            assertEquals(p.heightMm(), box.stream().mapToInt(b -> b.getBackFold().layers() * 5).sum());
            for (var b : box) {
                assertEquals(p, b.getBoardParcel());
                assertTrue(b.getElement().getWidth().intValueExact() <= p.widthMm());
                assertTrue(b.getBackFold().foldedLengthMm(b.getElement().getHeight()) <= p.lengthMm());
            }
            result.add(p);
            sizes.add(p.heightMm());
        }
        assertTrue(sizes.size() <= 2);
        assertEquals(sizes, lookedUp);
        return result;
    }

    private List<TypesettingResultInfo> full(int width, int height, int n) {
        var boards = new ArrayList<TypesettingResultInfo>();
        for (int i = 0; i < n; i++) {
            var board = remainder(width, Integer.toString(height));
            board.setId("full-" + i);
            board.setBoardType(FULL_BOARD);
            boards.add(board);
        }
        return boards;
    }

    private TypesettingResultInfo remainder(int width, String h) {
        var board = new TypesettingResultInfo();
        board.setBoardType(REMAINDER_BOARD);
        board.setId("rem-" + h);
        var element = new TypesettingElement();
        element.setHeight(new BigDecimal(h));
        element.setWidth(BigDecimal.valueOf(width));
        board.setElement(element);
        return board;
    }
}
