package com.mes.application.command.typesetting;

import com.mes.application.command.graphics.GraphicsWorkflowService;
import com.mes.application.command.typesetting.AppTypesettingService.AutoLayoutResult;
import com.mes.application.dto.req.typesetting.LayoutConfirmRequest;
import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.mes.domain.order.orderInfo.service.OrderItemService;
import com.mes.domain.order.productionPieceGenerationTask.entity.ProductionPieceGenerationTask;
import com.mes.domain.order.productionPieceGenerationTask.repository.ProductionPieceGenerationTaskRepository;
import com.mes.domain.order.productionPieceGenerationTask.service.ProductionPieceGenerationTaskService.PieceGenerationProgress;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class NormalizedLayoutService {
    private final ProductionPieceGenerationTaskRepository tasks;
    private final OrderInfoService orders;
    private final OrderItemService orderItems;
    private final AppTypesettingService typesetting;
    private final GraphicsWorkflowService workflows;

    @EventListener
    public void onPieceGenerated(PieceGenerationProgress progress) {
        try {
            submitReadyOrders(progress.orderId());
        } catch (RuntimeException ex) {
            // 排版异常不能使已落库的零件被当作预处理失败而重新生成。
            log.error("检查规范化排版任务失败，等待定时补扫，orderId={}", progress.orderId(), ex);
        }
    }

    /** orderId 为空时补扫所有已生成完毕但尚未成功入队的订单。 */
    public void submitReadyOrders(String orderId) {
        record OrderKey(String orderId, String factory) {}
        var ready = tasks.findReadyLayouts(orderId).stream()
                .map(task -> new OrderKey(task.getOrderId(), task.getManufacturerMetaId())).distinct().toList();
        if (orderId == null) {
            log.info("规范化订单补扫，待处理订单数={}", ready.size());
        }
        for (OrderKey key : ready) {
            try {
                submit(key.orderId(), key.factory(), true);
            } catch (RuntimeException ex) {
                log.error("规范化排版未入队，保留待处理任务，orderId={}, manufacturerMetaId={}",
                        key.orderId(), key.factory(), ex);
            }
        }
    }

    public AutoLayoutResult autoLayout(String orderId, String authenticatedFactory) {
        return submit(orderId, authenticatedFactory, false);
    }

    private AutoLayoutResult submit(String orderId, String authenticatedFactory, boolean automatic) {
        if (StringUtils.isBlank(orderId)) {
            throw new IllegalArgumentException("订单 ID 不能为空");
        }
        String id = orderId.trim();
        List<OrderItem> items = orderItems.findAllByOrderId(id);
        if (items.isEmpty()) {
            throw new IllegalArgumentException("订单下没有订单项");
        }
        String factory = items.getFirst().getManufacturerId();
        if (StringUtils.isBlank(factory) || (authenticatedFactory != null && !factory.equals(authenticatedFactory))
                || items.stream().anyMatch(item -> !factory.equals(item.getManufacturerId()))) {
            throw new IllegalArgumentException("只能排版本工厂的整单");
        }
        List<ProductionPieceGenerationTask> generation = tasks.findByOrderIds(List.of(id)).stream()
                .filter(task -> task.getManufacturerMetaId() == null || factory.equals(task.getManufacturerMetaId()))
                .toList();
        List<String> taskIds = generation.stream().filter(ProductionPieceGenerationTask::isAutoLayoutPending)
                .map(ProductionPieceGenerationTask::getId).toList();
        if (automatic && taskIds.isEmpty()) {
            log.info("跳过规范化排版，已无待提交任务，orderId={}, manufacturerMetaId={}", id, factory);
            return null;
        }
        OrderInfo order = orders.findByOrderIdAndManufacturerId(id, factory);
        if (order == null || order.getStatus() == OrderStatus.RETURNED || order.getStatus() == OrderStatus.PACKAGED
                || !items.stream().allMatch(OrderItem::hasFlatbedIndoorPhotoProcess)) {
            if (automatic) {
                tasks.finishAutoLayout(taskIds, null);
                log.info("订单已失效或工艺不满足规范化排版要求，orderId={}", id);
                return null;
            }
            throw new IllegalArgumentException("仅支持所有订单项均含平板户内写真或写真板材直喷工艺的有效订单");
        }
        Set<String> itemIds = items.stream().map(OrderItem::getOrderItemId).collect(Collectors.toSet());
        boolean generating = generation.stream().anyMatch(task -> task.getOrderItemIdList() != null
                && task.getOrderItemIdList().stream().anyMatch(itemIds::contains));
        if (generating || order.getStatus() == OrderStatus.FAILED
                || items.stream().anyMatch(item -> item.getStatus() != OrderStatus.IN_PRODUCTION)) {
            if (automatic) {
                log.info("跳过规范化排版，orderId={}, manufacturerMetaId={}, reason={}", id, factory,
                        generating ? "零件仍在生成" : order.getStatus() == OrderStatus.FAILED ? "订单处理失败" : "订单项不在生产中");
                return null;
            }
            throw new IllegalArgumentException("订单项尚未全部预处理成功");
        }
        LayoutConfirmRequest request = typesetting.completedOrderLayoutRequest(id, factory, items);
        // 预处理和蒙版回调已经在图形工作流内，直接调用 autoNormalizedLayout 会跳过排版入队切面。
        // 使用与切面相同的入口，按整单零件生成稳定请求号，由工作流唯一索引处理并发、重投。
        String key = "normalized-order:" + id + ":" + request.getTypesettingCells().stream()
                .map(cell -> cell.getSourceId()).collect(Collectors.joining(","));
        var job = workflows.submit("RESULT_TO_LAYOUT", request, key);
        String layoutId = AppTypesettingService.resultLayoutId(job.id());
        if (!taskIds.isEmpty()) {
            tasks.finishAutoLayout(taskIds, layoutId);
        }
        log.info("规范化排版已入队，orderId={}, manufacturerMetaId={}, layoutId={}, graphicsTaskId={}",
                id, factory, layoutId, job.id());
        return new AutoLayoutResult(layoutId, factory, job.id());
    }
}
