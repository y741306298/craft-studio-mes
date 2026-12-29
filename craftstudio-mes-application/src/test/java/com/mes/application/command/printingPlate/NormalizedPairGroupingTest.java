package com.mes.application.command.printingPlate;

import com.mes.application.dto.req.printingPlate.PrintingPlateGroupRequest;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultElement;
import com.mes.domain.manufacturer.device.enums.DeviceType;
import com.mes.domain.manufacturer.enums.CfgStatus;
import com.mes.domain.manufacturer.manufacturerMeta.entity.ManufacturerDeviceCfg;
import com.mes.domain.manufacturer.manufacturerMeta.repository.ManufacturerDeviceCfgRepository;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.repository.PrintingPlateRepository;
import com.mes.domain.manufacturer.printingPlate.vo.PrintSource;
import com.mes.domain.manufacturer.printingPlate.vo.PrintCompletion;
import com.mes.domain.manufacturer.printingPlate.vo.PrintingPlateElement;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskStatus;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingPrintTaskRepository;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.repository.TypesettingResultRepository;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NormalizedPairGroupingTest {
    private final PrintingPlateRepository plates = mock(PrintingPlateRepository.class);
    private final TypesettingResultRepository results = mock(TypesettingResultRepository.class);
    private final ProductionPieceService pieces = mock(ProductionPieceService.class);
    private final ManufacturerDeviceCfgRepository devices = mock(ManufacturerDeviceCfgRepository.class);
    private final TypesettingPrintTaskRepository tasks = mock(TypesettingPrintTaskRepository.class);
    private final PrintTaskFactory factory = new PrintTaskFactory(devices, pieces);
    private final AppPrintingPlateService service = new AppPrintingPlateService(plates, pieces, results, factory, tasks);
    private final ManufacturerDeviceCfg first = device("P1", DeviceType.PRINT);
    private final ManufacturerDeviceCfg other = device("P2", DeviceType.PRINT);

    @Test
    void gangedAndFullPairsWaitForBothCallbacksAndStayAdjacentWhenMirrorFinishesLast() {
        var full = full("a");
        full.setElement(new TypesettingResultElement());
        full.getElement().setNestedMirrorSvg("back.svg");
        var joined = full("joined");
        joined.setManufacturerMetaId("factory");
        joined.setElement(full.getElement());
        joined.setGangedSections(List.of(section("s1"), section("s2")));
        when(results.findById("joined")).thenReturn(joined);
        when(results.findNormalizedFullBoardsForOrders(eq("factory"), any())).thenReturn(List.of(full("b"), full));
        var ids = List.of("a", "a-Mirror", "b", "joined", "joined-Mirror");
        var pairs = List.of("a", "a-Mirror", "joined", "joined-Mirror");
        when(results.allCompleted("factory", pairs)).thenReturn(false, true);
        var callback = fullCallback("joined");
        callback.setElement(new TypesettingElement());
        callback.getElement().setNestedMirrorSvg("back.svg");
        callback.setGangedSections(joined.getGangedSections());
        service.groupAfterNormalizedForme(callback);
        verifyNoInteractions(plates, devices, pieces, tasks);

        when(plates.findForGangedGroup("factory", ids)).thenReturn(ids.reversed().stream().map(this::plate).toList());
        when(plates.reserveGangedGroup(eq("factory"), any(), eq("P1"), any())).thenReturn(true);
        when(devices.findForPrintDispatch("factory")).thenReturn(List.of(first));
        source("a", "part-a");
        source("b", "part-b");
        source("joined", "part-j");
        source("joined-Mirror", "part-j");
        source("a-Mirror", "part-a");
        service.groupAfterNormalizedForme(fullCallback("joined-Mirror"));
        verify(plates).openGangedGroupForPrinting(eq("factory"), argThat(group -> group.plateIds().equals(ids)));
        verify(pieces, times(3)).preparePlateForPrinting(eq("factory"), anyString(), any());
        verify(pieces, never()).preparePlateForPrinting(any(), endsWith("-Mirror"), any());
    }

    @Test
    void directRemainderCanTriggerGroupingAndIsFoundWhenFullBoardFinishesLast() {
        var direct = fullCallback("direct");
        direct.setBoardType(TypesettingResult.REMAINDER_BOARD);
        when(results.findNormalizedFullBoardsForOrders("factory", Set.of("order"))).thenReturn(List.of(full("a")));
        when(results.findCompletedGangingForOrder("factory", "order")).thenReturn(List.of(full("direct")));
        service.groupAfterNormalizedForme(direct);
        service.groupAfterNormalizedForme(fullCallback("a"));
        verify(plates, times(2)).findForGangedGroup("factory", List.of("a", "direct"));
    }

    @Test
    void completedSheetHasPrintAndCutTasksBeforeTailArrives() {
        var sheet = fullCallback("reprint-sheet");
        var ids = List.of("reprint-sheet", "reprint-tail");
        sheet.setQuantityGroupPlateIds(ids);
        var plate = plate("reprint-sheet");
        plate.setLeaveQuantity(200);
        when(plates.findForGangedGroup("factory", List.of("reprint-sheet"))).thenReturn(List.of(plate));
        when(plates.findPrintSources("factory", Set.of("reprint-sheet"))).thenReturn(List.of(new PrintSource(
                "reprint-sheet", "batch", java.util.Collections.nCopies(6, cell("TYPESETTING", "reprint-tail")), null)));
        source("reprint-tail", "part");
        service.groupAfterNormalizedForme(sheet);
        verify(tasks).insertGroupTasksIfAbsent(argThat(group -> group.size() == 2
                && group.stream().allMatch(task -> "待分组".equals(task.getStatus())
                        && "reprint-sheet".equals(task.getTypesettingCode()))
                && group.getFirst().getData().getJsons().equals(List.of("reprint-sheet.json"))
                && group.getLast().getData().getPlts().size() == 2));
        verifyNoInteractions(devices);
        verify(pieces, never()).preparePlateForPrinting(any(), any(), any());
    }

    @Test
    void roundedSheetConsumesOnlyRequestedCopiesOnDispatchAndCompletion() {
        var ids = List.of("sheet");
        var sheet = fullCallback("sheet");
        sheet.setQuantityGroupPlateIds(ids);
        when(results.allCompleted("factory", ids)).thenReturn(true);
        var fullPlate = plate("sheet");
        fullPlate.setLeaveQuantity(301);
        when(plates.findForGangedGroup("factory", ids)).thenReturn(List.of(fullPlate));
        when(plates.reserveGangedGroup(eq("factory"), any(), eq("P1"), any())).thenReturn(true);
        when(devices.findForPrintDispatch("factory")).thenReturn(List.of(first));
        when(plates.findPrintSources("factory", Set.of("sheet"))).thenReturn(List.of(new PrintSource(
                "sheet", "batch", java.util.Collections.nCopies(4, cell("TYPESETTING", "source")), null, 1201)));
        source("source", "part");
        service.groupAfterNormalizedForme(sheet);
        verify(pieces).preparePlateForPrinting("factory", "sheet", Map.of("part", 1201));
        var completion = new PrintCompletion("sheet", "factory", "batch", 301, "done");
        when(plates.beginCompletion("factory", "sheet")).thenReturn(completion);
        when(plates.completePrinting(completion)).thenReturn(true);
        service.completeById("factory", "sheet", "factory");
        verify(pieces).completePrinting("factory", "done", Map.of("part", 1201));
    }

    @Test
    void quantityGroupWaitsForBothPlatesAndCountsEveryChildForEachCopy() {
        var ids = List.of("sheet", "source");
        var direct = fullCallback("source");
        direct.setBoardType(TypesettingResult.REMAINDER_BOARD);
        direct.setQuantityGroupPlateIds(ids);
        var sheet = fullCallback("sheet");
        sheet.setQuantityGroupPlateIds(ids);
        when(results.allCompleted("factory", ids)).thenReturn(false, true);
        when(plates.findForGangedGroup("factory", List.of("source"))).thenReturn(List.of(plate("source")));
        source("source", "part");
        service.groupAfterNormalizedForme(direct);
        verify(tasks).insertGroupTasksIfAbsent(argThat(group -> group.size() == 2 && group.stream()
                .allMatch(task -> "待分组".equals(task.getStatus()) && task.getDeviceCode().isEmpty()
                        && "source".equals(task.getTypesettingCode()))));
        verifyNoInteractions(devices);
        verify(plates, never()).reserveGangedGroup(any(), any(), any(), any());

        var fullPlate = plate("sheet");
        fullPlate.setLeaveQuantity(200);
        when(plates.findForGangedGroup("factory", ids)).thenReturn(List.of(plate("source"), fullPlate));
        when(plates.reserveGangedGroup(eq("factory"), any(), eq("P1"), any())).thenReturn(true);
        when(devices.findForPrintDispatch("factory")).thenReturn(List.of(first));
        when(plates.findPrintSources("factory", Set.of("sheet"))).thenReturn(List.of(new PrintSource(
                "sheet", "batch", java.util.Collections.nCopies(6, cell("TYPESETTING", "source")), null)));
        source("source", "part");
        when(results.findNormalizedFullBoardsForOrders("factory", Set.of("order"))).thenReturn(List.of(full("waiting")));
        service.groupAfterNormalizedForme(sheet);
        verify(plates).findForGangedGroup("factory", List.of("waiting"));
        verify(plates).openGangedGroupForPrinting(eq("factory"), argThat(group -> group.plateIds().equals(ids)));
        verify(pieces).preparePlateForPrinting("factory", "sheet", Map.of("part", 1200));
        verify(pieces).preparePlateForPrinting("factory", "source", Map.of("part", 1));
        verify(tasks).insertGroupTasksIfAbsent(argThat(group -> group.size() == 4));
    }

    @Test
    void quantityReprintDispatchesAndCompletesWithoutConsumingOriginalPieces() {
        String id = "reprint-copy";
        var ids = List.of(id);
        var copy = fullCallback(id);
        copy.setQuantityGroupPlateIds(ids);
        when(results.allCompleted("factory", ids)).thenReturn(true);
        when(plates.findForGangedGroup("factory", ids)).thenReturn(List.of(plate(id)));
        when(plates.reserveGangedGroup(eq("factory"), any(), eq("P1"), any())).thenReturn(true);
        when(devices.findForPrintDispatch("factory")).thenReturn(List.of(first));
        source(id, "part");
        service.groupAfterNormalizedForme(copy);
        verify(plates).openGangedGroupForPrinting(eq("factory"), argThat(group -> group.plateIds().equals(ids)));
        var completion = new PrintCompletion(id, "factory", "batch", 1, "done");
        when(plates.beginCompletion("factory", id)).thenReturn(completion);
        when(plates.completePrinting(completion)).thenReturn(true);
        service.completeById("factory", id, "factory");
        verify(pieces, never()).preparePlateForPrinting(any(), any(), any());
        verify(pieces, never()).completePrinting(any(), any(), any());
    }

    @Test
    void quantityGroupNeverDispatchesAPartialMirroredSet() {
        var ids = List.of("sheet", "sheet-Mirror", "source", "source-Mirror");
        var callback = fullCallback("source-Mirror");
        callback.setQuantityGroupPlateIds(ids);
        when(results.allCompleted("factory", ids)).thenReturn(false, true);
        service.groupAfterNormalizedForme(callback);
        verifyNoInteractions(pieces, devices, tasks);
        when(plates.findForGangedGroup("factory", ids)).thenReturn(List.of(plate("sheet"), plate("sheet-Mirror")));
        service.groupAfterNormalizedForme(callback);
        verify(plates).findForGangedGroup("factory", ids);
        verifyNoInteractions(pieces, devices, tasks);
    }

    @Test
    void manualGroupingRejectsHalfPairsAndMovesMirrorImmediatelyAfterFront() {
        var a = full("a");
        a.setElement(new TypesettingResultElement());
        a.getElement().setNestedMirrorSvg("back.svg");
        var b = full("a-Mirror");
        a.setLayoutMode(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode());
        b.setLayoutMode(a.getLayoutMode());
        when(results.findForPlateList(eq("factory"), any())).thenReturn(Map.of("a", a, "a-Mirror", b));
        for (String id : List.of("a", "a-Mirror")) {
            assertThrows(IllegalArgumentException.class, () ->
                    service.group(new PrintingPlateGroupRequest("factory", List.of(id)), "factory"));
        }
        verifyNoInteractions(plates);
        when(results.allCompleted("factory", List.of("a", "a-Mirror"))).thenReturn(true);
        when(plates.assignGroup(eq("factory"), any())).thenReturn(true);
        var group = service.group(new PrintingPlateGroupRequest("factory", List.of("a", "c", "a-Mirror")), "factory");
        assertEquals(List.of("a", "a-Mirror", "c"), group.plateIds());
    }

    private void source(String id, String piece) {
        when(plates.findPrintSources("factory", Set.of(id))).thenReturn(List.of(
                new PrintSource(id, "batch", List.of(cell("PRODUCTION_PIECE", piece)), null)));
    }

    private TypesettingSourceCell cell(String type, String id) {
        var cell = new TypesettingSourceCell();
        cell.setSourceType(type);
        cell.setSourceId(id);
        cell.setQuantity(1);
        return cell;
    }

    private ManufacturerDeviceCfg device(String code, DeviceType type) {
        var cfg = new ManufacturerDeviceCfg();
        cfg.setManufacturerMetaId("factory");
        cfg.setDeviceInfoId("id-" + code);
        cfg.setDeviceCode(code);
        cfg.setDeviceName("name-" + code);
        cfg.setDeviceType(type);
        return cfg;
    }

    private TypesettingResultInfo fullCallback(String id) {
        var result = new TypesettingResultInfo();
        result.setId(id);
        result.setOrderId("order");
        result.setBoardType(TypesettingResult.FULL_BOARD);
        result.setManufacturerMetaId("factory");
        return result;
    }

    private TypesettingResult full(String id) {
        var result = new TypesettingResult();
        result.setId(id);
        result.setOrderId("order");
        result.setStatus(TypesettingResultStatus.COMPLETED);
        return result;
    }

    private GangedFormeSection section(String id) {
        return new GangedFormeSection(id, "group-" + id, BigDecimal.ZERO, BigDecimal.TEN, "order-" + id, 1, "1/1");
    }

    private PrintingPlate plate(String id) {
        var plate = new PrintingPlate();
        plate.setId(id);
        plate.setTypesettingId("batch");
        plate.setLeaveQuantity(1);
        plate.setStatus(PrintingPlateStatus.PENDING_GROUPING);
        var files = new PrintingPlateElement();
        files.setJson(id + ".json");
        files.setFormeSvg(id + ".svg");
        files.setPlt(new TypesettingElement.PltObjectName(id + ".plt", id + "-reverse.plt"));
        plate.setElement(files);
        return plate;
    }
}
