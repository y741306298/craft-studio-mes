package com.mes.application.command.graphics;

import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.vo.LayoutConfirmResult;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.shared.graphics.GraphicsWorkflow;
import com.mes.infra.config.RestTemplateConfig;
import com.mes.infra.dal.graphics.GraphicsWorkflowRepository;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.client.ResourceAccessException;

import java.net.InetSocketAddress;
import java.util.Date;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GraphicsWorkflowIsolationTest {
    private final GraphicsWorkflowRepository jobs = mock(GraphicsWorkflowRepository.class);
    private final AppTypesettingService app = mock(AppTypesettingService.class);
    private final GraphicsWorkflowService service;

    @SuppressWarnings("unchecked")
    GraphicsWorkflowIsolationTest() {
        ObjectProvider<AppTypesettingService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(app);
        service = new GraphicsWorkflowService(jobs, mock(ImgUtilClient.class), provider, null, null, null,
                mock(TypesettingService.class), null, null, 1);
    }

    @AfterEach void close() { service.close(); }

    private GraphicsWorkflow job(String kind, String layout) {
        return new GraphicsWorkflow(kind, "factory", kind, "batch", "RUNNING", "{}", null, null,
                new Date(), new Date(), "owner", layout, false);
    }

    private void enqueue(GraphicsWorkflow job) {
        when(jobs.claim(anyString(), argThat((Set<String> kinds) -> kinds != null && kinds.contains(job.kind())),
                anyLong())).thenReturn(job).thenReturn(null);
    }

    @Test void blockedConfirmationCannotStarveLayout() throws Exception {
        var blocked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        enqueue(job("CONFIRM_LAYOUT", null));
        var success = new LayoutConfirmResult();
        success.setSuccess(true);
        when(app.confirmLayout(any())).thenAnswer(call -> {
            blocked.countDown();
            release.await(10, TimeUnit.SECONDS);
            return success;
        });
        try {
            service.dispatch();
            assertTrue(blocked.await(3, TimeUnit.SECONDS));
            var layout = job("TO_LAYOUT", "LAYOUT-1");
            enqueue(layout);
            when(app.executeReservedLayout(layout)).thenReturn(success);
            service.dispatch();
            verify(jobs, timeout(3000)).finish(eq("TO_LAYOUT"), anyString(), anyString(), isNull());
            assertEquals(1, release.getCount());
            verify(app, never()).toLayout(any());
        } finally {
            release.countDown();
        }
    }

    @Test void graphicsFailureBeforeHandoffRestoresReservations() {
        var layout = job("RESULT_TO_LAYOUT", "LAYOUT-RESULT-1");
        enqueue(layout);
        when(app.executeReservedLayout(layout)).thenReturn(LayoutConfirmResult.failed("图形回调超时"));
        when(jobs.cancelRunningLayout(eq(layout.id()), anyString(), anyString())).thenReturn(true);
        service.dispatch();
        verify(jobs, timeout(3000)).finishCancelledConfirmation(layout.id());
        verify(app).rollbackLayout(layout, "图形回调超时");
        verify(jobs, never()).markUncertain(anyString(), anyString(), anyString());
    }

    @Test void explicitRejectionRollsBackEvenAfterStartingHandoff() {
        var layout = job("TO_LAYOUT", "LAYOUT-1");
        enqueue(layout);
        when(app.executeReservedLayout(layout)).thenThrow(
                new com.mes.application.command.api.AlgorithmCoreApiService.LayoutSubmissionRejected("429", null));
        when(jobs.cancelRejectedLayout(eq(layout.id()), anyString(), eq("429"))).thenReturn(true);
        service.dispatch();
        verify(jobs, timeout(3000)).finishCancelledConfirmation(layout.id());
        verify(app).rollbackLayout(layout, "429");
        verify(jobs, never()).markUncertain(anyString(), anyString(), anyString());
    }

    @Test void interruptedJobReleasesItsLaneAndCannotReportSuccess() {
        var layout = job("TO_LAYOUT", "LAYOUT-1");
        org.springframework.test.util.ReflectionTestUtils.setField(service, "timeoutMs", 1000L);
        enqueue(layout);
        when(app.executeReservedLayout(layout)).thenAnswer(call -> {
            try { Thread.sleep(10_000); }
            catch (InterruptedException ignored) { /* simulate a library that suppresses interruption */ }
            var result = new LayoutConfirmResult();
            result.setSuccess(true);
            return result;
        });
        when(jobs.cancelRunningLayout(eq(layout.id()), anyString(), anyString())).thenReturn(true);
        service.dispatch();
        verify(jobs, timeout(4000)).finishCancelledConfirmation(layout.id());
        verify(app).rollbackLayout(eq(layout), contains("超时"));
        verify(jobs, never()).finish(anyString(), anyString(), anyString(), isNull());
    }

    @Test void uncertainSubmissionIsNotAutomaticallyRolledBack() {
        var layout = job("TO_LAYOUT", "LAYOUT-1");
        enqueue(layout);
        when(app.executeReservedLayout(layout)).thenThrow(new IllegalStateException("提交响应超时"));
        when(jobs.cancelRunningLayout(eq(layout.id()), anyString(), anyString())).thenReturn(false);
        service.dispatch();
        verify(jobs, timeout(3000)).markUncertain(eq(layout.id()), anyString(), contains("提交响应超时"));
        verify(app, never()).rollbackLayout(any(), anyString());
    }

    @Test void uncertainHandoffKeepsQuantitiesAndBlocksRetry() {
        var job = new GraphicsWorkflow("job", "factory", "TO_LAYOUT", "batch", "RECOVERY_REQUIRED",
                "{}", null, "提交超时", new Date(), new Date(), "owner", "LAYOUT-X", true);
        when(jobs.findUnsubmittedRecoveries()).thenReturn(java.util.List.of(job));
        when(jobs.find("job", "factory")).thenReturn(job);
        service.heartbeat();
        verify(app).clearLayoutReceipts(job);
        verify(app, never()).rollbackLayout(any(), any());
        verify(jobs).finishUnsubmittedRecovery("job");
        assertEquals(409, assertThrows(GraphicsWorkflowException.class, () -> service.retry("job", "factory")).status());
    }

    @Test void slowHttpAcceptanceIsBoundedIndependentlyOfCallbackTimeout() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var release = new CountDownLatch(1);
        server.createContext("/slow", exchange -> {
            try { release.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            finally { exchange.close(); }
        });
        server.start();
        try {
            var http = new RestTemplateConfig().graphicsRestTemplate(500, 200);
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/slow";
            var error = assertThrows(ResourceAccessException.class, () -> http.postForEntity(url, "{}", String.class));
            assertInstanceOf(java.net.SocketTimeoutException.class, error.getMostSpecificCause());
        } finally {
            release.countDown();
            server.stop(0);
        }
    }
}
