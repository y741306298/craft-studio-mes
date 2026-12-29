package com.mes.infra.dal.manufacurer.typesetting;

import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.infra.dal.manufacurer.printingPlate.PrintingPlateRepositoryImp;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskType.PLT;
import static com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskType.PRINT;
import static org.junit.jupiter.api.Assertions.*;

class GroupDownloadTaskRepositoryTest {
    private final MongoServer server = new MongoServer(new MemoryBackend());
    private final PrintingPlateRepositoryImp plates = new PrintingPlateRepositoryImp();
    private final TypesettingPrintTaskRepositoryImp tasks = new TypesettingPrintTaskRepositoryImp();
    private MongoClient client;
    private MongoTemplate mongo;

    @BeforeEach
    void setup() {
        client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false");
        mongo = new MongoTemplate(client, "group_downloads");
        ReflectionTestUtils.setField(plates, "mongoTemplate", mongo);
        ReflectionTestUtils.setField(tasks, "mongoTemplate", mongo);
    }

    @AfterEach
    void close() {
        client.close();
        server.shutdownNow();
    }

    @Test
    void stagedTaskIsPublishedOnceEvenWhenCallbacksRepeat() {
        var task = new TypesettingPrintTask();
        task.setManufacturerMetaId("factory");
        task.setTypesettingCode("sheet");
        task.setTypesettingInfoId("batch");
        var data = new com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData();
        data.setJsons(List.of("sheet.json"));
        task.setData(data);
        task.setStatus("待分组");
        var ids = List.of("sheet");
        tasks.insertGroupTasksIfAbsent(List.of(task));
        assertTrue(tasks.findForPlates("factory", ids, PRINT).isEmpty());
        assertTrue(tasks.claimForPlates("factory", ids, PRINT).isEmpty());
        task.setStatus("待领取");
        task.setDeviceCode(List.of("P1"));
        tasks.insertGroupTasksIfAbsent(List.of(task));
        assertEquals(List.of("P1"), tasks.findById("normalized:sheet:batch").getDeviceCode());
        assertEquals(1, tasks.claimForPlates("factory", ids, PRINT).size());
        tasks.insertGroupTasksIfAbsent(List.of(task));
        task.setStatus("待分组");
        tasks.insertGroupTasksIfAbsent(List.of(task));
        assertEquals("已领取", tasks.findById("normalized:sheet:batch").getStatus());
        assertEquals(1, mongo.getCollection("typesetting_print_task").countDocuments());
    }

    @Test
    void claimsOnlyPendingTasksOfRequestedKindAndKeepsAllDownloadsReadable() {
        mongo.getCollection("printingPlate").insertMany(List.of(
                plate("a", 2), plate("b", 1), plate("c", 3).append("groupId", "other"),
                plate("d", 4).append("manufacturerMetaId", "other"), plate("e", 5).append("deleteAt", new Date())));
        mongo.getCollection("typesetting_print_task").insertMany(List.of(
                task("print-a", "a", false), task("print-b", "b", false).append("status", "已领取"),
                task("cut-a", "a", true), task("cut-b", "b", true),
                task("unrelated", "c", false), task("foreign", "a", true).append("manufacturerMetaId", "other"),
                task("deleted", "b", false).append("deleteAt", new Date()), task("empty", "a", true).append("data", null)));

        var ids = plates.findGroupPlateIds("factory", "g");
        assertEquals(List.of("b", "a"), ids);
        assertEquals(2, tasks.findForPlates("factory", ids, PRINT).size());
        assertEquals(2, tasks.findForPlates("factory", ids, PLT).size());
        assertEquals("待领取", tasks.findById("print-a").getStatus());
        var claimed = tasks.claimForPlates("factory", ids, PRINT);
        assertEquals(List.of("print-a"), claimed.stream().map(TypesettingPrintTask::getId).toList());
        assertEquals("待领取", tasks.findById("cut-a").getStatus());
        assertTrue(tasks.claimForPlates("factory", ids, PRINT).isEmpty());
        assertEquals(2, tasks.claimForPlates("factory", ids, PLT).size());
        assertTrue(tasks.claimForPlates("factory", ids, PLT).isEmpty());
        for (String id : List.of("cut-a", "cut-b", "print-a")) {
            var saved = tasks.findById(id);
            assertEquals("已领取", saved.getStatus());
            assertEquals(List.of(), saved.getDeviceCode());
            assertEquals(List.of(), saved.getDeviceInfoId());
        }
        for (String id : List.of("unrelated", "foreign", "empty")) {
            assertEquals("待领取", tasks.findById(id).getStatus());
        }
        assertEquals(2, tasks.findForPlates("factory", ids, PRINT).size());
        assertEquals(2, tasks.findForPlates("factory", ids, PLT).size());
    }

    @Test
    void onlyClaimsTasksWithFilesAndIncludesImageOnlyAndMarkOnlyPlates() {
        mongo.getCollection("typesetting_print_task").insertMany(List.of(
                task("blank", "a", true).append("data", new Document("plts", List.of(" "))),
                task("missing", "a", false).append("data", new Document("jsons", List.of())),
                task("image", "b", false).append("data", new Document("imamges", List.of("", "img.png"))),
                task("mark", "c", false).append("data", new Document("marks", List.of("label.png")))));
        var ids = List.of("a", "b", "c");
        assertTrue(tasks.claimForPlates("factory", ids, PLT).isEmpty());
        assertEquals(List.of("image", "mark"), tasks.claimForPlates("factory", ids, PRINT).stream()
                .map(TypesettingPrintTask::getId).sorted().toList());
        assertEquals("待领取", tasks.findById("missing").getStatus());
        assertEquals("待领取", tasks.findById("blank").getStatus());
    }

    @Test
    void exactPlateDownloadIsRepeatableAndLeavesBothClaimStatesUntouched() {
        mongo.getCollection("typesetting_print_task").insertMany(List.of(
                task("pending", "a", true), task("done", "a", true).append("status", "已领取"),
                task("other", "ab", true), task("print", "a", false),
                task("deleted", "a", true).append("deleteAt", new Date())));
        for (int i = 0; i < 2; i++) {
            assertEquals(List.of("done", "pending"), tasks.findPltByCode("a").stream()
                    .map(TypesettingPrintTask::getId).sorted().toList());
        }
        assertEquals("待领取", tasks.findById("pending").getStatus());
        assertEquals(List.of("C1", "C2"), tasks.findById("pending").getDeviceCode());
        assertEquals("已领取", tasks.findById("done").getStatus());
    }

    @Test
    void concurrentClaimsReturnEachTaskOnceAndStaleDeviceCannotReopenIt() throws Exception {
        mongo.getCollection("typesetting_print_task").insertMany(List.of(task("a", "a", true), task("b", "b", true)));
        var stale = tasks.findById("a");
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<List<TypesettingPrintTask>> claim = () -> {
                start.await();
                return tasks.claimForPlates("factory", List.of("a", "b"), PLT);
            };
            var first = pool.submit(claim);
            var second = pool.submit(claim);
            start.countDown();
            var combined = Stream.concat(first.get(10, TimeUnit.SECONDS).stream(), second.get(10, TimeUnit.SECONDS).stream());
            assertEquals(List.of("a", "b"), combined.map(TypesettingPrintTask::getId).sorted().toList());
        }
        stale.setDeviceCode(List.of("C2"));
        assertFalse(tasks.updatePendingTargets(stale, List.of("C1", "C2")));
        assertEquals("已领取", tasks.findById("a").getStatus());
    }

    private Document plate(String id, int order) {
        return new Document("_id", id).append("manufacturerMetaId", "factory")
                .append("groupId", "g").append("groupOrder", order);
    }

    private Document task(String id, String plate, boolean plt) {
        return new Document("_id", id).append("manufacturerMetaId", "factory").append("typesettingCode", plate)
                .append("typesettingInfoId", plt ? "batch_plt" : "batch").append("status", "待领取")
                .append("deviceCode", List.of("C1", "C2")).append("deviceInfoId", List.of("id1", "id2"))
                .append("data", plt ? new Document("plts", List.of("cut.plt")) : new Document("jsons", List.of("file.json")));
    }
}
