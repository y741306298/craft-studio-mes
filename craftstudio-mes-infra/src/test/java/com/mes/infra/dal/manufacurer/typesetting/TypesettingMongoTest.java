package com.mes.infra.dal.manufacurer.typesetting;

import com.mes.infra.db.mongodb.MongoIndexConfig;
import com.mongodb.ExplainVerbosity;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** -Dmes.test.mongo.port=27017 使用本机 MongoDB，每个用例独立建库。 */
@EnabledIfSystemProperty(named = "mes.test.mongo.port", matches = "[0-9]+")
class TypesettingMongoTest {
    private MongoClient client;
    private MongoTemplate mongo;
    private final TypesettingSequencePoolRepositoryImp sequences = new TypesettingSequencePoolRepositoryImp();

    @BeforeEach
    void prepare() {
        client = MongoClients.create("mongodb://127.0.0.1:" + System.getProperty("mes.test.mongo.port"));
        mongo = new MongoTemplate(client, "layout_test_" + UUID.randomUUID().toString().replace("-", ""));
        MongoIndexConfig indexes = new MongoIndexConfig();
        ReflectionTestUtils.setField(indexes, "mongoTemplate", mongo);
        indexes.ensureIndexes();
        ReflectionTestUtils.setField(sequences, "mongoTemplate", mongo);
    }

    @AfterEach
    void close() {
        try {
            mongo.getDb().drop();
        } finally {
            client.close();
        }
    }

    @Test
    void continuesLegacyPoolAndWrapsWithoutRewritingArray() {
        var pools = mongo.getCollection("typesetting_sequence_pool");
        pools.insertOne(new Document("manufacturerMetaId", "a").append("usageType", "layout_id")
                .append("sequenceArray", List.of(9999, 10000, 1)));
        assertEquals(9999, sequences.nextSequence("a", "layout_id"));
        assertFalse(pools.find().first().containsKey("sequenceArray"));
        assertEquals(10000, sequences.nextSequence("a", "layout_id"));
        assertEquals(1, sequences.nextSequence("a", "layout_id"));
        assertEquals(1, sequences.nextSequence("b", "layout_id"));
        assertEquals(1, sequences.nextSequence("a", "blood"));
        assertEquals(2, sequences.nextSequence("a", "layout_id"));
    }

    @Test
    void concurrentFirstUseCreatesOneActivePool() throws Exception {
        var pools = mongo.getCollection("typesetting_sequence_pool");
        pools.insertOne(new Document("manufacturerMetaId", "a").append("usageType", "layout_id")
                .append("lastSequence", 93).append("deleteAt", new Date()));
        var workers = Executors.newFixedThreadPool(16);
        try {
            Callable<Integer> allocate = () -> sequences.nextSequence("a", "layout_id");
            var results = workers.invokeAll(java.util.Collections.nCopies(500, allocate));
            boolean[] seen = new boolean[501];
            for (var result : results) {
                int value = result.get();
                assertTrue(value >= 1 && value <= 500);
                assertFalse(seen[value], "重复流水号 " + value);
                seen[value] = true;
            }
        } finally {
            workers.shutdownNow();
        }
        assertEquals(1, pools.countDocuments(new Document("deleteAt", null)));
    }

    @Test
    void historyUsesSourceIndexAndRetainsRepeatedActiveCells() {
        var collection = mongo.getCollection("typesetting");
        collection.insertMany(IntStream.range(0, 2000).mapToObj(i ->
                new Document("typesettingCells", List.of(cell("p" + i, 1)))).toList());
        collection.insertOne(new Document("typesettingCells", List.of(cell("p", 2), cell("p", 3))));
        collection.insertOne(new Document("typesettingCells", List.of(cell("p", 9))).append("deleteAt", new Date()));
        collection.insertOne(new Document("typesettingCells", List.of(cell("p", 4).append("sourceType", "TYPESETTING"),
                cell("other", 1))));
        var repository = new TypesettingRepositoryImp();
        ReflectionTestUtils.setField(repository, "mongoTemplate", mongo);
        var ids = List.of("p", "missing");
        var found = repository.findByProductionPieceSourceIds(ids);
        assertEquals(1, found.size());
        assertEquals(List.of(2, 3), found.get(0).getTypesettingCells().stream().map(c -> c.getQuantity()).toList());

        var query = TypesettingRepositoryImp.productionPieceSourceQuery(ids);
        Document plan = collection.find(query.getQueryObject()).projection(query.getFieldsObject())
                .explain(ExplainVerbosity.EXECUTION_STATS);
        Document stats = plan.get("executionStats", Document.class);
        assertTrue(plan.get("queryPlanner", Document.class).get("winningPlan", Document.class)
                .toJson().contains("idx_layout_source_reservations"));
        assertTrue(stats.getInteger("totalDocsExamined") < 10, stats::toJson);
    }

    private Document cell(String id, int quantity) {
        return new Document("sourceType", "PRODUCTION_PIECE").append("sourceId", id).append("quantity", quantity);
    }
}
