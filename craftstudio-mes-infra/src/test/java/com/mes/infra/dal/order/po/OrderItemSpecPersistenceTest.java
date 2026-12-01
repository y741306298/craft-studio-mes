package com.mes.infra.dal.order.po;

import com.alibaba.fastjson2.JSON;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderPreprocessingService;
import com.mes.infra.base.BasePO;
import com.piliofpala.craftstudio.shared.application.product.mtoproduct.dto.MTOProductSpecDTO;
import com.piliofpala.craftstudio.shared.application.product.mtoproduct.dto.MTOProductSpecDTO.ProcessParamConfigDTO;
import com.piliofpala.craftstudio.shared.domain.imgedit.vo.EditableImageFile;
import com.piliofpala.craftstudio.shared.domain.imgedit.vo.components.Image;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.params.FileAssetParam;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.params.LinesParam;
import com.piliofpala.craftstudio.shared.domain.product.processmeta.ProcessParamMetaPresetType;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

class OrderItemSpecPersistenceTest {
    @Test
    void persistsLineParametersAndEditableImageInOrderItemAndProcedureFlow() {
        MTOProductSpecDTO product = JSON.parseObject("""
                {"processFlow":{"rootProcess":{
                  "processMetaId":"slot-process",
                  "paramConfigs":[
                    {"param":{
                      "type":"LINES", "processParamMetaId":"slot-param",
                      "processParamMetaSnapshot":{"name":"背部开槽","presetType":"BACK_SLOT"},
                      "lines":[{"start":{"x":12.5,"y":0},"end":{"x":36,"y":14.75}}]
                    }},
                    {"param":{
                      "type":"ASSET",
                      "processParamMetaSnapshot":{"name":"画面","presetType":"ROOT"},
                      "file":{"name":"design.png","mimeType":"image/png","sizeInBytes":100,
                              "imageProperties":{},"filePreview":{"raw":"design.png"},
                              "editDraft":{"components":[{"remark":"图片占位"}]}}
                    }}
                  ],
                  "next":{"processMetaId":"scoring-process","paramConfigs":[{"param":{
                    "type":"LINES", "processParamMetaId":"scoring-param",
                    "processParamMetaSnapshot":{"name":"背部划切","presetType":"BACK_SCORING"},
                    "lines":[{"start":{"x":2,"y":0},"end":{"x":7,"y":1}}]
                  }}]}
                }}}
                """, MTOProductSpecDTO.class);
        OrderItem orderItem = new OrderItem();
        orderItem.setMtoProduct(product);
        orderItem.setProcedureFlow(new OrderPreprocessingService().convertProcessFlowToProcedureFlow(product));

        var converter = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, new MongoMappingContext());
        converter.afterPropertiesSet();
        Document document = new Document();
        converter.write(BasePO.fromDO(orderItem, OrderItemPo.class), document);
        OrderItem restored = converter.read(OrderItemPo.class, Document.parse(document.toJson())).toDO();

        var rootProcess = restored.getMtoProduct().getProcessFlow().getRootProcess();
        assertSlot(rootProcess.getParamConfigs().get(0));
        assertImage(rootProcess.getParamConfigs().get(1));
        assertScoring(rootProcess.getNext().getParamConfigs().get(0));

        var nodes = restored.getProcedureFlow().getNodes();
        assertSlot(nodes.get(0).getParamConfigs().get(0));
        assertImage(nodes.get(0).getParamConfigs().get(1));
        assertScoring(nodes.get(1).getParamConfigs().get(0));
    }

    private static void assertSlot(ProcessParamConfigDTO config) {
        var parameter = assertInstanceOf(LinesParam.class, config.getParam().toDO());
        assertEquals("slot-param", parameter.getProcessParamMetaId());
        assertEquals(ProcessParamMetaPresetType.BACK_SLOT, parameter.getProcessParamMetaSnapshot().getPresetType());
        var line = parameter.getLines().get(0);
        assertEquals(12.5f, line.getStart().getX());
        assertEquals(0f, line.getStart().getY());
        assertEquals(36f, line.getEnd().getX());
        assertEquals(14.75f, line.getEnd().getY());
    }

    private static void assertScoring(ProcessParamConfigDTO config) {
        var parameter = assertInstanceOf(LinesParam.class, config.getParam().toDO());
        assertEquals("scoring-param", parameter.getProcessParamMetaId());
        assertEquals(ProcessParamMetaPresetType.BACK_SCORING, parameter.getProcessParamMetaSnapshot().getPresetType());
        assertEquals(7f, parameter.getLines().get(0).getEnd().getX());
    }

    private static void assertImage(ProcessParamConfigDTO config) {
        var parameter = assertInstanceOf(FileAssetParam.class, config.getParam().toDO());
        var editableFile = assertInstanceOf(EditableImageFile.class, parameter.getFile());
        assertEquals("image/png", editableFile.getMimeType());
        var image = assertInstanceOf(Image.class, editableFile.getEditDraft().getComponents().get(0));
        assertEquals("图片占位", image.getRemark());
        assertNull(image.getFile());
    }
}
