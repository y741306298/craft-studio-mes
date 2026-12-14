package com.mes.interfaces.api.platform.manufacturerSide.manufacturer;

import com.mes.application.command.auth.AppConfigLoginService;
import com.mes.application.command.auth.AppLoginService;
import com.mes.application.command.manufacturerMeta.AppManufacturerDeviceCfgService;
import com.mes.domain.manufacturer.manufacturerMeta.entity.ManufacturerDeviceCfg;
import com.mes.domain.manufacturer.manufacturerMeta.service.ManufacturerDeviceCfgService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingPrintTaskRepository;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData;
import com.mes.interfaces.api.config.ConfigSideAuthInterceptor;
import com.mes.interfaces.api.config.CorsConfig;
import com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DevicePltClaimControllerTest {
    private static final String BODY = "{\"machine\":{\"id\":\"cfg\",\"version\":1}}";
    private static final String API = "/api/{side}/deviceCfg/factory/task";
    private final TypesettingPrintTaskRepository tasks = mock(TypesettingPrintTaskRepository.class);
    private final ManufacturerDeviceCfg cfg = new ManufacturerDeviceCfg();
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        cfg.setBound(true);
        cfg.setBoundVersion(1);
        cfg.setManufacturerMetaId("factory");
        cfg.setDeviceCode("C1");
        cfg.setDeviceInfoId("id1");
        var devices = mock(ManufacturerDeviceCfgService.class);
        when(devices.findById("cfg")).thenReturn(cfg);
        var service = new AppManufacturerDeviceCfgService();
        ReflectionTestUtils.setField(service, "domainDeviceCfgService", devices);
        ReflectionTestUtils.setField(service, "typesettingPrintTaskRepository", tasks);
        var manufacturer = new ManufacturerDeviceCfgController();
        var config = new com.mes.interfaces.api.platform.configSide.manufacturerMeta.ManufacturerDeviceCfgController();
        ReflectionTestUtils.setField(manufacturer, "appDeviceCfgService", service);
        ReflectionTestUtils.setField(config, "appDeviceCfgService", service);

        var registry = new InterceptorRegistry() {
            HandlerInterceptor[] handlers() {
                return getInterceptors().toArray(HandlerInterceptor[]::new);
            }
        };
        new CorsConfig(new ManufacturerSideAuthInterceptor(mock(AppLoginService.class)),
                new ConfigSideAuthInterceptor(mock(AppConfigLoginService.class))).addInterceptors(registry);
        mvc = MockMvcBuilders.standaloneSetup(manufacturer, config).addInterceptors(registry.handlers()).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"manufacturerSide", "configSide"})
    void claimsJustPltsForTheBoundDevice(String side) throws Exception {
        var task = task();
        when(tasks.findPendingForDevice("factory", "C1", true)).thenReturn(List.of(task));
        when(tasks.updatePendingTargets(task, List.of("C1", "C2"))).thenReturn(true);
        var request = post(API + "/plt/claim", side).contentType("application/json").content(BODY);
        if ("configSide".equals(side)) {
            request.header("Authorization", "Bearer config-test");
        }
        mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.length()").value(1)).andExpect(jsonPath("$.data[0].id").value("plate"))
                .andExpect(jsonPath("$.data[0].plts.length()").value(2))
                .andExpect(jsonPath("$.data[0].plts[1]").value("reverse.plt"))
                .andExpect(jsonPath("$.data[0].imamges").isEmpty()).andExpect(jsonPath("$.data[0].jsons").isEmpty());
        assertEquals(List.of("C2"), task.getDeviceCode());
        assertEquals(List.of("id2"), task.getDeviceInfoId());
        assertEquals("待领取", task.getStatus());
        verify(tasks, never()).findPendingForDevice(any(), any(), eq(false));
    }

    @Test
    void validatesConfigLoginAndMachineVersionBeforeClaiming() throws Exception {
        mvc.perform(post(API + "/plt/claim", "configSide").contentType("application/json").content(BODY))
                .andExpect(status().isUnauthorized());
        cfg.setBoundVersion(2);
        mvc.perform(post(API + "/plt/claim", "manufacturerSide").contentType("application/json").content(BODY))
                .andExpect(jsonPath("$.code").value(409));
        mvc.perform(post(API + "/plt/claim", "configSide").header("Authorization", "Bearer config-test")
                        .contentType("application/json").content(BODY))
                .andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(tasks);
    }

    @Test
    void returnsNothingOnLostClaimAndKeepsTheOriginalRouteForAllFiles() throws Exception {
        when(tasks.findPendingForDevice("factory", "C1", true)).thenReturn(List.of(task()));
        mvc.perform(post(API + "/plt/claim", "manufacturerSide").contentType("application/json").content(BODY))
                .andExpect(jsonPath("$.data").isEmpty());
        var all = task();
        all.setDeviceCode(List.of("C1"));
        all.setDeviceInfoId(List.of("id1"));
        when(tasks.findPendingForDevice("factory", "C1", false)).thenReturn(List.of(all));
        when(tasks.updatePendingTargets(all, List.of("C1"))).thenReturn(true);
        mvc.perform(post(API + "/claim", "manufacturerSide").contentType("application/json").content(BODY))
                .andExpect(jsonPath("$.data[0].imamges.length()").value(2))
                .andExpect(jsonPath("$.data[0].jsons[0]").value("print.json"));
        assertEquals("已领取", all.getStatus());
    }

    private TypesettingPrintTask task() {
        var task = new TypesettingPrintTask();
        task.setTypesettingCode("plate");
        task.setTypesettingInfoId("batch_plt");
        task.setDeviceCode(List.of("C1", "C2"));
        task.setDeviceInfoId(List.of("id1", "id2"));
        task.setStatus("待领取");
        var data = new TypesettingDownloadTaskData();
        data.setImamges(List.of("print.png"));
        data.setJsons(List.of("print.json"));
        data.setMarks(List.of("mark.png"));
        data.setPlts(List.of("front.plt", "", "reverse.plt", "front.plt"));
        task.setData(data);
        return task;
    }
}
