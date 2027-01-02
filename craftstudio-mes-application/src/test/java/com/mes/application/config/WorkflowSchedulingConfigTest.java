package com.mes.application.config;

import com.mes.application.command.graphics.GraphicsWorkflowService;
import com.mes.application.command.order.AppPreOrderLabelTaskService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

class WorkflowSchedulingConfigTest {
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class Scheduling {}

    @Test void blockedPreOrderBatchLeavesDispatchAndDefaultSchedulerFree() {
        new ApplicationContextRunner()
                .withUserConfiguration(Scheduling.class, WorkflowSchedulingConfig.class)
                .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
                .withPropertyValues("spring.task.scheduling.thread-name-prefix=default-test-")
                .run(context -> {
                    var release = new CountDownLatch(1);
                    var label = new CompletableFuture<String>();
                    var dispatch = new CompletableFuture<String>();
                    var heartbeat = new CompletableFuture<String>();
                    var review = new CompletableFuture<String>();
                    var labels = mock(AppPreOrderLabelTaskService.class);
                    var workflows = mock(GraphicsWorkflowService.class);
                    doAnswer(call -> {
                        label.complete(Thread.currentThread().getName());
                        release.await(15, TimeUnit.SECONDS);
                        return null;
                    }).when(labels).processPendingPreOrderLabelTasks();
                    doAnswer(call -> {
                        dispatch.complete(Thread.currentThread().getName());
                        return null;
                    }).when(workflows).dispatch();
                    doAnswer(call -> {
                        heartbeat.complete(Thread.currentThread().getName());
                        return null;
                    }).when(workflows).heartbeat();
                    doAnswer(call -> {
                        review.complete(Thread.currentThread().getName());
                        return null;
                    }).when(workflows).reconcileLayoutSubmissions();

                    // 让 Spring 解析业务类上的真实 @Scheduled 注解，跳过数据库和外部服务注入。
                    var factory = context.getAutowireCapableBeanFactory();
                    try {
                        factory.initializeBean(labels, "labels");
                        assertTrue(label.get(3, TimeUnit.SECONDS).startsWith("mes-preorder-label-"));
                        factory.initializeBean(workflows, "workflows");
                        assertTrue(dispatch.get(3, TimeUnit.SECONDS).startsWith("mes-graphics-dispatch-"));
                        assertTrue(heartbeat.get(3, TimeUnit.SECONDS).startsWith("default-test-"));
                        assertTrue(review.get(3, TimeUnit.SECONDS).startsWith("mes-layout-review-"));
                    } finally {
                        release.countDown();
                    }
                });
    }
}
