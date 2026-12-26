package com.mes.application.command.typesetting;

import com.mes.application.command.api.AlgorithmCoreApiService;
import com.mes.application.command.api.req.NestingRequest;
import com.mes.application.command.api.vo.CallbackConfig;
import com.mes.infra.config.RestTemplateConfig;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

class LayoutSubmissionTimeoutTest {
    @Test void readTimeoutIsUncertainAndDoesNotTriggerResubmission() throws Exception {
        var service = new AlgorithmCoreApiService();
        var http = new RestTemplateConfig().layoutRestTemplate(500, 300);
        setField(service, "layoutRestTemplate", http);
        var request = new NestingRequest();
        var manifest = new NestingRequest.NestManifest();
        manifest.setContainers(List.of(new NestingRequest.Container()));
        manifest.setElements(List.of(new NestingRequest.Element()));
        request.setNestManifest(manifest);
        var callback = new CallbackConfig();
        callback.setCallbackUrl("http://localhost/unused");
        request.setCallbackConfig(callback);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var release = new CountDownLatch(1);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                calls.incrementAndGet();
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        try {
            setField(service, "nestFilesUrl", "http://127.0.0.1:" + server.getAddress().getPort() + "/");
            var error = assertThrows(RuntimeException.class, () -> service.generateTestNestedFilesAsync(request));
            assertFalse(error instanceof AlgorithmCoreApiService.LayoutSubmissionRejected);
            var io = assertInstanceOf(ResourceAccessException.class, error.getCause());
            assertInstanceOf(SocketTimeoutException.class, io.getMostSpecificCause());
            assertEquals(1, calls.get());
        } finally {
            release.countDown();
            server.stop(0);
        }
    }
}
