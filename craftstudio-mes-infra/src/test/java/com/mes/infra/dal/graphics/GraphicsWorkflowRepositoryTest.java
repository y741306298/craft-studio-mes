package com.mes.infra.dal.graphics;

import com.mongodb.client.*;
import com.mes.infra.dal.manufacurer.typesetting.TypesettingRepositoryImp;
import org.bson.Document;
import org.springframework.test.util.ReflectionTestUtils;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import org.junit.jupiter.api.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class GraphicsWorkflowRepositoryTest {
    private MongoServer server;
    private MongoClient client;
    private MongoTemplate mongo;
    private GraphicsWorkflowRepository repository;
    @BeforeEach void setup(){server=new MongoServer(new MemoryBackend());var address=server.bind();client=MongoClients.create("mongodb://127.0.0.1:"+address.getPort()+"/?retryWrites=false");mongo=new MongoTemplate(client,"graphics_test");repository=new GraphicsWorkflowRepository(mongo);repository.indexes();}
    @AfterEach void close(){client.close();server.shutdownNow();}
    @Test void pieceReservationRollbackIsScopedAndIdempotentEvenOnPartialAdmission() {
        var pieces = new com.mes.infra.dal.manufacurer.ProductionPiece.ProductionPieceRepositoryImp();
        ReflectionTestUtils.setField(pieces, "mongoTemplate", mongo);
        var nodes = List.of(new Document("nodeName", "待排版").append("pieceQuantity", 5),
                new Document("nodeName", "排版中").append("pieceQuantity", 0));
        mongo.insert(new Document("_id", "part").append("procedureFlow", new Document("nodes", nodes)), "productionPiece");
        var partial = Map.of("part", 2, "missing", 3);
        assertEquals(1, pieces.reserveLayoutPieces("one", partial));
        assertEquals(0, pieces.reserveLayoutPieces("one", partial));
        assertEquals(1, pieces.reserveLayoutPieces("two", Map.of("part", 3)));
        var state = pieces.findLayoutReservationStates(Set.of("part"), "one").get("part");
        assertEquals(Map.of("one", 2), state.getLayoutReservations());
        assertEquals(2L, state.getPackagingRevision());
        assertEquals(5, state.getProcedureFlow().getNodes().getLast().getPieceQuantity());
        var full = pieces.findById("part");
        assertEquals(Map.of("one", 2, "two", 3), full.getLayoutReservations());
        assertEquals(0, full.getProcedureFlow().getNodes().getFirst().getPieceQuantity());
        assertEquals(5, full.getProcedureFlow().getNodes().getLast().getPieceQuantity());
        pieces.releaseLayoutPieces("one", partial);
        pieces.releaseLayoutPieces("one", partial);
        var left = pieces.findById("part");
        assertEquals(2, left.getProcedureFlow().getNodes().getFirst().getPieceQuantity());
        assertEquals(3, left.getProcedureFlow().getNodes().getLast().getPieceQuantity());
        assertEquals(Map.of("two", 3), left.getLayoutReservations());
        pieces.commitLayoutPieces("two", List.of("part"));
        pieces.releaseLayoutPieces("two", Map.of("part", 3));
        assertEquals(3, pieces.findById("part").getProcedureFlow().getNodes().getLast().getPieceQuantity());
    }

    @Test void batchSourcePlatesMatchSingleLookupAndExcludeDeletedRecords() {
        var plates = new TypesettingRepositoryImp();
        ReflectionTestUtils.setField(plates, "mongoTemplate", mongo);
        var oid = new org.bson.types.ObjectId();
        mongo.insert(new Document("_id", oid).append("typesettingId", "A"), "typesetting");
        mongo.insert(new Document("_id", "legacy").append("typesettingId", "B"), "typesetting");
        mongo.insert(new Document("_id", "deleted").append("deleteAt", new Date()), "typesetting");
        var sources = plates.findByIds(List.of(oid.toHexString(), "legacy", "deleted", "missing"));
        assertEquals(Set.of(oid.toHexString(), "legacy"), sources.keySet());
        assertEquals("A", sources.get(oid.toHexString()).getTypesettingId());
        assertEquals("B", sources.get("legacy").getTypesettingId());
    }

    @Test void statusIsTenantScopedAndOmitsTheRequestThroughoutSubmission() {
        repository.prepareLayout("one", "factory", "TO_LAYOUT", "batch", "{}", "key1", "LAYOUT-1");
        repository.publishConfirmation("one");
        assertNull(repository.findStatus("one", "other-factory"));
        var queued = repository.findStatus("one", "factory");
        assertEquals("QUEUED", queued.status());
        assertEquals("batch", queued.businessId());
        assertNotNull(queued.createdAt());
        assertNull(queued.payload());
        repository.claim("owner", Set.of("TO_LAYOUT"), 10_000);
        assertEquals("RUNNING", repository.findStatus("one", "factory").status());
        assertTrue(repository.beginLayoutSubmission("one", "owner"));
        repository.finish("one", "owner", "receipt", null);
        var done = repository.findStatus("one", "factory");
        assertEquals("one", done.id());
        assertEquals("factory", done.manufacturerMetaId());
        assertEquals("LAYOUT-1", done.layoutId());
        assertEquals("SUCCEEDED", done.status());
        assertEquals("receipt", done.result());
        assertTrue(done.submitting());
        assertNull(done.payload());
        assertEquals("{}", repository.find("one", "factory").payload());

        repository.prepareLayout("two", "factory", "RESULT_TO_LAYOUT", "batch", "{}", "key2", "LAYOUT-2");
        repository.publishConfirmation("two");
        repository.claim("owner", Set.of("RESULT_TO_LAYOUT"), 10_000);
        repository.markUncertain("two", "owner", "timeout");
        var uncertain = repository.findStatus("two", "factory");
        assertEquals("RECOVERY_REQUIRED", uncertain.status());
        assertEquals("timeout", uncertain.error());
    }

    @Test void layoutIsNotClaimedUntilReservedAndCannotBeRolledBackAfterHandoff() {
        var job = repository.prepareLayout("job", "factory", "TO_LAYOUT", "batch", "{}", "key", "LAYOUT-X");
        var lane = Set.of("TO_LAYOUT", "RESULT_TO_LAYOUT");
        assertNull(repository.claim("a", lane, 60_000));
        assertEquals(1, repository.queuedCount(lane));
        repository.publishConfirmation(job.id());
        assertNull(repository.claim("a", Set.of("PREPROCESS"), 60_000));
        assertEquals("LAYOUT-X", repository.claim("a", lane, 60_000).layoutId());
        assertFalse(repository.beginLayoutSubmission(job.id(), "b"));
        assertTrue(repository.beginLayoutSubmission(job.id(), "a"));
        assertFalse(repository.beginLayoutSubmission(job.id(), "a"));
        assertFalse(repository.cancelRunningLayout(job.id(), "a", "late failure"));
        repository.markUncertain(job.id(), "a", "timeout");
        var pending = repository.find("job", "factory");
        assertTrue(pending.submitting());
        assertEquals("RECOVERY_REQUIRED", pending.status());
        assertEquals(List.of(pending), repository.findUnsubmittedRecoveries());
        repository.finishUnsubmittedRecovery(job.id());
        assertTrue(repository.findUnsubmittedRecoveries().isEmpty());
    }

    @Test void explicitRejectionCanOnlyBeCompensatedBySubmittingWorker() {
        var job = repository.prepareLayout("job", "factory", "TO_LAYOUT", "batch", "{}", "key", "LAYOUT-X");
        repository.publishConfirmation(job.id());
        repository.claim("owner", Set.of("TO_LAYOUT"), 10_000);
        assertTrue(repository.beginLayoutSubmission("job", "owner"));
        assertFalse(repository.cancelRejectedLayout("job", "wrong", "429"));
        assertTrue(repository.cancelRejectedLayout("job", "owner", "429"));
        assertFalse(repository.beginLayoutSubmission("job", "owner"));
        assertEquals("CANCELLING", repository.find("job", "factory").status());
    }

    @Test void leaseRenewalCannotExtendExecutionDeadline() {
        var job = repository.prepareLayout("job", "factory", "TO_LAYOUT", "batch", "{}", "key", "LAYOUT-X");
        repository.publishConfirmation(job.id());
        repository.claim("owner", Set.of("TO_LAYOUT"), 10_000);
        mongo.updateFirst(Query.query(Criteria.where("_id").is("job")), new Update().set("deadlineAt", new Date(0)), "graphics_workflow");
        repository.heartbeat("owner", List.of("job"));
        assertFalse(repository.beginLayoutSubmission("job", "owner"));
        repository.failAbandoned();
        assertEquals("RECOVERY_REQUIRED", repository.find("job","factory").status());
        assertFalse(repository.findUnsubmittedRecoveries().getFirst().submitting());
    }

    @Test void concurrentDuplicateSubmissionsCreateOnlyOneDurableWorkflow()throws Exception{
        try(var pool=Executors.newFixedThreadPool(2)){
            var start=new CountDownLatch(1);
            Callable<String> submit=()->{start.await();return repository.insert(UUID.randomUUID().toString(),"factory","CONFIRM_LAYOUT","layout","{}","same-key").id();};
            var first=pool.submit(submit);var second=pool.submit(submit);start.countDown();
            assertEquals(first.get(5,TimeUnit.SECONDS),second.get(5,TimeUnit.SECONDS));
            var job=repository.claim("worker-one");assertNotNull(job);assertNull(repository.claim("worker-two"));
        }
    }
    @Test void queuedGangingReservesSourcesUntilTheWorkflowFinishes() {
        String payload = """
                {"ganging":{"sections":[{"sourceResultId":"A"},{"sourceResultId":"B"}]}}
                """;
        repository.insert("job", "factory", "NORMALIZED_FORME", "layout", payload, "first");
        assertEquals(Set.of("A", "B"), GraphicsWorkflowRepository.pendingGangingSources(mongo, List.of("A","B","C")));
        assertThrows(IllegalStateException.class, () -> repository.insert(
                "other", "factory", "NORMALIZED_FORME", "layout", payload, "second"));
        repository.claim("worker");
        repository.finish("job", "worker", null, "失败");
        assertTrue(GraphicsWorkflowRepository.pendingGangingSources(mongo, List.of("A", "B")).isEmpty());
        assertEquals("retry", repository.insert("retry", "factory", "NORMALIZED_FORME", "layout", payload, "retry").id());
    }

    @Test void repeatedSectionsReserveOneSourceAgainstScheduledGanging() {
        String payload = """
                {"ganging":{"totalQuantity":11,"sections":[{"sourceResultId":"A"},{"sourceResultId":"A"}]}}
                """;
        repository.insert("copies", "factory", "NORMALIZED_FORME", "sheet", payload, "first");
        var row = mongo.getCollection("graphics_workflow").find(new Document("_id", "copies")).first();
        assertEquals(List.of("A"), row.getList("pendingGangingSourceIds", String.class));
        assertThrows(IllegalStateException.class, () -> repository.insert(
                "scheduled", "factory", "NORMALIZED_FORME", "other", """
                {"ganging":{"sections":[{"sourceResultId":"A"},{"sourceResultId":"B"}]}}
                """, "second"));
    }

    @Test void abandonedWorkIsNotBlindlyReplayedAndResultsSurviveRepositoryRestart(){
        var inserted=repository.insert("job","factory","CONFIRM_LAYOUT","layout","{}","key");
        assertNull(repository.find(inserted.id(),"other-factory"));assertNotNull(repository.claim("old-instance"));
        mongo.updateFirst(Query.query(Criteria.where("_id").is("job")),new Update().set("leaseUntil",new Date(0)),"graphics_workflow");
        repository.failAbandoned();assertEquals("RECOVERY_REQUIRED",repository.find("job","factory").status());assertNull(repository.claim("new-instance"));
        repository.insert("success","factory","CONFIRM_LAYOUT","layout","{}","new-key");repository.claim("new-instance");
        repository.finish("success","wrong-owner","{}",null);assertEquals("RUNNING",repository.find("success","factory").status());
        repository.finish("success","new-instance","{\"success\":true}",null);
        assertEquals("SUCCEEDED",new GraphicsWorkflowRepository(mongo).find("success","factory").status());
        assertEquals("success",new GraphicsWorkflowRepository(mongo).findByDedupKey("new-key").id());
        assertNull(repository.findByDedupKey("unknown"));
    }
    @Test void confirmationIsClaimableOnlyAfterItsReservationIsPublished() {
        var job = repository.prepareConfirmation("confirmation", "factory", "CONFIRM_LAYOUT", "layout", "{}", "key");
        assertEquals("PREPARING", job.status());
        assertNull(repository.claim("worker"));
        assertEquals("QUEUED", repository.publishConfirmation(job.id()).status());
        assertEquals(job.id(), repository.claim("worker").id());
    }

    @Test void reservationAndRollbackAreOwnedByTheSameWorkflow() {
        var layouts = new TypesettingRepositoryImp();
        ReflectionTestUtils.setField(layouts, "mongoTemplate", mongo);
        for (String id : List.of("unsubmitted", "submitted")) {
            mongo.insert(new Document("_id", id).append("manufacturerMetaId", "factory")
                    .append("status", "confirming"), "typesetting");
            assertTrue(layouts.reserveConfirmation(id, "factory", "confirming", "dispatch_in_progress", "owner"));
            assertFalse(layouts.reserveConfirmation(id, "factory", "confirming", "confirm_in_progress", "other"));
        }
        assertTrue(layouts.findByStatusesFromPrimary("factory", List.of("confirming", "failed"), null).isEmpty());
        mongo.updateFirst(Query.query(Criteria.where("_id").is("submitted")),
                new Update().set("remark", "FORME_OP:PRINT:device"), "typesetting");
        layouts.restoreUnsubmittedConfirmations("other", "stale");
        assertEquals("dispatch_in_progress", layouts.findById("unsubmitted").getStatus());
        layouts.restoreUnsubmittedConfirmations("owner", "graphics failed");
        assertEquals("confirming", layouts.findById("unsubmitted").getStatus());
        assertEquals("graphics failed", layouts.findById("unsubmitted").getRemark());
        assertEquals(List.of("unsubmitted"), layouts.findByStatusesFromPrimary("factory", List.of("confirming", "failed"), null)
                .stream().map(info -> info.getId()).toList());
        assertNull(layouts.findById("unsubmitted").getConfirmationWorkflowId());
        assertEquals("dispatch_in_progress", layouts.findById("submitted").getStatus());
        layouts.restoreConfirmation("submitted", "other", "confirming", "stale callback");
        assertEquals("dispatch_in_progress", layouts.findById("submitted").getStatus());
        layouts.restoreConfirmation("submitted", "owner", "confirming", "forme failed");
        assertEquals("confirming", layouts.findById("submitted").getStatus());
    }

    @Test void callbackInboxIsDurableIdempotentAndRejectsForeignOrChangedResults(){
        var inbox=new GraphicsCallbackInbox(mongo);inbox.indexes();inbox.expect("task","workflow");
        assertNull(inbox.completed("task"));
        inbox.accept("task","workflow","{\"status\":\"success\"}");
        inbox.accept("task","workflow","{\"status\":\"success\"}");
        assertEquals("{\"status\":\"success\"}",new GraphicsCallbackInbox(mongo).completed("task"));
        assertThrows(IllegalArgumentException.class,()->inbox.accept("task","foreign","{}"));
        assertThrows(IllegalArgumentException.class,()->inbox.accept("task","workflow","{\"status\":\"error\"}"));
        assertThrows(IllegalArgumentException.class,()->inbox.accept("unknown","workflow","{}"));
        assertThrows(IllegalArgumentException.class,()->inbox.expect("task","foreign"));
        assertEquals("{\"status\":\"success\"}",inbox.completed("task"));
    }
}
