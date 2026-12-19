package com.mes.infra.dal.manufacurer.typesettingResult;

import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mongodb.client.MongoClients;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.FULL_BOARD;
import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.REMAINDER_BOARD;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ParcelBoardPositionTest {
    @Test
    void positionsFollowPrintOrderAndRestartPerPhysicalBox() {
        var server = new MongoServer(new MemoryBackend());
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false")) {
            var mongo = new MongoTemplate(client, "parcel_labels");
            var repository = new TypesettingResultRepositoryImp();
            ReflectionTestUtils.setField(repository, "mongoTemplate", mongo);
            var service = new TypesettingResultService(repository, null);
            mongo.getCollection("typesettingResult").insertMany(List.of(
                    board("z-Mirror", FULL_BOARD, 1).append("typesettingId", "batch-Mirror"),
                    board("z", FULL_BOARD, 1), board("a", REMAINDER_BOARD, 1), board("b", FULL_BOARD, 1),
                    board("y", FULL_BOARD, 2), board("c", FULL_BOARD, 2), board("d", REMAINDER_BOARD, 2),
                    board("old", FULL_BOARD, 1).append("typesettingId", "older-batch"),
                    board("old2", FULL_BOARD, 1).append("typesettingId", "older-batch"),
                    board("foreign", FULL_BOARD, 1).append("manufacturerMetaId", "other"),
                    board("other", FULL_BOARD, 1).append("orderId", "other"),
                    board("deleted", FULL_BOARD, 1).append("deleteAt", new Date()),
                    board("ganged", FULL_BOARD, 1).append("gangedSections", List.of(new Document("sourceResultId", "a")))));

            var positions = service.parcelBoardPositions("factory", List.of("order"), List.of(1, 2));
            assertEquals(Map.of("b", 1, "z", 2, "a", 3, "c", 1, "y", 2, "d", 3, "old", 1, "old2", 2), positions);
            assertEquals(Map.of("c", 1, "y", 2, "d", 3),
                    service.parcelBoardPositions("factory", List.of("order"), List.of(2)));

            mongo.getCollection("typesettingResult").updateOne(new Document("_id", "c"),
                    new Document("$set", new Document("deleteAt", new Date())));
            assertEquals(Map.of("d", 3), service.parcelBoardPositions("factory", List.of("order"), List.of(2)));
        } finally {
            server.shutdownNow();
        }
    }

    private Document board(String id, String type, int box) {
        return new Document("_id", id).append("manufacturerMetaId", "factory").append("orderId", "order")
                .append("typesettingId", "batch").append("parcelNumber", box).append("boardType", type)
                .append("boardParcel", new Document("boxIndex", box).append("boxCount", 2)
                        .append("fullCount", 2).append("remainderCount", 1).append("packagingBoxId", "same-spec")
                        .append("lengthMm", 600).append("widthMm", 1200).append("heightMm", 50));
    }
}
