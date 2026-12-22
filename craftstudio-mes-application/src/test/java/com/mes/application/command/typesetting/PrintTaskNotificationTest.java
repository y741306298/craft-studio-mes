package com.mes.application.command.typesetting;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.mes.domain.manufacturer.typesetting.service.TypesettingPrintTaskService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.alibaba.fastjson2.JSON;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.MessageQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.apache.rocketmq.spring.support.RocketMQHeaders;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PrintTaskNotificationTest {
    private final AppTypesettingService service = new AppTypesettingService();
    private final TypesettingPrintTaskService tasks = mock(TypesettingPrintTaskService.class);
    private final RocketMQTemplate mq = mock(RocketMQTemplate.class);
    private final Logger logger = (Logger) LoggerFactory.getLogger(AppTypesettingService.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "typesettingPrintTaskService", tasks);
        ReflectionTestUtils.setField(service, "rocketMQTemplate", mq);
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void detachLogs() {
        logger.detachAppender(logs);
        logs.stop();
    }

    @Test
    void logsBrokerReceiptWithoutTaskPayload() {
        when(mq.syncSend(eq("typesetting_print_task"), any(Message.class))).thenReturn(receipt(SendStatus.SEND_OK));

        service.savePrintTasksAndNotify(List.of(task("main", "printer-1")));

        assertThat(logs.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.INFO);
            assertThat(event.getFormattedMessage()).contains("topic=typesetting_print_task", "taskId=id-main",
                    "typesettingInfoId=main", "deviceCode=printer-1", "sendStatus=SEND_OK", "msgId=msg-1",
                    "offsetMsgId=offset-1", "broker-a", "queueId=3", "queueOffset=42")
                    .doesNotContain("main.json");
        });
    }

    @Test
    void reportsUnconfirmedSendsAndContinuesWithRemainingDevicesWithoutResending() {
        when(mq.syncSend(eq("typesetting_print_task"), any(Message.class)))
                .thenReturn(receipt(SendStatus.FLUSH_DISK_TIMEOUT), null, receipt(SendStatus.SEND_OK));

        saveTask();

        verify(mq, times(3)).syncSend(eq("typesetting_print_task"), any(Message.class));
        assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.ERROR)
                .extracting(ILoggingEvent::getFormattedMessage)
                .anySatisfy(line -> assertThat(line).contains("printer-1", "FLUSH_DISK_TIMEOUT", "msgId=msg-1"))
                .anySatisfy(line -> assertThat(line).contains("cutter-1", "未返回发送结果"));
        assertThat(logs.list).anySatisfy(event ->
                assertThat(event.getFormattedMessage()).contains("cutter-2", "sendStatus=SEND_OK"));
    }

    @Test
    void explainsSkippedNotifications() {
        service.savePrintTasksAndNotify(List.of());
        service.savePrintTasksAndNotify(List.of(task("empty"), task("blank", " ")));
        ReflectionTestUtils.setField(service, "rocketMQTemplate", null);
        service.savePrintTasksAndNotify(List.of(task("main", "printer-1")));

        verifyNoInteractions(mq);
        assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.WARN)
                .extracting(ILoggingEvent::getFormattedMessage)
                .anySatisfy(line -> assertThat(line).contains("打印任务列表为空"))
                .anySatisfy(line -> assertThat(line).contains("无目标设备", "taskId=id-empty"))
                .anySatisfy(line -> assertThat(line).contains("设备编号为空", "taskId=id-blank"))
                .anySatisfy(line -> assertThat(line).contains("RocketMQ 未配置", "typesettingInfoId=main"));
    }

    private SendResult receipt(SendStatus status) {
        return new SendResult(status, "msg-1", "offset-1", new MessageQueue("typesetting_print_task", "broker-a", 3), 42);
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
    void mergesMarksIntoMessageImagesWithoutChangingSavedTask() {
        TypesettingPrintTask task = task("main", "printer-1", "printer-2");
        task.getData().setImamges(List.of("image.png", "shared.png"));
        task.getData().setMarks(List.of("mark.png", "shared.png", " ", "mark.png"));

        service.savePrintTasksAndNotify(List.of(task));

        verify(tasks).saveOrUpdate(task);
        var messages = ArgumentCaptor.forClass(Message.class);
        verify(mq, times(2)).syncSend(eq("typesetting_print_task"), messages.capture());
        for (Message<?> message : messages.getAllValues()) {
            TypesettingPrintTask body = JSON.parseObject((String) message.getPayload(), TypesettingPrintTask.class);
            assertThat(body.getId()).isEqualTo(task.getId());
            assertThat(body.getData().getImamges()).containsExactly("image.png", "shared.png", "mark.png");
            assertThat(body.getData().getMarks()).isEqualTo(task.getData().getMarks());
            assertThat(body.getData().getJsons()).containsExactly("main.json");
        }
        assertThat(task.getData().getImamges()).containsExactly("image.png", "shared.png");
        assertThat(task.getData().getMarks()).containsExactly("mark.png", "shared.png", " ", "mark.png");
    }

    @Test
    void sendsMarksAsImagesWhenImageListIsMissing() {
        TypesettingPrintTask task = task("main", "printer-1");
        task.getData().setMarks(List.of("mark.png"));

        service.savePrintTasksAndNotify(List.of(task));

        var message = ArgumentCaptor.forClass(Message.class);
        verify(mq).syncSend(eq("typesetting_print_task"), message.capture());
        TypesettingPrintTask body = JSON.parseObject((String) message.getValue().getPayload(), TypesettingPrintTask.class);
        assertThat(body.getData().getImamges()).containsExactly("mark.png");
        assertThat(task.getData().getImamges()).isNull();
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
