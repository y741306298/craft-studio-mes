package com.mes.domain.order.orderInfo.repository;

import com.mes.domain.base.repository.BaseRepository;
import com.mes.domain.order.orderInfo.entity.OrderItem;

import java.util.List;
import java.util.Map;
import java.util.Collection;

public interface OrderItemRepository extends BaseRepository<OrderItem> {

    /** 在指定工厂的有效订单项中，关联有效订单按名称筛选，返回业务 ID 和历史主键引用。 */
    List<String> findItemIdsByOrderNames(String manufacturerId, String customerName, String orgName);

    /** 预处理写入必须同时匹配原始订单项、可处理状态和任务开始时的请求 ID。 */
    boolean markInProductionIfCurrent(OrderItem item);

    boolean markFailedIfCurrent(OrderItem item, String reason);

    boolean changePreprocessRequestIdIfCurrent(OrderItem item, String nextRequestId);

    boolean updateMaskIfCurrent(OrderItem item);

    boolean updateProductionImagesIfCurrent(OrderItem item);

    List<OrderItem> findByOrderItemIds(Collection<String> orderItemIds);

    /**
     * 批量查询指定订单下可能已存在的订单项，供订单导入时一次性完成去重检查。
     */
    List<OrderItem> findByOrderIdAndOrderItemIds(String orderId, Collection<String> orderItemIds);

    List<OrderItem> findByOrderIds(Collection<String> orderIds);

    /** 批量核对残版所属订单的工艺与状态，无需加载完整的订单项快照。 */
    List<OrderItem> findLayoutItems(String manufacturerMetaId, Collection<String> orderIds);

    /** 按创建时间正序查询指定订单的全部有效订单项。 */
    List<OrderItem> findAllByOrderId(String orderId);

    /** 批量软删除订单项。 */
    long deleteByIds(Collection<String> ids);

    /**
     * 根据条件过滤订单项列表，并优先返回加急订单项。
     *
     * @param current 当前页码
     * @param size 每页大小
     * @param filters 过滤条件
     * @return 订单项列表
     */
    List<OrderItem> filterListUrgentFirst(long current, int size, Map<String, Object> filters);

    /** 根据条件全量查询订单项，不应用分页限制，并优先返回加急订单项。 */
    List<OrderItem> filterAllUrgentFirst(Map<String, Object> filters);
}
