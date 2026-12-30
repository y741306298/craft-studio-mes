package com.mes.domain.order.orderInfo.service;

import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.productionPieceGenerationTask.service.ProductionPieceGenerationTaskService;
import com.mes.domain.order.orderInfo.repository.OrderItemRepository;
import com.mes.domain.order.orderInfo.repository.OrderInfoRepository;
import com.piliofpala.craftstudio.shared.domain.base.exception.BusinessNotAllowException;
import io.micrometer.common.util.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;

@Service
public class OrderItemService {

    @Autowired
    private OrderItemRepository orderItemRepository;
    @Autowired
    private OrderInfoRepository orderInfoRepository;
    @Autowired
    private ProductionPieceGenerationTaskService generationTasks;
    @Autowired
    private OrderPreprocessingService orderPreprocessingService;

    public List<String> findItemIdsByOrderNames(String manufacturerId, String customerName, String orgName) {
        if (StringUtils.isBlank(manufacturerId)) {
            throw new IllegalArgumentException("manufacturerMetaId 不能为空");
        }
        return orderItemRepository.findItemIdsByOrderNames(manufacturerId, customerName, orgName);
    }

    /**
     * 根据 ID 获取订单项
     * @param id 订单项 ID
     * @return 订单项实体
     */
    public OrderItem findById(String id) {
        if (StringUtils.isBlank(id)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项 ID 不能为空");
        }
        return orderItemRepository.findById(id);
    }

    /**
     * 根据 orderItemId 获取订单项
     * @param orderItemId 订单项业务 ID
     * @return 订单项实体
     */
    public OrderItem findByOrderItemId(String orderItemId) {
        if (StringUtils.isBlank(orderItemId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项业务 ID 不能为空");
        }

        java.util.Map<String, Object> filters = new java.util.HashMap<>();
        filters.put("orderItemId", orderItemId);
        java.util.List<OrderItem> items = orderItemRepository.filterList(1, 1, filters);
        
        if (items == null || items.isEmpty()) {
            return null;
        }
        
        return items.get(0);
    }

    public List<OrderItem> findByOrderItemIds(Collection<String> orderItemIds) {
        if (orderItemIds == null || orderItemIds.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        return orderItemRepository.findByOrderItemIds(orderItemIds);
    }

    public List<OrderItem> findAllByOrderId(String orderId) {
        if (StringUtils.isBlank(orderId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单 ID 不能为空");
        }
        return orderItemRepository.findAllByOrderId(orderId);
    }

    public long deleteOrderItemsByIds(Collection<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        return orderItemRepository.deleteByIds(ids);
    }

    /**
     * 根据订单 ID 查询订单项列表（支持分页）
     * @param orderId 订单 ID
     * @param current 当前页码
     * @param size 每页大小
     * @return 订单项列表
     */
    public java.util.List<OrderItem> findByOrderId(String orderId,String manufacturerId, int current, int size) {

        if (size <= 0 || size > 100) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "每页大小必须在 1-100 之间");
        }
        if (StringUtils.isBlank(orderId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单 ID 不能为空");
        }

        java.util.Map<String, Object> filters = new java.util.HashMap<>();
        filters.put("orderId", orderId);
        if (StringUtils.isNotBlank(manufacturerId)) {
            filters.put("manufacturerId", manufacturerId);
        }
        return orderItemRepository.filterList(current, size, filters);
    }

    /**
     * 根据条件过滤订单项列表（支持分页）
     * @param current 当前页码
     * @param size 每页大小
     * @param filters 过滤条件
     * @return 订单项列表
     */
    public java.util.List<OrderItem> filterList(int current, int size, Map<String, Object> filters) {
        if (size <= 0 || size > 100) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "每页大小必须在 1-100 之间");
        }
        return orderItemRepository.filterList(current, size, filters);
    }

    /**
     * 查询长时间未更新的待预处理订单项。
     *
     * <p>这是后台恢复任务使用的内部查询，不受面向分页接口的 100 条限制。</p>
     */
    public List<OrderItem> findStalePendingItems(Date updatedBefore, int limit) {
        if (updatedBefore == null) {
            throw new IllegalArgumentException("截止更新时间不能为空");
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("查询数量必须大于 0");
        }
        Map<String, Object> filters = new HashMap<>();
        filters.put("status", OrderStatus.PENDING.getCode());
        filters.put("updateTime_lte", updatedBefore);
        return orderItemRepository.filterList(1, limit, filters);
    }

    /**
     * 根据条件过滤订单项列表（支持分页），优先返回加急订单项，并保留原有更新时间倒序逻辑。
     *
     * @param current 当前页码
     * @param size 每页大小
     * @param filters 过滤条件
     * @return 订单项列表
     */
    public java.util.List<OrderItem> filterListUrgentFirst(int current, int size, Map<String, Object> filters) {
        if (size <= 0 || size > 100) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "每页大小必须在 1-100 之间");
        }
        return orderItemRepository.filterListUrgentFirst(current, size, filters);
    }

    /**
     * 根据条件全量过滤订单项列表，优先返回加急订单项，并保留原有更新时间倒序逻辑。
     *
     * @param filters 过滤条件
     * @return 订单项列表
     */
    public java.util.List<OrderItem> filterAllUrgentFirst(Map<String, Object> filters) {
        return orderItemRepository.filterAllUrgentFirst(filters);
    }

    /**
     * 根据条件统计订单项数量
     * @param filters 过滤条件
     * @return 订单项数量
     */
    public long filterTotal(Map<String, Object> filters) {
        return orderItemRepository.filterTotal(filters);
    }

    /**
     * 添加订单项
     * @param orderItem 订单项实体
     * @return 添加后的实体
     */
    public OrderItem addOrderItem(OrderItem orderItem) {
        return addOrderItem(orderItem, null);
    }

    /** orderCount 为整单份数，未提供时保留主表原值。 */
    public OrderItem addOrderItem(OrderItem orderItem, Integer orderCount) {
        if (orderItem == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项不能为空");
        }
        if (StringUtils.isBlank(orderItem.getOrderItemId())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项 ID 不能为空");
        }
        if (StringUtils.isBlank(orderItem.getOrderId())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单 ID 不能为空");
        }

        if (orderItem.getProcedureFlow() == null && orderItem.getMtoProduct() != null) {
            orderItem.setProcedureFlow(orderPreprocessingService.convertProcessFlowToProcedureFlow(orderItem.getMtoProduct()));
        }

        if (orderItem.getMtoProduct() != null && (orderItem.getMaterial() == null
                || StringUtils.isBlank(orderItem.getMaterial().getMaterialId()))) {
            var material = orderPreprocessingService.getMaterialConfigFromMTOProduct(orderItem.getMtoProduct());
            if (material != null && StringUtils.isNotBlank(material.getMaterialId())) {
                orderItem.setMaterial(material);
            }
        }
        OrderItem saved = orderItemRepository.add(orderItem);
        if (orderCount != null) {
            orderInfoRepository.updateCount(saved.getOrderId(), saved.getManufacturerId(), orderCount);
        }
        if (saved.hasFlatbedIndoorPhotoProcess()) {
            generationTasks.createForItems(saved.getOrderId(), List.of(saved));
        }
        return saved;
    }

    /**
     * 批量添加订单项。
     *
     * @param orderItems 待添加的订单项
     * @return 添加后的订单项（包含持久化生成的 ID）
     */
    public List<OrderItem> batchAddOrderItems(List<OrderItem> orderItems) {
        if (orderItems == null || orderItems.isEmpty()) {
            return List.of();
        }
        for (OrderItem orderItem : orderItems) {
            if (orderItem == null) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项不能为空");
            }
            if (StringUtils.isBlank(orderItem.getOrderItemId())) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项 ID 不能为空");
            }
            if (StringUtils.isBlank(orderItem.getOrderId())) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单 ID 不能为空");
            }
        }
        return List.copyOf(orderItemRepository.batchAdd(orderItems));
    }

    /**
     * 更新订单项
     * @param orderItem 订单项实体
     */
    public void updateOrderItem(OrderItem orderItem) {
        if (orderItem == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项不能为空");
        }
        if (StringUtils.isBlank(orderItem.getId())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项 ID 不能为空");
        }

        orderItemRepository.update(orderItem);
    }

    public boolean markInProductionIfCurrent(OrderItem item) {
        return orderItemRepository.markInProductionIfCurrent(item);
    }

    public boolean changePreprocessRequestIdIfCurrent(OrderItem item, String nextRequestId) {
        if (!orderItemRepository.changePreprocessRequestIdIfCurrent(item, nextRequestId)) {
            return false;
        }
        item.setPreprocessRequestId(nextRequestId);
        return true;
    }

    public boolean updateMaskIfCurrent(OrderItem item) {
        return orderItemRepository.updateMaskIfCurrent(item);
    }

    public boolean updateProductionImagesIfCurrent(OrderItem item) {
        return orderItemRepository.updateProductionImagesIfCurrent(item);
    }

    public void batchUpdateOrderItems(List<OrderItem> orderItems) {
        if (orderItems == null || orderItems.isEmpty()) {
            return;
        }
        List<OrderItem> validItems = orderItems.stream()
                .filter(java.util.Objects::nonNull)
                .filter(item -> StringUtils.isNotBlank(item.getId()))
                .toList();
        if (!validItems.isEmpty()) {
            orderItemRepository.batchUpdate(validItems);
        }
    }

    /**
     * 删除订单项
     * @param id 订单项 ID
     */
    public void deleteOrderItem(String id) {
        if (StringUtils.isBlank(id)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项 ID 不能为空");
        }

        OrderItem orderItem = findById(id);
        if (orderItem != null) {
            orderItemRepository.delete(orderItem);
        }
    }

    /**
     * 标记订单项为失败状态
     * @param reason 失败原因
     */
    public void markAsFailed(String orderItemId, String reason) {
        if (StringUtils.isBlank(orderItemId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "orderItemId 不能为空");
        }

        OrderItem orderItem = findByOrderItemId(orderItemId);
        if (orderItem != null) {
            markFailedIfCurrent(orderItem, reason);
        }
    }

    public boolean markFailedIfCurrent(OrderItem item, String reason) {
        return orderItemRepository.markFailedIfCurrent(item, reason);
    }



}
