package com.mes.interfaces.api.platform.manufacturerSide.manufacturer;

import com.mes.application.command.manufacturerMeta.AppManufacturerDeviceCfgService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingPrintTaskRepository;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData;
import com.mes.interfaces.api.handler.ApiControllerHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Set;

import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PlatePltBatchDownloadControllerTest {
    private static final String URL = "/api/{side}/deviceCfg/factory/task/plt/download/batch";
    private final TypesettingPrintTaskRepository tasks = mock(TypesettingPrintTaskRepository.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var service = new AppManufacturerDeviceCfgService();
        ReflectionTestUtils.setField(service, "typesettingPrintTaskRepository", tasks);
        var manufacturer = new ManufacturerDeviceCfgController();
        var config = new com.mes.interfaces.api.platform.configSide.manufacturerMeta.ManufacturerDeviceCfgController();
        ReflectionTestUtils.setField(manufacturer, "appDeviceCfgService", service);
        ReflectionTestUtils.setField(config, "appDeviceCfgService", service);
        mvc = MockMvcBuilders.standaloneSetup(manufacturer, config)
                .setControllerAdvice(new ApiControllerHandler()).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"manufacturerSide", "configSide"})
    void downloadsAllFilesOncePerPlateInRequestOrder(String side) throws Exception {
        var codes = Set.of("A", "B", "empty", "missing");
        when(tasks.findPltByCodes(codes)).thenReturn(List.of(
                task("A", "front.plt", " "), task("empty", ""), task("B", "front.plt"),
                task("A", "front.plt", "reverse.plt")));

        mvc.perform(post(URL, side).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                [" B ", "missing", "A", "B", "empty"]
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value("B"))
                .andExpect(jsonPath("$.data[0].plts").value(contains("front.plt")))
                .andExpect(jsonPath("$.data[1].id").value("A"))
                .andExpect(jsonPath("$.data[1].plts").value(contains("front.plt", "reverse.plt")))
                .andExpect(jsonPath("$.data[1].imamges").isEmpty())
                .andExpect(jsonPath("$.data[1].jsons").isEmpty());
        verify(tasks).findPltByCodes(codes);
        verifyNoMoreInteractions(tasks);
    }

    @Test
    void returnsEmptyListWhenNoPlateMatches() throws Exception {
        mvc.perform(post(URL, "manufacturerSide").contentType(MediaType.APPLICATION_JSON)
                        .content("[\"missing\"]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "[]", "[\"A\",null]", "[\"  \"]"})
    void rejectsInvalidCodesBeforeQuerying(String body) throws Exception {
        mvc.perform(post(URL, "manufacturerSide").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(tasks);
    }

    private TypesettingPrintTask task(String code, String... plts) {
        var data = new TypesettingDownloadTaskData();
        data.setPlts(List.of(plts));
        data.setImamges(List.of("print.png"));
        data.setJsons(List.of("print.json"));
        var task = new TypesettingPrintTask();
        task.setTypesettingCode(code);
        task.setData(data);
        return task;
    }
}
