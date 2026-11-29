package com.mes.application.command.typesetting;

import com.mes.application.command.api.ProductCoreApiService;
import com.mes.application.command.api.resp.MaterialDevelopedSizeResponse;
import com.mes.application.command.typesetting.enums.TypesettingSourceType;
import com.mes.application.command.typesetting.vo.TypesettingLayoutSpecVO;
import com.mes.application.command.typesetting.vo.TypesettingProductionPieceVO;
import com.mes.application.dto.req.typesetting.LayoutConfirmRequest;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.entity.LayoutSpec;
import com.mes.domain.manufacturer.typesetting.entity.ManufacturerLayoutSpecBinding;
import com.mes.domain.manufacturer.typesetting.enums.LayoutSpecUseType;
import com.mes.domain.manufacturer.typesetting.service.LayoutSpecService;
import com.mes.domain.manufacturer.typesetting.vo.ManufacturerLayoutSpec;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AppTypesettingLayoutSpecTest {
    private final LayoutSpecService layoutSpecService = mock(LayoutSpecService.class);
    private final ProductCoreApiService productCoreApiService = mock(ProductCoreApiService.class);
    private final AppTypesettingService service = new AppTypesettingService();

    AppTypesettingLayoutSpecTest() {
        ReflectionTestUtils.setField(service, "layoutSpecService", layoutSpecService);
        ReflectionTestUtils.setField(service, "productCoreApiService", productCoreApiService);
        ReflectionTestUtils.setField(service, "productionPieceService", mock(ProductionPieceService.class));
    }

    @Test
    void coverBoardPartsUseEnabledFactorySpecs() {
        when(layoutSpecService.listBindings("factory-1", LayoutSpecUseType.COVER_BOARD, true))
                .thenReturn(List.of(binding("工厂规格", 900, 2440)));

        assertEquals(List.of(new TypesettingLayoutSpecVO("工厂规格", 900, 2440)),
                service.listLayoutSpecs(request(TypesettingSourceType.PART, "覆板")));
        verifyNoInteractions(productCoreApiService);
    }

    @Test
    void coverBoardPartsReturnNoChoicesWhenFactoryHasNoEnabledSpecs() {
        when(layoutSpecService.listBindings("factory-1", LayoutSpecUseType.COVER_BOARD, true)).thenReturn(List.of());

        assertTrue(service.listLayoutSpecs(request(TypesettingSourceType.PART, "覆板")).isEmpty());
        verifyNoInteractions(productCoreApiService);
    }

    @Test
    void doubleSidedCoverBoardPartsStillLimitHeightAndDeduplicateByDimensions() {
        when(layoutSpecService.listBindings("factory-1", LayoutSpecUseType.COVER_BOARD, true))
                .thenReturn(List.of(binding("长板", 900, 2440), binding("短板", 900, 2400), binding("另一块板", 800, 2300)));

        assertEquals(List.of(new TypesettingLayoutSpecVO("900*2400", 900, 2400),
                        new TypesettingLayoutSpecVO("另一块板", 800, 2300)),
                service.listLayoutSpecs(request(TypesettingSourceType.PART, "覆板", "双面对裱")));
    }

    @Test
    void ordinaryPartsAndCoverBoardPlatesStillUseDevelopedSizes() {
        MaterialDevelopedSizeResponse size = new MaterialDevelopedSizeResponse();
        size.setWidth(1120.0);
        size.setHeight(3500.0);
        when(productCoreApiService.findDevelopedSizeMapByMaterialId("material-1", "factory-1"))
                .thenReturn(Map.of("size", size));
        var expected = List.of(new TypesettingLayoutSpecVO("1120*3500", 1120, 3500));

        assertEquals(expected, service.listLayoutSpecs(request(TypesettingSourceType.PART, "打印")));
        assertEquals(expected, service.listLayoutSpecs(request(TypesettingSourceType.TYPESETTING, "覆板", "双面对裱")));
        verifyNoInteractions(layoutSpecService);
    }

    private LayoutConfirmRequest request(TypesettingSourceType sourceType, String... nodeNames) {
        MaterialConfig material = mock(MaterialConfig.class);
        when(material.getMaterialId()).thenReturn("material-1");
        ProcedureFlow flow = new ProcedureFlow();
        flow.setNodes(Arrays.stream(nodeNames).map(name -> {
            ProcedureFlowNode node = new ProcedureFlowNode();
            node.setNodeName(name);
            return node;
        }).toList());
        TypesettingProductionPieceVO cell = new TypesettingProductionPieceVO();
        cell.setMaterialConfig(material);
        cell.setSourceType(sourceType.getCode());
        cell.setProcedureFlow(flow);
        LayoutConfirmRequest request = new LayoutConfirmRequest();
        request.setManufacturerMetaId(" factory-1 ");
        request.setTypesettingCells(List.of(cell));
        return request;
    }

    private ManufacturerLayoutSpec binding(String name, int width, int height) {
        LayoutSpec spec = new LayoutSpec();
        spec.setName(name);
        spec.setWidth(width);
        spec.setHeight(height);
        spec.setUseType(LayoutSpecUseType.COVER_BOARD);
        return new ManufacturerLayoutSpec(spec, new ManufacturerLayoutSpecBinding("factory-1", true, 0));
    }
}
