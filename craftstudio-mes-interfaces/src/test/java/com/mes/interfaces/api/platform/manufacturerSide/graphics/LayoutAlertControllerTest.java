package com.mes.interfaces.api.platform.manufacturerSide.graphics;

import com.mes.application.command.auth.AppLoginService;
import com.mes.application.command.graphics.GraphicsWorkflowService;
import com.mes.domain.shared.graphics.GraphicsWorkflow;
import com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor;
import com.mes.interfaces.api.handler.ApiControllerHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LayoutAlertControllerTest {
    private static final String URL = "/api/manufacturerSide/graphics/workflows/layout-alerts";
    private final GraphicsWorkflowService workflows = mock(GraphicsWorkflowService.class);
    private final LayoutAlertController controller = new LayoutAlertController(workflows);
    private final MockMvc mvc;

    LayoutAlertControllerTest() {
        var login = mock(AppLoginService.class);
        when(login.getManufacturerMetaIdByToken("valid")).thenReturn("factory");
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .addInterceptors(new ManufacturerSideAuthInterceptor(login))
                .setControllerAdvice(new ApiControllerHandler()).build();
    }

    @AfterEach void close() {
        controller.close();
    }

    private GraphicsWorkflow alert() {
        return new GraphicsWorkflow("cb-1", "factory", "NESTING_CALLBACK", "layout", "FAILED",
                "private", null, "secret", new Date(10), new Date(100), "owner");
    }

    @Test void historyUsesLoggedInFactoryAndOmitsSensitiveFields() throws Exception {
        when(workflows.layoutFailures("factory", null, null)).thenReturn(List.of(alert()));
        mvc.perform(get(URL).param("manufacturerMetaId", "another").header("Authorization","Bearer valid"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].eventId").value("100:cb-1"))
                .andExpect(jsonPath("$.data[0].layoutId").value("layout"))
                .andExpect(jsonPath("$.data[0].stage").value("CALLBACK"))
                .andExpect(jsonPath("$.data[0].payload").doesNotExist())
                .andExpect(jsonPath("$.data[0].error").doesNotExist());
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(get(URL).header("Authorization","Bearer valid").param("after","bad"))
                .andExpect(status().isBadRequest());
        verify(workflows).layoutFailures("factory", null, null);
        verifyNoMoreInteractions(workflows);
    }

    @Test void streamResumesFromLastEventId() throws Exception {
        when(workflows.layoutFailures("factory", new Date(10), "previous")).thenReturn(List.of(alert()));
        var request = mvc.perform(get(URL + "/stream").header("Authorization","Bearer valid")
                        .header("Last-Event-ID","10:previous"))
                .andExpect(header().string("X-Accel-Buffering", "no"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(request().asyncStarted()).andReturn();
        var response = request.getResponse();
        long end = System.nanoTime() + 3_000_000_000L;
        while (!response.getContentAsString(StandardCharsets.UTF_8).contains("CALLBACK") && System.nanoTime() < end) {
            Thread.sleep(10);
        }
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertTrue(body.contains("event:layout-alert"), body);
        assertTrue(body.contains("id:100:cb-1"), body);
        assertTrue(body.contains("CALLBACK"), body);
        assertFalse(body.contains("secret"));
    }
}
