package com.mes.infra.dal.manufacurer.typesettingResult;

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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PrintingPlateListRepositoryTest {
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

    private Document layout(Object id) {
        return new Document("_id", id).append("manufacturerMetaId", "factory");
    }
}
