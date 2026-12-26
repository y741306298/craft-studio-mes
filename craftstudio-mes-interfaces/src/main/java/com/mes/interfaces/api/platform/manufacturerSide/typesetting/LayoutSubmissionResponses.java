package com.mes.interfaces.api.platform.manufacturerSide.typesetting;

import com.mes.application.command.graphics.GraphicsWorkflowException;
import com.mes.application.command.graphics.GraphicsWorkflowService;
import com.mes.application.command.typesetting.AppTypesettingService.AutoLayoutResult;
import com.mes.application.command.typesetting.vo.LayoutConfirmResult;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.shared.graphics.GraphicsWorkflow;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.async.DeferredResult;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 等待已持久化的排版提交结果，不占用 Servlet 线程，也不等待成品回调。 */
@Slf4j
@Component
public class LayoutSubmissionResponses {
    private final GraphicsWorkflowService workflows;
    private final long timeoutMs;
    private final Set<Pending> waiting = ConcurrentHashMap.newKeySet();

    private record Pending(String taskId, String factory, DeferredResult<?> response,
                           Consumer<LayoutConfirmResult> reply) {}

    public LayoutSubmissionResponses(GraphicsWorkflowService workflows,
            @Value("${graphics.workflow.layout-response-timeout-ms:180000}") long timeoutMs) {
        if (timeoutMs < 1) throw new IllegalArgumentException("等待排版接单超时必须为正数");
        this.workflows = workflows;
        this.timeoutMs = timeoutMs;
    }

    public DeferredResult<ResponseEntity<ApiResponse<LayoutConfirmResult>>> layout(
            String factory, LayoutConfirmResult result) {
        if (result.isSuccess()) return completed(result);
        if (!Boolean.TRUE.equals(result.getAccepted())) {
            throw new GraphicsWorkflowException(400, result.getMessage());
        }
        return await(result.getGraphicsTaskId(), factory, Function.identity());
    }

    public DeferredResult<ResponseEntity<ApiResponse<AutoLayoutResult>>> order(AutoLayoutResult result) {
        if (Boolean.TRUE.equals(result.success())) return completed(result);
        if (!Boolean.TRUE.equals(result.accepted())) {
            throw new GraphicsWorkflowException(400, "排版任务未受理");
        }
        return await(result.graphicsTaskId(), result.manufacturerMetaId(), outcome ->
                new AutoLayoutResult(outcome.getLayoutId(), result.manufacturerMetaId(),
                        outcome.getGraphicsTaskId(), outcome.getStatus(), true, outcome.isSuccess()));
    }

    private static <T> DeferredResult<ResponseEntity<ApiResponse<T>>> completed(T result) {
        var response = new DeferredResult<ResponseEntity<ApiResponse<T>>>();
        response.setResult(ResponseEntity.ok(ApiResponse.success(result)));
        return response;
    }

    private <T> DeferredResult<ResponseEntity<ApiResponse<T>>> await(
            String taskId, String factory, Function<LayoutConfirmResult, T> convert) {
        long start = System.nanoTime();
        var response = new DeferredResult<ResponseEntity<ApiResponse<T>>>(timeoutMs);
        var pending = new Pending(taskId, factory, response, outcome -> {
            T data = convert.apply(outcome);
            response.setResult(outcome.isSuccess()
                    ? ResponseEntity.ok(ApiResponse.success(data))
                    : ResponseEntity.accepted().body(ApiResponse.accepted(data, outcome.getMessage())));
        });
        response.onCompletion(() -> {
            waiting.remove(pending);
            log.info("toLayout step=responseWait taskId={} elapsedMs={}", taskId,
                    (System.nanoTime() - start) / 1_000_000);
        });
        response.onTimeout(() -> {
            log.warn("toLayout step=responseTimeout taskId={} timeoutMs={}", taskId, timeoutMs);
            // 截止时再读一次主库，避免刚完成的请求返回过期的 QUEUED。超时不取消后台任务。
            try {
                reply(pending, workflows.find(taskId, factory));
            } catch (RuntimeException error) {
                response.setErrorResult(error);
            } finally {
                waiting.remove(pending);
            }
        });
        waiting.add(pending);
        return response;
    }

    /** 多实例可领取同一队列的任务。一次批量查询覆盖本实例所有等待者及同编号的幂等请求。 */
    @Scheduled(fixedDelay = 250)
    public void checkCompletions() {
        if (waiting.isEmpty()) return;
        Set<String> ids = waiting.stream().map(Pending::taskId).collect(Collectors.toSet());
        Map<String, GraphicsWorkflow> finished = workflows.finishedLayouts(ids).stream()
                .collect(Collectors.toMap(GraphicsWorkflow::id, Function.identity()));
        for (Pending pending : waiting) {
            GraphicsWorkflow job = finished.get(pending.taskId());
            if (job != null && pending.factory().equals(job.manufacturerMetaId())) {
                reply(pending, job);
                waiting.remove(pending);
            }
        }
    }

    private void reply(Pending pending, GraphicsWorkflow job) {
        try {
            pending.reply().accept(GraphicsWorkflowService.layoutSubmissionResult(job));
        } catch (RuntimeException error) {
            pending.response().setErrorResult(error);
        }
    }
}
