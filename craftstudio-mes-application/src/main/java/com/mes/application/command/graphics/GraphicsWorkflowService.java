package com.mes.application.command.graphics;

import com.alibaba.fastjson2.*;
import com.mes.application.command.orderPreprocessing.AppOrderPreprocessingService;
import com.mes.application.command.productionPiece.AppProductionPieceService;
import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.vo.LayoutConfirmResult;
import com.mes.application.command.api.resp.*;
import com.mes.application.dto.req.typesetting.*;
import com.mes.application.dto.req.productionpiece.*;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.printingPlate.vo.PrintSource;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingStatus;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.mes.domain.order.orderInfo.service.OrderItemService;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.shared.graphics.GraphicsWorkflow;
import com.mes.infra.dal.graphics.GraphicsWorkflowRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

@Service
public class GraphicsWorkflowService {
    public static final String NORMALIZED_FORME = "NORMALIZED_FORME";
    private static final Logger log=LoggerFactory.getLogger(GraphicsWorkflowService.class);
    private static final int MAX_PAYLOAD_MIB = 10;
    private final GraphicsWorkflowRepository repository;
    private final ImgUtilClient client;
    private final ObjectProvider<AppTypesettingService> typesetting;
    private final ObjectProvider<AppOrderPreprocessingService> preprocessing;
    private final ObjectProvider<AppProductionPieceService> production;
    private final OrderItemService items;
    private final TypesettingService layouts;
    private final ProductionPieceService pieces;
    private final OrderInfoService orders;
    private final String owner=UUID.randomUUID().toString();
    private final Set<String> active=ConcurrentHashMap.newKeySet();
    @Value("${graphics.workflow.max-queued:500}")
    private int maxQueued = 500;
    @Value("${graphics.workflow.execution-timeout-ms:900000}")
    private long timeoutMs = 900_000L;

    private final List<Lane> lanes;
    private final ScheduledThreadPoolExecutor watchdog = new ScheduledThreadPoolExecutor(1,
            Thread.ofPlatform().name("mes-graphics-watchdog").factory());

    private record Lane(String name, Set<String> kinds, Semaphore slots, ThreadPoolExecutor executor) {
        Lane(String name, int workers, String... kinds) {
            this(name, Set.of(kinds), new Semaphore(workers),
                    new ThreadPoolExecutor(workers, workers, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(workers),
                            Thread.ofPlatform().name("mes-graphics-" + name + "-", 0).factory()));
        }
    }

    @jakarta.annotation.PostConstruct
    void validateLimits() {
        if (maxQueued < 1 || timeoutMs < 1000) throw new IllegalArgumentException("图形工作流积压上限或超时配置无效");
    }

    public GraphicsWorkflowService(GraphicsWorkflowRepository repository,ImgUtilClient client,ObjectProvider<AppTypesettingService> typesetting,ObjectProvider<AppOrderPreprocessingService> preprocessing,ObjectProvider<AppProductionPieceService> production,OrderItemService items,TypesettingService layouts,ProductionPieceService pieces,OrderInfoService orders,
                                   @Value("${graphics.workflow.workers:2}")int workers){
        if(workers<1||workers>8)throw new IllegalArgumentException("图形工作流并发配置无效");
        this.repository=repository;this.client=client;this.typesetting=typesetting;this.preprocessing=preprocessing;this.production=production;this.items=items;this.layouts=layouts;this.pieces=pieces;this.orders=orders;
        watchdog.setRemoveOnCancelPolicy(true);
        lanes = List.of(
                new Lane("layout", workers, "TO_LAYOUT", "RESULT_TO_LAYOUT"),
                new Lane("callback", 1, "MASK_CALLBACK", "NESTING_CALLBACK", "NORMALIZED_NESTING_CALLBACK"),
                new Lane("preprocess", 1, "PREPROCESS", "REDO", "BATCH_REDO"),
                new Lane("forme", workers, "CONFIRM_LAYOUT", "CONFIRM_PRINT", "BATCH_LAYOUT", "BATCH_PRINT",
                        "RESULT_CONFIRM_LAYOUT", "RESULT_CONFIRM_PRINT", "NORMALIZED_PREVIEW", NORMALIZED_FORME));
    }

    public GraphicsWorkflow submit(String kind,Object input,String requestId){
        Lane lane = lanes.stream().filter(it -> kind != null && it.kinds().contains(kind)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未知图形工作流类型"));
        if (input == null) throw new IllegalArgumentException("图形工作流参数不能为空");
        String payload = JSON.toJSONString(input);
        if (payload.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_MIB * 1024 * 1024) {
            throw new IllegalArgumentException("图形工作流输入超过 " + MAX_PAYLOAD_MIB + "MiB");
        }
        JSONObject p=JSON.parseObject(payload);
        String batchField = switch (kind) { case "BATCH_LAYOUT" -> "typesettingInfos"; case "BATCH_PRINT" -> "requests"; case "BATCH_REDO" -> "pieces"; default -> null; };
        if (batchField != null) {
            JSONArray batch = p.getJSONArray(batchField);
            if (batch == null || batch.isEmpty() || batch.size() > 100) throw new IllegalArgumentException("图形工作流批量大小必须为 1–100");
            if (batch.stream().anyMatch(Objects::isNull)) throw new IllegalArgumentException("批量条目不能为空");
        }
        String tenant=tenant(kind,p),business=business(kind,p);
        if(tenant==null || tenant.isBlank())throw new IllegalArgumentException("无法确定图形工作流所属工厂");
        String key=requestId==null||requestId.isBlank()?UUID.randomUUID().toString():requestId;
        String dedup=digest(tenant+"\n"+kind+"\n"+key);
        if (batchField != null) {
            Set<String> ids = new HashSet<>();
            for (Object row : p.getJSONArray(batchField)) {
                JSONObject value = (JSONObject)row;
                String childKind = kind.equals("BATCH_REDO") ? "REDO" : kind.equals("BATCH_PRINT") ? "CONFIRM_PRINT" : "CONFIRM_LAYOUT";
                if (!Objects.equals(tenant, tenant(childKind, value))) throw new IllegalArgumentException("批量图形工作流不能跨工厂");
                if (!kind.equals("BATCH_REDO") && !ids.add(value.getString("id"))) throw new IllegalArgumentException("批量确认不能包含重复印版ID");
            }
        }
        // 回调必须持久化，不能因为用户请求积压丢弃下游结果。每条业务队列单独限流。
        long admissionStart = System.nanoTime();
        synchronized (lane) {
            GraphicsWorkflow existing = repository.findByDedupKey(dedup);
            if (existing != null) return checkedReplay(existing, payload);
            if (!kind.endsWith("CALLBACK") && repository.queuedCount(lane.kinds()) >= maxQueued) {
                throw new GraphicsWorkflowException(429, "图形任务积压，请稍后重试：" + lane.name());
            }
            if (isLayout(kind)) {
                return submitLayout(kind, tenant, business, payload, dedup, admissionStart);
            }
            validateBeforeSubmit(kind, p);
            if (isConfirmation(kind)) {
                return submitConfirmation(kind, tenant, business, payload, dedup, p, batchField);
            }
            return checkedReplay(repository.insert(UUID.randomUUID().toString(),tenant,kind,business,payload,dedup), payload);
        }
    }

    private static boolean isLayout(String kind) {
        return "TO_LAYOUT".equals(kind) || "RESULT_TO_LAYOUT".equals(kind);
    }

    private GraphicsWorkflow submitLayout(String kind, String tenant, String business, String payload,
                                          String dedup, long admissionStart) {
        String id = UUID.randomUUID().toString();
        AppTypesettingService service = typesetting.getObject();
        LayoutConfirmRequest request = JSON.parseObject(payload, LayoutConfirmRequest.class);
        GraphicsWorkflow job = null;
        long lockStart = System.nanoTime();
        try {
            try (var ignored = service.lockLayoutSources(request)) {
                long validationStart = System.nanoTime();
                var prepared = service.validateToLayoutRequest(request);
                long sequenceStart = System.nanoTime();
                String layoutId = service.allocateLayoutId(tenant, id, "RESULT_TO_LAYOUT".equals(kind));
                job = repository.prepareLayout(id, tenant, kind, business, payload, dedup, layoutId);
                if (!id.equals(job.id())) return checkedReplay(job, payload);
                long reserveStart = System.nanoTime();
                service.reserveLayout(job, prepared);
                log.info("toLayout step=admission taskId={} layoutId={} gateMs={} lockMs={} validateMs={} allocateAndInsertMs={} reserveMs={}",
                        id, layoutId, TimeUnit.NANOSECONDS.toMillis(lockStart - admissionStart),
                        TimeUnit.NANOSECONDS.toMillis(validationStart - lockStart),
                        TimeUnit.NANOSECONDS.toMillis(sequenceStart - validationStart),
                        TimeUnit.NANOSECONDS.toMillis(reserveStart - sequenceStart),
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - reserveStart));
            }
            GraphicsWorkflow queued = repository.publishConfirmation(id);
            log.info("toLayout step=queued taskId={} layoutId={} elapsedMs={}", id, job.layoutId(),
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - admissionStart));
            return queued;
        } catch (RuntimeException failure) {
            if (job == null || !id.equals(job.id())) throw failure;
            String reason = Objects.toString(failure.getMessage(), "排版受理失败");
            try {
                if (repository.cancelConfirmationPreparation(id, reason)) {
                    cancelPreparation(job, reason);
                } else {
                    // 发布响应丢失时可能已经被领取。只有确认取消后才可撤销数量。
                    GraphicsWorkflow current = repository.find(id, tenant);
                    if (current != null && Set.of("CANCELLING", "FAILED").contains(current.status())) {
                        service.rollbackLayout(job, reason);
                    }
                }
            } catch (RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    public void recordLayoutAcceptance(String id) {
        repository.recordLayoutAcceptance(id, owner);
    }

    public List<GraphicsWorkflow> layoutFailures(String factory, Date after, String afterId) {
        return repository.layoutFailures(factory, after, afterId);
    }

    public GraphicsWorkflow layoutCallback(GraphicsWorkflow submission) {
        if (!isLayout(submission.kind()) || submission.layoutId() == null || submission.createdAt() == null) return null;
        return repository.findLayoutCallback(submission.manufacturerMetaId(), submission.layoutId(), submission.createdAt());
    }

    /** 只修正接单状态。没有接单证据时禁止重发、退量或把超时当成拒单。 */
    @Scheduled(scheduler = "layoutRecoveryScheduler", fixedDelayString = "${graphics.workflow.review-ms:15000}")
    public void reconcileLayoutSubmissions() {
        for (int i = 0; i < 50; i++) {
            var review = repository.claimLayoutReview();
            if (review == null) return;
            try {
                var callback = review.accepted() ? null : repository.findLayoutCallback(
                        review.factory(), review.layoutId(), review.createdAt());
                if (!review.accepted() && callback == null) continue;
                // SUCCEEDED 仅表示提交阶段。算法回调失败仍保留失败印版，等待客户释放。
                String receipt = JSON.toJSONString(Map.of("status", "SUBMITTED", "success", true,
                        "layoutId", review.layoutId(), "message", "已核实算法接单，请查看印版和回调状态"));
                if (repository.resolveLayoutReview(review, receipt, callback == null ? null : callback.id())) {
                    log.info("toLayout step=reconciled taskId={} layoutId={} evidence={}", review.id(),
                            review.layoutId(), callback == null ? "HTTP" : callback.id());
                }
            } catch (RuntimeException error) {
                log.error("排版接单核对异常，保留待核对状态，taskId={}", review.id(), error);
            }
        }
    }

    public void beginLayoutSubmission(String id) {
        if (Thread.currentThread().isInterrupted() || !repository.beginLayoutSubmission(id, owner))
            throw new IllegalStateException("排版工作流已超时或失效，停止提交：" + id);
    }

    private void cancelPreparation(GraphicsWorkflow job, String reason) {
        if (job.layoutId() != null) {
            typesetting.getObject().rollbackLayout(job, reason);
            repository.finishCancelledConfirmation(job.id());
        } else {
            cancelConfirmation(job.id(), reason);
        }
    }

    private boolean isConfirmation(String kind) {
        return switch (kind) {
            case "CONFIRM_LAYOUT", "CONFIRM_PRINT", "BATCH_LAYOUT", "BATCH_PRINT" -> true;
            default -> false;
        };
    }

    private GraphicsWorkflow submitConfirmation(String kind, String tenant, String business, String payload,
                                                String dedup, JSONObject input, String batchField) {
        String workflowId = UUID.randomUUID().toString();
        GraphicsWorkflow job = repository.prepareConfirmation(workflowId, tenant, kind, business, payload, dedup);
        if (!workflowId.equals(job.id())) {
            return checkedReplay(job, payload);
        }

        TypesettingStatus progress = kind.endsWith("PRINT")
                ? TypesettingStatus.DISPATCH_IN_PROGRESS : TypesettingStatus.CONFIRM_IN_PROGRESS;
        List<String> ids = batchField == null ? List.of(input.getString("id"))
                : input.getJSONArray(batchField).stream().map(row -> ((JSONObject) row).getString("id")).toList();
        try {
            for (String id : ids) {
                if (!layouts.reserveConfirmation(id, tenant, progress, workflowId)) {
                    throw new GraphicsWorkflowException(409, "印版状态已变化，无法确认或下发：" + id);
                }
            }
            return repository.publishConfirmation(workflowId);
        } catch (RuntimeException e) {
            String reason = e.getMessage() == null ? "接收图形确认工作流失败" : e.getMessage();
            try {
                if (repository.cancelConfirmationPreparation(workflowId, reason)) {
                    cancelConfirmation(workflowId, reason);
                } else {
                    GraphicsWorkflow current = repository.find(workflowId, tenant);
                    if (current != null && Set.of("CANCELLING", "FAILED").contains(current.status())) {
                        // Expiration may have started compensation while this request still held an in-flight write.
                        layouts.restoreUnsubmittedConfirmations(workflowId, reason);
                    }
                }
            } catch (RuntimeException cleanupError) {
                e.addSuppressed(cleanupError);
            }
            throw e;
        }
    }

    private void cancelConfirmation(String workflowId, String reason) {
        layouts.restoreUnsubmittedConfirmations(workflowId, reason);
        repository.finishCancelledConfirmation(workflowId);
    }

    private GraphicsWorkflow checkedReplay(GraphicsWorkflow job, String payload) {
        if(!job.payload().equals(payload))throw new GraphicsWorkflowException(409,"图形请求编号已绑定不同参数");
        if ("PREPARING".equals(job.status()) || "CANCELLING".equals(job.status())) {
            throw new GraphicsWorkflowException(409, "图形工作流正在接收或回退，请稍后重试");
        }
        checkFailure(job);
        return job;
    }

    private static void checkFailure(GraphicsWorkflow job) {
        if (!Set.of("PREPROCESS", "MASK_CALLBACK", "NESTING_CALLBACK", "NORMALIZED_NESTING_CALLBACK").contains(job.kind())
                && Set.of("FAILED", "RECOVERY_REQUIRED").contains(job.status())) {
            if (job.submitting() && job.layoutId() != null) {
                throw new GraphicsWorkflowException(409, "排版算法可能已收到请求，禁止直接重试，请核对排版记录 "
                        + job.layoutId() + "，工作流 " + job.id());
            }
            throw new GraphicsWorkflowException(409,"图形工作流 " + job.id() + " " + job.status() + ": " + job.error() + "；请核对业务状态后使用重试接口");
        }
    }

    public GraphicsWorkflow findStatus(String id, String tenant) {
        GraphicsWorkflow job = repository.findStatus(id, tenant);
        if (job == null) throw new GraphicsWorkflowException(404, "图形工作流不存在");
        return job;
    }

    /** 首次提交和幂等重放共用同一成功条件。排版成品仍由后续回调生成。 */
    public static LayoutConfirmResult layoutSubmissionResult(GraphicsWorkflow job) {
        if (!isLayout(job.kind())) throw new IllegalArgumentException("工作流不是排版提交任务");
        checkFailure(job);
        LayoutConfirmResult result;
        if ("SUCCEEDED".equals(job.status())) {
            result = JSON.parseObject(job.result(), LayoutConfirmResult.class);
            // 兼容旧工作流没有 SUBMITTED 字段、只有 success=true 的回执。
            if (result == null || !result.isSuccess()
                    || (result.getStatus() != null && !"SUBMITTED".equals(result.getStatus()))) {
                throw new GraphicsWorkflowException(409, "排版工作流 " + job.id() + " 缺少有效接单回执，请核对后再操作");
            }
        } else {
            result = new LayoutConfirmResult();
            result.setMessage(LayoutConfirmResult.PENDING_MESSAGE);
        }
        result.setAccepted(true);
        result.setGraphicsTaskId(job.id());
        result.setStatus(job.status());
        if (job.layoutId() != null) result.setLayoutId(job.layoutId());
        else if (result.getLayoutId() == null && "RESULT_TO_LAYOUT".equals(job.kind())) {
            result.setLayoutId(AppTypesettingService.resultLayoutId(job.id()));
        }
        return result;
    }

    private void validateBeforeSubmit(String kind, JSONObject p) {
        switch (kind) {
            case "CONFIRM_LAYOUT" -> typesetting.getObject().validateConfirmLayoutRequest(p.toJavaObject(TypesettingInfo.class));
            case "CONFIRM_PRINT" -> typesetting.getObject().validateConfirmPrintRequest(p.toJavaObject(ConfirmPrintRequest.class));
            case "RESULT_CONFIRM_LAYOUT" -> typesetting.getObject().validateResultLayoutConfirmation(p.toJavaObject(TypesettingInfo.class));
            case "RESULT_CONFIRM_PRINT" -> typesetting.getObject().validateResultPrintConfirmation(p.toJavaObject(ConfirmPrintRequest.class));
            case "BATCH_LAYOUT" -> p.getList("typesettingInfos", TypesettingInfo.class).forEach(typesetting.getObject()::validateConfirmLayoutRequest);
            case "BATCH_PRINT" -> p.getList("requests", ConfirmPrintRequest.class).forEach(typesetting.getObject()::validateConfirmPrintRequest);
            case "REDO" -> production.getObject().validateRedoRequest(p.getString("productionPieceId"),p.getInteger("increaseQuantity"));
            case "BATCH_REDO" -> p.getJSONArray("pieces").forEach(row -> {
                JSONObject item = (JSONObject)row;
                production.getObject().validateRedoRequest(item.getString("productionPieceId"),item.getInteger("increaseQuantity"));
            });
            default -> { /* Callback acceptance means durable receipt; results remain asynchronous. */ }
        }
    }
    public GraphicsWorkflow find(String id,String tenant){GraphicsWorkflow job=repository.find(id,tenant);if(job==null)throw new GraphicsWorkflowException(404,"图形工作流不存在");return job;}
    public List<GraphicsWorkflow> list(String business,String tenant){return repository.list(business,tenant);}
    public GraphicsWorkflow retry(String id,String tenant){
        GraphicsWorkflow old=find(id,tenant);
        JSONObject payload=JSON.parseObject(old.payload());
        if (old.layoutId() != null && old.submitting() && "RECOVERY_REQUIRED".equals(old.status())) {
            throw new GraphicsWorkflowException(409, "排版算法可能已收到请求，请先核对排版记录：" + old.layoutId());
        }
        if (isNestingCallback(old.kind()) && "FAILED".equals(old.status())) {
            var applied = repository.findLayoutCallback(tenant, old.businessId(), old.createdAt());
            if (applied != null && old.id().equals(applied.id())) {
                throw new GraphicsWorkflowException(409, "算法已返回失败，请查看印版备注并手动释放后重新排版");
            }
        }
        boolean failed = Set.of("FAILED", "RECOVERY_REQUIRED").contains(old.status());
        if (!failed && !canRetryNormalizedForme(old, payload)) {
            throw new IllegalArgumentException("仅失败或待人工恢复的工作流可以重试");
        }
        if (!Objects.equals(tenant, tenant(old.kind(),payload))) throw new GraphicsWorkflowException(403,"工作流业务对象已不属于当前工厂，不能重试");
        return submit(old.kind(),payload,null);
    }
    private boolean canRetryNormalizedForme(GraphicsWorkflow job, JSONObject payload) {
        if (!NORMALIZED_FORME.equals(job.kind()) || !"SUCCEEDED".equals(job.status())) {
            return false;
        }
        TypesettingInfo result = layouts.findById(payload.getString("id"));
        if (result == null) {
            return false;
        }
        if (TypesettingResultStatus.PENDING_FORME.getCode().equals(result.getStatus())) {
            return true;
        }
        if (result instanceof TypesettingResultInfo board && board.getQuantityGroupPlateIds() != null) {
            return board.getQuantityGroupPlateIds().stream().map(layouts::findById).filter(Objects::nonNull)
                    .anyMatch(side -> TypesettingResultStatus.PENDING_FORME.getCode().equals(side.getStatus()));
        }
        TypesettingInfo mirror = layouts.findById(PrintSource.mirrorId(payload.getString("id")));
        return mirror != null && TypesettingResultStatus.PENDING_FORME.getCode().equals(mirror.getStatus());
    }

    @Scheduled(scheduler = "graphicsDispatchScheduler", fixedDelayString = "${graphics.workflow.poll-ms:500}")
    public void dispatch() {
        for (Lane lane : lanes) {
            // 限制单次轮询领取次数，防止高流量队列一直霸占调度线程。
            for (int n = lane.executor().getCorePoolSize(); n > 0 && lane.slots().tryAcquire(); n--) {
                GraphicsWorkflow job;
                try {
                    job = repository.claim(owner, lane.kinds(), timeoutMs);
                } catch (Exception e) {
                    lane.slots().release();
                    log.error("领取图形工作流失败，queue={}", lane.name(), e);
                    break;
                }
                if (job == null) {
                    lane.slots().release();
                    break;
                }
                active.add(job.id());
                try {
                    lane.executor().execute(() -> runJob(job, lane));
                } catch (RejectedExecutionException e) {
                    active.remove(job.id());
                    lane.slots().release();
                    finishFailure(job, null, "服务正在停止，请重试");
                    break;
                }
            }
        }
    }

    private void runJob(GraphicsWorkflow job, Lane lane) {
        if (job.layoutId() != null && job.createdAt() != null) {
            log.info("toLayout step=claimed taskId={} layoutId={} sinceCreatedMs={}",
                    job.id(), job.layoutId(), System.currentTimeMillis() - job.createdAt().getTime());
        }
        Thread thread = Thread.currentThread();
        Object timeoutLock = new Object();
        // 定时器与退出同步，防止延迟到达的中断打到下一个任务。
        ScheduledFuture<?> timer = watchdog.schedule(() -> {
            synchronized (timeoutLock) {
                if (active.remove(job.id())) {
                    log.error("图形工作流超时，停止续租并中断，id={}, kind={}", job.id(), job.kind());
                    thread.interrupt();
                }
            }
        }, timeoutMs, TimeUnit.MILLISECONDS);
        try {
            execute(job);
        } finally {
            timer.cancel(false);
            synchronized (timeoutLock) {
                active.remove(job.id());
                Thread.interrupted();
            }
            lane.slots().release();
        }
    }

    @Scheduled(fixedDelay=15000)
    public void heartbeat() {
        repository.heartbeat(owner, active);
        repository.failAbandoned();
        for (GraphicsWorkflow job : repository.findCancelledConfirmations()) {
            try {
                cancelPreparation(job, job.error());
            } catch (RuntimeException ex) {
                log.error("工作流回退失败，下轮重试，id={}", job.id(), ex);
            }
        }
        for (GraphicsWorkflow job : repository.findUnsubmittedRecoveries()) {
            try {
                if (job.layoutId() != null) {
                    if (job.submitting()) typesetting.getObject().clearLayoutReceipts(job);
                    else typesetting.getObject().rollbackLayout(job, job.error());
                } else if (requiresConfirmationCleanup(job.kind())) {
                    layouts.restoreUnsubmittedConfirmations(job.id(), job.error());
                }
                repository.finishUnsubmittedRecovery(job.id());
            } catch (RuntimeException ex) {
                log.error("失联工作流恢复失败，id={}", job.id(), ex);
            }
        }
    }

    @Scheduled(fixedDelayString="${graphics.workflow.metrics-ms:60000}")
    public void reportBacklog() {
        for (Lane lane : lanes) {
            long queued = repository.queuedCount(lane.kinds());
            log.info("图形工作流 queue={}, queued={}, active={}, workers={}, maxQueued={}", lane.name(), queued,
                    lane.executor().getActiveCount(), lane.executor().getCorePoolSize(), maxQueued);
        }
    }

    private boolean requiresConfirmationCleanup(String kind) {
        return isConfirmation(kind) || kind.equals("RESULT_CONFIRM_LAYOUT") || kind.equals("RESULT_CONFIRM_PRINT")
                || NORMALIZED_FORME.equals(kind);
    }

    private void finishFailure(GraphicsWorkflow job, String result, String reason) {
        if (job.layoutId() != null) {
            if (repository.cancelRunningLayout(job.id(), owner, reason)) {
                cancelPreparation(job, reason);
            } else {
                repository.markUncertain(job.id(), owner, "排版提交结果待核对：" + reason);
            }
            return;
        }
        if (requiresConfirmationCleanup(job.kind())) {
            layouts.restoreUnsubmittedConfirmations(job.id(), reason);
        }
        repository.finish(job.id(), owner, result, reason);
    }
    private void execute(GraphicsWorkflow job){
        try{
            RemoteGraphics.enter(client,job.id());
            JSONObject p=JSON.parseObject(job.payload());
            if (isNestingCallback(job.kind())) {
                executeNestingCallback(job, p.toJavaObject(NestingResponse.class));
                return;
            }
            Object result = job.layoutId() != null ? typesetting.getObject().executeReservedLayout(job) : switch(job.kind()){
                case "TO_LAYOUT" -> typesetting.getObject().toLayout(p.toJavaObject(LayoutConfirmRequest.class));
                case "RESULT_TO_LAYOUT" -> typesetting.getObject().toLayoutResult(p.toJavaObject(LayoutConfirmRequest.class));
                case "RESULT_CONFIRM_LAYOUT" -> typesetting.getObject().confirmResultLayout(p.getString("id"), p.getString("layoutMode"));
                case "RESULT_CONFIRM_PRINT" -> typesetting.getObject().confirmResultPrint(p.toJavaObject(ConfirmPrintRequest.class));
                case NORMALIZED_FORME -> {
                    AppTypesettingService service = typesetting.getObject();
                    GangedFormeInput ganging = p.getObject("ganging", GangedFormeInput.class);
                    if (ganging == null) {
                        service.generateNormalizedForme(p.getString("id"));
                    } else {
                        service.generateGangedForme(p.getString("id"), p.getString("manufacturerMetaId"), ganging);
                    }
                    yield Map.of("accepted", true);
                }
                case "NORMALIZED_PREVIEW" -> {
                    typesetting.getObject().testNormalizedShapedLayout(
                            p.getString("orderId"), p.getString("requestId"), p.getString("manufacturerMetaId"));
                    yield Map.of("accepted", true);
                }
                case "CONFIRM_LAYOUT" -> typesetting.getObject().confirmLayout(p.toJavaObject(TypesettingInfo.class));
                case "CONFIRM_PRINT" -> typesetting.getObject().confirmPrint(p.toJavaObject(ConfirmPrintRequest.class));
                case "BATCH_LAYOUT" -> executeConfirmationBatch(p.getJSONArray("typesettingInfos"), false);
                case "BATCH_PRINT" -> executeConfirmationBatch(p.getJSONArray("requests"), true);
                case "MASK_CALLBACK" -> {
                    var response=p.getObject("response",ImageMaskResponse.class);
                    preprocessing.getObject().handleGenerateMaskFilesCallback(response,p.getString("callbackId"));
                    String error="error".equalsIgnoreCase(response.getStatus()) ? response.getError()==null?"图像蒙版处理失败":response.getError() : null;
                    String[] identity=p.getString("callbackId").split("#");
                    var current=items.findByOrderItemId(identity[0]);
                    String request=response.getPreprocessRequestId()!=null?response.getPreprocessRequestId():identity.length>1?identity[1]:null;
                    if (current!=null && OrderStatus.FAILED.equals(current.getStatus()) && (request==null || Objects.equals(current.getPreprocessRequestId(),request))) error=current.getFailureReason()==null?"图像蒙版处理失败":current.getFailureReason();
                    yield callbackOutcome(error);
                }
                case "PREPROCESS" -> {
                    var item=items.findByOrderItemId(p.getString("orderItemId"));
                    var order=item==null?null:orders.findByOrderId(item.getOrderId());
                    if(item==null || OrderStatus.RETURNED.equals(item.getStatus()) || (order!=null && OrderStatus.RETURNED.equals(order.getStatus())) || !Objects.equals(item.getPreprocessRequestId(),p.getString("preprocessRequestId")))yield Map.of("skipped",true,"reason","过期或已退单的预处理请求");
                    preprocessing.getObject().preprocessOrder(List.of(item));yield Map.of("accepted",true);
                }
                case "REDO" -> production.getObject().increasePendingTypesettingQuantity(p.getString("productionPieceId"),p.getInteger("increaseQuantity"));
                case "BATCH_REDO" -> production.getObject().batchRedo(p.getList("pieces",BatchRedoProductionPieceRequest.PieceRedoItem.class));
                default -> throw new IllegalArgumentException("未知图形工作流类型");
            };
            if (!active.contains(job.id())) throw new IllegalStateException("图形工作流执行超时");
            Object encoded=result==null?null:JSON.parse(JSON.toJSONString(result));
            if(encoded instanceof JSONObject value && Boolean.FALSE.equals(value.getBoolean("success"))){
                finishFailure(job, JSON.toJSONString(result), value.getString("message") == null ? "业务执行失败" : value.getString("message"));return;
            }
            if(encoded instanceof JSONArray batch && batch.stream().anyMatch(v->v instanceof JSONObject row && Boolean.FALSE.equals(row.getBoolean("success")))){
                finishFailure(job, JSON.toJSONString(result), "批量任务存在失败项，请查看逐项 result 后重试失败项");return;
            }
            repository.finish(job.id(),owner,JSON.toJSONString(result),null);
        }catch(Exception e){
            Thread.interrupted(); // 允许中断后的数据库回退
            log.error("图形工作流失败: {}",job.id(),e);
            String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
            if (job.layoutId() != null
                    && e instanceof com.mes.application.command.api.AlgorithmCoreApiService.LayoutSubmissionRejected
                    && repository.cancelRejectedLayout(job.id(), owner, message)) {
                cancelPreparation(job, message);
                return;
            }
            if(job.kind().equals("PREPROCESS")){
                JSONObject p=JSON.parseObject(job.payload());var item=items.findByOrderItemId(p.getString("orderItemId"));
                if(item!=null && !OrderStatus.RETURNED.equals(item.getStatus()) && Objects.equals(item.getPreprocessRequestId(),p.getString("preprocessRequestId")))items.markAsFailed(item.getOrderItemId(),message);
            }
            finishFailure(job, null, message);
        }
        finally{RemoteGraphics.exit();}
    }
    private static boolean isNestingCallback(String kind) {
        return "NESTING_CALLBACK".equals(kind) || "NORMALIZED_NESTING_CALLBACK".equals(kind);
    }

    private void executeNestingCallback(GraphicsWorkflow job, NestingResponse response) {
        boolean applied = typesetting.getObject().applyNestingCallback(response,
                "NORMALIZED_NESTING_CALLBACK".equals(job.kind()), job.manufacturerMetaId());
        if (!active.contains(job.id())) throw new IllegalStateException("图形工作流执行超时");
        if (!applied) {
            repository.finish(job.id(), owner, JSON.toJSONString(Map.of("ignored", true)), null);
            return;
        }
        String error = null;
        if (!"success".equals(response.getStatus())) {
            error = response.getError() == null || response.getError().isBlank() ? "排版异步生成失败" : response.getError();
        }
        repository.finishNestingCallback(job.id(), owner, JSON.toJSONString(callbackOutcome(error)), error);
    }

    private Map<String,Object> callbackOutcome(String error) {
        return error == null ? Map.of("accepted",true,"success",true)
                : Map.of("accepted",true,"success",false,"message",error);
    }
    private List<JSONObject> executeConfirmationBatch(JSONArray batch, boolean printing) {
        List<JSONObject> results = new ArrayList<>();
        for (int i = 0; i < batch.size(); i++) {
            JSONObject input = batch.getJSONObject(i);
            JSONObject result;
            try {
                Object value = printing ? typesetting.getObject().confirmPrint(input.toJavaObject(ConfirmPrintRequest.class))
                        : typesetting.getObject().confirmLayout(input.toJavaObject(TypesettingInfo.class));
                result = JSON.parseObject(JSON.toJSONString(value));
                if (result == null) throw new IllegalStateException("业务未返回处理结果");
            } catch (Exception e) {
                result = new JSONObject();result.put("success",false);result.put("message",e.getMessage()==null?"业务执行失败":e.getMessage());
            }
            result.put("id",input.getString("id"));results.add(result);
        }
        return results;
    }
    private String tenant(String kind,JSONObject p){
        if (isNestingCallback(kind)) {
            String layoutId = p.getString("id");
            var factories = layouts.findByExactTypesettingIdFromPrimary(layoutId).stream()
                    .filter(info -> Objects.equals(layoutId, info.getTypesettingId()))
                    .map(TypesettingInfo::getManufacturerMetaId).distinct().toList();
            return factories.size() == 1 ? factories.getFirst() : null;
        }
        if("PREPROCESS".equals(kind)){var item=items.findByOrderItemId(p.getString("orderItemId"));return item==null?null:item.getManufacturerId();}
        if("MASK_CALLBACK".equals(kind)){String callback=p.getString("callbackId");var item=items.findByOrderItemId(callback.split("#",2)[0]);return item==null?null:item.getManufacturerId();}
        if("REDO".equals(kind)){var piece=pieces.findByProductionPieceId(p.getString("productionPieceId"));return piece==null?null:piece.getManufacturerId();}
        if("BATCH_REDO".equals(kind))return tenant("REDO",p.getJSONArray("pieces").getJSONObject(0));
        if(p.getJSONArray("typesettingInfos")!=null && !p.getJSONArray("typesettingInfos").isEmpty())return tenant("CONFIRM_LAYOUT",p.getJSONArray("typesettingInfos").getJSONObject(0));
        if (Set.of("CONFIRM_LAYOUT", "CONFIRM_PRINT", "RESULT_CONFIRM_LAYOUT", "RESULT_CONFIRM_PRINT").contains(kind)) {
            var layout = p.getString("id") == null ? null : layouts.findById(p.getString("id"));
            return layout == null ? null : layout.getManufacturerMetaId();
        }
        if(p.getString("manufacturerMetaId")!=null)return p.getString("manufacturerMetaId");
        if(p.getJSONArray("requests")!=null && !p.getJSONArray("requests").isEmpty())return tenant("CONFIRM_LAYOUT",p.getJSONArray("requests").getJSONObject(0));
        if(p.getString("id")!=null){var layout=layouts.findById(p.getString("id"));if(layout!=null)return layout.getManufacturerMetaId();}
        return null;
    }
    private String business(String kind,JSONObject p){
        if ("RESULT_TO_LAYOUT".equals(kind) && p.getString("orderId") != null) {
            return p.getString("orderId");
        }
        if("MASK_CALLBACK".equals(kind))return p.getString("callbackId").split("#",2)[0];
        for(String field:List.of("orderItemId","id","productionPieceId"))if(p.getString(field)!=null)return p.getString(field);
        return "batch";
    }
    private String digest(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    @PreDestroy
    public void close() {
        lanes.forEach(lane -> lane.executor().shutdown());
        try {
            for (Lane lane : lanes) {
                if (!lane.executor().awaitTermination(15, TimeUnit.SECONDS)) lane.executor().shutdownNow();
            }
        } catch (InterruptedException ex) {
            lanes.forEach(lane -> lane.executor().shutdownNow());
            Thread.currentThread().interrupt();
        } finally {
            watchdog.shutdownNow();
        }
    }
}
