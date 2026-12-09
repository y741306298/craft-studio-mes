package com.mes.interfaces.api.test;

import com.mes.application.command.api.resp.FormeGenerationResponse;
import com.mes.application.command.api.resp.NestingResponse;
import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.AppTypesettingService.AutoLayoutResult;
import com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor;
import com.mes.interfaces.api.platform.manufacturerSide.typesettingResult.TypesettingResultController;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TestControllerTest {
    private final AppTypesettingService typesettingService = mock(AppTypesettingService.class);
    private final TypesettingResultController resultController = new TypesettingResultController(typesettingService, null);
    private final StaticListableBeanFactory beans = new StaticListableBeanFactory();

    @Test
    void normalizedPreviewWaitsForTheDedicatedCallback() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller()).build();
        var pending = mvc.perform(post("/api/manufacturerSide/test/normalizedShapedLayout")
                        .param("orderId", "order-1")
                        .requestAttr(ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, "factory"))
                .andExpect(request().asyncStarted())
                .andReturn();
        ArgumentCaptor<String> id = ArgumentCaptor.forClass(String.class);
        verify(typesettingService).testNormalizedShapedLayout(eq("order-1"), id.capture(), eq("factory"));

        mvc.perform(post("/api/manufacturerSide/test/callback/normalized_layout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"%s","status":"success","results":[{"nestedSvg":"layout.svg","algorithmDetail":123}]}
                                """.formatted(id.getValue())))
                .andExpect(status().isOk());

        mvc.perform(asyncDispatch(pending))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.results[0].algorithmDetail").value(123));
        verifyNoMoreInteractions(typesettingService);
    }

    @Test
    void bothOrderLayoutPathsReturnThePersistedBatchReference() throws Exception {
        when(typesettingService.autoNormalizedLayout("order-1", "factory"))
                .thenReturn(new AutoLayoutResult("LAYOUT-1", "factory", "graphics-1"));

        var mvc = MockMvcBuilders.standaloneSetup(controller(), resultController).build();
        for (String path : new String[]{"/api/manufacturerSide/typesettingResult/toLayout",
                "/api/manufacturerSide/test/autoLayout"}) {
            mvc.perform(post(path)
                            .param("orderId", "order-1")
                            .requestAttr(ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, "factory"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.layoutId").value("LAYOUT-1"))
                    .andExpect(jsonPath("$.data.manufacturerMetaId").value("factory"));
        }
        verify(typesettingService, times(2)).autoNormalizedLayout("order-1", "factory");
    }

    @Test
    void autoLayoutCallbackSubmitsTheResultBatchForProcessing() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller()).build();
        mvc.perform(post("/api/manufacturerSide/test/callback/normalized_layout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"LAYOUT-RESULT-test","status":"success","results":[{"nestedSvg":"board.svg","algorithmDetail":123}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("回调已受理"));

        var callback = ArgumentCaptor.forClass(NestingResponse.class);
        verify(typesettingService).handleNormalizedNestingCallback(callback.capture());
        assertEquals("LAYOUT-RESULT-test", callback.getValue().getId());
        assertEquals("board.svg", callback.getValue().getResults().getFirst().getNestedSvg());
        verifyNoMoreInteractions(typesettingService);
    }

    @Test
    void normalizedFormeCallbackUsesItsDedicatedHandler() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller()).build();
        mvc.perform(post("/api/manufacturerSide/test/callback/normalized_forme")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"board#task","status":"success","result":{"formeSvg":"plate.svg"}}
                                """))
                .andExpect(status().isOk());

        var callback = ArgumentCaptor.forClass(FormeGenerationResponse.class);
        verify(typesettingService).handleNormalizedFormeCallback(callback.capture());
        assertEquals("board#task", callback.getValue().getId());
        assertEquals("plate.svg", callback.getValue().getResult().getFormeSvg());
        verifyNoMoreInteractions(typesettingService);
    }

    @Test
    void pythonGangingUsesTheSameServiceForBothConfigSideRoutes() throws Exception {
        CompbusGangingService compbus = mock(CompbusGangingService.class);
        beans.addBean("compbus", compbus);
        var mvc = MockMvcBuilders.standaloneSetup(controller()).build();
        String body = """
                {"firstSvgPath":"https://files.test/1.svg","secondSvgPath":"https://files.test/2.svg","direction":"RIGHT","spacing":5}
                """;
        mvc.perform(post("/api/configSide/test/compbus/gang-up")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        mvc.perform(post("/api/configSide/typesetting/compbus/gang-up")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        verify(compbus, times(2)).gangUp(any(CompbusGangingService.GangingRequest.class), any());
    }

    private TestController controller() {
        return new TestController(typesettingService, resultController, beans.getBeanProvider(CompbusGangingService.class),
                JsonMapper.builder().build());
    }
}
