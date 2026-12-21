package com.mes.application.command.typesetting;

import com.mes.domain.manufacturer.typesetting.service.TypesettingPrintTaskService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.alibaba.fastjson2.JSON;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.apache.rocketmq.spring.support.RocketMQHeaders;
import org.springframework.messaging.Message;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PrintTaskNotificationTest {
    private final AppTypesettingService service = new AppTypesettingService();
    private final TypesettingPrintTaskService tasks = mock(TypesettingPrintTaskService.class);
    private final RocketMQTemplate mq = mock(RocketMQTemplate.class);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "typesettingPrintTaskService", tasks);
        ReflectionTestUtils.setField(service, "rocketMQTemplate", mq);
    }

    @Test
    void notifiesPrinterAndEveryCutterOnceAfterSavingBothTasks() {
        saveTask();

        InOrder order = inOrder(tasks, mq);
        order.verify(tasks, times(2)).saveOrUpdate(any());
        order.verify(mq).syncSend(eq("typesetting_print_task"), notification("printer-1", "main"));
        order.verify(mq).syncSend(eq("typesetting_print_task"), notification("cutter-1", "main_plt"));
        order.verify(mq).syncSend(eq("typesetting_print_task"), notification("cutter-2", "main_plt"));
        verifyNoMoreInteractions(mq);
    }

    @Test
    void doesNotPublishWhenSavingFails() {
        doNothing().doThrow(new IllegalStateException("save failed")).when(tasks).saveOrUpdate(any());

        assertThrows(IllegalStateException.class, this::saveTask);
        verifyNoInteractions(mq);
    }

    @Test
    void notificationFailureDoesNotFailSavedTask() {
        when(mq.syncSend(eq("typesetting_print_task"), notification("cutter-1", "main_plt"))).thenThrow(new IllegalStateException("RocketMQ unavailable"));

        assertDoesNotThrow(this::saveTask);
        verify(tasks, times(2)).saveOrUpdate(any());
        verify(mq).syncSend(eq("typesetting_print_task"), notification("cutter-2", "main_plt"));
    }

    @Test
    void notifiesOnlyPrinterWithoutPlt() {
        service.savePrintTasksAndNotify(List.of(task("main", "printer-1")));
        verify(mq).syncSend(eq("typesetting_print_task"), notification("printer-1", "main"));
        verifyNoMoreInteractions(mq);
    }

    @Test
    void sameDeviceReceivesBothTaskBodies() {
        service.savePrintTasksAndNotify(List.of(task("main", "device"), task("main_plt", "device")));
        verify(mq).syncSend(eq("typesetting_print_task"), notification("device", "main"));
        verify(mq).syncSend(eq("typesetting_print_task"), notification("device", "main_plt"));
        verifyNoMoreInteractions(mq);
    }

    private Message<?> notification(String code, String layout) {
        return argThat(message -> {
            TypesettingPrintTask body = JSON.parseObject((String) message.getPayload(), TypesettingPrintTask.class);
            return ("typesetting_print_task:" + code).equals(message.getHeaders().get(RocketMQHeaders.KEYS))
                    && ("id-" + layout).equals(body.getId())
                    && layout.equals(body.getTypesettingInfoId())
                    && body.getDeviceCode().contains(code)
                    && List.of(layout + ".json").equals(body.getData().getJsons());
        });
    }

    private void saveTask() {
        service.savePrintTasksAndNotify(List.of(task("main", "printer-1"), task("main_plt", "cutter-1", "cutter-2", "cutter-1")));
    }

    private TypesettingPrintTask task(String layout, String... codes) {
        TypesettingPrintTask task = new TypesettingPrintTask();
        task.setId("id-" + layout);
        task.setTypesettingInfoId(layout);
        task.setDeviceCode(List.of(codes));
        TypesettingDownloadTaskData data = new TypesettingDownloadTaskData();
        data.setJsons(List.of(layout + ".json"));
        task.setData(data);
        return task;
    }
}
