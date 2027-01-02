package com.mes.interfaces.api.platform.manufacturerSide.graphics;

import com.mes.application.command.graphics.GraphicsWorkflowException;
import com.mes.application.command.graphics.GraphicsWorkflowService;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.shared.graphics.GraphicsWorkflow;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Date;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE;

/** 工厂通知仅接受登录拦截器解析出的身份。通知不携带原始请求、外部服务响应和异常堆栈。 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/manufacturerSide/graphics/workflows/layout-alerts")
public class LayoutAlertController {
    private final GraphicsWorkflowService workflows;
    private final Semaphore capacity = new Semaphore(128);
    private final ExecutorService streams = Executors.newVirtualThreadPerTaskExecutor();

    public record Alert(String eventId, String graphicsTaskId, String layoutId, String stage,
                        String status, String message) {
        static Alert of(GraphicsWorkflow job) {
            boolean callback = job.kind().endsWith("_CALLBACK");
            String message = "RECOVERY_REQUIRED".equals(job.status()) ? "排版任务待核对，请勿重复提交"
                    : callback ? "排版回调失败，请核对印版及失败备注" : "排版提交失败，请查看工作流详情";
            return new Alert(job.updatedAt().getTime() + ":" + job.id(), job.id(),
                    callback ? job.businessId() : job.layoutId(), callback ? "CALLBACK" : "SUBMISSION",
                    job.status(), message);
        }
    }

    private record Cursor(Date time, String id) {
        static Cursor parse(String value) {
            if (value == null || value.isEmpty()) return new Cursor(null, null);
            if (!value.matches("[0-9]{1,15}:[a-zA-Z0-9-]{1,80}")) throw new IllegalArgumentException("无效的排版通知游标");
            int colon = value.indexOf(':');
            return new Cursor(new Date(Long.parseLong(value.substring(0, colon))), value.substring(colon + 1));
        }
    }

    @GetMapping
    public ApiResponse<List<Alert>> history(
            @RequestAttribute(name = MANUFACTURER_META_ID_ATTRIBUTE, required = false) String factory,
            @RequestParam(required = false) String after, HttpServletResponse response) {
        requireFactory(factory);
        response.setHeader("Cache-Control", "no-store");
        return ApiResponse.success(read(factory, Cursor.parse(after)));
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@RequestAttribute(name = MANUFACTURER_META_ID_ATTRIBUTE, required = false) String factory,
                             @RequestHeader(value = "Last-Event-ID", required = false) String lastId,
                             @RequestParam(required = false) String after, HttpServletResponse response) {
        requireFactory(factory);
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("X-Accel-Buffering", "no");
        Cursor cursor = Cursor.parse(lastId == null ? after : lastId);
        if (!capacity.tryAcquire()) throw new GraphicsWorkflowException(429, "排版通知连接已满，请稍后重连");
        var emitter = new SseEmitter(120_000L);
        try {
            var closed = new AtomicBoolean();
            emitter.onCompletion(() -> closed.set(true));
            emitter.onTimeout(() -> closed.set(true));
            emitter.onError(error -> closed.set(true));
            streams.execute(() -> send(emitter, factory, cursor, closed));
            return emitter;
        } catch (RejectedExecutionException ex) {
            capacity.release();
            throw ex;
        }
    }

    private void requireFactory(String factory) {
        if (factory == null || factory.isBlank()) throw new GraphicsWorkflowException(401, "请使用工厂登录令牌");
    }

    private List<Alert> read(String factory, Cursor cursor) {
        return workflows.layoutFailures(factory, cursor.time(), cursor.id()).stream().map(Alert::of).toList();
    }

    private void send(SseEmitter emitter, String factory, Cursor cursor, AtomicBoolean closed) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(110);
        try {
            int idle = 0;
            while (!closed.get() && !Thread.currentThread().isInterrupted() && System.nanoTime() < deadline) {
                List<Alert> alerts = read(factory, cursor);
                for (Alert alert : alerts) {
                    emitter.send(SseEmitter.event().id(alert.eventId()).name("layout-alert").data(alert));
                    cursor = Cursor.parse(alert.eventId());
                }
                if (alerts.isEmpty() && idle++ % 5 == 0) emitter.send(SseEmitter.event().comment("heartbeat"));
                if (alerts.size() < 50) Thread.sleep(3000);
            }
            if (!closed.get()) emitter.complete();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ex) {
            log.debug("排版通知连接已断开，factory={}", factory);
        } catch (RuntimeException ex) {
            log.warn("排版通知中断，factory={}", factory, ex);
            emitter.completeWithError(ex);
        } finally {
            capacity.release();
        }
    }

    @PreDestroy
    public void close() {
        streams.shutdownNow();
    }
}
