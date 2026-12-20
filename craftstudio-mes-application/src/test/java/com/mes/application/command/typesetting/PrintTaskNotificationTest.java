package com.mes.application.command.typesetting;

import com.mes.domain.manufacturer.typesetting.service.TypesettingPrintTaskService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PrintTaskNotificationTest {
    private final AppTypesettingService service = new AppTypesettingService();
    private final TypesettingPrintTaskService tasks = mock(TypesettingPrintTaskService.class);
    private final RedisTemplate<String, Object> redis = mock(RedisTemplate.class);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "typesettingPrintTaskService", tasks);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);
    }

    @Test
    void notifiesPrinterAndEveryCutterOnceAfterSavingBothTasks() {
        saveTask();

        InOrder order = inOrder(tasks, redis);
        order.verify(tasks, times(2)).saveOrUpdate(any());
        order.verify(redis).convertAndSend("typesetting_print_task", "{\"id\":\"printer-1\"}");
        order.verify(redis).convertAndSend("typesetting_print_task", "{\"id\":\"cutter-1\"}");
        order.verify(redis).convertAndSend("typesetting_print_task", "{\"id\":\"cutter-2\"}");
        verifyNoMoreInteractions(redis);
    }

    @Test
    void doesNotPublishWhenSavingFails() {
        doNothing().doThrow(new IllegalStateException("save failed")).when(tasks).saveOrUpdate(any());

        assertThrows(IllegalStateException.class, this::saveTask);
        verifyNoInteractions(redis);
    }

    @Test
    void notificationFailureDoesNotFailSavedTask() {
        when(redis.convertAndSend("typesetting_print_task", "{\"id\":\"cutter-1\"}")).thenThrow(new IllegalStateException("Redis unavailable"));

        assertDoesNotThrow(this::saveTask);
        verify(tasks, times(2)).saveOrUpdate(any());
        verify(redis).convertAndSend("typesetting_print_task", "{\"id\":\"cutter-2\"}");
    }

    @Test
    void notifiesOnlyPrinterWithoutPlt() {
        service.savePrintTasksAndNotify(List.of(task("printer-1")));
        verify(redis).convertAndSend("typesetting_print_task", "{\"id\":\"printer-1\"}");
        verifyNoMoreInteractions(redis);
    }

    private void saveTask() {
        service.savePrintTasksAndNotify(List.of(task("printer-1"), task("cutter-1", "cutter-2", "cutter-1")));
    }

    private TypesettingPrintTask task(String... codes) {
        TypesettingPrintTask task = new TypesettingPrintTask();
        task.setDeviceCode(List.of(codes));
        return task;
    }
}
