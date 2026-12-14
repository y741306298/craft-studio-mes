package com.mes.interfaces.api.platform.manufacturerSide.manufacturer;

import com.mes.application.command.printingPlate.AppPrintingPlateService;
import com.mes.domain.manufacturer.printingPlate.repository.PrintingPlateRepository;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingPrintTaskRepository;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData;
import com.mes.interfaces.api.handler.ApiControllerHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskType.PLT;
import static com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskType.PRINT;
import static com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GroupDownloadTaskControllerTest {
    private static final String API = "/api/manufacturerSide/deviceCfg/factory/task/group";
    private final PrintingPlateRepository plates = mock(PrintingPlateRepository.class);
    private final TypesettingPrintTaskRepository tasks = mock(TypesettingPrintTaskRepository.class);
    private final List<String> ids = List.of("b", "missing", "a");
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        var service = new AppPrintingPlateService(plates, null, null, null, tasks);
        mvc = MockMvcBuilders.standaloneSetup(new GroupDownloadTaskController(service))
                .setControllerAdvice(new ApiControllerHandler()).build();
        when(plates.findGroupPlateIds("factory", "g")).thenReturn(ids);
    }

    @Test
    void claimsSeparateKindsAndUsesGroupOrderAndPlateIds() throws Exception {
        when(tasks.claimForPlates("factory", ids, PRINT)).thenReturn(List.of(task("a"), task("b"), task("a")));
        when(tasks.claimForPlates("factory", ids, PLT)).thenReturn(List.of(task("a")));
        mvc.perform(post(API + "/print/claim").requestAttr(MANUFACTURER_META_ID_ATTRIBUTE, "factory")
                        .contentType("application/json").content("{\"groupId\":\" g \"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value("b"))
                .andExpect(jsonPath("$.data[1].id").value("a"))
                .andExpect(jsonPath("$.data[1].imamges.length()").value(2))
                .andExpect(jsonPath("$.data[1].imamges[1]").value("mark.png"))
                .andExpect(jsonPath("$.data[1].jsons[0]").value("a.json"))
                .andExpect(jsonPath("$.data[1].plts").isEmpty());
        mvc.perform(post(API + "/plt/claim").requestAttr(MANUFACTURER_META_ID_ATTRIBUTE, "factory")
                        .contentType("application/json").content("{\"groupId\":\"g\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].plts[1]").value("reverse.plt"))
                .andExpect(jsonPath("$.data[0].imamges").isEmpty()).andExpect(jsonPath("$.data[0].jsons").isEmpty());
        verify(tasks).claimForPlates("factory", ids, PRINT);
        verify(tasks).claimForPlates("factory", ids, PLT);
        verifyNoMoreInteractions(tasks);
    }

    @Test
    void downloadsCanBeRepeatedWithoutClaiming() throws Exception {
        when(tasks.findForPlates("factory", ids, PRINT)).thenReturn(List.of(task("b")));
        when(tasks.findForPlates("factory", ids, PLT)).thenReturn(List.of(task("b")));
        for (int i = 0; i < 2; i++) {
            mvc.perform(get(API + "/print/download").param("groupId", "g")
                            .requestAttr(MANUFACTURER_META_ID_ATTRIBUTE, "factory"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].jsons[0]").value("b.json"))
                    .andExpect(jsonPath("$.data[0].plts").isEmpty());
            mvc.perform(get(API + "/plt/download").param("groupId", "g")
                            .requestAttr(MANUFACTURER_META_ID_ATTRIBUTE, "factory"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].plts[0]").value("b.plt"))
                    .andExpect(jsonPath("$.data[0].jsons").isEmpty());
        }
        verify(tasks, times(2)).findForPlates("factory", ids, PRINT);
        verify(tasks, times(2)).findForPlates("factory", ids, PLT);
        verifyNoMoreInteractions(tasks);
    }

    @Test
    void validatesGroupAndFactoryBeforeQueryingTasks() throws Exception {
        mvc.perform(post(API + "/print/claim").requestAttr(MANUFACTURER_META_ID_ATTRIBUTE, "factory")
                        .contentType("application/json").content("{\"groupId\":\"  \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(API + "/plt/download").requestAttr(MANUFACTURER_META_ID_ATTRIBUTE, "factory"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(API + "/print/download").param("groupId", "g")).andExpect(status().isBadRequest());
        mvc.perform(post(API + "/plt/claim").requestAttr(MANUFACTURER_META_ID_ATTRIBUTE, "other")
                        .contentType("application/json").content("{\"groupId\":\"g\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        verify(plates).findGroupPlateIds("other", "g");
        verifyNoMoreInteractions(plates);
        verifyNoInteractions(tasks);
    }

    private TypesettingPrintTask task(String id) {
        var task = new TypesettingPrintTask();
        task.setTypesettingCode(id);
        var data = new TypesettingDownloadTaskData();
        data.setId("batch");
        data.setImamges(List.of("img.png"));
        data.setMarks(List.of("mark.png"));
        data.setJsons(List.of(id + ".json"));
        data.setPlts(List.of(id + ".plt", "reverse.plt"));
        task.setData(data);
        return task;
    }
}
