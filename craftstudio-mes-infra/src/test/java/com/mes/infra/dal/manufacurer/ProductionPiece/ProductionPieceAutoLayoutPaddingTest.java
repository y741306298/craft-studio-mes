package com.mes.infra.dal.manufacurer.ProductionPiece;

import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mongodb.client.MongoClients;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import org.bson.Document;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProductionPieceAutoLayoutPaddingTest {
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void savesDimensionsAndMaskTogetherWithoutOverwritingNodeQuantities(boolean existingMask) {
        MongoServer server = new MongoServer(new MemoryBackend());
        var address = server.bind();
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + address.getPort() + "/?retryWrites=false")) {
            MongoTemplate mongo = new MongoTemplate(client, "auto_layout_padding");
            ProductionPieceRepositoryImp repository = new ProductionPieceRepositoryImp();
            ReflectionTestUtils.setField(repository, "mongoTemplate", mongo);
            ProductionPieceService service = new ProductionPieceService();
            ReflectionTestUtils.setField(service, "productionPieceRepository", repository);

            String original = "https://example.test/source.svg";
            String expanded = "https://example.test/padded.svg";
            var flow = new Document("nodes", List.of(new Document("nodeId", "NODE_TYPESETTING_IN_PROGRESS")
                    .append("pieceQuantity", 1)));
            mongo.insert(new Document("_id", "piece").append("productionPieceId", "PP")
                    .append("width", 55D).append("height", 65D).append("trueWidth", 55D)
                    .append("routeSvg", original).append("procedureFlow", flow)
                    .append("maskImageFile", existingMask ? new Document("rawFile", original)
                            .append("name", "mask.svg") : null), "productionPiece");
            var piece = repository.findById("piece");
            var stale = repository.findById("piece");

            service.saveAutoLayoutPadding(piece, 60D, 80D, expanded, 200);

            var saved = repository.findById("piece");
            assertEquals(60D, saved.getWidth());
            assertEquals(80D, saved.getHeight());
            assertEquals(60D, saved.getTrueWidth());
            assertEquals(expanded, saved.getRouteSvg());
            assertEquals(expanded, saved.getAutoLayoutPaddedSvg());
            var mask = saved.getMaskImageFile();
            assertEquals(expanded, mask.getRawFile());
            assertEquals(expanded, mask.getFilePreview().getRaw());
            assertEquals(expanded, mask.getFilePreview().getPreview());
            assertEquals(expanded, mask.getFilePreview().getThumbnail());
            assertEquals(200, mask.getSizeInBytes());
            assertEquals(existingMask ? "mask.svg" : null, mask.getName());
            assertEquals(1, saved.getProcedureFlow().getNodes().getFirst().getPieceQuantity());
            assertThrows(IllegalStateException.class,
                    () -> service.saveAutoLayoutPadding(stale, 100D, 120D, "https://example.test/stale.svg", 300));
            assertEquals(expanded, repository.findById("piece").getMaskImageFile().getRawFile());
        } finally {
            server.shutdownNow();
        }
    }
}
