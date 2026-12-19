package com.mes.application.command.orderPreprocessing;

import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderItemService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * 订单预处理任务队列。
 *
 * <p>职责：
 * 1. 接收订单项批次并快速入队；
 * 2. 后台单线程顺序消费，避免同一进程内并发踩踏；
 * 3. 支持失败重试与退避；
 * 4. 支持优雅停机时尽量消费完成。</p>
 */
@Component
public class OrderPreprocessTaskQueue {

    private static final Logger log = LoggerFactory.getLogger(OrderPreprocessTaskQueue.class);
    private final AppOrderPreprocessingService appOrderPreprocessingService;

    @Autowired
    private OrderItemService orderItemService;
    private BlockingQueue<OrderPreprocessTask> queue;
    private final Set<String> queuedOrderItemIds = ConcurrentHashMap.newKeySet();
    private final Set<String> processingOrderItemIds = ConcurrentHashMap.newKeySet();
    private final Object taskStateLock = new Object();
    private final ExecutorService workerExecutor;

    @Value("${order.preprocess.queue.capacity:1000}")
    private int queueCapacity;

    @Value("${order.preprocess.queue.max-retry:3}")
    private int maxRetry;

    @Value("${order.preprocess.queue.retry-backoff-ms:1000}")
    private long retryBackoffMs;

    @Value("${order.preprocess.queue.batch-size:1000}")
    private int batchSize;

    @Value("${order.preprocess.queue.pending-recovery-age-ms:1800000}")
    private long pendingRecoveryAgeMs;

    public OrderPreprocessTaskQueue(AppOrderPreprocessingService appOrderPreprocessingService) {
        this.appOrderPreprocessingService = appOrderPreprocessingService;
        this.workerExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "order-preprocess-worker");
            t.setDaemon(true);
            return t;
        });
    }

    @PostConstruct
    public void start() {
        this.queue = new LinkedBlockingQueue<>(queueCapacity);
        workerExecutor.submit(this::consumeLoop);
        log.info("订单预处理任务队列已启动: capacity={}, maxRetry={}, retryBackoffMs={}", queueCapacity, maxRetry, retryBackoffMs);
    }

    public void submit(List<OrderItem> orderItems) {
        if (orderItems == null || orderItems.isEmpty()) {
            log.info("订单预处理任务跳过入队: orderItems为空");
            return;
        }
        if (queue == null) {
            throw new IllegalStateException("订单预处理任务队列尚未初始化");
        }
        List<OrderItem> newOrderItems = orderItems.stream()
                .filter(item -> item != null && item.getOrderItemId() != null)
                .filter(item -> {
                    if (queuedOrderItemIds.add(item.getOrderItemId())) return true;
                    log.warn("订单预处理重复提交，未再次入队: orderItemId={}, preprocessRequestId={}",
                            item.getOrderItemId(), item.getPreprocessRequestId());
                    return false;
                })
                .toList();
        int effectiveBatchSize = Math.max(1, batchSize);
        for (int fromIndex = 0; fromIndex < newOrderItems.size(); fromIndex += effectiveBatchSize) {
            int toIndex = Math.min(fromIndex + effectiveBatchSize, newOrderItems.size());
            List<OrderItem> batch = newOrderItems.subList(fromIndex, toIndex);
            try {
                queue.put(new OrderPreprocessTask(batch, 0));
                log.info("订单预处理任务已入队: batchItemCount={}, totalItemCount={}, queueSize={}",
                        batch.size(), newOrderItems.size(), queue.size());
            } catch (InterruptedException e) {
                newOrderItems.subList(fromIndex, newOrderItems.size())
                        .forEach(item -> queuedOrderItemIds.remove(item.getOrderItemId()));
                Thread.currentThread().interrupt();
                throw new IllegalStateException("订单预处理任务入队被中断", e);
            }
        }
    }

    /** 回调可能早于原提交任务退出，续处理任务必须入队，不能被 queuedOrderItemIds 吞掉。 */
    public void submitConvertedOrderItem(OrderItem orderItem) {
        if (queue == null) {
            throw new IllegalStateException("订单预处理任务队列尚未初始化");
        }
        if (!queue.offer(new OrderPreprocessTask(List.of(orderItem), 0))) {
            throw new IllegalStateException("订单预处理任务队列已满，请重试回调");
        }
    }

    /**
     * 取消尚未处理或正在处理的订单项。预处理服务还会在生产工件入库前再次检查取消标记。
     */
    public void cancel(Collection<String> orderItemIds) {
        if (orderItemIds == null || orderItemIds.isEmpty()) {
            return;
        }
        Set<String> ids = Set.copyOf(orderItemIds);
        int removedQueuedItemCount = 0;
        Set<String> activeIds = new HashSet<>();
        synchronized (taskStateLock) {
            // 消费者在同一把锁内出队。原位移除，避免重新入队时挤掉其他订单或改变顺序。
            for (OrderPreprocessTask task : queue) {
                int before = task.getOrderItems().size();
                task.getOrderItems().removeIf(item -> ids.contains(item.getOrderItemId()));
                removedQueuedItemCount += before - task.getOrderItems().size();
                if (task.getOrderItems().isEmpty()) {
                    queue.remove(task);
                }
            }
            ids.stream().filter(processingOrderItemIds::contains).forEach(activeIds::add);
            appOrderPreprocessingService.cancelOrderItems(activeIds);
            queuedOrderItemIds.removeAll(ids);
        }
        log.info("订单预处理任务已全部取消: requestedCount={}, removedQueuedCount={}, activeCount={}",
                ids.size(), removedQueuedItemCount, activeIds.size());
    }

    /**
     * The local queue is deliberately lightweight and is lost on a process restart. Pending order
     * items are the durable source of truth, so periodically put stale ones back into the queue.
     * Query one configured processing batch directly; this background recovery query is not
     * constrained by the 100-record limit used by paginated API queries.
     */
    @Scheduled(fixedDelayString = "${order.preprocess.queue.pending-recovery-interval-ms:60000}")
    public void recoverStalePendingItems() {
        if (queue == null) {
            return;
        }
        int recoveryBatchSize = Math.max(1, batchSize);
        Date updatedBefore = new Date(System.currentTimeMillis() - Math.max(0, pendingRecoveryAgeMs));
        List<OrderItem> pendingItems = orderItemService.findStalePendingItems(updatedBefore, recoveryBatchSize);
        if (pendingItems == null || pendingItems.isEmpty()) {
            return;
        }
        log.warn("发现长时间待处理订单项，重新提交预处理: itemCount={}", pendingItems.size());
        submit(pendingItems);
    }

    private void consumeLoop() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                OrderPreprocessTask task;
                synchronized (taskStateLock) {
                    task = queue.poll();
                    if (task != null) {
                        task.getOrderItems().stream().filter(Objects::nonNull)
                                .map(OrderItem::getOrderItemId).filter(Objects::nonNull)
                                .forEach(processingOrderItemIds::add);
                    }
                }
                if (task == null) {
                    Thread.sleep(100);
                    continue;
                }
                log.info("订单预处理任务开始消费: itemCount={}, retry={}, queueSize={}", task.getOrderItems().size(), task.getRetryCount(), queue.size());
                try {
                    if (handleTask(task)) {
                        task.getOrderItems().forEach(item -> queuedOrderItemIds.remove(item.getOrderItemId()));
                    }
                } finally {
                    List<String> taskItemIds = task.getOrderItems().stream().filter(Objects::nonNull)
                            .map(OrderItem::getOrderItemId).filter(Objects::nonNull).toList();
                    synchronized (taskStateLock) {
                        processingOrderItemIds.removeAll(taskItemIds);
                        appOrderPreprocessingService.clearCancelledOrderItems(taskItemIds);
                    }
                }
            } catch (InterruptedException interruptedException) {
                Thread.currentThread().interrupt();
            } catch (Exception ex) {
                log.error("订单预处理任务队列消费异常", ex);
            }
        }
    }

    private boolean handleTask(OrderPreprocessTask task) {
        try {
            List<OrderItem> conversionReady = new ArrayList<>();
            List<String> failedIds = new ArrayList<>();
            List<String> failures = new ArrayList<>();
            int waitingConversionItems = 0;
            for (int index = 0; index < task.getOrderItems().size(); index++) {
                OrderItem queuedItem = task.getOrderItems().get(index);
                if (appOrderPreprocessingService.isOrderItemCancelled(queuedItem.getOrderItemId())) {
                    continue;
                }
                // 重试或回调恢复时读取最新图片，避免使用转换前的队列快照。
                OrderItem item = orderItemService.findByOrderItemId(queuedItem.getOrderItemId());
                if (item == null) {
                    log.warn("订单预处理跳过，数据库未找到订单项: orderItemId={}", queuedItem.getOrderItemId());
                    continue;
                }
                if (item.getStatus() == OrderStatus.RETURNED || item.getStatus() == OrderStatus.PACKAGED) {
                    continue;
                }
                // 保存本次处理实际使用的请求 ID，重试耗尽时不得覆盖另一轮重做或退单。
                task.getOrderItems().set(index, item);
                try {
                    if (appOrderPreprocessingService.convertColorWhiteColorIfNecessary(item)
                            && appOrderPreprocessingService.generateRectBloodIfNecessary(item)) {
                        conversionReady.add(item);
                    } else {
                        waitingConversionItems++;
                    }
                } catch (Exception failure) {
                    log.error("订单预处理前置算法检查失败: orderItemId={}, preprocessRequestId={}",
                            item.getOrderItemId(), item.getPreprocessRequestId(), failure);
                    failedIds.add(item.getOrderItemId());
                    failures.add(failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
                }
            }
            List<OrderItem> readyOrderItems = appOrderPreprocessingService.convertMaskGrayImgToSvgIfNecessary(conversionReady);
            log.info("订单预处理任务灰度图转换完成: originalItemCount={}, readyItemCount={}", task.getOrderItems().size(), readyOrderItems == null ? 0 : readyOrderItems.size());
            try {
                appOrderPreprocessingService.preprocessOrder(readyOrderItems);
            } catch (OrderPreprocessBatchException failure) {
                failedIds.addAll(failure.getFailedOrderItemIds());
                failures.add(failure.getMessage());
            }
            if (!failedIds.isEmpty()) {
                throw new OrderPreprocessBatchException(failedIds, failures);
            }
            log.info("订单预处理本地队列已交接: submittedItems={}, waitingConversionItems={}, skippedItems={}",
                    readyOrderItems.size(), waitingConversionItems,
                    task.getOrderItems().size() - conversionReady.size() - waitingConversionItems);
            return true;
        } catch (Exception ex) {
            List<OrderItem> failedOrderItems = failedOrderItems(task, ex);
            Set<String> failedOrderItemIds = failedOrderItems.stream()
                    .map(OrderItem::getOrderItemId)
                    .collect(java.util.stream.Collectors.toSet());
            task.getOrderItems().stream()
                    .filter(item -> item != null && !failedOrderItemIds.contains(item.getOrderItemId()))
                    .forEach(item -> queuedOrderItemIds.remove(item.getOrderItemId()));
            int nextRetry = task.getRetryCount() + 1;
            if (nextRetry <= maxRetry) {
                sleepQuietly(retryBackoffMs * nextRetry);
                List<OrderItem> retryItems = failedOrderItems.stream()
                        .filter(item -> !appOrderPreprocessingService.isOrderItemCancelled(item.getOrderItemId()))
                        .toList();
                if (retryItems.isEmpty()) {
                    return true;
                }
                try {
                    queue.put(new OrderPreprocessTask(retryItems, nextRetry));
                } catch (InterruptedException interruptedException) {
                    Thread.currentThread().interrupt();
                    return true;
                }
                log.warn("订单预处理任务失败，已重试入队: retry={}, itemCount={}, err={}", nextRetry, retryItems.size(), ex.getMessage(), ex);
                return false;
            }
            markAsPermanentlyFailed(failedOrderItems, ex);
            log.error("订单预处理任务失败且超过最大重试次数，已标记为永久失败: itemCount={}", failedOrderItems.size(), ex);
            return true;
        }
    }

    private List<OrderItem> failedOrderItems(OrderPreprocessTask task, Exception failure) {
        if (!(failure instanceof OrderPreprocessBatchException batchFailure)) {
            return task.getOrderItems();
        }
        Set<String> failedIds = Set.copyOf(batchFailure.getFailedOrderItemIds());
        return task.getOrderItems().stream()
                .filter(item -> item != null && failedIds.contains(item.getOrderItemId()))
                .toList();
    }

    private void markAsPermanentlyFailed(List<OrderItem> orderItems, Exception failure) {
        String reason = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        for (OrderItem orderItem : orderItems) {
            if (orderItem == null || orderItem.getOrderItemId() == null) {
                continue;
            }
            try {
                orderItemService.markFailedIfCurrent(orderItem, reason);
            } catch (Exception markException) {
                log.error("订单预处理任务标记永久失败异常: orderItemId={}", orderItem.getOrderItemId(), markException);
            }
        }
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @PreDestroy
    public void stop() {
        workerExecutor.shutdown();
        try {
            if (!workerExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                workerExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            workerExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private static class OrderPreprocessTask {
        private final List<OrderItem> orderItems;
        private final int retryCount;

        private OrderPreprocessTask(List<OrderItem> orderItems, int retryCount) {
            this.orderItems = new ArrayList<>(orderItems);
            this.retryCount = retryCount;
        }

        public List<OrderItem> getOrderItems() {
            return orderItems;
        }

        public int getRetryCount() {
            return retryCount;
        }
    }
}
