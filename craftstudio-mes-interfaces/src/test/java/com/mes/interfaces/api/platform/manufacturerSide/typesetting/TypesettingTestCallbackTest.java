package com.mes.interfaces.api.platform.manufacturerSide.typesetting;

import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TypesettingTestCallbackTest {

    @Test
    void returnsTheFullCallbackToTheTestCallerWithoutInvokingProductionCallbackHandling() throws Exception {
        AppTypesettingService service = mock(AppTypesettingService.class);
        TypesettingController controller = new TypesettingController();
        ReflectionTestUtils.setField(controller, "appTypesettingService", service);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();

        String basePath = "/api/manufacturerSide/typesetting";
        MvcResult testRequest = mvc.perform(post(basePath + "/test/normalizedShapedLayout")
                        .param("orderId", "order-1")
                        .requestAttr(ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, "factory"))
                .andExpect(request().asyncStarted())
                .andReturn();
        ArgumentCaptor<String> requestId = ArgumentCaptor.forClass(String.class);
        verify(service).testNormalizedShapedLayout(eq("order-1"), requestId.capture(), eq("factory"));

        String callback = """
                {"id":"%s","status":"success","results":[{"nestedSvg":"layout.svg","algorithmDetail":123}]}
                """.formatted(requestId.getValue());
        mvc.perform(post(basePath + "/callback/generate_nested_files/test")
                        .contentType(MediaType.APPLICATION_JSON).content(callback))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.results[0].algorithmDetail").value(123));

        mvc.perform(asyncDispatch(testRequest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(requestId.getValue()))
                .andExpect(jsonPath("$.data.results[0].nestedSvg").value("layout.svg"))
                .andExpect(jsonPath("$.data.results[0].algorithmDetail").value(123));
        verifyNoMoreInteractions(service);
    }
}
