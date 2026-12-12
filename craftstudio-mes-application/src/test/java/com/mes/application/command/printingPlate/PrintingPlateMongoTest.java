package com.mes.application.command.printingPlate;

import com.mes.application.dto.req.printingPlate.PrintingPlateGroupRequest;
import com.mes.application.dto.req.printingPlate.PrintingPlateListRequest;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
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

import java.util.Date;
import java.util.List;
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
        service = new AppPrintingPlateService(plates, pieceService);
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
