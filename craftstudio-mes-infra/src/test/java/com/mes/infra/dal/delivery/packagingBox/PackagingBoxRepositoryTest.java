package com.mes.infra.dal.delivery.packagingBox;

import com.mes.domain.delivery.packagingBox.service.PackagingBoxService;
import com.mongodb.client.MongoClients;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PackagingBoxRepositoryTest {
    @Test
    void matchesOnlyOneActiveBoxAtTheSameFactoryAndReturnsItsMongoId() {
        var server = new MongoServer(new MemoryBackend());
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false")) {
            var mongo = new MongoTemplate(client, "boxes");
            var repository = new PackagingBoxRepositoryImp();
            ReflectionTestUtils.setField(repository, "mongoTemplate", mongo);
            var service = new PackagingBoxService(repository);
            var boxes = mongo.getCollection("packaging_box");
            var id = new ObjectId();
            boxes.insertMany(List.of(box("factory", "20").append("_id", id).append("code", "110"),
                    box("factory", "20").append("deleteAt", new Date()),
                    box("other", "20"), box("factory", "20.5"), box("factory", "200"),
                    box("factory", "20").append("boxLength", "598"),
                    box("factory", "20").append("boxWidth", "1000")));
            assertEquals(id.toHexString(), service.requireIdBySize("factory", 600, 1200, 20));
            assertThrows(IllegalArgumentException.class, () -> service.requireIdBySize("factory", 600, 1200, 25));
            boxes.insertOne(box("factory", "20.00").append("boxLength", "600.0"));
            assertThrows(IllegalArgumentException.class, () -> service.requireIdBySize("factory", 600, 1200, 20));
        } finally {
            server.shutdownNow();
        }
    }

    private Document box(String manufacturer, String height) {
        return new Document("manufacturerId", manufacturer).append("boxLength", "600")
                .append("boxWidth", "1200").append("height", height);
    }
}
