package com.mes.interfaces.api.platform.manufacturerSide.manufacturer;

import com.mes.application.command.manufacturerMeta.AppManufacturerDeviceCfgService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingPrintTaskRepository;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData;
import com.mes.interfaces.api.handler.ApiControllerHandler;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PlatePltDownloadControllerTest {
    @ParameterizedTest
    @ValueSource(strings = {"manufacturerSide", "configSide"})
    void downloadsOnlyTheRequestedPlateWithoutPolling(String side) throws Exception {
        var tasks = mock(TypesettingPrintTaskRepository.class);
        var service = new AppManufacturerDeviceCfgService();
        ReflectionTestUtils.setField(service, "typesettingPrintTaskRepository", tasks);
        Object controller = "manufacturerSide".equals(side) ? new ManufacturerDeviceCfgController()
                : new com.mes.interfaces.api.platform.configSide.manufacturerMeta.ManufacturerDeviceCfgController();
        ReflectionTestUtils.setField(controller, "appDeviceCfgService", service);
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ApiControllerHandler()).build();
        var task = new TypesettingPrintTask();
        var data = new TypesettingDownloadTaskData();
        data.setPlts(List.of("front.plt", " ", "reverse.plt", "front.plt"));
        data.setJsons(List.of("print.json"));
        data.setImamges(List.of("image.png"));
        task.setData(data);
        when(tasks.findPltByCode("plate")).thenReturn(List.of(task));
        String url = "/api/" + side + "/deviceCfg/factory/task/plt/download";
        for (int i = 0; i < 2; i++) {
            mvc.perform(get(url).param("code", " plate ")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.id").value("plate"))
                    .andExpect(jsonPath("$.data.plts.length()").value(2))
                    .andExpect(jsonPath("$.data.plts[1]").value("reverse.plt"))
                    .andExpect(jsonPath("$.data.imamges").isEmpty())
                    .andExpect(jsonPath("$.data.jsons").isEmpty());
        }
        mvc.perform(get(url)).andExpect(status().isBadRequest());
        mvc.perform(get(url).param("code", "missing")).andExpect(status().isBadRequest());
        verify(tasks, times(2)).findPltByCode("plate");
        verify(tasks).findPltByCode("missing");
        verifyNoMoreInteractions(tasks);
    }
}
