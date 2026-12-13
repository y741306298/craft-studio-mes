package com.mes.application.command.typesetting;

import com.alibaba.fastjson2.JSON;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningItem;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Line;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.repository.TypesettingResultRepository;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.mes.infra.base.BasePO;
import com.mes.infra.dal.manufacurer.typesettingResult.po.TypesettingResultPo;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.FULL_BOARD;
import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.REMAINDER_BOARD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NormalizedBackSlotTest {
    @ParameterizedTest
    @CsvSource({
            "600,       FOUR,  NONE",
            "600.001,   THREE, NONE",
            "800,       THREE, NONE",
            "800.001,   FOUR,  TWO",
            "1200,      FOUR,  TWO",
            "1200.001,  THREE, TWO",
            "1599.999,  THREE, TWO",
            "1600.001,  FOUR,  THREE",
            "1799.999,  FOUR,  THREE"
    })
    void allFullBoardsFollowTheRemainderRegardlessOfOrder(String height, BackFold full, BackFold remainder) {
        var first = board("first", FULL_BOARD, "2400");
        var last = board("last", FULL_BOARD, "1800");
        var middle = board("middle", REMAINDER_BOARD, height);

        NormalizedBackSlot.plan(List.of(first, middle, last));

        assertThat(first.getBackFold()).isEqualTo(full);
        assertThat(last.getBackFold()).isEqualTo(full);
        assertThat(middle.getBackFold()).isEqualTo(remainder);
    }

    @Test
    void singleResultIsIndependentOfTheNumberOfProductionPieces() {
        var board = board("single", REMAINDER_BOARD, "1510");
        board.setSingleBoard(false);
        NormalizedBackSlot.plan(List.of(board));
        assertThat(board.getBackFold()).isEqualTo(BackFold.NONE);
        board.getElement().setHeight(new BigDecimal("1600.001"));
        NormalizedBackSlot.plan(List.of(board));
        assertThat(board.getBackFold()).isEqualTo(BackFold.TWO);
    }

    @Test
    void fullBoardsWithNoRemainderUseTheirOwnMidpointWithoutThickness() {
        var first = board("first", FULL_BOARD, "1600");
        var last = board("last", FULL_BOARD, "2400");
        NormalizedBackSlot.plan(List.of(first, last));
        assertLines(NormalizedBackSlot.full(new GlobalMachining(), first), "800");
        assertLines(NormalizedBackSlot.full(new GlobalMachining(), last), "1200");
    }

    @Test
    void fourFoldUsesTheFullBoardsOwnHeightAndDepthInMillimetres() {
        var full = board("full", FULL_BOARD, "1800");
        full.setMaterialConfig(material("0.45"));
        NormalizedBackSlot.plan(List.of(full, board("small", REMAINDER_BOARD, "550")));
        assertLines(NormalizedBackSlot.full(new GlobalMachining(), full), "447.75", "895.5", "904.5", "1352.25");
    }

    @Test
    void gangedBoardUsesOriginalDepthAndHeightAndAppliesExactSectionOffsetOnce() {
        var shortBoard = board("a", REMAINDER_BOARD, "410.012");
        shortBoard.setMaterialConfig(material("0.3"));
        NormalizedBackSlot.plan(List.of(shortBoard));
        var tall = board("b", REMAINDER_BOARD, "1700");
        tall.setMaterialConfig(material("0.5"));
        NormalizedBackSlot.plan(List.of(board("full", FULL_BOARD, "2400"), tall));
        var sections = List.of(section("a", "0", "400"), section("b", "410.012", "1655"));
        var configured = new GlobalMachining();
        var existing = new GlobalMachiningItem();
        configured.setItems(List.of(existing));

        for (int attempt = 0; attempt < 2; attempt++) {
            var machining = NormalizedBackSlot.ganged(configured, sections, List.of(tall, shortBoard));
            assertThat(machining.getItems()).hasSize(2).startsWith(existing);
            assertLines(machining, "975.012", "980.678667", "1545.012");
            assertThat(configured.getItems()).containsExactly(existing);
        }
    }

    @Test
    void sourceFoldSurvivesStorageAndTwoDifferentOrdersKeepTheirOwnLines() {
        var repository = mock(TypesettingResultRepository.class);
        var results = new TypesettingResultService(repository, null);
        Map<String, TypesettingResult> stored = new HashMap<>();
        when(repository.add(any())).thenAnswer(call -> {
            var value = BasePO.fromDO(call.<TypesettingResult>getArgument(0), TypesettingResultPo.class).toDO();
            stored.put(value.getId(), value);
            return value;
        });
        when(repository.findByIds(any())).thenReturn(stored);

        var upper = board("upper", REMAINDER_BOARD, "910");
        var lower = board("lower", REMAINDER_BOARD, "1300");
        for (var source : List.of(upper, lower)) {
            source.setManufacturerMetaId("factory");
            source.setOrderId("order-" + source.getId());
            source.setStatus(TypesettingResultStatus.PENDING_GANGING.getCode());
            NormalizedBackSlot.plan(List.of(source, board("full", FULL_BOARD, "1800")));
            results.add(source);
        }
        var sources = results.findGangingSourceInfos("factory", List.of("lower", "upper"));
        assertThat(sources).extracting(TypesettingResultInfo::getBackFold).containsExactly(BackFold.TWO, BackFold.TWO);
        var sections = List.of(section("upper", "0", "905"), section("lower", "910.25", "1250"));

        var machining = NormalizedBackSlot.ganged(new GlobalMachining(), sections, sources);
        assertLines(machining, "455", "1560.25");
    }

    @Test
    void noSlotItemForUnfoldedOrLegacyShortBoards() {
        var first = board("a", REMAINDER_BOARD, "1200");
        first.setTemplateCode("1/1");
        var second = board("b", REMAINDER_BOARD, "600");
        second.setTemplateCode("2/2");
        var sections = List.of(section("a", "0", "1100"), section("b", "1200", "500"));
        var machining = NormalizedBackSlot.ganged(new GlobalMachining(), sections, List.of(first, second));
        assertThat(machining.getItems()).isEmpty();
    }

    @Test
    void missingMaterialThicknessDoesNotProduceOverlappingLines() {
        var full = board("full", FULL_BOARD, "2400");
        NormalizedBackSlot.plan(List.of(full, board("short", REMAINDER_BOARD, "720")));
        assertThatThrownBy(() -> NormalizedBackSlot.full(new GlobalMachining(), full))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("depth");
    }

    private static TypesettingResultInfo board(String id, String type, String height) {
        var board = new TypesettingResultInfo();
        board.setId(id);
        board.setBoardType(type);
        board.setElement(new TypesettingElement());
        board.getElement().setWidth(new BigDecimal("1000"));
        board.getElement().setHeight(new BigDecimal(height));
        return board;
    }

    private static MaterialConfig material(String depth) {
        return JSON.parseObject("""
                {"materialSnapshot":{"depth":%s}}
                """.formatted(depth), MaterialConfig.class);
    }

    private static GangedFormeSection section(String id, String top, String height) {
        return new GangedFormeSection(id, "group-" + id, new BigDecimal(top), new BigDecimal(height), "order", 1, "1/1");
    }

    private static void assertLines(GlobalMachining machining, String... expectedYs) {
        var slot = machining.getItems().getLast();
        assertThat(slot.getMachiningType()).isEqualTo("SLOT");
        assertThat(slot.getKnife()).isEqualTo("SP11");
        assertThat(slot.getParams()).hasSize(1);
        var param = slot.getParams().getFirst();
        assertThat(param.getType()).isEqualTo("LINES");
        List<Line> lines = param.getLines();
        assertThat(lines).hasSize(expectedYs.length);
        for (int i = 0; i < lines.size(); i++) {
            var line = lines.get(i);
            assertThat(line.getStart().getX()).isZero();
            assertThat(line.getEnd().getX()).isEqualByComparingTo("1000");
            assertThat(line.getStart().getY()).isEqualByComparingTo(expectedYs[i]);
            assertThat(line.getEnd().getY()).isEqualByComparingTo(expectedYs[i]);
        }
    }
}
