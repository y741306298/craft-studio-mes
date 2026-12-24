package com.mes.infra.dal.delivery.packagingBox;

import com.mes.domain.delivery.packagingBox.service.PackagingBoxService;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.service.BoardPacking;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.BoardParcel;
import com.mes.infra.dal.manufacurer.typesettingResult.TypesettingResultRepositoryImp;
import com.mongodb.client.MongoClients;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PackagingBoxRepositoryTest {
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void legacyPendingSingleUsesFactoryBoxesAndPersistsThePlanForBothSidesAndRetries(boolean singlePiece) {
        var server = new MongoServer(new MemoryBackend());
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false")) {
            var mongo = new MongoTemplate(client, "single_remainders");
            var boxes = new PackagingBoxRepositoryImp();
            var layouts = new TypesettingResultRepositoryImp();
            ReflectionTestUtils.setField(boxes, "mongoTemplate", mongo);
            ReflectionTestUtils.setField(layouts, "mongoTemplate", mongo);
            var service = new TypesettingResultService(layouts, null);
            var id = new ObjectId();
            mongo.getCollection("packaging_box").insertMany(List.of(
                    box("factory", "20.00").append("boxLength", "400.0").append("boxWidth", "1000").append("_id", id),
                    box("other", "20"), box("factory", "20").append("deleteAt", new Date()),
                    box("factory", "25"), box("factory", "200")));
            var candidates = new PackagingBoxService(boxes).findActiveByHeight("factory", BoardPacking.SINGLE_BOX_HEIGHT_MM);
            assertEquals(1, candidates.size());
            mongo.getCollection("typesettingResult").insertOne(new Document("_id", "pending")
                    .append("manufacturerMetaId", "factory").append("templateCode", "1/1").append("singleBoard", singlePiece)
                    .append("boardType", "残版").append("status", "pending_ganging").append("backFold", "NONE")
                    .append("element", new Document("width", 1200).append("height", 800)
                            .append("nestedSvg", "a.svg").append("nestedMirrorSvg", "b.svg")));
            var sources = service.findGangingSourceInfos("factory", List.of("pending"));
            service.packPendingSingles(sources, () -> candidates);
            var expected = new BoardParcel(1, 1, 400, 1000, 20, 0, 1, id.toHexString());
            assertEquals(expected, sources.getFirst().getBoardParcel());
            assertEquals(41, service.resolveGangingParcelNumber(sources.getFirst(), () -> 41));

            var retry = service.findGangingSourceInfos("factory", List.of("pending"));
            service.packPendingSingles(retry, () -> fail("已选箱的来源不能重复匹配"));
            var source = retry.getFirst();
            assertEquals(expected, source.getBoardParcel());
            assertEquals(BackFold.FOUR_VERTICAL, source.getBackFold());
            assertEquals("b.svg", source.getElement().getNestedMirrorSvg());
            assertEquals(41, service.resolveGangingParcelNumber(source, () -> fail("重复领号")));
            assertThrows(IllegalStateException.class, () -> layouts.assignSingleRemainderPacking(
                    "factory", "pending", expected, BackFold.FOUR));
        } finally {
            server.shutdownNow();
        }
    }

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
