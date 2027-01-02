package com.mes.domain.manufacturer.productionPiece.service;

import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.manufacturer.procedureFlow.enums.NodeStatus;
import com.mes.domain.manufacturer.procedureFlow.util.ProcedureFlowNodeMatcher;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.entity.PieceQuantityDeficitRecord;
import com.mes.domain.manufacturer.productionPiece.entity.PieceQuantityTransfer;
import com.mes.domain.manufacturer.productionPiece.entity.PrintedPieceTransfer;
import com.mes.domain.manufacturer.productionPiece.enums.ProductionPieceStatus;
import com.mes.domain.manufacturer.productionPiece.repository.PieceQuantityDeficitRecordRepository;
import com.mes.domain.manufacturer.productionPiece.repository.ProductionPieceRepository;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.mes.domain.order.orderInfo.service.OrderItemService;
import com.piliofpala.craftstudio.shared.domain.base.exception.BusinessNotAllowException;
import com.piliofpala.craftstudio.shared.domain.file.vo.FilePreview;
import com.piliofpala.craftstudio.shared.domain.file.vo.ImageFile;
import io.micrometer.common.util.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.Collection;
import com.mes.domain.manufacturer.procedureFlow.vo.ProcessingFlowCondition;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class ProductionPieceService {

    @Autowired
    private ProductionPieceRepository productionPieceRepository;

    @Autowired
    private PieceQuantityDeficitRecordRepository pieceQuantityDeficitRecordRepository;

    @Autowired
    private OrderItemService orderItemService;

    @Autowired
    private OrderInfoService orderInfoService;

    /**
     * 根据多条件查询生产工件（支持分页）
     * @param status 状态
     * @param material 材质（从关联的 TypesettingInfo 获取，这里暂时不支持）
     * @param nodeName 工序节点名称
     * @param startDate 开始时间（可为 null）
     * @param endDate 结束时间（可为 null）
     * @param current 当前页码
     * @param size 每页大小
     * @return 生产工件列表
     */
    public List<ProductionPiece> findProductionPiecesByConditions(
            String manufacturerId,
            String status,
            String materialName,
            String processingName,
            String orderItemId,
            String routeId,
            Date startTime,
            Date endTime,
            int current,
            int size) {
        ProcessingFlowCondition condition = null;
        if (StringUtils.isNotBlank(processingName)) {
            condition = new ProcessingFlowCondition();
            condition.setProcessName(processingName);
        }
        return findProductionPiecesByProcessingConditions(manufacturerId, status, materialName,
                condition == null ? null : java.util.List.of(condition), orderItemId, routeId, startTime, endTime, current, size);
    }

    public List<ProductionPiece> findProductionPiecesByConditions(
            String manufacturerId,
            String status,
            String materialName,
            String processingName,
            String orderItemId,
            Date startTime,
            Date endTime,
            int current,
            int size) {
        return findProductionPiecesByConditions(
                manufacturerId, status, materialName, processingName, orderItemId, null, startTime, endTime, current, size
        );
    }

    public List<ProductionPiece> findProductionPiecesByConditions(
            String manufacturerId,
            String status,
            String materialName,
            String processingName,
            Date startTime,
            Date endTime,
            int current,
            int size) {
        return findProductionPiecesByConditions(
                manufacturerId, status, materialName, processingName, null, null, startTime, endTime, current, size
        );
    }

    public List<ProductionPiece> findProductionPiecesByProcessingConditions(
            String manufacturerId,
            String status,
            String materialName,
            List<ProcessingFlowCondition> processingName,
            String orderItemId,
            String routeId,
            Date startTime,
            Date endTime,
            int current,
            int size) {


        if (current < 1) {
            current = 1;
        }
        if (size < 1) {
            size = 50;
        }

        Map<String, Object> filters = new HashMap<>();
        filters.put("manufacturerId",manufacturerId);
        if (StringUtils.isNotBlank(status)) {
            filters.put("status", status);
        }
        if (StringUtils.isNotBlank(materialName)) {
            filters.put("materialConfig.materialSnapshot.name_like", materialName);
        }
        if (startTime != null) {
            filters.put("createTime_gte", startTime);
        }
        if (endTime != null) {
            filters.put("createTime_lte", endTime);
        }
        if (processingName != null && !processingName.isEmpty()) {
            List<Map<String, Object>> processingFilters = processingName.stream()
                    .filter(Objects::nonNull)
                    .filter(condition -> StringUtils.isNotBlank(condition.getProcessName()))
                    .map(condition -> {
                        Map<String, Object> nodeFilter = new HashMap<String, Object>();
                        nodeFilter.put("nodeName", condition.getProcessName());
                        if (StringUtils.isNotBlank(condition.getAccessoryName())) {
                            nodeFilter.put("paramConfigs.param.accessorySnapshot.name", condition.getAccessoryName());
                        }
                        return nodeFilter;
                    })
                    .collect(Collectors.toList());
            if (!processingFilters.isEmpty()) {
                filters.put("procedureFlow.nodes_elemMatchAll", processingFilters);
            }
        }
        if (StringUtils.isNotBlank(orderItemId)) {
            filters.put("orderItemId", orderItemId);
        }
        if (StringUtils.isNotBlank(routeId)) {
            filters.put("routeId", routeId);
        }

        return productionPieceRepository.filterList(current, size, filters);
    }

    public List<ProductionPiece> findPendingTypesettingPiecesByProcessingConditions(
            String manufacturerId, String materialName, List<ProcessingFlowCondition> processingName,
            String orderItemId, Collection<String> orderItemIds, String routeId, Date startTime, Date endTime, boolean urgent, long offset, int size) {
        return productionPieceRepository.listPendingTypesettingPiecesByConditions(
                manufacturerId, materialName, processingName, orderItemId, orderItemIds, routeId, startTime, endTime, urgent, offset, size);
    }

    public List<ProductionPiece> findPendingTypesettingPiecesByOrderItemIds(
            String manufacturerId, Collection<String> orderItemIds, String materialName,
            List<ProcessingFlowCondition> processingName, String routeId, Date startTime, Date endTime) {
        return productionPieceRepository.findPendingTypesettingPiecesByOrderItemIds(manufacturerId, orderItemIds,
                materialName, processingName, routeId, startTime, endTime);
    }

    public long countPendingTypesettingPiecesByProcessingConditions(
            String manufacturerId, String materialName, List<ProcessingFlowCondition> processingName,
            String orderItemId, Collection<String> orderItemIds, String routeId, Date startTime, Date endTime, boolean urgent) {
        return productionPieceRepository.countPendingTypesettingPiecesByConditions(
                manufacturerId, materialName, processingName, orderItemId, orderItemIds, routeId, startTime, endTime, urgent);
    }

    public List<ProductionPiece> findCreatedBetween(
            Date startTime, Date endExclusive, int current, int size) {
        if (startTime == null || endExclusive == null) {
            throw new IllegalArgumentException("开始时间和结束时间不能为空");
        }
        if (!startTime.before(endExclusive)) {
            throw new IllegalArgumentException("开始时间必须早于结束时间");
        }
        Map<String, Object> filters = new HashMap<>();
        filters.put("createTime_gte", startTime);
        // 仓储层仅支持包含上界；减一毫秒使 endExclusive 保持严格排除语义。
        filters.put("createTime_lte", new Date(endExclusive.getTime() - 1));
        return productionPieceRepository.filterList(current, size, filters);
    }

    public long normalizeInProgressStatuses(String manufacturerId, String packedStatus) {
        if (StringUtils.isBlank(manufacturerId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "manufacturerMetaId 不能为空");
        }
        return productionPieceRepository.normalizeInProgressStatuses(manufacturerId, packedStatus);
    }

    public List<ProductionPiece> findProductionPiecesByProcessingConditions(
            String manufacturerId,
            String status,
            String materialName,
            List<ProcessingFlowCondition> processingName,
            String orderItemId,
            Date startTime,
            Date endTime,
            int current,
            int size) {
        return findProductionPiecesByProcessingConditions(
                manufacturerId,
                status,
                materialName,
                processingName,
                orderItemId,
                null,
                startTime,
                endTime,
                current,
                size
        );
    }

    public List<ProductionPiece> findProductionPiecesByProcessingConditions(
            String manufacturerId,
            String status,
            String materialName,
            List<ProcessingFlowCondition> processingName,
            Date startTime,
            Date endTime,
            int current,
            int size) {
        return findProductionPiecesByProcessingConditions(
                manufacturerId,
                status,
                materialName,
                processingName,
                null,
                null,
                startTime,
                endTime,
                current,
                size
        );
    }

    public List<ProductionPiece> listPendingPackagingPiecesByConditions(String manufacturerId, String materialName, List<ProcessingFlowCondition> processNames, Double width, String routeId) {
        return productionPieceRepository.listPendingPackagingPiecesByConditions(manufacturerId, materialName, processNames, width, routeId);
    }

    /**
     * 根据多条件查询生产工件总数
     * @param status 状态
     * @param material 材质
     * @param nodeName 工序节点名称
     * @param startDate 开始时间（可为 null）
     * @param endDate 结束时间（可为 null）
     * @return 总数
     */
    public long countProductionPiecesByConditions(
            String status,
            String material,
            String nodeName,
            Date startDate,
            Date endDate) {
        Map<String, Object> filters = new HashMap<>();

        if (StringUtils.isNotBlank(status)) {
            filters.put("status", status);
        }
        if (StringUtils.isNotBlank(material)) {
            filters.put("material", material);
        }
        if (startDate != null) {
            filters.put("createTime_gte", startDate);
        }
        if (endDate != null) {
            filters.put("createTime_lte", endDate);
        }

        long total = filters.isEmpty() ? productionPieceRepository.total() : productionPieceRepository.filterTotal(filters);

        if (StringUtils.isNotBlank(nodeName)) {
            List<ProductionPiece> allItems = filters.isEmpty() ? 
                productionPieceRepository.filterList(1, Integer.MAX_VALUE, new HashMap<>()) :
                productionPieceRepository.filterList(1, Integer.MAX_VALUE, filters);
            return allItems.stream()
                .filter(piece -> {
                    if (piece.getProcedureFlow() != null && piece.getProcedureFlow().getNodes() != null) {
                        return piece.getProcedureFlow().getNodes().stream()
                            .anyMatch(node -> nodeName.equals(node.getNodeName()));
                    }
                    return false;
                })
                .count();
        }

        return total;
    }

    /**
     * 根据订单项目 ID 查询生产工件（支持分页）
     */
    public List<ProductionPiece> findProductionPiecesByOrderItemId(String orderItemId, int current, int size) {

        if (size <= 0 || size > 100) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "每页大小必须在 1-100 之间");
        }
        if (StringUtils.isBlank(orderItemId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项目 ID 不能为空");
        }

        Map<String, String> searchFilters = new HashMap<>();
        searchFilters.put("orderItemId", orderItemId);
        return productionPieceRepository.fuzzySearch(searchFilters, current, size);
    }

    /**
     * 根据订单项目 ID 批量更新生产工件加急状态。
     */
    public void updateUrgentByOrderItemId(String orderItemId, Boolean isUrgent) {
        if (StringUtils.isBlank(orderItemId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项目 ID 不能为空");
        }
        if (isUrgent == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "加急状态不能为空");
        }

        productionPieceRepository.updateUrgentByOrderItemId(orderItemId, isUrgent);
    }

    /**
     * 根据订单项目 ID 删除全部生产工件。
     */
    public long deleteProductionPiecesByOrderItemId(String orderItemId) {
        if (StringUtils.isBlank(orderItemId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项目 ID 不能为空");
        }
        return productionPieceRepository.deleteByOrderItemId(orderItemId);
    }

    public long deleteProductionPiecesByOrderItemIds(Collection<String> orderItemIds) {
        if (orderItemIds == null || orderItemIds.isEmpty()) {
            return 0;
        }
        return productionPieceRepository.deleteByOrderItemIds(orderItemIds);
    }

    /** 批量将订单项下的生产工件重置到待排版节点。 */
    public long resetToPendingTypesettingByOrderItemIds(Collection<String> orderItemIds) {
        if (orderItemIds == null || orderItemIds.isEmpty()) {
            return 0;
        }
        return productionPieceRepository.resetToPendingTypesettingByOrderItemIds(orderItemIds);
    }

    /**
     * 根据工艺路线 ID 查询生产工件（支持分页）
     */
    public List<ProductionPiece> findProductionPiecesByProcedureFlowId(String procedureFlowId, int current, int size) {

        if (size <= 0 || size > 100) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "每页大小必须在 1-100 之间");
        }
        if (StringUtils.isBlank(procedureFlowId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "工艺路线 ID 不能为空");
        }

        Map<String, String> searchFilters = new HashMap<>();
        searchFilters.put("procedureFlowId", procedureFlowId);
        return productionPieceRepository.fuzzySearch(searchFilters, current, size);
    }

    /**
     * 获取生产工件总数
     */
    public long getTotalCount(String orderItemId) {
        if (StringUtils.isNotBlank(orderItemId)) {
            Map<String, String> searchFilters = new HashMap<>();
            searchFilters.put("orderItemId", orderItemId);
            return productionPieceRepository.totalByFuzzySearch(searchFilters);
        } else {
            return productionPieceRepository.total();
        }
    }

    /**
     * 添加生产工件
     */
    public ProductionPiece addProductionPiece(ProductionPiece productionPiece) {
        if (productionPiece == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件不能为空");
        }
        if (StringUtils.isBlank(productionPiece.getOrderItemId())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项目 ID 不能为空");
        }
        if (StringUtils.isBlank(productionPiece.getProductionPieceType())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件类型不能为空");
        }

        syncOrderMetadataFromOrderItem(productionPiece);

        // 生成唯一的 productionPieceId
        if (StringUtils.isBlank(productionPiece.getProductionPieceId())) {
            productionPiece.setProductionPieceId(com.mes.domain.shared.utils.IdGenerator.generateId("PP"));
        }

        return productionPieceRepository.add(productionPiece);
    }

    private void syncOrderMetadataFromOrderItem(ProductionPiece productionPiece) {
        if (productionPiece == null || StringUtils.isBlank(productionPiece.getOrderItemId())) {
            return;
        }
        OrderItem orderItem = orderItemService.findByOrderItemId(productionPiece.getOrderItemId());
        if (orderItem == null) {
            return;
        }
        if (productionPiece.getChannel() == null) {
            productionPiece.setChannel(orderItem.getChannel());
        }
        if (productionPiece.getChannel() == null && StringUtils.isNotBlank(orderItem.getOrderId())) {
            OrderInfo orderInfo = orderInfoService.findByOrderId(orderItem.getOrderId());
            if (orderInfo != null) {
                productionPiece.setChannel(orderInfo.getChannel());
            }
        }
        if (StringUtils.isBlank(productionPiece.getRouteId())) {
            productionPiece.setRouteId(orderItem.getRouteId());
        }
        if (StringUtils.isBlank(productionPiece.getRouteNodeId())) {
            productionPiece.setRouteNodeId(orderItem.getRouteNodeId());
        }
    }

    private void updateProductionPieceWithOrderMetadata(ProductionPiece productionPiece) {
        syncOrderMetadataFromOrderItem(productionPiece);
        productionPieceRepository.update(productionPiece);
    }

    /**
     * 更新生产工件
     */
    public void updateProductionPiece(ProductionPiece productionPiece) {
        if (productionPiece == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件不能为空");
        }
        if (StringUtils.isBlank(productionPiece.getId())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件 ID 不能为空");
        }

        updateProductionPieceWithOrderMetadata(productionPiece);
    }

    public void saveAutoLayoutPadding(ProductionPiece piece, double width, double height,
                                      String svgUrl, long sizeInBytes) {
        if (StringUtils.isBlank(svgUrl)) {
            throw new IllegalStateException("单件自动排版未取得扩边 SVG 的 OSS 地址");
        }
        ImageFile mask = new ImageFile();
        if (piece.getMaskImageFile() != null) {
            BeanUtils.copyProperties(piece.getMaskImageFile(), mask);
        }
        mask.setRawFile(svgUrl);
        mask.setFilePreview(new FilePreview(svgUrl, svgUrl, svgUrl));
        mask.setMimeType("image/svg+xml");
        mask.setSizeInBytes(sizeInBytes);
        if (!productionPieceRepository.updateAutoLayoutPadding(piece, width, height, mask)) {
            throw new IllegalStateException("生产工件已变更，请重新提交自动排版：" + piece.getProductionPieceId());
        }

        piece.setWidth(width);
        piece.setHeight(height);
        if (piece.getTrueWidth() != null) {
            piece.setTrueWidth(width);
        }
        if (piece.getTrueHeight() != null) {
            piece.setTrueHeight(height);
        }
        piece.setMaskImageFile(mask);
        piece.setRouteSvg(svgUrl);
        piece.setAutoLayoutPaddedSvg(svgUrl);
        Long revision = piece.getPackagingRevision();
        piece.setPackagingRevision(revision == null ? 1L : revision + 1);
    }

    /**
     * Batch-persist packaging state for already-loaded production pieces.
     *
     * <p>The add-package flow only changes fields on complete entities loaded from MongoDB,
     * so it must not re-read order metadata once per piece before writing. The repository
     * uses one unordered MongoDB bulk operation for the whole request.</p>
     */
    public void batchUpdatePackagingState(List<ProductionPiece> productionPieces) {
        if (productionPieces == null || productionPieces.isEmpty()) {
            return;
        }
        List<ProductionPiece> validPieces = productionPieces.stream()
                .filter(Objects::nonNull)
                .filter(piece -> StringUtils.isNotBlank(piece.getId()))
                .toList();
        if (!validPieces.isEmpty()) {
            productionPieceRepository.batchUpdate(validPieces);
        }
    }

    public long updateChannelByIds(Collection<String> ids,
                                   com.mes.domain.order.orderInfo.vo.OrderChannelInfo channel) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        return productionPieceRepository.updateChannelByIds(ids, channel);
    }

    /**
     * 删除生产工件
     */
    public void deleteProductionPiece(String id) {
        if (StringUtils.isBlank(id)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "ID 不能为空");
        }

        ProductionPiece productionPiece = productionPieceRepository.findById(id);
        if (productionPiece != null) {
            productionPieceRepository.delete(productionPiece);
        }
    }

    /**
     * 根据 ID 获取生产工件
     */
    public ProductionPiece findById(String id) {
        if (StringUtils.isBlank(id)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "ID 不能为空");
        }
        return productionPieceRepository.findById(id);
    }

    public Map<String, ProductionPiece> findByIds(Collection<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return java.util.Collections.emptyMap();
        }
        return productionPieceRepository.findByIds(ids);
    }

    public long transferTypesettingQuantitiesToPrinting(Map<String, Integer> requiredQuantities) {
        if (requiredQuantities == null || requiredQuantities.isEmpty()) {
            return 0;
        }
        return productionPieceRepository.transferTypesettingQuantitiesToPrinting(requiredQuantities);
    }

    /**
     * 根据 productionPieceId 获取生产工件
     *
     * @param productionPieceId 生产工件唯一标识
     * @return 生产工件对象
     */
    public ProductionPiece findByProductionPieceId(String productionPieceId) {
        if (StringUtils.isBlank(productionPieceId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件唯一标识不能为空");
        }

        List<ProductionPiece> pieces = productionPieceRepository.filterList(1, 1, 
            java.util.Collections.singletonMap("productionPieceId", productionPieceId));
        
        if (pieces == null || pieces.isEmpty()) {
            return null;
        }
        
        return pieces.get(0);
    }

    public List<ProductionPiece> findByProductionPieceIds(Collection<String> productionPieceIds) {
        if (productionPieceIds == null || productionPieceIds.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        return productionPieceRepository.findByProductionPieceIds(productionPieceIds);
    }

    public List<ProductionPiece> findByOrderItemIds(Collection<String> orderItemIds) {
        if (orderItemIds == null || orderItemIds.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        return productionPieceRepository.findByOrderItemIds(orderItemIds);
    }

    public List<ProductionPiece> findPendingPackagingPiecesByOrderItemIds(String manufacturerId,
            Collection<String> orderItemIds, String materialName) {
        if (orderItemIds == null || orderItemIds.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        return productionPieceRepository.findPendingPackagingPiecesByOrderItemIds(
                manufacturerId, orderItemIds, materialName);
    }

    /**
     * 根据 productionPieceId 更新生产工件
     *
     * @param productionPieceId 生产工件唯一标识
     * @param productionPiece 生产工件对象（包含要更新的字段）
     */
    public void updateProductionPieceByProductionPieceId(String productionPieceId, ProductionPiece productionPiece) {
        if (StringUtils.isBlank(productionPieceId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件唯一标识不能为空");
        }
        if (productionPiece == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件对象不能为空");
        }

        ProductionPiece existingPiece = findByProductionPieceId(productionPieceId);
        if (existingPiece == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件不存在：" + productionPieceId);
        }

        // 复制要更新的字段
        if (productionPiece.getStatus() != null) {
            existingPiece.setStatus(productionPiece.getStatus());
        }
        if (productionPiece.getIsUrgent() != null) {
            existingPiece.setIsUrgent(productionPiece.getIsUrgent());
        }
        if (productionPiece.getQuantity() != null) {
            existingPiece.setQuantity(productionPiece.getQuantity());
        }
        if (productionPiece.getTemplateCode() != null) {
            existingPiece.setTemplateCode(productionPiece.getTemplateCode());
        }
        if (productionPiece.getPositionType() != null) {
            existingPiece.setPositionType(productionPiece.getPositionType());
        }
        if (productionPiece.getPositionCode() != null) {
            existingPiece.setPositionCode(productionPiece.getPositionCode());
        }
        if (productionPiece.getProductImageFile() != null) {
            existingPiece.setProductImageFile(productionPiece.getProductImageFile());
        }
        if (productionPiece.getMaskImageFile() != null) {
            existingPiece.setMaskImageFile(productionPiece.getMaskImageFile());
        }
        if (productionPiece.getProcedureFlow() != null) {
            existingPiece.setProcedureFlow(productionPiece.getProcedureFlow());
        }
        updateProductionPieceWithOrderMetadata(existingPiece);
    }

    /**
     * 批量添加生产工件
     */
    public List<ProductionPiece> batchAddProductionPieces(List<ProductionPiece> productionPieces) {
        if (productionPieces == null || productionPieces.isEmpty()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件列表不能为空");
        }

        for (ProductionPiece piece : productionPieces) {
            if (StringUtils.isBlank(piece.getOrderItemId())) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "订单项目 ID 不能为空");
            }
            if (StringUtils.isBlank(piece.getProductionPieceType())) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件类型不能为空");
            }
            syncOrderMetadataFromOrderItem(piece);

            // 生成唯一的 productionPieceId
            if (StringUtils.isBlank(piece.getProductionPieceId())) {
                piece.setProductionPieceId(com.mes.domain.shared.utils.IdGenerator.generateId("PP"));
            }
        }

        return (List<ProductionPiece>) productionPieceRepository.batchAdd(productionPieces);
    }

    /**
     * 更新生产工件状态
     */
    public void updateProductionPieceStatus(String id, ProductionPieceStatus status) {
        if (StringUtils.isBlank(id)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件 ID 不能为空");
        }
        if (status == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "状态不能为空");
        }

        ProductionPiece productionPiece = findById(id);
        if (productionPiece == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件不存在");
        }

        productionPiece.setStatus(status.getCode());
        updateProductionPieceWithOrderMetadata(productionPiece);
    }

    /**
     * 根据 productionPieceId 更新生产工件状态
     *
     * @param productionPieceId 生产工件唯一标识
     * @param status 目标状态
     */
    public void updateProductionPieceStatusByproductionPieceId(String productionPieceId, ProductionPieceStatus status) {
        if (StringUtils.isBlank(productionPieceId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件唯一标识不能为空");
        }
        if (status == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "状态不能为空");
        }

        ProductionPiece productionPiece = findByProductionPieceId(productionPieceId);
        if (productionPiece == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件不存在：" + productionPieceId);
        }

        productionPiece.setStatus(status.getCode());
        updateProductionPieceWithOrderMetadata(productionPiece);
    }

    /**
     * 状态机转换：开始排版
     *
     * @param id 生产工件 ID
     */
    public void startTypesetting(String id) {
        ProductionPiece piece = findById(id);
        validatePieceExists(piece, id);

        ProductionPieceStatus currentStatus = getCurrentStatus(piece);
        if (!currentStatus.canTypeset()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "当前状态不能开始排版，当前状态：" + currentStatus.getDescription());
        }

        piece.setStatus(ProductionPieceStatus.PROCESSING.getCode());
        updateProductionPieceWithOrderMetadata(piece);
    }

    /**
     * 状态机转换：排版完成，待确认
     *
     * @param id 生产工件 ID
     */
    public void completeTypesetting(String id) {
        ProductionPiece piece = findById(id);
        validatePieceExists(piece, id);

        ProductionPieceStatus currentStatus = getCurrentStatus(piece);
        if (currentStatus != ProductionPieceStatus.PROCESSING) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "只有排版中的工件才能完成排版，当前状态：" + currentStatus.getDescription());
        }

        piece.setStatus(ProductionPieceStatus.PROCESSING.getCode());
        updateProductionPieceWithOrderMetadata(piece);
    }

    /**
     * 状态机转换：确认排版
     *
     * @param id 生产工件 ID
     */
    public void confirmTypesetting(String id) {
        ProductionPiece piece = findById(id);
        validatePieceExists(piece, id);

        ProductionPieceStatus currentStatus = getCurrentStatus(piece);
        if (currentStatus != ProductionPieceStatus.PROCESSING) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "只有排版待确认的工件才能确认排版，当前状态：" + currentStatus.getDescription());
        }

        piece.setStatus(ProductionPieceStatus.PROCESSING.getCode());
        updateProductionPieceWithOrderMetadata(piece);
    }

    /**
     * 状态机转换：开始打印
     *
     * @param id 生产工件 ID
     */
    public void startPrinting(String id) {
        ProductionPiece piece = findById(id);
        validatePieceExists(piece, id);

        ProductionPieceStatus currentStatus = getCurrentStatus(piece);
        if (currentStatus != ProductionPieceStatus.PROCESSING) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "当前状态不能开始打印，当前状态：" + currentStatus.getDescription());
        }

        piece.setStatus(ProductionPieceStatus.PROCESSING.getCode());
        updateProductionPieceWithOrderMetadata(piece);
    }

    /**
     * 状态机转换：打印完成
     *
     * @param id 生产工件 ID
     */
    public void completePrinting(String id) {
        ProductionPiece piece = findById(id);
        validatePieceExists(piece, id);

        ProductionPieceStatus currentStatus = getCurrentStatus(piece);
        if (currentStatus != ProductionPieceStatus.PROCESSING) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "只有打印中的工件才能完成打印，当前状态：" + currentStatus.getDescription());
        }

        piece.setStatus(ProductionPieceStatus.PROCESSING.getCode());
        updateProductionPieceWithOrderMetadata(piece);
    }

    /**
     * 状态机转换：开始切割
     *
     * @param id 生产工件 ID
     */
    public void startCutting(String id) {
        ProductionPiece piece = findById(id);
        validatePieceExists(piece, id);

        ProductionPieceStatus currentStatus = getCurrentStatus(piece);
        if (currentStatus != ProductionPieceStatus.PROCESSING) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "当前状态不能开始切割，当前状态：" + currentStatus.getDescription());
        }

        piece.setStatus(ProductionPieceStatus.PROCESSING.getCode());
        updateProductionPieceWithOrderMetadata(piece);
    }

    /**
     * 状态机转换：切割完成
     *
     * @param id 生产工件 ID
     */
    public void completeCutting(String id) {
        ProductionPiece piece = findById(id);
        validatePieceExists(piece, id);

        ProductionPieceStatus currentStatus = getCurrentStatus(piece);
        if (currentStatus != ProductionPieceStatus.PROCESSING) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "只有切割中的工件才能完成切割，当前状态：" + currentStatus.getDescription());
        }

        piece.setStatus(ProductionPieceStatus.PROCESSING.getCode());
        updateProductionPieceWithOrderMetadata(piece);
    }

    /**
     * 状态机转换：开始覆板
     *
     * @param id 生产工件 ID
     */
    public void startFuBan(String id) {
        ProductionPiece piece = findById(id);
        validatePieceExists(piece, id);

        ProductionPieceStatus currentStatus = getCurrentStatus(piece);
        if (currentStatus != ProductionPieceStatus.PROCESSING) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "当前状态不能开始覆板，当前状态：" + currentStatus.getDescription());
        }

        piece.setStatus(ProductionPieceStatus.PROCESSING.getCode());
        updateProductionPieceWithOrderMetadata(piece);
    }

    /**
     * 状态机转换：覆板完成
     *
     * @param id 生产工件 ID
     */
    public void completeFuBan(String id) {
        ProductionPiece piece = findById(id);
        validatePieceExists(piece, id);

        ProductionPieceStatus currentStatus = getCurrentStatus(piece);
        if (currentStatus != ProductionPieceStatus.PROCESSING) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "只有覆板中的工件才能完成覆板，当前状态：" + currentStatus.getDescription());
        }

        piece.setStatus(ProductionPieceStatus.PROCESSING.getCode());
        updateProductionPieceWithOrderMetadata(piece);
    }

    /**
     * 状态机转换：开始打包
     *
     * @param id 生产工件 ID
     */
    public void startPacking(String id) {
        ProductionPiece piece = findById(id);
        validatePieceExists(piece, id);

        ProductionPieceStatus currentStatus = getCurrentStatus(piece);
        if (currentStatus != ProductionPieceStatus.PROCESSING) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "当前状态不能开始打包，当前状态：" + currentStatus.getDescription());
        }

        piece.setStatus(ProductionPieceStatus.PROCESSING.getCode());
        updateProductionPieceWithOrderMetadata(piece);
    }

    /**
     * 状态机转换：退单
     *
     * @param id 生产工件 ID
     */
    public void returnOrder(String id) {
        ProductionPiece piece = findById(id);
        validatePieceExists(piece, id);

        ProductionPieceStatus currentStatus = getCurrentStatus(piece);
        if (currentStatus.isFinalState()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "终态订单不能退单，当前状态：" + currentStatus.getDescription());
        }

        piece.setStatus(ProductionPieceStatus.RETURNED.getCode());
        updateProductionPieceWithOrderMetadata(piece);
    }

    /**
     * 获取当前状态枚举
     *
     * @param piece 生产工件
     * @return 当前状态枚举
     */
    private ProductionPieceStatus getCurrentStatus(ProductionPiece piece) {
        if (piece.getStatus() == null) {
            return null;
        }

        // status 字段存储的是 String 类型的 code
        return ProductionPieceStatus.getByCode(piece.getStatus());
    }

    /**
     * 验证工件是否存在
     *
     * @param piece 生产工件
     * @param id 工件 ID
     */
    private void validatePieceExists(ProductionPiece piece, String id) {
        if (piece == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产工件不存在：" + id);
        }
    }

    /**
     * 检查是否有覆板工序
     * TODO: 需要根据实际业务逻辑实现
     *
     * @param piece 生产工件
     * @return true 如果有覆板工序，否则返回 false
     */
    private boolean checkHasFuBanProcedure(ProductionPiece piece) {
        if (piece.getProcedureFlow() == null || piece.getProcedureFlow().getNodes() == null) {
            return false;
        }

        return piece.getProcedureFlow().getNodes().stream()
                .anyMatch(node -> node != null && "覆板".equals(node.getNodeName()))
                || ProcedureFlowNodeMatcher.hasDoubleSideMountingNode(piece.getProcedureFlow());
    }

    /**
     * 在工序节点之间划拨数量（从一个节点划转指定数量到另一个节点，保持总数量不变）
     *
     * @param productionPieceId 生产工件 ID
     * @param fromNodeId 源节点 ID
     * @param toNodeId 目标节点 ID
     * @param quantity 划转数量
     */
    public void transferPieceQuantityBetweenNodes(String productionPieceId, String fromNodeId, String toNodeId, Integer quantity) {
        transferPieceQuantitiesBetweenNodes(List.of(
                new PieceQuantityTransfer(productionPieceId, fromNodeId, toNodeId, quantity)));
    }

    /**
     * 批量划转节点数量。单个目标节点数量不得超过零件 quantity；
     * 源节点数量不足时，允许目标节点入账并批量记录差额。
     */
    public void transferPieceQuantitiesBetweenNodes(List<PieceQuantityTransfer> transfers) {
        transferPieceQuantitiesBetweenNodes(transfers, false);
    }

    /**
     * 批量严格划转节点数量。任一源节点数量不足或目标节点容量不足时，整批拒绝划转。
     */
    public void transferPieceQuantitiesBetweenNodesStrict(List<PieceQuantityTransfer> transfers) {
        transferPieceQuantitiesBetweenNodes(transfers, true);
    }

    /** 与节点数量一起保存完成标识。若批量写入中断，重试只处理尚未划转的工件。 */
    public void completePrinting(String manufacturerId, String completionId, Map<String, Integer> quantities) {
        if (quantities.isEmpty()) {
            return;
        }
        Map<String, ProductionPiece> byId = findPrintingPieces(manufacturerId, quantities.keySet());
        Map<String, Integer> merged = mergePrintingQuantities(byId, quantities);
        List<PrintedPieceTransfer> transfers = new ArrayList<>();
        merged.forEach((id, quantity) -> {
            ProductionPiece piece = byId.get(id);
            List<String> applied = piece.getPrintCompletionIds();
            if (applied != null && applied.contains(completionId)) {
                return;
            }
            transfers.add(PrintedPieceTransfer.prepare(piece, quantity));
        });
        if (!transfers.isEmpty() && !productionPieceRepository.transferPrintedPieces(manufacturerId, completionId, transfers)) {
            throw new IllegalArgumentException("工件数量已变化，请重试打印完成");
        }
    }

    public void preparePlateForPrinting(String manufacturerId, String plateId, Map<String, Integer> quantities) {
        if (quantities.isEmpty()) {
            return;
        }
        Map<String, ProductionPiece> byId = findPrintingPieces(manufacturerId, quantities.keySet());
        if (!productionPieceRepository.preparePlateQuantitiesForPrinting(manufacturerId, plateId,
                mergePrintingQuantities(byId, quantities))) {
            throw new IllegalStateException("工件排版中数量不足或已变化，未能进入待打印，印版：" + plateId);
        }
    }

    private Map<String, ProductionPiece> findPrintingPieces(String manufacturerId, Collection<String> ids) {
        Map<String, ProductionPiece> byId = new HashMap<>();
        for (ProductionPiece piece : productionPieceRepository.findForPrintCompletion(manufacturerId, ids)) {
            byId.put(piece.getId(), piece);
            byId.put(piece.getProductionPieceId(), piece);
        }
        return byId;
    }

    private Map<String, Integer> mergePrintingQuantities(Map<String, ProductionPiece> byId, Map<String, Integer> quantities) {
        Map<String, Integer> merged = new HashMap<>();
        quantities.forEach((source, quantity) -> {
            ProductionPiece piece = byId.get(source);
            if (piece == null) {
                throw new IllegalArgumentException("本厂生产工件不存在：" + source);
            }
            merged.merge(piece.getId(), quantity, Math::addExact);
        });
        return merged;
    }

    public Map<String, ProductionPiece> findLayoutReservationStates(Collection<String> ids, String workflowId) {
        return productionPieceRepository.findLayoutReservationStates(ids, workflowId);
    }

    /**
     * 原子占用待排版数量。
     *
     * <p>排版入口不能使用“先读取整个零件、修改内存对象、再 replace 整个文档”的方式占用数量。
     * 该方式可能被其他并发的零件更新覆盖，造成 toLayout 已成功返回，但待排版数量重新出现。
     * 仓储层通过带数量条件的 MongoDB 增量更新，保证待排版扣减和排版中增加在同一个文档更新中完成。</p>
     *
     */
    public void reserveLayoutPieces(String workflowId, Map<String, Integer> quantities) {
        if (productionPieceRepository.reserveLayoutPieces(workflowId, quantities) != quantities.size()) {
            throw new IllegalArgumentException("待排版数量不足或节点已变化，请刷新后重试");
        }
    }

    public void releaseLayoutPieces(String workflowId, Map<String, Integer> quantities) {
        productionPieceRepository.releaseLayoutPieces(workflowId, quantities);
    }

    public void commitLayoutPieces(String workflowId, Collection<String> ids) {
        productionPieceRepository.commitLayoutPieces(workflowId, ids);
    }

    public long reservePendingTypesettingQuantities(Map<String, Integer> requiredQuantities) {
        return productionPieceRepository.reservePendingTypesettingQuantities(requiredQuantities);
    }

    /** 单机 MongoDB 批量写入可部分成功。重试只划回尚未记录本印版的零件。 */
    public void releaseLayoutOnce(String factory, String recordId, List<PieceQuantityTransfer> transfers) {
        if (StringUtils.isBlank(recordId) || StringUtils.isBlank(factory)) {
            throw new IllegalArgumentException("释放排版缺少工厂或印版记录 ID");
        }
        transferPieceQuantitiesBetweenNodes(transfers, true, factory, recordId);
    }

    private void transferPieceQuantitiesBetweenNodes(List<PieceQuantityTransfer> transfers, boolean strict) {
        transferPieceQuantitiesBetweenNodes(transfers, strict, null, null);
    }

    private void transferPieceQuantitiesBetweenNodes(List<PieceQuantityTransfer> transfers, boolean strict,
                                                     String factory, String releaseId) {
        if (transfers == null || transfers.isEmpty()) {
            return;
        }
        for (PieceQuantityTransfer transfer : transfers) {
            if (transfer == null || StringUtils.isBlank(transfer.getProductionPieceId())
                    || StringUtils.isBlank(transfer.getFromNodeId()) || StringUtils.isBlank(transfer.getToNodeId())
                    || transfer.getQuantity() == null || transfer.getQuantity() <= 0) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "节点划转参数不完整或数量小于等于 0");
            }
        }

        Collection<String> identifiers = transfers.stream().map(PieceQuantityTransfer::getProductionPieceId).distinct().toList();
        List<ProductionPiece> pieces = findByProductionPieceIds(identifiers);
        Map<String, ProductionPiece> piecesByIdentifier = new HashMap<>();
        for (ProductionPiece piece : pieces) {
            piecesByIdentifier.put(piece.getId(), piece);
            piecesByIdentifier.put(piece.getProductionPieceId(), piece);
        }

        Map<String, ProductionPiece> changed = new HashMap<>();
        List<PieceQuantityDeficitRecord> deficits = new java.util.ArrayList<>();
        for (PieceQuantityTransfer transfer : transfers) {
            ProductionPiece piece = piecesByIdentifier.get(transfer.getProductionPieceId());
            if (piece == null) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams,
                        "生产工件不存在：" + transfer.getProductionPieceId());
            }
            if (releaseId != null) {
                if (!factory.equals(piece.getManufacturerId())) throw new IllegalArgumentException("禁止跨工厂释放排版");
                if (piece.getLayoutReleaseIds() != null && piece.getLayoutReleaseIds().contains(releaseId)) continue;
                changed.put(piece.getId(), piece);
            }
            if (piece.getProcedureFlow() == null || piece.getProcedureFlow().getNodes() == null) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "该生产工件没有工艺路线或节点信息");
            }
            ProcedureFlowNode fromNode = piece.getProcedureFlow().getNodes().stream()
                    .filter(node -> node != null && transfer.getFromNodeId().equals(node.getNodeId())).findFirst()
                    .orElseThrow(() -> new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams,
                            "源节点不存在：" + transfer.getFromNodeId()));
            ProcedureFlowNode toNode = piece.getProcedureFlow().getNodes().stream()
                    .filter(node -> node != null && transfer.getToNodeId().equals(node.getNodeId())).findFirst()
                    .orElseThrow(() -> new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams,
                            "目标节点不存在：" + transfer.getToNodeId()));
            int sourceQuantity = Math.max(fromNode.getPieceQuantity() == null ? 0 : fromNode.getPieceQuantity(), 0);
            int targetQuantity = Math.max(toNode.getPieceQuantity() == null ? 0 : toNode.getPieceQuantity(), 0);
            int pieceQuantity = piece.getQuantity() == null
                    ? targetQuantity + transfer.getQuantity() : Math.max(piece.getQuantity(), 0);
            int availableTargetCapacity = Math.max(pieceQuantity - targetQuantity, 0);
            if (strict && sourceQuantity < transfer.getQuantity()) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams,
                        "生产工件 " + piece.getProductionPieceId() + " 的“" + fromNode.getNodeName()
                                + "”数量不足，需求=" + transfer.getQuantity() + "，可用=" + sourceQuantity);
            }
            if (strict && availableTargetCapacity < transfer.getQuantity()) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams,
                        "生产工件 " + piece.getProductionPieceId() + " 的“" + toNode.getNodeName()
                                + "”可用容量不足，需求=" + transfer.getQuantity() + "，可用=" + availableTargetCapacity);
            }
            int targetAddition = Math.min(transfer.getQuantity(), availableTargetCapacity);
            // 源节点扣减不能依赖目标节点还能增加多少。历史重复写入或重试可能已经让目标节点
            // 达到零件总数量；此时仍应扣除本次已校验通过的源节点数量，以修复“待排版”和
            // “排版中”同时各有一份的重复占用。
            int sourceDeduction = Math.min(sourceQuantity, transfer.getQuantity());
            int deficitQuantity = Math.max(targetAddition - sourceDeduction, 0);

            // 软划转先增加目标节点，再扣减源节点；源节点按实际可用量扣减，永远不会小于 0。
            toNode.setPieceQuantity(targetQuantity + targetAddition);
            fromNode.setPieceQuantity(Math.max(sourceQuantity - sourceDeduction, 0));
            if (fromNode.getPieceQuantity() == 0) {
                fromNode.setNodeStatus(NodeStatus.COMPLETED);
            }
            toNode.setNodeStatus(NodeStatus.PENDING);
            if (deficitQuantity > 0) {
                PieceQuantityDeficitRecord deficit = new PieceQuantityDeficitRecord();
                deficit.setProductionPieceId(piece.getProductionPieceId());
                deficit.setProductionPieceRecordId(piece.getId());
                deficit.setFromNodeId(fromNode.getNodeId());
                deficit.setFromNodeName(fromNode.getNodeName());
                deficit.setToNodeId(toNode.getNodeId());
                deficit.setToNodeName(toNode.getNodeName());
                deficit.setRequestedQuantity(transfer.getQuantity());
                deficit.setSourceQuantity(sourceQuantity);
                deficit.setDeficitQuantity(deficitQuantity);
                deficits.add(deficit);
            }
        }
        if (releaseId != null) {
            if (changed.isEmpty()) return;
            for (ProductionPiece piece : changed.values()) {
                var ids = piece.getLayoutReleaseIds() == null ? new ArrayList<String>() : new ArrayList<>(piece.getLayoutReleaseIds());
                ids.add(releaseId);
                piece.setLayoutReleaseIds(ids);
            }
        }
        productionPieceRepository.batchUpdate(releaseId == null ? pieces : new ArrayList<>(changed.values()));
        if (!deficits.isEmpty()) {
            pieceQuantityDeficitRecordRepository.batchAdd(deficits);
        }
    }
}
