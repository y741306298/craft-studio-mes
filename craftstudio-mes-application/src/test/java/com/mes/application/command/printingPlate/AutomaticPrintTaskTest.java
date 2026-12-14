package com.mes.application.command.printingPlate;

import com.mes.domain.manufacturer.device.enums.DeviceType;
import com.mes.domain.manufacturer.enums.CfgStatus;
import com.mes.domain.manufacturer.manufacturerMeta.entity.ManufacturerDeviceCfg;
import com.mes.domain.manufacturer.manufacturerMeta.repository.ManufacturerDeviceCfgRepository;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.repository.PrintingPlateRepository;
import com.mes.domain.manufacturer.printingPlate.vo.PrintSource;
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

class AutomaticPrintTaskTest {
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
    void sameBatchHasOnePairPerPlateOnlyAfterAllFullBoardsComplete() {
        TypesettingResultInfo callback = fullCallback("a");
        var a = full("a");
        var b = full("b");
        b.setStatus(TypesettingResultStatus.PENDING_FORME);
        when(results.findNormalizedFullBoardsForOrders("factory", Set.of("order"))).thenReturn(List.of(b, a));
        service.groupAfterNormalizedForme(callback);
        verifyNoInteractions(plates, devices, pieces, tasks);

        b.setStatus(TypesettingResultStatus.COMPLETED);
        var firstPlate = plate("a");
        var secondPlate = plate("b");
        when(plates.findForGangedGroup("factory", List.of("a", "b"))).thenReturn(List.of(secondPlate, firstPlate));
        when(plates.reserveGangedGroup(eq("factory"), any(), eq("P1"), eq("name-P1"))).thenReturn(true);
        when(devices.findForPrintDispatch("factory")).thenReturn(List.of(first, other));
        source("a", "part-a");
        source("b", "part-b");
        service.groupAfterNormalizedForme(callback);

        ArgumentCaptor<List<TypesettingPrintTask>> captured = ArgumentCaptor.captor();
        var order = inOrder(plates, pieces, tasks);
        order.verify(pieces).preparePlateForPrinting("factory", "a", Map.of("part-a", 1));
        order.verify(pieces).preparePlateForPrinting("factory", "b", Map.of("part-b", 1));
        order.verify(tasks).insertGroupTasksIfAbsent(captured.capture());
        order.verify(plates).openGangedGroupForPrinting(eq("factory"), argThat(g -> g.plateIds().equals(List.of("a", "b"))));
        var saved = captured.getValue();
        assertEquals(List.of("a", "a", "b", "b"), saved.stream().map(TypesettingPrintTask::getTypesettingCode).toList());
        assertEquals(List.of("batch", "batch_plt", "batch", "batch_plt"),
                saved.stream().map(TypesettingPrintTask::getTypesettingInfoId).toList());
        for (var task : saved) {
            assertEquals(task.getTypesettingCode(), task.getData().getId());
            assertEquals("factory", task.getManufacturerMetaId());
            assertEquals(List.of("P1"), task.getDeviceCode());
            assertEquals(List.of("id-P1"), task.getData().getDeviceInfoIds());
            assertEquals(TypesettingPrintTaskStatus.PENDING.getCode(), task.getStatus());
        }

        firstPlate.setStatus(PrintingPlateStatus.PRINTING);
        secondPlate.setStatus(PrintingPlateStatus.PRINTING);
        service.groupAfterNormalizedForme(callback);
        verify(tasks, times(1)).insertGroupTasksIfAbsent(any());
    }

    @Test
    void waitingFullPlateIsDispatchedWithTheGangedPlateOnly() {
        var completed = fullCallback("full");
        when(results.existsPendingGanging("factory", "order")).thenReturn(true);
        service.groupAfterNormalizedForme(completed);
        verifyNoInteractions(plates, devices, pieces, tasks);

        var joined = fullCallback("joined");
        joined.setGangedSections(List.of(new GangedFormeSection("remainder", "section", BigDecimal.ZERO,
                BigDecimal.TEN, "order", 1, "1/1")));
        when(results.findNormalizedFullBoardsForOrders("factory", Set.of("order"))).thenReturn(List.of(full("full")));
        var waiting = plate("full");
        waiting.setStatus(PrintingPlateStatus.WAITING);
        var ids = List.of("full", "joined");
        when(plates.findForGangedGroup("factory", ids)).thenReturn(List.of(plate("joined"), waiting));
        when(devices.findForPrintDispatch("factory")).thenReturn(List.of(first));
        when(plates.reserveGangedGroup(eq("factory"), any(), eq("P1"), any())).thenReturn(true);
        source("full", "part-1");
        when(plates.findPrintSources("factory", Set.of("joined"))).thenReturn(List.of(
                new PrintSource("joined", "batch", List.of(cell("TYPESETTING", "remainder")), null)));
        source("remainder", "part-2");

        service.groupAfterNormalizedForme(joined);

        verify(plates).openGangedGroupForPrinting(eq("factory"), argThat(group -> group.plateIds().equals(ids)));
        verify(tasks).insertGroupTasksIfAbsent(argThat(saved -> saved.stream()
                .map(TypesettingPrintTask::getTypesettingCode).toList().equals(List.of("full", "full", "joined", "joined"))));
        verify(pieces).preparePlateForPrinting("factory", "full", Map.of("part-1", 1));
        verify(pieces).preparePlateForPrinting("factory", "joined", Map.of("part-2", 1));
    }

    @Test
    void gangedPlateIncludesNestedAssetsAndBroadcastsBothPltsToCutters(@TempDir Path folder) throws IOException {
        var callback = fullCallback("joined");
        callback.setGangedSections(List.of(section("s1"), section("s2")));
        var plate = plate("joined");
        plate.setMarks(Map.of("group", "label.png"));
        when(plates.findForGangedGroup("factory", List.of("joined"))).thenReturn(List.of(plate));
        when(plates.reserveGangedGroup(eq("factory"), any(), eq("P1"), any())).thenReturn(true);
        when(devices.findForPrintDispatch("factory")).thenReturn(List.of(first, other,
                device("C1", DeviceType.CUTTING), device("C2", DeviceType.CUTTING)));
        when(plates.findPrintSources("factory", Set.of("joined"))).thenReturn(List.of(
                new PrintSource("joined", "batch", List.of(cell("TYPESETTING", "s1"), cell("TYPESETTING", "s2")), null)));
        when(plates.findPrintSources("factory", Set.of("s1", "s2"))).thenReturn(List.of(
                new PrintSource("s1", "a", List.of(cell("PRODUCTION_PIECE", "part")), Map.of("a", "source.png")),
                new PrintSource("s2", "b", List.of(cell("PRODUCTION_PIECE", "part")), null)));
        var piece = new ProductionPiece();
        piece.setManufacturerId("factory");
        piece.setId("part");
        piece.setRouteImg("piece.png");
        piece.setMarks(Map.of("part", "part.png"));
        when(pieces.findByProductionPieceIds(Set.of("part"))).thenReturn(List.of(piece));
        Path svg = Files.writeString(folder.resolve("joined.svg"), "<svg><image href='plate.png'/></svg>");
        plate.getElement().setFormeSvg(svg.toString());

        service.groupAfterNormalizedForme(callback);

        verify(pieces).preparePlateForPrinting("factory", "joined", Map.of("part", 2));
        ArgumentCaptor<List<TypesettingPrintTask>> captured = ArgumentCaptor.captor();
        verify(tasks).insertGroupTasksIfAbsent(captured.capture());
        var main = captured.getValue().getFirst();
        assertEquals(List.of("P1"), main.getDeviceCode());
        assertEquals(List.of("joined.json"), main.getData().getJsons());
        assertEquals(List.of("piece.png", "plate.png"), main.getData().getImamges());
        assertEquals(Set.of("label.png", "source.png", "part.png"), Set.copyOf(main.getData().getMarks()));
        assertTrue(main.getData().getPlts().isEmpty());
        var cutting = captured.getValue().getLast();
        assertEquals(List.of("C1", "C2"), cutting.getDeviceCode());
        assertEquals(List.of("joined.plt", "joined-reverse.plt"), cutting.getData().getPlts());
        assertTrue(cutting.getData().getJsons().isEmpty());
        assertTrue(cutting.getData().getImamges().isEmpty());
    }

    @Test
    void noDeviceOrFailedTaskWriteCannotOpenTheGroup() {
        var callback = fullCallback("single");
        callback.setSingleBoard(true);
        var plate = plate("single");
        when(plates.findForGangedGroup("factory", List.of("single"))).thenReturn(List.of(plate));
        assertThrows(IllegalStateException.class, () -> service.groupAfterNormalizedForme(callback));
        other.setStatus(CfgStatus.INVALID);
        when(devices.findForPrintDispatch("factory")).thenReturn(List.of(other, first));
        assertThrows(IllegalStateException.class, () -> service.groupAfterNormalizedForme(callback));
        verify(plates, never()).reserveGangedGroup(any(), any(), any(), any());
        verifyNoInteractions(tasks, pieces);

        when(devices.findForPrintDispatch("factory")).thenReturn(List.of(first));
        when(plates.reserveGangedGroup(eq("factory"), any(), eq("P1"), any())).thenReturn(true);
        source("single", "part");
        doThrow(new IllegalStateException("write failed")).when(tasks).insertGroupTasksIfAbsent(any());
        assertThrows(IllegalStateException.class, () -> service.groupAfterNormalizedForme(callback));
        verify(tasks).insertGroupTasksIfAbsent(any());
        verify(plates, never()).openGangedGroupForPrinting(any(), any());
    }

    @Test
    void retryAndManualPrintRespectPreviouslySelectedDevice() {
        when(devices.findForPrintDispatch("factory")).thenReturn(List.of(first, other));
        assertEquals(other, factory.forGroup("factory", "P2").device());
        var files = new PrintTaskFactory.PlateFiles("plate", "batch", "plate.json", null, List.of(), List.of());
        var print = factory.build(factory.forDevice("factory", other, false), files, Set.of(), false);
        assertEquals(1, print.size());
        assertEquals(List.of("P2"), print.getFirst().getDeviceCode());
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
