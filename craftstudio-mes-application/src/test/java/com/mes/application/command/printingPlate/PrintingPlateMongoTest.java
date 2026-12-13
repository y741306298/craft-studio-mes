package com.mes.application.command.printingPlate;

import com.mes.application.dto.req.printingPlate.PrintingPlateGroupRequest;
import com.mes.application.dto.req.printingPlate.PrintingPlateListRequest;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.infra.dal.manufacurer.ProductionPiece.ProductionPieceRepositoryImp;
import com.mes.infra.dal.manufacurer.ProductionPiece.po.ProductionPiecePo;
import com.mes.infra.dal.manufacurer.printingPlate.PrintingPlateRepositoryImp;
import com.mes.infra.dal.manufacurer.typesettingResult.TypesettingResultRepositoryImp;
import com.mes.infra.db.mongodb.MongoIndexConfig;
import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.event.CommandListener;
import com.mongodb.event.CommandStartedEvent;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 设置 MES_TEST_MONGO_PORT 后使用本机独立 MongoDB，在随机临时库中执行。 */
@EnabledIfEnvironmentVariable(named = "MES_TEST_MONGO_PORT", matches = "[0-9]+")
class PrintingPlateMongoTest {
    private final List<String> commands = new CopyOnWriteArrayList<>();
    private final PrintingPlateRepositoryImp plates = spy(new PrintingPlateRepositoryImp());
    private final TypesettingResultRepositoryImp results = new TypesettingResultRepositoryImp();
    private final ProductionPieceRepositoryImp pieces = spy(new ProductionPieceRepositoryImp());
    private MongoClient client;
    private MongoTemplate mongo;
    private AppPrintingPlateService service;

    @BeforeEach
    void setUp() {
        String uri = "mongodb://127.0.0.1:" + System.getenv("MES_TEST_MONGO_PORT") + "/?retryWrites=false";
        client = MongoClients.create(MongoClientSettings.builder().applyConnectionString(new ConnectionString(uri))
                .addCommandListener(new CommandListener() {
                    @Override
                    public void commandStarted(CommandStartedEvent event) {
                        commands.add(event.getCommandName());
                    }
                }).build());
        mongo = new MongoTemplate(client, "plate_test_" + new ObjectId().toHexString());
        MongoIndexConfig indexes = new MongoIndexConfig();
        for (Object bean : List.of(plates, results, pieces, indexes)) {
            ReflectionTestUtils.setField(bean, "mongoTemplate", mongo);
        }
        indexes.ensureIndexes();
        ProductionPieceService pieceService = new ProductionPieceService();
        ReflectionTestUtils.setField(pieceService, "productionPieceRepository", pieces);
        service = new AppPrintingPlateService(plates, pieceService, results);
    }

    @AfterEach
    void tearDown() {
        mongo.getDb().drop();
        client.close();
    }

    @Test
    void orderedGroupUsesOneBulkWriteAndPaginationDoesNotReadEachPlate() {
        Date created = new Date(1735689600000L);
        List<PrintingPlate> members = IntStream.range(0, 30).mapToObj(i -> {
            PrintingPlate plate = plate(new ObjectId().toHexString(), PrintingPlateStatus.PENDING_GROUPING);
            plate.setCreateTime(created);
            plate.setOrderId(i % 2 == 0 ? "order" : "another");
            return plate;
        }).toList();
        plates.batchAdd(members);
        List<String> ids = members.reversed().stream().map(PrintingPlate::getId).toList();
        commands.clear();
        var group = service.group(new PrintingPlateGroupRequest("factory", ids), "factory");
        assertEquals(List.of("aggregate", "update", "update"), commands);
        assertThrows(IllegalArgumentException.class, () -> service.group(new PrintingPlateGroupRequest("factory", ids), null));
        commands.clear();
        var page = service.list(new PrintingPlateListRequest("factory", "pending", created, created,
                group.groupId(), "order", 2, 5), null);
        assertEquals(List.of("aggregate", "find"), commands);
        assertEquals(15, page.total());
        assertEquals(List.of(12, 14, 16, 18, 20), page.items().stream().map(PrintingPlate::getGroupOrder).toList());
        page.items().forEach(plate -> assertEquals(ids.get(plate.getGroupOrder() - 1), plate.getId()));
        commands.clear();
        assertEquals(30, service.list(new PrintingPlateListRequest("factory", null, null, null,
                group.groupId(), null, 1, 100), null).items().size());
        assertEquals(List.of("aggregate", "find"), commands);
    }

    @Test
    void deletedOrForeignPlateCannotBeGroupedOrStartedAndDispatchKeepsGroup() {
        PrintingPlate deleted = plates.add(plate("deleted", PrintingPlateStatus.PRINTING));
        plates.delete(deleted);
        plates.add(plate("ok", PrintingPlateStatus.GENERATED));
        assertThrows(IllegalArgumentException.class, () -> service.group(
                new PrintingPlateGroupRequest("factory", List.of("ok", "deleted")), null));
        assertNull(plates.findById("ok").getGroupId());
        assertThrows(IllegalArgumentException.class, () -> service.startById("factory", "deleted", null));
        var group = service.group(new PrintingPlateGroupRequest("factory", List.of("ok")), null);
        result("ok", List.of());
        var layouts = new TypesettingResultService(results, plates);
        var info = layouts.findInfoById("ok");
        info.setStatus("printing");
        layouts.update(info, false);
        assertEquals(group.groupId(), plates.findById("ok").getGroupId());
        assertEquals(1, plates.findById("ok").getGroupOrder());
        assertThrows(IllegalArgumentException.class, () -> service.startById("other", "ok", null));
        assertThrows(IllegalArgumentException.class, () -> service.completeById("factory", "ok", null));
        service.startById("factory", "ok", null);
        assertThrows(IllegalArgumentException.class, () -> service.startById("factory", "ok", null));
        assertThrows(IllegalArgumentException.class, () -> service.completeById("other", "ok", null));
    }

    @Test
    void gangingWaitsForTheLastFullBoardAndRetriesWithoutTransferringPiecesTwice() {
        var layoutService = new TypesettingResultService(results, plates);
        plates.add(plate("full-a", PrintingPlateStatus.WAITING));
        plates.add(plate("assembly", PrintingPlateStatus.PENDING_GROUPING));
        plates.add(plate("unrelated", PrintingPlateStatus.PENDING_GROUPING));
        fullBoard("full-a", "order-a", "piece-a", TypesettingResultStatus.COMPLETED);
        fullBoard("full-b", "order-b", "piece-b", TypesettingResultStatus.PENDING_FORME);
        fullBoard("unrelated", "other", "other-piece", TypesettingResultStatus.COMPLETED);
        result("remainder-a", List.of(cell("PRODUCTION_PIECE", "piece-a", 1)));
        result("remainder-b", List.of(cell("PRODUCTION_PIECE", "piece-b", 1)));
        result("assembly", List.of(cell("TYPESETTING", "remainder-a", 1), cell("TYPESETTING", "remainder-b", 1)));
        var assembled = results.findById("assembly");
        assembled.setGangedSections(List.of(gangedSection("remainder-a", "order-a"), gangedSection("remainder-b", "order-b")));
        results.update(assembled);
        pieces.add(pieceInTypesetting("piece-a", 4));
        pieces.add(pieceInTypesetting("piece-b", 4));

        service.groupAfterNormalizedForme(layoutService.findResultInfoById("assembly"));
        assertNull(plates.findById("assembly").getGroupId());
        assertEquals(PrintingPlateStatus.WAITING, plates.findById("full-a").getStatus());

        plates.add(plate("full-b", PrintingPlateStatus.PENDING_GROUPING));
        var fullB = results.findById("full-b");
        fullB.setStatus(TypesettingResultStatus.COMPLETED);
        results.update(fullB);
        doAnswer(call -> {
            assertEquals(Boolean.TRUE, call.callRealMethod());
            return false;
        }).doCallRealMethod().when(pieces).preparePlateQuantitiesForPrinting(eq("factory"), eq("assembly"), anyMap());

        var lateCallback = layoutService.findResultInfoById("full-b");
        assertThrows(IllegalStateException.class, () -> service.groupAfterNormalizedForme(lateCallback));
        assertEquals(PrintingPlateStatus.PENDING_GROUPING, plates.findById("assembly").getStatus());
        String reservedGroup = plates.findById("assembly").getGroupId();
        assertNotNull(UUID.fromString(reservedGroup));

        service.groupAfterNormalizedForme(lateCallback);
        service.groupAfterNormalizedForme(layoutService.findResultInfoById("assembly"));
        List<String> orderedIds = List.of("full-a", "full-b", "assembly");
        for (int i = 0; i < orderedIds.size(); i++) {
            var member = plates.findById(orderedIds.get(i));
            assertEquals(reservedGroup, member.getGroupId());
            assertEquals(i + 1, member.getGroupOrder());
            assertEquals(PrintingPlateStatus.PRINTING, member.getStatus());
        }
        assertNull(plates.findById("unrelated").getGroupId());
        for (String id : List.of("piece-a", "piece-b")) {
            var piece = pieces.findById(id);
            assertEquals(4, piece.getProcedureFlow().getNode(0).getPieceQuantity());
            assertEquals(0, piece.getProcedureFlow().getNode(2).getPieceQuantity());
            assertEquals(2, piece.getPrintPreparationIds().size());
        }

        service.startById("factory", "assembly", null);
        service.completeById("factory", "assembly", null);
        assertEquals(PrintingPlateStatus.COMPLETED, plates.findById("assembly").getStatus());
        for (String id : List.of("piece-a", "piece-b")) {
            var piece = pieces.findById(id);
            assertEquals(2, piece.getProcedureFlow().getNode(0).getPieceQuantity());
            assertEquals(2, piece.getProcedureFlow().getNode(1).getPieceQuantity());
        }
    }

    @Test
    void fullSingleBoardAndOrderWithoutRemainderAutomaticallyEnterPrinting() {
        var layoutService = new TypesettingResultService(results, plates);
        fullBoard("single", "single-order", "single-piece", TypesettingResultStatus.COMPLETED);
        var single = results.findById("single");
        single.setSingleBoard(true);
        single.setTypesettingCells(List.of());
        results.update(single);
        plates.add(plate("single", PrintingPlateStatus.PENDING_GROUPING));

        fullBoard("first", "multi-order", "first-piece", TypesettingResultStatus.COMPLETED);
        fullBoard("last", "multi-order", "last-piece", TypesettingResultStatus.PENDING_FORME);
        var first = results.findById("first");
        first.setTypesettingCells(List.of());
        results.update(first);
        plates.add(plate("first", PrintingPlateStatus.PENDING_GROUPING));

        service.groupAfterNormalizedForme(layoutService.findResultInfoById("single"));
        assertNotNull(plates.findById("single").getGroupId());
        assertEquals(1, plates.findById("single").getGroupOrder());
        assertEquals(PrintingPlateStatus.PRINTING, plates.findById("single").getStatus());
        service.groupAfterNormalizedForme(layoutService.findResultInfoById("first"));
        assertNull(plates.findById("first").getGroupId());

        var last = results.findById("last");
        last.setTypesettingCells(List.of());
        last.setStatus(TypesettingResultStatus.COMPLETED);
        results.update(last);
        plates.add(plate("last", PrintingPlateStatus.PENDING_GROUPING));
        service.groupAfterNormalizedForme(layoutService.findResultInfoById("last"));

        var firstPlate = plates.findById("first");
        var lastPlate = plates.findById("last");
        assertNotNull(firstPlate.getGroupId());
        assertEquals(firstPlate.getGroupId(), lastPlate.getGroupId());
        assertNotEquals(firstPlate.getGroupId(), plates.findById("single").getGroupId());
        assertEquals(PrintingPlateStatus.PRINTING, firstPlate.getStatus());
        assertEquals(PrintingPlateStatus.PRINTING, lastPlate.getStatus());
    }

    private void fullBoard(String id, String orderId, String pieceId, TypesettingResultStatus status) {
        result(id, List.of(cell("PRODUCTION_PIECE", pieceId, 1)));
        TypesettingResult board = results.findById(id);
        board.setOrderId(orderId);
        board.setLayoutMode(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode());
        board.setBoardType(TypesettingResult.FULL_BOARD);
        board.setStatus(status);
        results.update(board);
    }

    private GangedFormeSection gangedSection(String id, String orderId) {
        return new GangedFormeSection(id, "group-" + id, BigDecimal.ZERO, BigDecimal.valueOf(800), orderId, 7, "1/1");
    }

    private ProductionPiece pieceInTypesetting(String id, int quantity) {
        ProductionPiece piece = piece(id, quantity);
        var printing = piece.getProcedureFlow().getNode(0);
        printing.setNodeName("打印中");
        printing.setPieceQuantity(0);
        var typesetting = new ProcedureFlowNode();
        typesetting.setNodeId("NODE_TYPESETTING_IN_PROGRESS");
        typesetting.setNodeName("排版中");
        typesetting.setPieceQuantity(quantity);
        piece.getProcedureFlow().setNodes(List.of(printing, piece.getProcedureFlow().getNode(1), typesetting));
        return piece;
    }

    @Test
    void fullReportBatchesNestedLayoutsSkipsMirrorsAndRetriesAfterThePieceWrite() {
        plates.add(plate("root", PrintingPlateStatus.PRINTING));
        result("root", List.of(cell("TYPESETTING", "a", 2), cell("TYPESETTING", "a", 1),
                cell("TYPESETTING", "b", 1), cell("TYPESETTING", "mirror", 1)));
        result("a", List.of(cell("PRODUCTION_PIECE", "piece", 2)));
        result("b", List.of(cell("PRODUCTION_PIECE", "piece", 1)));
        result("mirror", List.of(cell("PRODUCTION_PIECE", "should-not-count", 1)));
        pieces.add(piece("piece", 14));
        service.startById(null, "root", "factory");
        doReturn(false).doCallRealMethod().when(plates).completePrinting(any());
        commands.clear();
        assertThrows(IllegalArgumentException.class, () -> service.completeById("factory", "root", null));
        assertEquals(3, commands.stream().filter("find"::equals).count());
        assertEquals(PrintingPlateStatus.PRINTING_IN_PROGRESS, plates.findById("root").getStatus());
        assertEquals(14, pieces.findById("piece").getProcedureFlow().getNode(1).getPieceQuantity());
        service.completeById("factory", "root", null);
        assertEquals(PrintingPlateStatus.COMPLETED, plates.findById("root").getStatus());
        assertEquals(0, plates.findById("root").getLeaveQuantity());
        assertEquals(TypesettingResultStatus.COMPLETED, results.findById("root").getStatus());
        assertThrows(IllegalArgumentException.class, () -> service.completeById("factory", "root", null));
        ProductionPiece piece = pieces.findById("piece");
        assertEquals(0, piece.getProcedureFlow().getNode(0).getPieceQuantity());
        assertEquals(14, piece.getProcedureFlow().getNode(1).getPieceQuantity());
        assertEquals(1, piece.getPrintCompletionIds().size());
        assertEquals(1, piece.getPackagingRevision());
    }

    @Test
    void retryAfterPartialBulkConflictOnlyAppliesOutstandingPieces() {
        plates.add(plate("plate", PrintingPlateStatus.PRINTING_IN_PROGRESS));
        result("plate", List.of(cell("PRODUCTION_PIECE", "first", 1), cell("PRODUCTION_PIECE", "second", 1)));
        pieces.add(piece("first", 5));
        pieces.add(piece("second", 5));
        doAnswer(invocation -> {
            mongo.updateFirst(Query.query(Criteria.where("_id").is("second")),
                    new Update().set("packagingRevision", 1L), ProductionPiecePo.class);
            return invocation.callRealMethod();
        }).doCallRealMethod().when(pieces).transferPrintedPieces(eq("factory"), anyString(), anyList());
        assertThrows(IllegalArgumentException.class, () -> service.completeById("factory", "plate", null));
        assertEquals(2, pieces.findById("first").getProcedureFlow().getNode(1).getPieceQuantity());
        assertEquals(0, pieces.findById("second").getProcedureFlow().getNode(1).getPieceQuantity());
        assertEquals(2, plates.findById("plate").getLeaveQuantity());
        service.completeById("factory", "plate", null);
        for (String id : List.of("first", "second")) {
            assertEquals(2, pieces.findById(id).getProcedureFlow().getNode(1).getPieceQuantity());
        }
        assertEquals(PrintingPlateStatus.COMPLETED, plates.findById("plate").getStatus());
    }

    @Test
    void concurrentCompletionOnlyTransfersOnceAndPreservesOtherFields() throws Exception {
        plates.add(plate("concurrent", PrintingPlateStatus.PRINTING_IN_PROGRESS));
        result("concurrent", List.of(cell("PRODUCTION_PIECE", "piece", 1),
                cell("PRODUCTION_PIECE", "business-id", 1)));
        ProductionPiece piece = piece("piece", 10);
        piece.setProductionPieceId("business-id");
        piece.setRemark("保留");
        piece.getProcedureFlow().getNode(1).setPieceQuantity(null);
        pieces.add(piece);
        var barrier = new CyclicBarrier(2);
        Callable<Boolean> complete = () -> {
            barrier.await(10, TimeUnit.SECONDS);
            try {
                service.completeById("factory", "concurrent", null);
                return true;
            } catch (IllegalArgumentException conflict) {
                return false;
            }
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var responses = executor.invokeAll(List.of(complete, complete));
            assertNotEquals(responses.getFirst().get(), responses.getLast().get());
        }
        ProductionPiece saved = pieces.findById("piece");
        assertEquals(6, saved.getProcedureFlow().getNode(0).getPieceQuantity());
        assertEquals(4, saved.getProcedureFlow().getNode(1).getPieceQuantity());
        assertEquals(1, saved.getPrintCompletionIds().size());
        assertEquals("保留", saved.getRemark());
        assertEquals(PrintingPlateStatus.COMPLETED, plates.findById("concurrent").getStatus());
    }

    @Test
    void validatesEveryPieceBeforeTransferAndDoesNotMarkIncompletePlatesDone() {
        plates.add(plate("root", PrintingPlateStatus.PRINTING_IN_PROGRESS));
        result("root", List.of(cell("PRODUCTION_PIECE", "ok", 1), cell("PRODUCTION_PIECE", "short", 2)));
        pieces.add(piece("ok", 2));
        pieces.add(piece("short", 3));
        assertThrows(IllegalArgumentException.class, () -> service.completeById("factory", "root", null));
        assertEquals(2, pieces.findById("ok").getProcedureFlow().getNode(0).getPieceQuantity());
        assertEquals(0, pieces.findById("short").getProcedureFlow().getNode(1).getPieceQuantity());
        assertEquals(PrintingPlateStatus.PRINTING_IN_PROGRESS, plates.findById("root").getStatus());
        assertEquals(2, plates.findById("root").getLeaveQuantity());
    }

    private PrintingPlate plate(String id, PrintingPlateStatus status) {
        var plate = new PrintingPlate();
        plate.setId(id);
        plate.setManufacturerMetaId("factory");
        plate.setTypesettingId("file-" + id);
        plate.setStatus(status);
        plate.setLeaveQuantity(2);
        return plate;
    }

    private void result(String id, List<TypesettingSourceCell> cells) {
        var result = new TypesettingResult();
        result.setId(id);
        result.setTypesettingId(id.equals("mirror") ? "file-Mirror" : "file-" + id);
        result.setManufacturerMetaId("factory");
        result.setTypesettingCells(cells);
        result.setStatus(TypesettingResultStatus.COMPLETED);
        results.add(result);
    }

    private TypesettingSourceCell cell(String type, String id, int quantity) {
        var cell = new TypesettingSourceCell();
        cell.setSourceType(type);
        cell.setSourceId(id);
        cell.setQuantity(quantity);
        return cell;
    }

    private ProductionPiece piece(String id, int quantity) {
        var piece = new ProductionPiece();
        piece.setId(id);
        piece.setQuantity(quantity);
        piece.setManufacturerId("factory");
        ProcedureFlowNode printing = new ProcedureFlowNode();
        printing.setNodeId("NODE_PRINTING_IN_PROGRESS");
        printing.setPieceQuantity(quantity);
        ProcedureFlowNode packing = new ProcedureFlowNode();
        packing.setNodeId("NODE_PENDING_PACKING");
        packing.setPieceQuantity(0);
        ProcedureFlow flow = new ProcedureFlow();
        flow.setNodes(List.of(printing, packing));
        piece.setProcedureFlow(flow);
        return piece;
    }
}
