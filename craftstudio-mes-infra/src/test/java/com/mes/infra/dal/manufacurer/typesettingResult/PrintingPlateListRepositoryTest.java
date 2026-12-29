package com.mes.infra.dal.manufacurer.typesettingResult;

import com.mongodb.client.MongoClients;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.vo.PrintingPlateGroup;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.infra.dal.manufacurer.printingPlate.PrintingPlateRepositoryImp;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PrintingPlateListRepositoryTest {
    @Test
    void ungroupedPlateIdsKeepTheirOriginalBsonType() {
        var server = new MongoServer(new MemoryBackend());
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false")) {
            var mongo = new MongoTemplate(client, "plate_ids");
            var plates = new PrintingPlateRepositoryImp();
            ReflectionTestUtils.setField(plates, "mongoTemplate", mongo);
            String stringId = new ObjectId().toHexString();
            ObjectId objectId = new ObjectId();
            mongo.getCollection("printingPlate").insertMany(List.of(
                    layout(stringId).append("createTime", new Date(3)),
                    layout(objectId).append("createTime", new Date(2)),
                    layout("older").append("createTime", new Date(1))));
            assertEquals(List.of(stringId, objectId.toHexString()), plates.findPage(
                    Map.of("manufacturerMetaId", "factory"), 1, 2).stream().map(PrintingPlate::getId).toList());
        } finally {
            server.shutdownNow();
        }
    }

    @Test
    void pageBoundaryIncludesTiedGroupsAndOnlyMatchingMembers() {
        var server = new MongoServer(new MemoryBackend());
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false")) {
            var mongo = new MongoTemplate(client, "plate_boundary");
            var plates = new PrintingPlateRepositoryImp();
            ReflectionTestUtils.setField(plates, "mongoTemplate", mongo);
            // 同一毫秒内按印版 ID 取首条会得到 z-back，但按组 ID 降序应先展示 z 组。
            mongo.getCollection("printingPlate").insertMany(List.of(
                    member("z-back", "a", 2, 50),
                    member("a-back", "z", 2, 50),
                    member("front", "z", 1, 10),
                    member("too-early", "z", 0, 9),
                    member("wrong-order", "z", 0, 30).append("orderId", "other"),
                    member("hidden", "a", 1, 60).append("status", "completed"),
                    member("deleted", "a", 1, 60).append("deleteAt", new Date()),
                    member("foreign", "a", 1, 60).append("manufacturerMetaId", "other"),
                    member("older", "b", 1, 20)));
            Map<String, Object> filters = Map.of("manufacturerMetaId", "factory", "status", "printing",
                    "createTime_gte", new Date(10), "createTime_lte", new Date(60), "orderId", "o");
            assertEquals(4L, plates.filterTotal(filters));
            assertEquals("front", plates.findPage(filters, 1, 1).getFirst().getId());
            assertEquals("a-back", plates.findPage(filters, 2, 1).getFirst().getId());
            assertEquals(List.of("z-back", "older"), plates.findPage(filters, 2, 2).stream()
                    .map(PrintingPlate::getId).toList());
        } finally {
            server.shutdownNow();
        }
    }

    private Document member(String id, String group, int position, long time) {
        return layout(id).append("groupId", group).append("groupOrder", position).append("createTime", new Date(time))
                .append("status", "printing").append("orderId", "o");
    }

    @Test
    void defaultListKeepsEachMirrorAfterItsFrontEvenAcrossPages() {
        var server = new MongoServer(new MemoryBackend());
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false")) {
            var mongo = new MongoTemplate(client, "plate_order");
            var plates = new PrintingPlateRepositoryImp();
            ReflectionTestUtils.setField(plates, "mongoTemplate", mongo);
            var front = new ObjectId();
            String mirror = front.toHexString() + "-Mirror";
            var ids = List.of(front.toHexString(), mirror, "joined", "joined-Mirror");
            mongo.getCollection("printingPlate").insertMany(List.of(
                    layout(front).append("createTime", new Date(1)).append("status", "pending_grouping"),
                    layout(mirror).append("createTime", new Date(5)).append("status", "pending_grouping"),
                    layout("joined").append("createTime", new Date(2)).append("status", "pending_grouping"),
                    layout("joined-Mirror").append("createTime", new Date(3)).append("status", "pending_grouping"),
                    layout("older").append("createTime", new Date(4)),
                    layout("newer").append("createTime", new Date(6)),
                    layout("deleted").append("createTime", new Date(7)).append("deleteAt", new Date()),
                    layout("foreign").append("createTime", new Date(8)).append("manufacturerMetaId", "other")));
            assertTrue(plates.reserveGangedGroup("factory", new PrintingPlateGroup("pair", ids), "d", "printer"));

            Map<String, Object> filters = Map.of("manufacturerMetaId", "factory");
            assertEquals(List.of("newer", front.toHexString()), plates.findPage(filters, 1, 2).stream()
                    .map(PrintingPlate::getId).toList());
            assertEquals(List.of(mirror, "joined"), plates.findPage(filters, 2, 2).stream()
                    .map(PrintingPlate::getId).toList());
            assertEquals(List.of("joined-Mirror", "older"), plates.findPage(filters, 3, 2).stream()
                    .map(PrintingPlate::getId).toList());
            assertEquals(ids, plates.findPage(Map.of("manufacturerMetaId", "factory", "groupId", "pair"), 1, 10)
                    .stream().map(PrintingPlate::getId).toList());
            assertEquals(List.of("joined", "joined-Mirror"), plates.findPage(Map.of("manufacturerMetaId", "factory",
                            "status", "pending_grouping", "createTime_gte", new Date(2), "createTime_lte", new Date(3)), 1, 10)
                    .stream().map(PrintingPlate::getId).toList());
        } finally {
            server.shutdownNow();
        }
    }

    @Test
    void projectsOnlyActiveLayoutsForThisPageAndManufacturer() {
        var server = new MongoServer(new MemoryBackend());
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false")) {
            var mongo = new MongoTemplate(client, "plate_list");
            var repository = new TypesettingResultRepositoryImp();
            ReflectionTestUtils.setField(repository, "mongoTemplate", mongo);
            var id = new ObjectId();
            mongo.getCollection("typesettingResult").insertMany(List.of(
                    layout(id).append("materialConfig", new Document("materialId", "board"))
                            .append("materialConfigs", List.of("board"))
                            .append("procedureFlow", new Document("procedureFlowId", "flow"))
                            .append("processingFlow", "print")
                            .append("typesettingCells", List.of(new Document("sourceId", "part")))
                            .append("maskSvg", "mask.svg")
                            .append("element", new Document("nestedMirrorSvg", "mirror.svg")
                                    .append("gridLines", new Document("xs", List.of(5.0))))
                            .append("remark", "not part of the projection"),
                    layout("b"), layout("off-page"), layout("foreign").append("manufacturerMetaId", "other"),
                    layout("deleted").append("deleteAt", new Date())));

            var results = repository.findForPlateList("factory", List.of("b", id.toHexString(), "foreign", "deleted"));
            assertEquals(Set.of(id.toHexString(), "b"), results.keySet());
            var result = results.get(id.toHexString());
            assertEquals("board", result.getMaterialConfig().getMaterialId());
            assertEquals(List.of("board"), result.getMaterialConfigs());
            assertEquals("flow", result.getProcedureFlow().getProcedureFlowId());
            assertEquals("print", result.getProcessingFlow());
            assertEquals("part", result.getTypesettingCells().getFirst().getSourceId());
            assertEquals("mask.svg", result.getMaskSvg());
            assertEquals("mirror.svg", result.getElement().getNestedMirrorSvg());
            assertEquals(List.of(5.0), result.getElement().getGridLines().getXs());
            assertNull(result.getRemark());
        } finally {
            server.shutdownNow();
        }
    }

    @Test
    void backlogExcludesDeletedForeignAlreadyGangedAndQueuedSources() {
        var server = new MongoServer(new MemoryBackend());
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false")) {
            var mongo = new MongoTemplate(client, "board_backlog");
            var repository = new TypesettingResultRepositoryImp();
            ReflectionTestUtils.setField(repository, "mongoTemplate", mongo);
            ObjectId id = new ObjectId();
            mongo.getCollection("typesettingResult").insertMany(List.of(
                    pending(id).append("pendingGangingSince", new Date(42))
                            .append("element", new Document("nestedSvg", "old.svg").append("nestedMirrorSvg", "back.svg"))
                            .append("materialConfig", new Document("materialId", "board")),
                    pending("reserved"), pending("used"), pending("late").append("createTime", new Date(200)),
                    pending("deleted").append("deleteAt", new Date()).append("manufacturerMetaId", "gone"),
                    pending("foreign").append("manufacturerMetaId", "another"),
                    layout("merged").append("gangedSections", List.of(new Document("sourceResultId", "used")))));
            mongo.getCollection("graphics_workflow").insertOne(new Document("pendingGangingSourceIds", List.of("reserved")));
            assertEquals(Set.of("factory", "another"), Set.copyOf(repository.findPendingRemainderManufacturers()));
            var boards = repository.findPendingRemainders("factory", new Date(0), new Date(100));
            assertEquals(1, boards.size());
            assertEquals(id.toHexString(), boards.getFirst().getId());
            assertEquals("back.svg", boards.getFirst().getElement().getNestedMirrorSvg());
            assertEquals("old.svg", boards.getFirst().getElement().getNestedSvg());
            assertEquals(new Date(42), boards.getFirst().getPendingGangingSince());
            var source = new TypesettingResultService(repository, null)
                    .findGangingSourceInfos("factory", List.of(id.toHexString())).getFirst();
            assertEquals(new Date(42), source.getPendingGangingSince());
            assertEquals("board", boards.getFirst().getMaterialConfig().getMaterialId());
        } finally {
            server.shutdownNow();
        }
    }

    @Test
    void pairWaitsForBothCompletionsAndLosingGroupCannotClaimTheBack() {
        var server = new MongoServer(new MemoryBackend());
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false")) {
            var mongo = new MongoTemplate(client, "mirror_group");
            var repository = new TypesettingResultRepositoryImp();
            var plates = new PrintingPlateRepositoryImp();
            ReflectionTestUtils.setField(repository, "mongoTemplate", mongo);
            ReflectionTestUtils.setField(plates, "mongoTemplate", mongo);
            ObjectId id = new ObjectId();
            String mirror = id.toHexString() + "-Mirror";
            List<String> ids = List.of(id.toHexString(), mirror);
            var results = mongo.getCollection("typesettingResult");
            var mode = TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode();
            results.insertMany(List.of(
                    layout(id).append("status", "completed").append("typesettingId", "batch")
                            .append("orderId", "order").append("boardType", "满版").append("layoutMode", mode)
                            .append("element", new Document("nestedMirrorSvg", "back.svg")),
                    layout(mirror).append("status", "pending_forme").append("typesettingId", "batch-Mirror")
                            .append("orderId", "order").append("boardType", "满版").append("layoutMode", mode)));
            var fronts = repository.findNormalizedFullBoardsForOrders("factory", List.of("order"));
            assertEquals(1, fronts.size());
            assertEquals("back.svg", fronts.getFirst().getElement().getNestedMirrorSvg());
            assertFalse(repository.allCompleted("factory", ids));
            results.updateOne(new Document("_id", mirror), new Document("$set", new Document("status", "completed")));
            assertTrue(repository.allCompleted("factory", ids));

            var collection = mongo.getCollection("printingPlate");
            collection.insertMany(List.of(layout(id).append("groupId", "owner").append("status", "pending_grouping"),
                    layout(mirror).append("status", "pending_grouping")));
            assertFalse(plates.reserveGangedGroup("factory", new PrintingPlateGroup("other", ids), "d", "printer"));
            assertTrue(plates.findGroupPlateIds("factory", "other").isEmpty());
            assertTrue(plates.reserveGangedGroup("factory", new PrintingPlateGroup("owner", ids), "d", "printer"));
            assertEquals(ids, plates.findGroupPlateIds("factory", "owner"));
        } finally {
            server.shutdownNow();
        }
    }

    @Test
    void separateBackRemainderIsOnlyUsedWithItsMatchingFront() {
        var server = new MongoServer(new MemoryBackend());
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false")) {
            var mongo = new MongoTemplate(client, "mirror_sources");
            var repository = new TypesettingResultRepositoryImp();
            ReflectionTestUtils.setField(repository, "mongoTemplate", mongo);
            var service = new TypesettingResultService(repository, null);
            mongo.getCollection("typesettingResult").insertMany(List.of(
                    pending("front").append("typesettingId", "batch").append("templateCode", "1/2")
                            .append("element", new Document("nestedSvg", "a.svg")),
                    pending("wrong").append("typesettingId", "batch-Mirror").append("templateCode", "2/2")
                            .append("element", new Document("nestedSvg", "other.svg")),
                    pending("back").append("typesettingId", "batch-Mirror").append("templateCode", "1/2")
                            .append("element", new Document("nestedSvg", "b.svg"))));
            var plan = service.findPendingRemainderBoards("factory", new Date(0), new Date(10));
            assertEquals(1, plan.size());
            assertEquals("b.svg", plan.getFirst().getElement().getNestedMirrorSvg());
            assertEquals("b.svg", service.findGangingSourceInfos("factory", List.of("front"))
                    .getFirst().getElement().getNestedMirrorSvg());
            assertThrows(IllegalArgumentException.class, () -> service.findGangingSourceInfos("factory", List.of("back")));
        } finally {
            server.shutdownNow();
        }
    }

    @Test
    void directRemainderReusesObjectIdAndCompletedGangingDoesNotBlockOrder() {
        var server = new MongoServer(new MemoryBackend());
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false")) {
            var mongo = new MongoTemplate(client, "direct");
            var repository = new TypesettingResultRepositoryImp();
            ReflectionTestUtils.setField(repository, "mongoTemplate", mongo);
            var rows = mongo.getCollection("typesettingResult");
            var id = new ObjectId();
            rows.insertOne(pending(id).append("orderId", "order").append("typesettingId", "batch")
                    .append("layoutMode", TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode())
                    .append("backFold", "FOUR_VERTICAL").append("pendingGangingSince", new Date())
                    .append("element", new Document("nestedSvg", "front.svg")));
            assertTrue(repository.existsPendingGanging("factory", "order"));
            repository.prepareDirectForme("factory", id.toHexString(), 35, "back.svg");
            assertThrows(IllegalStateException.class, () ->
                    repository.prepareDirectForme("factory", id.toHexString(), 36, null));
            assertTrue(repository.hasDirectRemainderInProgress("factory", "order"));
            assertEquals(1, rows.countDocuments());
            var row = rows.find(new Document("_id", id)).first();
            assertEquals("pending_forme", row.getString("status"));
            assertFalse(row.containsKey("pendingGangingSince"));
            assertEquals("FOUR_VERTICAL", row.getString("backFold"));
            assertEquals(35, row.getInteger("parcelNumber"));
            assertEquals("front.svg", row.get("element", Document.class).getString("nestedSvg"));
            assertEquals("back.svg", row.get("element", Document.class).getString("nestedMirrorSvg"));
            assertFalse(repository.existsPendingGanging("factory", "order"));
            rows.updateOne(new Document("_id", id), new Document("$set", new Document("status", "completed")));
            assertFalse(repository.hasDirectRemainderInProgress("factory", "order"));
            assertEquals(1, repository.findCompletedGangingForOrder("factory", "order").size());

            var old = new ObjectId();
            rows.insertOne(pending(old).append("orderId", "order"));
            rows.insertOne(layout("joined").append("status", "pending_forme")
                    .append("gangedSections", List.of(new Document("sourceResultId", old.toHexString()))));
            assertTrue(repository.existsPendingGanging("factory", "order"));
            assertThrows(IllegalStateException.class, () ->
                    repository.prepareDirectForme("factory", old.toHexString(), 35, null));
            rows.updateOne(new Document("_id", "joined"), new Document("$set", new Document("status", "completed")));
            assertFalse(repository.existsPendingGanging("factory", "order"));
            rows.insertOne(pending("other").append("orderId", "order"));
            assertTrue(repository.existsPendingGanging("factory", "order"));
        } finally {
            server.shutdownNow();
        }
    }

    @Test
    void quantityTailReusesSourceAndCannotBeSelectedOrGroupedAgainByTheOrderScheduler() {
        var server = new MongoServer(new MemoryBackend());
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false")) {
            var mongo = new MongoTemplate(client, "quantity");
            var repository = new TypesettingResultRepositoryImp();
            ReflectionTestUtils.setField(repository, "mongoTemplate", mongo);
            var service = new TypesettingResultService(repository, null);
            var rows = mongo.getCollection("typesettingResult");
            var id = new ObjectId();
            String sourceId = id.toHexString();
            var ids = List.of("sheet", sourceId);
            rows.insertOne(pending(id).append("orderId", "order").append("typesettingId", "batch")
                    .append("layoutMode", TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode())
                    .append("element", new Document("nestedSvg", "raw.svg")));
            assertThrows(IllegalArgumentException.class, () -> service.findQuantityGangingSource(sourceId, "other"));
            assertEquals(sourceId, service.findQuantityGangingSource(sourceId, "factory").getId());
            var section = new Document("sourceResultId", sourceId).append("orderId", "order");
            rows.insertOne(layout("sheet").append("status", "pending_forme").append("quantityGroupPlateIds", ids)
                    .append("gangedSections", java.util.Collections.nCopies(6, section)));
            assertThrows(IllegalArgumentException.class, () -> service.findQuantityGangingSource(sourceId, "factory"));
            assertThrows(IllegalStateException.class, () ->
                    repository.prepareDirectForme("factory", sourceId, 35, null, 5, List.of("other", sourceId)));
            repository.prepareDirectForme("factory", sourceId, 35, null, 5, ids);
            var tail = service.findResultInfoById(sourceId);
            assertEquals(ids, tail.getQuantityGroupPlateIds());
            assertEquals(5, tail.getQuantity());
            assertEquals(5, tail.getLeaveQuantity());
            assertEquals("raw.svg", tail.getElement().getNestedSvg());
            assertEquals(2, rows.countDocuments());
            assertTrue(repository.findPendingRemainders("factory", new Date(0), new Date(10)).isEmpty());
            rows.updateMany(new Document(), new Document("$set", new Document("status", "completed")));
            assertTrue(repository.allCompleted("factory", ids));
            assertTrue(repository.findCompletedGangingForOrder("factory", "order").isEmpty());
        } finally {
            server.shutdownNow();
        }
    }

    private Document pending(Object id) {
        return layout(id).append("status", "pending_ganging").append("boardType", "残版").append("createTime", new Date(1));
    }

    private Document layout(Object id) {
        return new Document("_id", id).append("manufacturerMetaId", "factory");
    }
}
