package com.mes.application.command.orderPreprocessing;

import com.mes.application.command.api.AlgorithmCoreApiService;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.piliofpala.craftstudio.shared.domain.file.vo.ImageFile;
import com.piliofpala.craftstudio.shared.infra.cloud.platforms.alicloud.AliCloudAuthService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ColorWhiteColorProcessTest {
    @ParameterizedTest
    @ValueSource(strings = {"写真板材直喷(水性)", "高清写真板材直喷(水性)-单面"})
    void waitsForConversionThenContinuesWithTheConvertedImage(String name) {
        var service = new AppOrderPreprocessingService();
        var api = mock(AlgorithmCoreApiService.class);
        ReflectionTestUtils.setField(service, "algorithmCoreApiService", api);
        ReflectionTestUtils.setField(service, "aliCloudAuthService", mock(AliCloudAuthService.class));
        ReflectionTestUtils.setField(service, "convertColorWhiteColorCallbackUrl", "https://example.org/callback");
        var item = item(name);
        item.setId("db");
        item.setOrderItemId("item");
        item.setManufacturerId("factory");
        item.setPreprocessRequestId("request");
        var image = new ImageFile();
        image.setRawFile("original.tif");
        item.setProductionImgFile(image);

        assertTrue(item.hasFlatbedIndoorPhotoProcess());
        assertFalse(service.convertColorWhiteColorIfNecessary(item));
        verify(api).convertColorWhiteColorAsync(argThat(request -> "original.tif".equals(request.getImageUrl())));

        image.setRawFile("converted.tif");
        item.setColorWhiteColorDownloadUrl("converted.tif");
        assertTrue(service.convertColorWhiteColorIfNecessary(item));
        verifyNoMoreInteractions(api);
    }

    @ParameterizedTest
    @ValueSource(strings = {"写真板材直喷", "UV写真板材直喷", "写真板材直喷(油性)", "平板户内写真", "弱溶剂彩白彩正喷-单面"})
    void skipsUnrelatedProcesses(String name) {
        assertFalse(AppOrderPreprocessingService.hasColorWhiteColorProcess(item(name)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"弱溶剂彩白彩正喷", "弱溶剂白彩正喷", "弱溶剂彩白正喷", "高清户外彩白彩写真"})
    void keepsExistingExactMatches(String name) {
        assertTrue(AppOrderPreprocessingService.hasColorWhiteColorProcess(item(name)));
    }

    private static OrderItem item(String name) {
        var node = new ProcedureFlowNode();
        node.setNodeName(name);
        var flow = new ProcedureFlow();
        flow.setNodes(List.of(new ProcedureFlowNode(), node));
        var item = new OrderItem();
        item.setProcedureFlow(flow);
        return item;
    }
}
