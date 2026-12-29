package com.mes.application.command.delivery;

import com.mes.application.command.delivery.packaging.PackagingOperation;
import com.mes.domain.delivery.deliveryRoute.vo.OrgInfo;
import org.bson.Document;
import com.alibaba.fastjson.JSON;
import com.mes.application.command.delivery.req.AuthOrderRequest;
import com.mes.application.command.delivery.req.Kuaidi100OrderParam;
import com.mes.application.command.delivery.vo.DeliveryPkgPieceVO;
import com.mes.application.dto.req.delivery.DeliveryPkgActionRequest;
import com.mes.application.dto.req.delivery.DeliveryPkgAddRequest;
import com.mes.application.dto.req.delivery.DeliveryPkgRequest;
import com.mes.application.dto.req.delivery.DeliveryPkgScopedRequest;
import com.mes.application.dto.resp.delivery.DeliveryPkgPiecesResponse;
import com.mes.application.shared.utils.MD5Util;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.delivery.deliveryPkg.entity.DeliveryMan;
import com.mes.domain.delivery.deliveryPkg.entity.DeliveryPkg;
import com.mes.domain.delivery.deliveryPkg.entity.DeliveryRecord;
import com.mes.domain.delivery.deliveryPkg.entity.DeliverySiid;
import com.mes.domain.delivery.deliveryPkg.entity.DeliveryToken;
import com.mes.domain.delivery.deliveryPkg.enums.PreOrderLabelConsumeStatus;
import com.mes.domain.delivery.deliveryPkg.repository.DeliveryManRepository;
import com.mes.domain.delivery.deliveryPkg.service.DeliveryPkgService;
import com.mes.domain.delivery.deliveryPkg.repository.DeliverySiidRepository;
import com.mes.domain.delivery.deliveryPkg.repository.DeliveryTokenRepository;
import com.mes.domain.delivery.deliveryPkg.vo.AuthOrderResponse;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.gatherplatform.wdt.entity.WdtConfig;
import com.mes.domain.gatherplatform.wdt.entity.WdtLabelRecord;
import com.mes.domain.gatherplatform.wdt.enums.LogisticsCloudPrintPlatform;
import com.mes.domain.gatherplatform.wdt.repository.WdtLabelRecordRepository;
import com.mes.domain.gatherplatform.wdt.service.WdtService;
import com.mes.domain.manufacturer.procedureFlow.vo.ProcessingFlowCondition;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingStatus;
import com.mes.domain.manufacturer.procedureFlow.enums.NodeStatus;
import com.mes.domain.manufacturer.productionPiece.entity.DeliveryPkgInfo;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.enums.ProductionPieceStatus;
import com.piliofpala.craftstudio.shared.domain.logistics.vo.LogisticsCarrierPresetType;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.mes.domain.order.orderInfo.service.OrderItemService;
import com.mes.domain.order.preOrderLabelTask.entity.PreOrderLabelTask;
import com.mes.domain.order.preOrderLabelTask.enums.PreOrderLabelTaskStatus;
import com.mes.domain.order.preOrderLabelTask.service.PreOrderLabelTaskService;
import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.order.orderInfo.vo.OrderCustomer;
import com.mes.domain.shared.utils.IdGenerator;
import com.piliofpala.craftstudio.shared.domain.base.exception.BusinessNotAllowException;
import com.piliofpala.craftstudio.shared.domain.geo.consignee.vo.Address;
import com.piliofpala.craftstudio.shared.domain.geo.world.repository.WorldRepository;
import com.piliofpala.craftstudio.shared.domain.geo.world.vo.World;
import com.piliofpala.craftstudio.pangolin.domain.gatherplatform.platform.vo.GatherPlatformType;
import com.piliofpala.craftstudio.pangolin.domain.gatherplatform.auth.SmsCodeRequiredAuthException;
import com.piliofpala.craftstudio.pangolin.domain.logistics.vo.LogisticsLabel;
import com.piliofpala.craftstudio.pangolin.infra.gatherplatform.GatherPlatform;
import io.micrometer.common.util.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;
import java.util.Set;

@Slf4j
@Service
public class AppDeliveryPkgService {

    @Autowired
    private PackagingOperation packagingOperation;

    public Document packagingTaskStatus(String taskId, String manufacturerId) {
        return packagingOperation.status(taskId, manufacturerId);
    }

    public boolean retryPackagingTask(String taskId, String manufacturerId) {
        return packagingOperation.retry(taskId, manufacturerId);
    }

    public boolean reconcilePackagingTask(String taskId, String manufacturerId, String deliveryPkgId) {
        return packagingOperation.reconcile(taskId, manufacturerId, findByDeliveryPkgId(deliveryPkgId));
    }

    public boolean closeReviewedPackagingTask(String taskId, String manufacturerId, String note) {
        return packagingOperation.closeReviewed(taskId, manufacturerId, note);
    }

    private void packagingSideEffect() {
        if (PackagingOperation.active()) packagingOperation.risk();
    }


    private static final String NODE_ID_PENDING_PACKING = "NODE_PENDING_PACKING";
    private static final String NODE_ID_PACKED = "NODE_PACKAGED";
    private static final String NODE_NAME_PENDING_PACKING = "待打包";
    private static final String NODE_NAME_PACKED = "已打包";
    private static final int KUAIDI100_ORDER_NOT_FOUND = 30009;
    private static final String PRE_ORDER_SIID = "KX100L3AD65411C274";
    private static final String TEST_KUAIDI100_TASK_ID = "TEST_KUAIDI100_TASK_ID";
    private static final String TEST_KUAIDI100_NUM = "TEST_KUAIDI100_NUM";
    private static final String DEFAULT_RECIPIENT_NAME = "神秘人";

    @Autowired
    private WorldRepository worldRepository;

    @Autowired
    private JstPrintGuard jstPrintGuard;

    @Autowired
    private PreOrderLabelTaskService preOrderLabelTaskService;

    @Autowired
    private LogisticsOrderNotifier logisticsOrderNotifier;

    private final static String DELIVERYKEY = "lCnjtXBY2496";
    private final static String DELIVERYCUSTOMER = "DAAB0437EF6D9C03B8B4FC96C165FFB1";
    private final static String DELIVERYSECRET = "8868a7ce6733416b844d964b56bb716f";
    private final static String MAPTRACKURL = "https://poll.kuaidi100.com/poll/maptrack.do";

    @Autowired
    private DeliveryManRepository deliveryManRepository;

    @Autowired
    private DeliveryTokenRepository deliveryTokenRepository;

    @Autowired
    private DeliverySiidRepository deliverySiidRepository;

    @Autowired
    private OrderInfoService orderInfoService;

    @Autowired
    private OrderItemService orderItemService;

    @Autowired
    private com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService productionPieceService;

    @Autowired
    private com.mes.domain.delivery.deliveryPkg.repository.DeliveryRecordRepository deliveryRecordRepository;

    @Autowired
    private DeliveryPkgService deliveryPkgService;

    @Autowired
    private WdtLabelRecordRepository wdtLabelRecordRepository;

    @Autowired
    private WdtService wdtService;

    @Value("${kuaidi100}")
    private String kuaidi100Environment;


    public List<DeliveryPkgPieceVO> listPendingPackagingPieces(DeliveryPkgRequest request) {
        long start = System.nanoTime();
        String manufacturerMetaId = request.getManufacturerMetaId();
        if (StringUtils.isBlank(manufacturerMetaId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "manufacturerMetaId 不能为空");
        }

        List<ProductionPiece> productionPieces = productionPieceService.listPendingPackagingPiecesByConditions(
                manufacturerMetaId,
                request.getMaterialName(),
                resolveProcessConditions(request.getProcessNames(), request.getProcessName()),
                request.getWidth(),
                request.getRouteId());

        List<DeliveryPkgPieceVO> items = buildPendingPackagingPieceVOs(productionPieces);

        List<DeliveryPkgPieceVO> result = items.stream().filter(item -> {
            boolean matchOrderId = StringUtils.isBlank(request.getOrderId())
                    || (StringUtils.isNotBlank(item.getOrderId()) && item.getOrderId().contains(request.getOrderId()));
            boolean matchOrderItemId = StringUtils.isBlank(request.getOrderItemId())
                    || (StringUtils.isNotBlank(item.getOrderItemId()) && item.getOrderItemId().contains(request.getOrderItemId()));
            boolean matchCustomerName = StringUtils.isBlank(request.getCustomerName())
                    || (item.getOrderCustomer() != null && StringUtils.isNotBlank(item.getOrderCustomer().getCustomerName())
                    && item.getOrderCustomer().getCustomerName().contains(request.getCustomerName()));
            boolean matchCustomerPhone = StringUtils.isBlank(request.getCustomerPhone())
                    || (item.getOrderCustomer() != null && StringUtils.isNotBlank(item.getOrderCustomer().getCustomerPhone())
                    && item.getOrderCustomer().getCustomerPhone().contains(request.getCustomerPhone()));
            boolean matchCarrierName = StringUtils.isBlank(request.getCarrierName())
                    || (item.getLogisticsCarrierInfo() != null && StringUtils.isNotBlank(item.getLogisticsCarrierInfo().getCarrierName())
                    && item.getLogisticsCarrierInfo().getCarrierName().contains(request.getCarrierName()));
            boolean matchOrgName = StringUtils.isBlank(request.getOrgName())
                    || (item.getOrgInfo() != null && StringUtils.isNotBlank(item.getOrgInfo().getName())
                    && item.getOrgInfo().getName().contains(request.getOrgName()));
            boolean matchStart = request.getStartTime() == null || (item.getCreateTime() != null && !item.getCreateTime().before(request.getStartTime()));
            boolean matchEnd = request.getEndTime() == null || (item.getCreateTime() != null && !item.getCreateTime().after(request.getEndTime()));
            return matchOrderId && matchOrderItemId && matchCustomerName && matchCustomerPhone && matchCarrierName && matchOrgName && matchStart && matchEnd;
        }).collect(Collectors.toList());
        sortDeliveryPkgPiecesByCreateTime(result);
        log.info("listPendingPackagingPieces completed: manufacturerId={}, pieces={}, elapsedMs={}",
                manufacturerMetaId, result.size(), (System.nanoTime() - start) / 1_000_000.0);
        return result;
    }


    public List<DeliveryPkgPieceVO> listPendingPackagingPiecesById(DeliveryPkgScopedRequest request) {
        if (request == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "查询参数不能为空");
        }
        if (StringUtils.isBlank(request.getManufacturerMetaId())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "manufacturerMetaId 不能为空");
        }
        validateSingleDeliveryScopedId(request);

        List<ProductionPiece> productionPieces = new ArrayList<>();
        if (StringUtils.isNotBlank(request.getOrderId())) {
            LinkedHashSet<String> orderItemIds = new LinkedHashSet<>();
            int current = 1;
            while (true) {
                List<OrderItem> orderItems = orderItemService.findByOrderId(request.getOrderId().trim(), request.getManufacturerMetaId(), current, 100);
                if (orderItems == null || orderItems.isEmpty()) {
                    break;
                }
                orderItems.stream()
                        .map(OrderItem::getOrderItemId)
                        .filter(StringUtils::isNotBlank)
                        .forEach(orderItemIds::add);
                if (orderItems.size() < 100) {
                    break;
                }
                current++;
            }
            productionPieces.addAll(listPendingPackagingPiecesByOrderItemIds(request, orderItemIds));
        } else {
            productionPieces.addAll(listPendingPackagingPiecesByOrderItemIds(
                    request, Collections.singleton(request.getOrderItemId())));
        }

        List<DeliveryPkgPieceVO> items = buildPendingPackagingPieceVOs(productionPieces);

        List<DeliveryPkgPieceVO> result = items.stream()
                .filter(item -> matchesDeliveryScopedRequest(item, request))
                .collect(Collectors.toList());
        sortDeliveryPkgPiecesByCreateTime(result);
        return result;
    }

    /**
     * 加急工件优先，同一优先级内按创建时间正序排列；创建时间缺失的数据放在最后。
     */
    private void sortDeliveryPkgPiecesByCreateTime(List<DeliveryPkgPieceVO> items) {
        items.sort(Comparator
                .comparing((DeliveryPkgPieceVO item) -> Boolean.TRUE.equals(item.getIsUrgent()))
                .reversed()
                .thenComparing(
                        DeliveryPkgPieceVO::getCreateTime,
                        Comparator.nullsLast(Comparator.naturalOrder())));
    }

    private void validateSingleDeliveryScopedId(DeliveryPkgScopedRequest request) {
        int idCount = 0;
        if (StringUtils.isNotBlank(request.getOrderId())) {
            idCount++;
        }
        if (StringUtils.isNotBlank(request.getOrderItemId())) {
            idCount++;
        }
        if (idCount != 1) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "orderId、orderItemId 必须且只能传一个");
        }
    }

    private List<ProductionPiece> listPendingPackagingPiecesByOrderItemIds(DeliveryPkgScopedRequest request,
            Collection<String> orderItemIds) {
        return productionPieceService.findPendingPackagingPiecesByOrderItemIds(
                request.getManufacturerMetaId(),
                orderItemIds,
                request.getMaterialName());
    }

    private boolean matchesDeliveryScopedRequest(DeliveryPkgPieceVO item, DeliveryPkgScopedRequest request) {
        boolean matchOrderId = StringUtils.isBlank(request.getOrderId())
                || (StringUtils.isNotBlank(item.getOrderId()) && item.getOrderId().contains(request.getOrderId()));
        boolean matchCustomerName = StringUtils.isBlank(request.getCustomerName())
                || (item.getOrderCustomer() != null && StringUtils.isNotBlank(item.getOrderCustomer().getCustomerName())
                && item.getOrderCustomer().getCustomerName().contains(request.getCustomerName()));
        boolean matchCustomerPhone = StringUtils.isBlank(request.getCustomerPhone())
                || (item.getOrderCustomer() != null && StringUtils.isNotBlank(item.getOrderCustomer().getCustomerPhone())
                && item.getOrderCustomer().getCustomerPhone().contains(request.getCustomerPhone()));
        boolean matchCarrierName = StringUtils.isBlank(request.getCarrierName())
                || (item.getLogisticsCarrierInfo() != null && StringUtils.isNotBlank(item.getLogisticsCarrierInfo().getCarrierName())
                && item.getLogisticsCarrierInfo().getCarrierName().contains(request.getCarrierName()));
        boolean matchStart = request.getStartTime() == null || (item.getCreateTime() != null && !item.getCreateTime().before(request.getStartTime()));
        boolean matchEnd = request.getEndTime() == null || (item.getCreateTime() != null && !item.getCreateTime().after(request.getEndTime()));
        boolean matchWidth = request.getWidth() == null || Objects.equals(item.getWidth(), request.getWidth());
        boolean matchProcesses = matchesAllProcessNames(item, resolveLegacyProcessNames(request.getProcessNames(), request.getProcessName()));
        return matchOrderId && matchCustomerName && matchCustomerPhone && matchCarrierName && matchStart && matchEnd && matchWidth && matchProcesses;
    }

    private List<ProcessingFlowCondition> resolveProcessConditions(List<ProcessingFlowCondition> processNames, String processName) {
        List<ProcessingFlowCondition> resolved = processNames == null ? new ArrayList<>() : processNames.stream()
                .filter(Objects::nonNull)
                .filter(condition -> StringUtils.isNotBlank(condition.getProcessName()))
                .map(condition -> {
                    ProcessingFlowCondition normalized = new ProcessingFlowCondition();
                    normalized.setProcessName(condition.getProcessName().trim());
                    normalized.setAccessoryName(StringUtils.isBlank(condition.getAccessoryName()) ? null : condition.getAccessoryName().trim());
                    return normalized;
                })
                .collect(Collectors.collectingAndThen(
                        Collectors.toMap(
                                condition -> condition.getProcessName() + "\u0000" + (condition.getAccessoryName() == null ? "" : condition.getAccessoryName()),
                                condition -> condition,
                                (left, right) -> left,
                                java.util.LinkedHashMap::new
                        ),
                        map -> new ArrayList<>(map.values())
                ));
        if (resolved.isEmpty() && StringUtils.isNotBlank(processName)) {
            ProcessingFlowCondition condition = new ProcessingFlowCondition();
            condition.setProcessName(processName.trim());
            resolved.add(condition);
        }
        return resolved;
    }


    private List<String> resolveLegacyProcessNames(List<String> processNames, String processName) {
        List<String> resolved = processNames == null ? new ArrayList<>() : processNames.stream()
                .filter(StringUtils::isNotBlank)
                .map(String::trim)
                .distinct()
                .collect(Collectors.toList());
        if (resolved.isEmpty() && StringUtils.isNotBlank(processName)) {
            resolved.add(processName.trim());
        }
        return resolved;
    }

    private boolean matchesAllProcessNames(DeliveryPkgPieceVO item, List<String> processNames) {
        if (processNames == null || processNames.isEmpty()) {
            return true;
        }
        if (item == null || item.getProcedureFlow() == null || item.getProcedureFlow().getNodes() == null) {
            return false;
        }
        java.util.Set<String> itemProcessNames = item.getProcedureFlow().getNodes().stream()
                .filter(Objects::nonNull)
                .map(ProcedureFlowNode::getNodeName)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toSet());
        return itemProcessNames.containsAll(processNames);
    }



    public DeliveryPkgPieceVO findPendingPackagingPieceById(String productionPieceId) {
        if (StringUtils.isBlank(productionPieceId)) {
            return null;
        }
        long started = System.nanoTime();
        log.info("ImageSearchPackaging stage=findProductionPiece started productionPieceId={}", productionPieceId);
        ProductionPiece productionPiece = productionPieceService.findByProductionPieceId(productionPieceId);
        log.info("ImageSearchPackaging stage=findProductionPiece completed productionPieceId={} found={} elapsedMs={}",
                productionPieceId, productionPiece != null, (System.nanoTime() - started) / 1_000_000.0);
        if (productionPiece == null) {
            return null;
        }
        List<DeliveryPkgPieceVO> items = buildPendingPackagingPieceVOs(Collections.singletonList(productionPiece), true);
        return items.isEmpty() ? null : items.get(0);
    }

    public List<DeliveryPkgPieceVO> findPendingPackagingPiecesByIds(Collection<String> productionPieceIds) {
        if (productionPieceIds == null || productionPieceIds.isEmpty()) {
            return Collections.emptyList();
        }
        LinkedHashSet<String> ids = productionPieceIds.stream()
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (ids.isEmpty()) {
            return Collections.emptyList();
        }
        long queryStart = System.nanoTime();
        log.info("ImageSearchPackaging stage=findProductionPieces started requestedCount={}", ids.size());
        List<ProductionPiece> pieces = productionPieceService.findByProductionPieceIds(ids);
        log.info("ImageSearchPackaging stage=findProductionPieces completed requestedCount={} foundCount={} elapsedMs={}",
                ids.size(), pieces.size(), (System.nanoTime() - queryStart) / 1_000_000.0);

        long buildStart = System.nanoTime();
        List<ProductionPiece> pendingPieces = pieces.stream()
                .filter(Objects::nonNull)
                .filter(piece -> getNodeQuantity(piece, NODE_ID_PENDING_PACKING, NODE_NAME_PENDING_PACKING) > 0)
                .collect(Collectors.toList());
        List<DeliveryPkgPieceVO> items = buildPendingPackagingPieceVOs(pendingPieces, true);
        log.info("ImageSearchPackaging stage=buildPackagingPieces completed resultCount={} elapsedMs={}",
                items.size(), (System.nanoTime() - buildStart) / 1_000_000.0);
        return items;
    }

    private DeliveryPkgPieceVO buildPendingPackagingPieceVO(ProductionPiece productionPiece) {
        if (productionPiece == null) {
            return null;
        }
        List<DeliveryPkgPieceVO> items = buildPendingPackagingPieceVOs(Collections.singletonList(productionPiece));
        return items.isEmpty() ? null : items.get(0);
    }

    private List<DeliveryPkgPieceVO> buildPendingPackagingPieceVOs(List<ProductionPiece> productionPieces) {
        return buildPendingPackagingPieceVOs(productionPieces, false);
    }

    private List<DeliveryPkgPieceVO> buildPendingPackagingPieceVOs(List<ProductionPiece> productionPieces, boolean imageSearchDiagnostics) {
        if (productionPieces == null || productionPieces.isEmpty()) {
            return Collections.emptyList();
        }
        LinkedHashSet<String> orderItemIds = productionPieces.stream()
                .filter(Objects::nonNull)
                .map(ProductionPiece::getOrderItemId)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        long findOrderItemsStarted = System.nanoTime();
        if (imageSearchDiagnostics) {
            log.info("ImageSearchPackaging stage=findOrderItems started");
        }
        Map<String, OrderItem> orderItems = orderItemService.findByOrderItemIds(orderItemIds).stream()
                .collect(Collectors.toMap(OrderItem::getOrderItemId, item -> item, (left, right) -> left));

        if (imageSearchDiagnostics) {
            log.info("ImageSearchPackaging stage=findOrderItems completed elapsedMs={}", (System.nanoTime() - findOrderItemsStarted) / 1_000_000.0);
        }
        LinkedHashSet<String> orderIds = productionPieces.stream()
                .filter(Objects::nonNull)
                .map(piece -> {
                    OrderItem item = orderItems.get(piece.getOrderItemId());
                    return item == null ? null : item.getOrderId();
                })
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        long findOrdersStarted = System.nanoTime();
        if (imageSearchDiagnostics) {
            log.info("ImageSearchPackaging stage=findOrders started");
        }
        Map<String, OrderInfo> orders = orderInfoService.findByOrderIds(orderIds).stream()
                .collect(Collectors.toMap(OrderInfo::getOrderId, order -> order, (left, right) -> left));
        if (imageSearchDiagnostics) {
            log.info("ImageSearchPackaging stage=findOrders completed elapsedMs={}", (System.nanoTime() - findOrdersStarted) / 1_000_000.0);
        }
        World world = null;
        if (!orders.isEmpty()) {
            long worldQueryStart = System.nanoTime();
            if (imageSearchDiagnostics) {
                log.info("ImageSearchPackaging stage=loadWorld started");
            }
            world = worldRepository.loadWorld();
            if (imageSearchDiagnostics) {
                log.info("ImageSearchPackaging stage=loadWorld completed elapsedMs={}",
                        (System.nanoTime() - worldQueryStart) / 1_000_000.0);
            }
            log.info("MongoDB query loadWorld completed: elapsedMs={}",
                    (System.nanoTime() - worldQueryStart) / 1_000_000.0);
        }

        long assembleStarted = System.nanoTime();
        if (imageSearchDiagnostics) {
            log.info("ImageSearchPackaging stage=assemblePieceVO started");
        }
        List<DeliveryPkgPieceVO> result = new ArrayList<>();
        for (ProductionPiece productionPiece : productionPieces) {
            if (productionPiece == null) {
                continue;
            }
            DeliveryPkgPieceVO vo = buildPendingPackagingPieceVO(
                    productionPiece, orderItems.get(productionPiece.getOrderItemId()), orders, world);
            if (vo != null) {
                result.add(vo);
            }
        }
        if (imageSearchDiagnostics) {
            log.info("ImageSearchPackaging stage=assemblePieceVO completed elapsedMs={} includedCount={}",
                    (System.nanoTime() - assembleStarted) / 1_000_000.0, result.size());
        }
        return result;
    }

    private DeliveryPkgPieceVO buildPendingPackagingPieceVO(ProductionPiece productionPiece, OrderItem orderItem,
            Map<String, OrderInfo> orders, World world) {
        if (productionPiece == null) {
            return null;
        }
        int pendingQty = getNodeQuantity(productionPiece, NODE_ID_PENDING_PACKING, NODE_NAME_PENDING_PACKING);
        if (pendingQty <= 0) {
            return null;
        }
        int packedQty = getNodeQuantity(productionPiece, NODE_ID_PACKED, NODE_NAME_PACKED);

        DeliveryPkgPieceVO vo = DeliveryPkgPieceVO.fromProductionPiece(productionPiece);
        vo.setPendingPkgQuantity(pendingQty);
        vo.setPackedQuantity(packedQty);
        vo.setStatus(resolvePackagingStatus(pendingQty, packedQty));

        if (orderItem != null) {
            vo.setLogisticsCarrierInfo(orderItem.getLogisticsCarrierInfo());
            if (vo.getOrgInfo() == null) {
                vo.setOrgInfo(orderItem.getOrgInfo());
            }
            if (orderItem.getMaterial() != null) {
                vo.setMaterialConfig(orderItem.getMaterial());
            }
            if (StringUtils.isBlank(vo.getOrderId())) {
                vo.setOrderId(orderItem.getOrderId());
            }
            if (StringUtils.isBlank(vo.getRouteId())) {
                vo.setRouteId(orderItem.getRouteId());
            }
            if (StringUtils.isBlank(vo.getRouteNodeId())) {
                vo.setRouteNodeId(orderItem.getRouteNodeId());
            }
        }

        if (StringUtils.isNotBlank(vo.getOrderId())) {
            OrderInfo orderInfo = orders.get(vo.getOrderId());
            if (orderInfo != null) {
                vo.setOrderCustomer(orderInfo.getCustomer());
                if (vo.getOrgInfo() == null) {
                    vo.setOrgInfo(orderInfo.getOrgInfo());
                }
                // Route bindings are denormalized across orders, items, and pieces.
                // Older pieces may not have been synchronized when the order was
                // assigned, so use the order as the final read-side fallback.
                if (StringUtils.isBlank(vo.getRouteId())) {
                    vo.setRouteId(orderInfo.getRouteId());
                }
                if (StringUtils.isBlank(vo.getRouteNodeId())) {
                    vo.setRouteNodeId(orderInfo.getRouteNodeId());
                }
                if (world != null && orderInfo.getCustomer() != null && orderInfo.getCustomer().getAddress() != null) {
                    Address address = new Address(orderInfo.getCustomer().getAddress().getTerminalRegionCode(), orderInfo.getCustomer().getAddress().getDetailAddress());
                    String fullAddress = address.buildFullAddressString(world);
                    vo.setAddress(fullAddress);
                }
            }
        }
        return vo;
    }

    public List<String> buildMaterialList(List<DeliveryPkgPieceVO> items) {
        return items.stream().filter(Objects::nonNull)
                .map(DeliveryPkgPieceVO::getMaterialConfig)
                .filter(Objects::nonNull)
                .map(MaterialConfig::getMaterialSnapshot)
                .filter(Objects::nonNull)
                .map(snapshot -> snapshot.getName())
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toCollection(LinkedHashSet::new)).stream().collect(Collectors.toList());
    }

    public List<DeliveryPkgPiecesResponse.ProcessingFlowOption> buildProcessList(List<DeliveryPkgPieceVO> items) {
        return items.stream().filter(Objects::nonNull)
                .map(DeliveryPkgPieceVO::getProcedureFlow)
                .filter(Objects::nonNull)
                .map(flow -> flow.getNodes())
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .filter(Objects::nonNull)
                .map(node -> new DeliveryPkgPiecesResponse.ProcessingFlowOption(
                        node.getNodeName(),
                        extractAccessoryName(node)
                ))
                .filter(option -> StringUtils.isNotBlank(option.getProcessName()))
                .collect(Collectors.collectingAndThen(
                        Collectors.toMap(
                                option -> option.getProcessName() + "\u0000" + (option.getAccessoryName() == null ? "" : option.getAccessoryName()),
                                option -> option,
                                (left, right) -> left,
                                java.util.LinkedHashMap::new
                        ),
                        map -> new ArrayList<>(map.values())
                ));
    }

    private String extractAccessoryName(ProcedureFlowNode node) {
        if (node == null || node.getParamConfigs() == null) {
            return null;
        }
        for (Object config : node.getParamConfigs()) {
            Object param = extractFieldValue(config, "param");
            Object accessorySnapshot = extractFieldValue(param, "accessorySnapshot");
            Object name = extractFieldValue(accessorySnapshot, "name");
            if (name != null && StringUtils.isNotBlank(String.valueOf(name))) {
                return String.valueOf(name);
            }
        }
        return null;
    }

    private Object extractFieldValue(Object target, String fieldName) {
        if (target == null || StringUtils.isBlank(fieldName)) {
            return null;
        }
        if (target instanceof Map<?, ?> map) {
            return map.get(fieldName);
        }
        try {
            java.lang.reflect.Field field = target.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.get(target);
        } catch (NoSuchFieldException | IllegalAccessException ignored) {
            return null;
        }
    }

    public List<Double> buildSizeList(List<DeliveryPkgPieceVO> items) {
        return items.stream().map(DeliveryPkgPieceVO::getWidth).filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new)).stream().collect(Collectors.toList());
    }
    private int getNodeQuantity(ProductionPiece piece, String nodeId, String nodeName) {
        if (piece == null || piece.getProcedureFlow() == null || piece.getProcedureFlow().getNodes() == null) {
            return 0;
        }
        Integer quantity = piece.getProcedureFlow().getNodes().stream()
                .filter(Objects::nonNull)
                .filter(node -> nodeId.equals(node.getNodeId()) || nodeName.equals(node.getNodeName()))
                .map(ProcedureFlowNode::getPieceQuantity)
                .filter(Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(0);
        return Math.max(quantity, 0);
    }

    private String resolvePackagingStatus(int pendingQty, int packedQty) {
        if (packedQty == 0) {
            return "待打包";
        }
        if (pendingQty > 0) {
            return "部分打包";
        }
        return "已完成";
    }

    public String toPkg(DeliveryPkgRequest request) {
        DeliveryPkgPrintResult result = executePkg(request);
        return result == null ? null : result.getTaskId();
    }

    private DeliveryPkgPrintResult executePkg(DeliveryPkgRequest request) {
        return DeliveryPkgTrace.stage("快递100打单与生产件更新",
                () -> doExecutePkg(request));
    }

    private DeliveryPkgPrintResult doExecutePkg(DeliveryPkgRequest request) {
        String url = "https://api.kuaidi100.com/label/order";
        String deliveryManId = request.getDeliveryManId();
        String orderId = request.getOrderId();
        String carrierId = request.getCarrierId();
        String deliverySiidId = request.getDeliverySiidId();
        String manufacturerMetaId = request.getManufacturerMetaId();
        List<ProductionPiece> productionPieces = request.getProductionPieces();
        //查询快递方式基本配置，未配置电子面单时按送货上门打包处理
        DeliveryToken deliveryToken = deliveryTokenRepository.findByCarrierIdAndManufacturerMetaId(carrierId, manufacturerMetaId);
        if (deliveryToken == null) {
            if (PackagingOperation.active()) throw new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError, "快递100电子面单配置已失效");
            transferPiecesToPacked(productionPieces, null, carrierId, request.getCarrierName(), null, null, null);
            return null;
        }
        //查询寄件人信息
        DeliveryMan deliveryMan = deliveryManRepository.findByDeliveryManIdAndManufacturerMetaId(deliveryManId, manufacturerMetaId);
        //查询订单信息
        OrderInfo orderInfo = orderInfoService.findByOrderId(orderId);
        OrderCustomer customer = orderInfo.getCustomer();
        //组装请求参数
        Kuaidi100OrderParam kuaidi100OrderParam = Kuaidi100OrderParam.createKuaidi100OrderParam(request, deliveryToken, deliveryMan, customer);
        kuaidi100OrderParam.setSiid(resolveKuaidi100SiidForPkg(deliverySiidId, manufacturerMetaId, deliveryToken));
        String paramStr = JSON.toJSONString(kuaidi100OrderParam);
        // 5. 调用快递100 API；测试环境仅返回默认面单数据，避免真实下单。
        AuthOrderResponse response;
        if (isKuaidi100TestEnvironment()) {
            response = buildTestKuaidi100OrderResponse();
        } else {
            packagingSideEffect();
            String result = callPost(url, paramStr, "label.order");
            response = JSON.parseObject(result, AuthOrderResponse.class);
        }
        validateKuaidi100OrderResponse(response);

        //添加打印记录
        DeliveryRecord deliveryRecord = this.createDeliveryRecord(request);
        deliveryRecord.setSiid(resolveRequestSiid(request));
        String kuaidinum = response.getData().getKuaidinum();
        deliveryRecord.setKuaidiNum(kuaidinum);
        deliveryRecord.setTaskId(response.getData().getTaskId());
        deliveryRecord.setReprintCount(0);
        if (PRE_ORDER_SIID.equals(request.getDeliverySiidId())) {
            deliveryRecord.setConsumeStatus(PreOrderLabelConsumeStatus.PRE_ORDERED);
        }
        deliveryRecord.setDeliveryTime(new Date());
        deliveryRecord.setIsSuccess(true);
        packagingSideEffect();
        deliveryRecordRepository.add(deliveryRecord);

        // 6. 获取快递单号并更新零件数量
        if (!PackagingOperation.active()
                && StringUtils.isNotBlank(kuaidinum) && productionPieces != null) {
            Map<String, ProductionPiece> persistedPieces = productionPieceService.findByProductionPieceIds(
                            productionPieces.stream().filter(Objects::nonNull).map(ProductionPiece::getId)
                                    .filter(StringUtils::isNotBlank).collect(Collectors.toList()))
                    .stream().collect(Collectors.toMap(ProductionPiece::getId, piece -> piece,
                            (left, right) -> left));
            List<ProductionPiece> changedPieces = new ArrayList<>();
            for (ProductionPiece requestPiece : productionPieces) {
                Integer packageQuantity = requestPiece == null ? null : requestPiece.getQuantity();
                if (requestPiece == null || StringUtils.isBlank(requestPiece.getId())
                        || packageQuantity == null || packageQuantity <= 0) {
                    continue;
                }

                // addPkg 传入的 productionPiece 只携带打包数量等临时字段，不能直接 save，
                // 否则会用不完整对象覆盖 MongoDB 原记录。这里重新读取完整生产件后再更新。
                ProductionPiece productionPiece = persistedPieces.get(requestPiece.getId());
                if (productionPiece == null || productionPiece.getProcedureFlow() == null
                        || productionPiece.getProcedureFlow().getNodes() == null) {
                    continue;
                }

                List<ProcedureFlowNode> nodes = productionPiece.getProcedureFlow().getNodes();

                ProcedureFlowNode pendingPackingNode = null;
                ProcedureFlowNode packedNode = null;
                int pendingPackingIndex = -1;

                for (int i = 0; i < nodes.size(); i++) {
                    ProcedureFlowNode node = nodes.get(i);
                    if ("待打包".equals(node.getNodeName())) {
                        pendingPackingNode = node;
                        pendingPackingIndex = i;
                    } else if ("已打包".equals(node.getNodeName())) {
                        packedNode = node;
                    }
                }

                if (pendingPackingNode != null && packedNode != null) {
                    Integer pendingQuantity = pendingPackingNode.getPieceQuantity() != null ? pendingPackingNode.getPieceQuantity() : 0;
                    pendingPackingNode.setPieceQuantity(pendingQuantity - packageQuantity);

                    if (pendingPackingNode.getPieceQuantity() <= 0) {
                        pendingPackingNode.setNodeStatus(NodeStatus.COMPLETED);
                    }

                    Integer packedQuantity = packedNode.getPieceQuantity() != null ? packedNode.getPieceQuantity() : 0;
                    packedNode.setPieceQuantity(packedQuantity + packageQuantity);
                    packedNode.setNodeStatus(NodeStatus.ACTIVE);
                    DeliveryPkgInfo deliveryPkgInfo = new DeliveryPkgInfo();
                    deliveryPkgInfo.setCarrierId(carrierId);
                    deliveryPkgInfo.setKuaidiNum(kuaidinum);
                    deliveryPkgInfo.setQuantity(packageQuantity);
                    List<DeliveryPkgInfo> pkgInfos = productionPiece.getDeliveryPkgInfos();
                    if (pkgInfos == null) {
                        pkgInfos = new ArrayList<>();
                    }
                    pkgInfos.add(deliveryPkgInfo);
                    productionPiece.setDeliveryPkgInfos(pkgInfos);
                    changedPieces.add(productionPiece);
                }
            }
            DeliveryPkgTrace.run("批量更新生产件", () -> productionPieceService.batchUpdatePackagingState(changedPieces));
        }

        return new DeliveryPkgPrintResult(response.getData().getTaskId(), response.getData().getKuaidinum());
    }

    private void validateKuaidi100OrderResponse(AuthOrderResponse response) {
        boolean isResponseSuccess = response != null
                && response.getCode() == ApiResponse.RepStatusCode.success
                && Boolean.TRUE.equals(response.getSuccess())
                && response.getData() != null
                && StringUtils.isNotBlank(response.getData().getKuaidinum());
        if (!isResponseSuccess) {
            String errorMsg = response == null || StringUtils.isBlank(response.getMessage())
                    ? (response != null && Boolean.TRUE.equals(response.getSuccess())
                            ? "快递100打印未返回快递单号" : "快递100电子面单下单失败")
                    : response.getMessage();
            // 快递100失败时立即抛出，失败分支不新增发货记录、不创建包裹、不更新生产零件。
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError, errorMsg);
        }
    }

    public DeliveryPkg addPkg(DeliveryPkgAddRequest request) {
        try (DeliveryPkgTrace trace = DeliveryPkgTrace.open(request)) {
            try {
                DeliveryPkg result = DeliveryPkgTrace.stage("打包业务处理", () -> packagingOperation.execute(request, () -> doAddPkg(request)));
                trace.businessComplete(result.getDeliveryPkgId());
                return result;
            } catch (RuntimeException | Error ex) {
                trace.failure(ex);
                throw ex;
            }
        }
    }

    private DeliveryPkg doAddPkg(DeliveryPkgAddRequest request) {
        if (request == null || request.getPieces() == null || request.getPieces().isEmpty()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "打包零件不能为空");
        }
        List<String> requestedPieceIds = request.getPieces().stream()
                .filter(Objects::nonNull)
                .map(DeliveryPkgAddRequest.DeliveryPkgPieceItem::getPiece)
                .filter(Objects::nonNull)
                .map(DeliveryPkgPieceVO::getProductionPieceId)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .collect(Collectors.toList());
        Map<String, ProductionPiece> persistedPieces = DeliveryPkgTrace.stage("查询生产件",
                () -> packagingOperation.pieces(requestedPieceIds)).stream()
                .collect(Collectors.toMap(ProductionPiece::getProductionPieceId, piece -> piece,
                        (left, right) -> left));
        String orderId = null;
        String carrierId = null;
        String carrierName = null;
        String presetType = null;
        List<ProductionPiece> selectedPieces = new ArrayList<>();
        Map<String, Integer> packageQuantityMap = new HashMap<>();
        for (DeliveryPkgAddRequest.DeliveryPkgPieceItem item : request.getPieces()) {
            if (item == null || item.getPiece() == null || item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "零件与打包数量必须填写且数量大于0");
            }
            DeliveryPkgPieceVO pieceVO = item.getPiece();
            if (StringUtils.isBlank(pieceVO.getProductionPieceId()) || pieceVO.getLogisticsCarrierInfo() == null) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "零件信息不完整");
            }

            if (StringUtils.isBlank(orderId)) {
                orderId = pieceVO.getOrderId();
                carrierId = pieceVO.getLogisticsCarrierInfo().getCarrierId();
                carrierName = pieceVO.getLogisticsCarrierInfo().getCarrierName();
                presetType = pieceVO.getLogisticsCarrierInfo().getPresetType();
            } else if (!Objects.equals(orderId, pieceVO.getOrderId())
                    || !Objects.equals(carrierId, pieceVO.getLogisticsCarrierInfo().getCarrierId())
                    || !Objects.equals(presetType, pieceVO.getLogisticsCarrierInfo().getPresetType())) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "仅支持同一订单且同一物流方式一起打包");
            }

            ProductionPiece sourcePiece = persistedPieces.get(pieceVO.getProductionPieceId());
            if (sourcePiece == null) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "存在无效的生产零件");
            }
            if (!Objects.equals(sourcePiece.getOrderItemId(), pieceVO.getOrderItemId())) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "生产件与订单项不匹配");
            }
            pieceVO.setProductionPieceId(sourcePiece.getProductionPieceId());
            int pendingQty = getNodeQuantity(sourcePiece, NODE_ID_PENDING_PACKING, NODE_NAME_PENDING_PACKING);
            if (item.getQuantity() > pendingQty) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams,
                        "零件[" + pieceVO.getProductionPieceId() + "]打包数量超过待打包数量");
            }
            selectedPieces.add(sourcePiece);
            packageQuantityMap.put(sourcePiece.getId(), item.getQuantity());
        }

        packagingOperation.validated(selectedPieces, packageQuantityMap);

        // Channel is the first routing decision. Gather-platform orders must never fall
        // through to the Kuaidi100 path based on printer/token heuristics.
        String selectedOrderId = orderId;
        OrderInfo orderInfo = DeliveryPkgTrace.stage("查询订单",
                () -> orderInfoService.findByOrderId(selectedOrderId));
        fillMissingRouteFromOrder(request, orderInfo);
        String selectedPresetType = presetType;
        String remarks = DeliveryPkgTrace.stage("生成备注",
                () -> buildDeliveryPkgRemarks(selectedOrderId, selectedPresetType, null, request.getPieces(), orderInfo));
        if (orderInfo != null && orderInfo.getChannel() != null
                && orderInfo.getChannel().getType() == com.mes.domain.order.enums.OrderChannelType.GATHER_PLATFORM) {
            return packGatherPlatformOrder(request, orderInfo, selectedPieces, packageQuantityMap,
                    carrierId, carrierName, presetType, remarks);
        }

        boolean useCustomPackagingFlow = isCustomPackagingPresetType(presetType);

        DeliveryToken deliveryToken = null;
        if (!useCustomPackagingFlow) {
            if (StringUtils.isBlank(request.getDeliveryManId())) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError,
                        "快递100发货人为空");
            }
            if (StringUtils.isBlank(request.getDeliverySiidId())) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError,
                        "快递100云打印设备为空");
            }
            deliveryToken = deliveryTokenRepository.findByCarrierIdAndManufacturerMetaId(carrierId, request.getManufacturerMetaId());
            if (deliveryToken == null) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError,
                        "快递100电子面单配置为空");
            }
        }

        String actualPresetType = useCustomPackagingFlow ? presetType.toUpperCase(Locale.ROOT) : presetType;

        if (!useCustomPackagingFlow && orderInfo != null && StringUtils.isNotBlank(orderInfo.getKuaidiNum())) {
            DeliveryRecord preOrderRecord = deliveryRecordRepository.findByKuaidiNum(orderInfo.getKuaidiNum());
            if (preOrderRecord != null && StringUtils.isNotBlank(preOrderRecord.getTaskId())) {
                String reprintSiid = resolveKuaidi100SiidForAddPkg(request, deliveryToken);
                if (StringUtils.isBlank(reprintSiid)) {
                    throw new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError,
                            "快递100云打印设备为空");
                }
                DeliveryRecord consumed = consumePreOrderLabel(preOrderRecord, orderId,
                        request.getDeliverySiidId(), reprintSiid);
                if (consumed != null) {
                    DeliveryPkg deliveryPkg = findOrCreateConsumedPkg(consumed, request, orderId, carrierId,
                            carrierName, actualPresetType, orderInfo.getKuaidiNum(), remarks);
                    transferPiecesToPacked(selectedPieces, packageQuantityMap, carrierId, carrierName,
                            request.getRouteId(), request.getRouteNodeId(), orderInfo.getKuaidiNum());
                    orderInfo.setKuaidiNum(null);
                    orderInfoService.updateOrder(orderInfo);
                    return deliveryPkg;
                }
            }
        }

        if (useCustomPackagingFlow) {
            DeliveryPkg deliveryPkg = createAndSaveDeliveryPkg(request, orderId, carrierId, carrierName, actualPresetType, null, null, remarks);
            transferPiecesToPacked(selectedPieces, packageQuantityMap, carrierId, carrierName, request.getRouteId(), request.getRouteNodeId(), null);
            return deliveryPkg;
        }

        DeliveryPkgRequest toPkgRequest = new DeliveryPkgRequest();
        List<ProductionPiece> pkgRequestPieces = new ArrayList<>();
        for (ProductionPiece productionPiece : selectedPieces) {
            ProductionPiece pkgPiece = new ProductionPiece();
            pkgPiece.setId(productionPiece.getId());
            pkgPiece.setProcedureFlow(productionPiece.getProcedureFlow());
            pkgPiece.setDeliveryPkgInfos(productionPiece.getDeliveryPkgInfos());
            pkgPiece.setQuantity(packageQuantityMap.getOrDefault(productionPiece.getId(), 0));
            pkgRequestPieces.add(pkgPiece);
        }
        toPkgRequest.setProductionPieces(pkgRequestPieces);
        toPkgRequest.setOrderId(orderId);
        toPkgRequest.setCarrierId(carrierId);
        toPkgRequest.setCarrierName(carrierName);
        toPkgRequest.setDeliveryManId(request.getDeliveryManId());
        toPkgRequest.setDeliverySiidId(request.getDeliverySiidId());
        toPkgRequest.setManufacturerMetaId(request.getManufacturerMetaId());
        toPkgRequest.setRemark(remarks);
        // 快递100失败时由 executePkg 直接抛出原始错误，不创建本地 CUSTOM 包裹。
        DeliveryPkgPrintResult printResult = this.executePkg(toPkgRequest);
        String taskId = printResult == null ? null : printResult.getTaskId();
        String kuaidiNum = printResult == null ? null : printResult.getKuaidiNum();
        DeliveryPkg deliveryPkg = createAndSaveDeliveryPkg(request, orderId, carrierId, carrierName, actualPresetType, kuaidiNum, null, remarks);
        if (StringUtils.isNotBlank(taskId)) {
            deliveryPkg.setDeliveryPkgCode(taskId);
            deliveryPkgService.updateDeliveryPkg(deliveryPkg);
        }
        java.util.Set<String> touchedOrderItemIds = selectedPieces.stream()
                .filter(piece -> !Boolean.TRUE.equals(piece.getIsRedo()))
                .map(ProductionPiece::getOrderItemId)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toSet());
        refreshPackagingCompletionStatus(touchedOrderItemIds);
        return deliveryPkg;
    }

    /** A missing upstream task falls through to normal label creation. */
    private DeliveryRecord consumePreOrderLabel(DeliveryRecord record, String orderId,
                                                 String requestedDeliverySiidId, String reprintSiid) {
        if (record.getConsumeStatus() == PreOrderLabelConsumeStatus.CONSUMED) {
            return record;
        }
        packagingSideEffect();
        DeliveryRecord claimed = deliveryRecordRepository.claimForPrinting(record.getId(),
                record.getConsumeStatus(), reprintSiid);
        if (claimed == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError, "面单正在打印，请勿重复提交");
        }
        log.info("快递100预下单面单复打 orderId={} traceId={} recordId={} kuaidiNum={} taskId={} "
                        + "previousStatus={} originalSiid={} requestedDeliverySiidId={} printSiid={}",
                orderId, DeliveryPkgTrace.currentTraceId(), claimed.getId(), claimed.getKuaidiNum(),
                claimed.getTaskId(), record.getConsumeStatus(), record.getSiid(),
                requestedDeliverySiidId, reprintSiid);
        AuthOrderResponse reprintResponse;
        try {
            reprintResponse = reprintKuaidi100Label(claimed.getTaskId(), reprintSiid);
        } catch (RuntimeException ex) {
            claimed.setConsumeStatus(PreOrderLabelConsumeStatus.PRINT_FAILED);
            claimed.setErrorMsg(ex.getMessage());
            deliveryRecordRepository.update(claimed);
            throw ex;
        }
        if (reprintResponse == null || !Boolean.TRUE.equals(reprintResponse.getSuccess())) {
            claimed.setConsumeStatus(PreOrderLabelConsumeStatus.PRINT_FAILED);
            claimed.setErrorMsg(reprintResponse == null ? "快递100预下单面单复打失败" : reprintResponse.getMessage());
            deliveryRecordRepository.update(claimed);
            if (reprintResponse != null && reprintResponse.getCode() == KUAIDI100_ORDER_NOT_FOUND) {
                packagingOperation.beginLabelReplacement(record.getKuaidiNum());
                log.warn("快递100旧面单查无此单，重新申请面单 orderId={} traceId={} oldKuaidiNum={} oldTaskId={}",
                        orderId, DeliveryPkgTrace.currentTraceId(), record.getKuaidiNum(), record.getTaskId());
                return null;
            }
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError, claimed.getErrorMsg());
        }
        claimed.setConsumeStatus(PreOrderLabelConsumeStatus.CONSUMED);
        claimed.setPackedAt(new Date());
        claimed.setReprintCount(claimed.getReprintCount() == null ? 1 : claimed.getReprintCount() + 1);
        if (StringUtils.isBlank(claimed.getDeliveryPkgId())) claimed.setDeliveryPkgId("DP" + claimed.getId());
        deliveryRecordRepository.update(claimed); // persist external success before local recovery work
        return claimed;
    }

    private boolean isCustomPackagingPresetType(String presetType) {
        return "CUSTOM".equalsIgnoreCase(presetType) || "DOOR_2_DOOR".equalsIgnoreCase(presetType);
    }

    /**
     * Manually writes off the selected pieces. Unlike {@link #addPkg(DeliveryPkgAddRequest)},
     * this flow never requests or prints a shipping label: it creates a local default
     * package and moves every remaining pending quantity of each piece to packed.
     */
    public DeliveryPkg manualCancel(DeliveryPkgAddRequest request) {
        if (request == null || request.getPieces() == null || request.getPieces().isEmpty()
                || request.getPieces().getFirst() == null || request.getPieces().getFirst().getPiece() == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "注销零件不能为空");
        }
        return packagingOperation.exclusive(request.getManufacturerMetaId(), request.getPieces().getFirst().getPiece().getOrderId(),
                () -> doManualCancel(request));
    }

    private DeliveryPkg doManualCancel(DeliveryPkgAddRequest request) {
        if (request == null || request.getPieces() == null || request.getPieces().isEmpty()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "注销零件不能为空");
        }

        String orderId = null;
        String carrierId = null;
        String carrierName = null;
        List<ProductionPiece> selectedPieces = new ArrayList<>();
        Map<String, Integer> packageQuantityMap = new HashMap<>();
        for (DeliveryPkgAddRequest.DeliveryPkgPieceItem item : request.getPieces()) {
            if (item == null || item.getPiece() == null
                    || StringUtils.isBlank(item.getPiece().getProductionPieceId())) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "零件信息不完整");
            }
            DeliveryPkgPieceVO pieceVO = item.getPiece();
            if (StringUtils.isBlank(orderId)) {
                orderId = pieceVO.getOrderId();
                if (pieceVO.getLogisticsCarrierInfo() != null) {
                    carrierId = pieceVO.getLogisticsCarrierInfo().getCarrierId();
                    carrierName = pieceVO.getLogisticsCarrierInfo().getCarrierName();
                }
            } else if (!Objects.equals(orderId, pieceVO.getOrderId())) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "仅支持同一订单的零件一起注销");
            }

            ProductionPiece sourcePiece = productionPieceService.findByProductionPieceId(pieceVO.getProductionPieceId());
            if (sourcePiece == null) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "存在无效的生产零件");
            }
            int pendingQuantity = getNodeQuantity(sourcePiece, NODE_ID_PENDING_PACKING, NODE_NAME_PENDING_PACKING);
            if (pendingQuantity <= 0) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams,
                        "零件[" + pieceVO.getProductionPieceId() + "]没有待打包数量");
            }
            item.setQuantity(pendingQuantity);
            selectedPieces.add(sourcePiece);
            packageQuantityMap.put(sourcePiece.getId(), pendingQuantity);
        }

        if (StringUtils.isBlank(carrierId)) {
            carrierId = request.getCarrierId();
        }
        OrderInfo orderInfo = orderInfoService.findByOrderId(orderId);
        fillMissingRouteFromOrder(request, orderInfo);
        DeliveryPkg deliveryPkg = createAndSaveDeliveryPkg(request, orderId, carrierId, carrierName,
                "CUSTOM", null);
        transferPiecesToPacked(selectedPieces, packageQuantityMap, carrierId, carrierName,
                request.getRouteId(), request.getRouteNodeId(), null);
        return deliveryPkg;
    }

    /**
     * The packaging page may omit route fields even though the order has already been
     * assigned to a route. Keep an explicitly selected route, but otherwise inherit
     * the order binding so the package and its printable carrier description agree
     * with the order.
     */
    private void fillMissingRouteFromOrder(DeliveryPkgAddRequest request, OrderInfo orderInfo) {
        if (request == null || orderInfo == null) {
            return;
        }
        if (StringUtils.isBlank(request.getRouteId())) {
            request.setRouteId(orderInfo.getRouteId());
        }
        if (StringUtils.isBlank(request.getRouteNodeId())) {
            request.setRouteNodeId(orderInfo.getRouteNodeId());
        }
    }

    private DeliveryPkg packGatherPlatformOrder(DeliveryPkgAddRequest request, OrderInfo orderInfo,
                                                        List<ProductionPiece> pieces, Map<String, Integer> quantities,
                                                        String carrierId, String carrierName, String presetType, String remarks) {
        return DeliveryPkgTrace.stage("聚单平台打包",
                () -> doPackGatherPlatformOrder(request, orderInfo, pieces, quantities, carrierId, carrierName, presetType, remarks));
    }

    private DeliveryPkg doPackGatherPlatformOrder(DeliveryPkgAddRequest request, OrderInfo orderInfo,
                                                        List<ProductionPiece> pieces, Map<String, Integer> quantities,
                                                        String carrierId, String carrierName, String presetType, String remarks) {
        if (isKuaidi100TestEnvironment()) {
            // 测试环境不得调用聚单平台换仓或打印接口，只写入默认单号并完成本地打包流程。
            DeliveryPkg pkg = createAndSaveDeliveryPkg(request, orderInfo.getOrderId(), carrierId, carrierName,
                    presetType, TEST_KUAIDI100_NUM, null, remarks);
            transferPiecesToPacked(pieces, quantities, carrierId, carrierName, request.getRouteId(),
                    request.getRouteNodeId(), TEST_KUAIDI100_NUM);
            orderInfo.setKuaidiNum(TEST_KUAIDI100_NUM);
            orderInfoService.updateOrder(orderInfo);
            return pkg;
        }

        GatherPlatformType platformType = GatherPlatformResolver.resolve(orderInfo.getChannel());
        WdtLabelRecord record = findGatherLabel(platformType, orderInfo);
        boolean reusedLabel = record != null;
        if (record == null) {
            record = printAndSaveWdtLabelRecordForAddPkg(request, orderInfo, presetType, false, remarks);
            if (record == null) {
                // Only fall back to the local printable custom flow when no matching platform logistics
                // config exists for this gather-platform order.
                DeliveryPkg customPkg = createAndSaveDeliveryPkg(request, orderInfo.getOrderId(), carrierId,
                        carrierName, "CUSTOM", null, null, remarks);
                transferPiecesToPacked(pieces, quantities, carrierId, carrierName, request.getRouteId(),
                        request.getRouteNodeId(), null);
                return customPkg;
            }
        }

        if (reusedLabel && resolveCloudPrintPlatform(record) == LogisticsCloudPrintPlatform.DY) {
            record = reprintGatherPlatformLabel(record);
        }

        DeliveryPkg pkg = createAndSaveDeliveryPkg(request, orderInfo.getOrderId(), carrierId, carrierName, presetType,
                record.getLogisticsOrderId(), null, remarks);
        pkg.setLogisticsCloudPrintData(record.getLogisticsCloudPrintData());
        deliveryPkgService.updateDeliveryPkg(pkg);
        transferPiecesToPacked(pieces, quantities, carrierId, carrierName, request.getRouteId(),
                request.getRouteNodeId(), record.getLogisticsOrderId());
        record.setDeliveryPkgId(pkg.getDeliveryPkgId());
        record.setConsumeStatus(PreOrderLabelConsumeStatus.CONSUMED);
        wdtLabelRecordRepository.update(record);
        pkg.setWdtLabelRecord(record);
        orderInfo.setKuaidiNum(null);
        orderInfoService.updateOrder(orderInfo);
        return pkg;
    }

    private WdtLabelRecord findGatherLabel(GatherPlatformType platformType, OrderInfo order) {
        WdtLabelRecord record = wdtLabelRecordRepository.findForPlatform(platformType.name(), order.getOrderId(),
                order.getChannel().getOrderId(), order.getKuaidiNum());
        if (platformType == GatherPlatformType.JST && record != null && StringUtils.isBlank(record.getLogisticsOrderId())) {
            return null;
        }
        return record;
    }

    /**
     * 聚单平台复打。抖音面单重新获取打印数据，其他面单沿用本地数据。
     */
    public DeliveryPkg reprintGatherPlatformLabel(DeliveryPkgActionRequest request) {
        if (request == null || StringUtils.isBlank(request.getDeliveryPkgId())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹ID不能为空");
        }
        DeliveryPkg pkg = findByDeliveryPkgId(request.getDeliveryPkgId());
        OrderInfo orderInfo = orderInfoService.findByOrderId(pkg.getOrderId());
        if (orderInfo == null || orderInfo.getChannel() == null
                || orderInfo.getChannel().getType() != com.mes.domain.order.enums.OrderChannelType.GATHER_PLATFORM) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "该包裹不是聚单平台订单");
        }
        GatherPlatformType platformType = GatherPlatformResolver.resolve(orderInfo.getChannel());
        if (isKuaidi100TestEnvironment()) {
            return pkg;
        }
        WdtLabelRecord record = wdtLabelRecordRepository.findByDeliveryPkgId(pkg.getDeliveryPkgId());
        if (record == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "未找到聚单平台面单记录");
        }
        if (GatherPlatformResolver.resolveCode(record.getPlatformType()) != platformType) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "面单记录与订单聚单平台不一致");
        }
        if (resolveCloudPrintPlatform(record) != LogisticsCloudPrintPlatform.DY) {
            Object cloudPrintData = record.getLogisticsCloudPrintData();
            if (cloudPrintData != null) {
                pkg.setLogisticsCloudPrintData(cloudPrintData);
            }
            pkg.setWdtLabelRecord(record);
            return pkg;
        }
        record = reprintGatherPlatformLabel(record);
        pkg.setKuaidiNum(record.getLogisticsOrderId());
        pkg.setLogisticsCloudPrintData(record.getLogisticsCloudPrintData());
        pkg.setWdtLabelRecord(record);
        return deliveryPkgService.updateDeliveryPkg(pkg);
    }

    private WdtLabelRecord reprintGatherPlatformLabel(WdtLabelRecord record) {
        return reprintGatherPlatformLabel(record, false);
    }

    private WdtLabelRecord reprintGatherPlatformLabel(WdtLabelRecord record, boolean recovery) {
        try {
            JstPrintGuard.PrintOperation<WdtLabelRecord> operation = () -> {
                packagingSideEffect();
                GatherPlatform platform = GatherPlatform.getInstance(GatherPlatformResolver.resolveCode(record.getPlatformType()));
                LogisticsLabel label;
                try {
                    label = platform.rePrint(record.getChannelOrderId(), "mes-logistics", true,
                            LogisticsCarrierPresetType.valueOf(record.getPresetType()), record.getLogisticsOrderId());
                } catch (Exception printException) {
                    log.error("聚单平台面单复打异常: channelOrderId={}", record.getChannelOrderId(), printException);
                    throw printException;
                }
                if (label == null || StringUtils.isBlank(label.getLogisticsOrderId())) {
                    throw new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError, "聚单平台复打未返回物流单号");
                }
                if (!java.util.Objects.equals(record.getLogisticsOrderId(), label.getLogisticsOrderId())) {
                    throw new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError, "聚单平台复打返回不同运单号，禁止替换原面单");
                }
                record.setLogisticsOrderId(label.getLogisticsOrderId());
                record.setConsignee(label.getConsignee());
                record.setLogisticsCloudPrintData(label.getLogisticsCloudPrintData());
                wdtLabelRecordRepository.update(record);
                return record;
            };
            return recovery ? jstPrintGuard.retryForSmsAuth(operation)
                    : jstPrintGuard.execute(GatherPlatformResolver.resolveCode(record.getPlatformType()), operation);
        } catch (SmsCodeRequiredAuthException | JstPrintUnavailableException ex) {
            throw ex;
        } catch (BusinessNotAllowException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("聚单平台面单复打失败: channelOrderId={}", record.getChannelOrderId(), ex);
            BusinessNotAllowException failure = new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError, ex.getMessage());
            failure.initCause(ex);
            throw failure;
        }
    }

    private LogisticsCloudPrintPlatform resolveCloudPrintPlatform(WdtLabelRecord record) {
        if (record == null || record.getLogisticsCloudPrintData() == null) {
            return LogisticsCloudPrintPlatform.UNKNOWN;
        }
        try {
            String value = JSON.parseObject(JSON.toJSONString(record.getLogisticsCloudPrintData()))
                    .getString("cloudPrintPlatform");
            return StringUtils.isBlank(value) ? LogisticsCloudPrintPlatform.UNKNOWN
                    : LogisticsCloudPrintPlatform.valueOf(value.toUpperCase());
        } catch (RuntimeException ex) {
            log.warn("无法识别聚单平台云打印类型: recordId={}", record.getId());
            return LogisticsCloudPrintPlatform.UNKNOWN;
        }
    }

    /** 客服按 MES 订单号再次请求 JST 打印，触发上游身份校验流程，不创建包裹。 */
    public WdtLabelRecord retryJstPrintForSmsAuth(String orderId) {
        if (StringUtils.isBlank(orderId)) {
            throw new IllegalArgumentException("订单ID不能为空");
        }
        OrderInfo order = orderInfoService.findByOrderId(orderId);
        if (order == null || order.getChannel() == null
                || order.getChannel().getType() != com.mes.domain.order.enums.OrderChannelType.GATHER_PLATFORM
                || GatherPlatformResolver.resolve(order.getChannel()) != GatherPlatformType.JST) {
            throw new IllegalArgumentException("仅支持聚水潭订单");
        }
        if (isKuaidi100TestEnvironment()) {
            throw new IllegalArgumentException("测试环境禁止调用真实聚水潭打印");
        }
        if (order.getLogisticsCarrierInfo() == null || StringUtils.isBlank(order.getManufacturerId())) {
            throw new IllegalArgumentException("订单缺少工厂或快递信息");
        }
        WdtLabelRecord existing = wdtLabelRecordRepository.findForPlatform("JST", order.getOrderId(),
                order.getChannel().getOrderId(), order.getKuaidiNum());
        if (existing != null) {
            return reprintGatherPlatformLabel(existing, true);
        }
        DeliveryPkgAddRequest request = new DeliveryPkgAddRequest();
        request.setManufacturerMetaId(order.getManufacturerId());
        request.setPieces(java.util.List.of());
        WdtLabelRecord record = printAndSaveWdtLabelRecordForAddPkg(
                request, order, order.getLogisticsCarrierInfo().getPresetType(), true);
        if (record == null) {
            throw new IllegalArgumentException("订单缺少聚水潭渠道订单号或快递配置");
        }
        return record;
    }

    private WdtLabelRecord printAndSaveWdtLabelRecordForAddPkg(DeliveryPkgAddRequest request, OrderInfo orderInfo,
                                                               String presetType) {
        return printAndSaveWdtLabelRecordForAddPkg(request, orderInfo, presetType, false);
    }

    private WdtLabelRecord printAndSaveWdtLabelRecordForAddPkg(DeliveryPkgAddRequest request, OrderInfo orderInfo,
                                                               String presetType, boolean recovery) {
        return printAndSaveWdtLabelRecordForAddPkg(request, orderInfo, presetType, recovery, null);
    }

    private WdtLabelRecord printAndSaveWdtLabelRecordForAddPkg(DeliveryPkgAddRequest request, OrderInfo orderInfo,
                                                               String presetType, boolean recovery, String remarks) {
        if (orderInfo == null || orderInfo.getChannel() == null || StringUtils.isBlank(orderInfo.getChannel().getOrderId())) {
            return null;
        }
        String manufacturerMetaId = StringUtils.isNotBlank(orderInfo.getManufacturerId())
                ? orderInfo.getManufacturerId() : request.getManufacturerMetaId();
        GatherPlatformType platformType = GatherPlatformResolver.resolve(orderInfo.getChannel());
        WdtConfig config = wdtService.findConfig(platformType.name(), manufacturerMetaId, presetType);
        if (config == null) {
            log.info("聚单平台打包即时打单跳过，未找到快递配置: manufacturerMetaId={}, presetType={}",
                    manufacturerMetaId, presetType);
            return null;
        }

        String uniCode = orderInfo.getChannel().getOrderId();
        try {
            JstPrintGuard.PrintOperation<WdtLabelRecord> operation = () -> {
                packagingSideEffect();
                GatherPlatform platform = GatherPlatform.getInstance(platformType);
                try {
                    platform.configLogisticsWarehouse(config.getLogisticsId(), config.getWarehouseId(), uniCode);
                } catch (Exception warehouseException) {
                    log.error("聚单平台换仓异常: orderId={}", uniCode, warehouseException);
                    Throwable cause = warehouseException;
                    boolean sameWarehouse = false;
                    while (cause != null) {
                        if (cause.getMessage() != null && cause.getMessage().contains("换仓失败订单仓库和执行仓库相同，不执行换仓")) {
                            sameWarehouse = true;
                            break;
                        }
                        cause = cause.getCause();
                    }
                    if (!sameWarehouse) throw warehouseException;
                }
                LogisticsLabel label;
                try {
                    label = platform.printLogisticsLabel(uniCode, "default", true, LogisticsCarrierPresetType.valueOf(presetType));
                } catch (Exception printException) {
                    log.error("聚单平台面单打印异常: orderId={}", uniCode, printException);
                    throw printException;
                }
                if (label == null || StringUtils.isBlank(label.getLogisticsOrderId())) {
                    throw new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError, "聚单平台打包即时打单未返回物流单号");
                }
                WdtLabelRecord record = new WdtLabelRecord();
                record.setManufacturerMetaId(config.getManufacturerMetaId());
                record.setPlatformType(platformType.name());
                record.setOrderId(orderInfo.getOrderId());
                record.setChannelOrderId(uniCode);
                record.setConsumeStatus(PreOrderLabelConsumeStatus.PRE_ORDERED);
                record.setWarehouseId(config.getWarehouseId());
                record.setLogisticsId(config.getLogisticsId());
                record.setLogisticsName(config.getLogisticsName());
                record.setPresetType(config.getPresetType());
                record.setLogisticsOrderId(label.getLogisticsOrderId());
                record.setConsignee(label.getConsignee());
                record.setLogisticsCloudPrintData(label.getLogisticsCloudPrintData());
                record.setRemark(remarks != null ? remarks : buildDeliveryPkgRemarks(orderInfo.getOrderId(), presetType,
                        label.getLogisticsOrderId(), request.getPieces(), orderInfo));
                return wdtLabelRecordRepository.add(record);
            };
            if (recovery) {
                return jstPrintGuard.retryForSmsAuth(operation);
            }
            if (platformType == GatherPlatformType.JST) {
                return jstPrintGuard.execute(platformType, () -> printJstForPacking(orderInfo, manufacturerMetaId, operation));
            }
            return jstPrintGuard.execute(platformType, operation);
        } catch (SmsCodeRequiredAuthException | JstPrintUnavailableException ex) {
            throw ex;
        } catch (BusinessNotAllowException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("聚单平台快递换仓或面单打印失败: orderId={}", uniCode, ex);
            BusinessNotAllowException failure = new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError, ex.getMessage());
            failure.initCause(ex);
            throw failure;
        }
    }

    /** 与定时预打印共用 JST 打印锁，在锁内判断首打并完成通知。 */
    private WdtLabelRecord printJstForPacking(OrderInfo order, String manufacturerMetaId,
                                              JstPrintGuard.PrintOperation<WdtLabelRecord> print) throws Exception {
        // 首次查询到取得锁之间，定时任务可能已生成面单。
        WdtLabelRecord existing = findGatherLabel(GatherPlatformType.JST, order);
        if (existing != null) {
            return existing;
        }

        // 订单的 kuaidiNum 可能存放失败原因，打包后还会清空。预打印任务和历史包裹才保留真实单号。
        PreOrderLabelTask task = preOrderLabelTaskService.findByOrderId(order.getOrderId());
        boolean pending = task != null && task.getStatus() == PreOrderLabelTaskStatus.PENDING;
        boolean prePrinted = task != null && StringUtils.isNotBlank(task.getKuaidiNum())
                && !TEST_KUAIDI100_NUM.equals(task.getKuaidiNum());
        boolean alreadyPrinted = prePrinted || deliveryPkgService.hasWaybillForOrder(manufacturerMetaId, order.getOrderId());

        WdtLabelRecord saved = print.run();
        if (alreadyPrinted) {
            if (pending) {
                preOrderLabelTaskService.markProcessed(task, task.getKuaidiNum(), "已有历史运单，跳过预打印");
            }
            return saved;
        }

        String waybill = saved.getLogisticsOrderId();
        String failure = logisticsOrderNotifier.notifyLogisticsOrderInfo(order, waybill);
        if (StringUtils.isNotBlank(failure)) {
            log.error("JST 打包首次出单通知失败: orderId={}, logisticsOrderId={}, reason={}",
                    order.getOrderId(), waybill, failure);
            if (pending) {
                preOrderLabelTaskService.markFailed(task, waybill, failure);
            }
        } else if (pending) {
            preOrderLabelTaskService.markProcessed(task, waybill);
        }
        return saved;
    }

    private DeliveryPkg findOrCreateConsumedPkg(DeliveryRecord record, DeliveryPkgAddRequest request,
                                                     String orderId, String carrierId, String carrierName,
                                                     String presetType, String kuaidiNum, String remarks) {
        if (StringUtils.isNotBlank(record.getDeliveryPkgId())) {
            List<DeliveryPkg> existing = deliveryPkgService.findByDeliveryPkgId(record.getDeliveryPkgId());
            if (!existing.isEmpty()) return existing.get(0);
        }
        DeliveryPkg pkg = createAndSaveDeliveryPkg(request, orderId, carrierId, carrierName, presetType,
                kuaidiNum, record.getDeliveryPkgId(), remarks);
        pkg.setDeliveryPkgCode(record.getTaskId());
        return deliveryPkgService.updateDeliveryPkg(pkg);
    }

    private void transferPiecesToPacked(List<ProductionPiece> productionPieces, Map<String, Integer> packageQuantityMap,
                                        String carrierId, String carrierName, String routeId, String routeNodeId, String kuaidiNum) {
        if (PackagingOperation.active()) return;
        DeliveryPkgTrace.run("更新打包状态",
                () -> doTransferPiecesToPacked(productionPieces, packageQuantityMap, carrierId, carrierName, routeId, routeNodeId, kuaidiNum));
    }

    private void doTransferPiecesToPacked(List<ProductionPiece> productionPieces, Map<String, Integer> packageQuantityMap,
                                        String carrierId, String carrierName, String routeId, String routeNodeId, String kuaidiNum) {
        if (productionPieces == null || productionPieces.isEmpty()) {
            return;
        }
        List<String> orderItemIds = productionPieces.stream().filter(Objects::nonNull)
                .map(ProductionPiece::getOrderItemId).filter(StringUtils::isNotBlank).distinct().toList();
        Map<String, OrderItem> orderItemsById = orderItemIds.isEmpty() ? Collections.emptyMap()
                : DeliveryPkgTrace.stage("查询订单项完成数量", () -> orderItemService.findByOrderItemIds(orderItemIds))
                        .stream().filter(Objects::nonNull)
                        .collect(Collectors.toMap(OrderItem::getOrderItemId, item -> item, (left, right) -> left));
        java.util.Set<String> touchedOrderItemIds = new java.util.HashSet<>();
        List<ProductionPiece> changedPieces = new ArrayList<>();
        for (ProductionPiece productionPiece : productionPieces) {
            if (productionPiece == null || productionPiece.getProcedureFlow() == null
                    || productionPiece.getProcedureFlow().getNodes() == null) {
                continue;
            }
            List<ProcedureFlowNode> nodes = productionPiece.getProcedureFlow().getNodes();
            ProcedureFlowNode pendingPackingNode = null;
            ProcedureFlowNode packedNode = null;
            for (ProcedureFlowNode node : nodes) {
                if (NODE_NAME_PENDING_PACKING.equals(node.getNodeName())) {
                    pendingPackingNode = node;
                } else if (NODE_NAME_PACKED.equals(node.getNodeName())) {
                    packedNode = node;
                }
            }

            if (pendingPackingNode == null || packedNode == null) {
                continue;
            }

            Integer quantity = packageQuantityMap == null
                    ? productionPiece.getQuantity()
                    : packageQuantityMap.getOrDefault(productionPiece.getId(), 0);
            if (quantity == null || quantity <= 0) {
                continue;
            }

            Integer pendingQuantity = pendingPackingNode.getPieceQuantity() != null ? pendingPackingNode.getPieceQuantity() : 0;
            pendingPackingNode.setPieceQuantity(Math.max(pendingQuantity - quantity, 0));
            if (pendingPackingNode.getPieceQuantity() <= 0) {
                pendingPackingNode.setNodeStatus(NodeStatus.COMPLETED);
            }

            Integer packedQuantity = packedNode.getPieceQuantity() != null ? packedNode.getPieceQuantity() : 0;
            int pieceQuantity = productionPiece.getQuantity() == null
                    ? packedQuantity + quantity : Math.max(productionPiece.getQuantity(), 0);
            packedNode.setPieceQuantity(Math.min(packedQuantity + quantity, pieceQuantity));
            packedNode.setNodeStatus(NodeStatus.ACTIVE);

            List<DeliveryPkgInfo> pkgInfos = productionPiece.getDeliveryPkgInfos();
            if (pkgInfos == null) {
                pkgInfos = new ArrayList<>();
            }
            DeliveryPkgInfo deliveryPkgInfo = pkgInfos.stream()
                    .filter(Objects::nonNull)
                    .filter(info -> Objects.equals(carrierId, info.getCarrierId())
                            && Objects.equals(kuaidiNum, info.getKuaidiNum()))
                    .findFirst().orElse(null);
            if (deliveryPkgInfo == null) {
                deliveryPkgInfo = new DeliveryPkgInfo();
                deliveryPkgInfo.setCarrierId(carrierId);
                deliveryPkgInfo.setKuaidiNum(kuaidiNum);
                pkgInfos.add(deliveryPkgInfo);
            }
            if (StringUtils.isNotBlank(carrierName)) {
                String routeCarrierSuffix = (StringUtils.isBlank(routeId) || StringUtils.isBlank(routeNodeId))
                        ? "(未自定义路线)"
                        : "(" + routeId + "/" + routeNodeId + ")";
                deliveryPkgInfo.setCarrierName(carrierName + routeCarrierSuffix);
            }
            int alreadyPacked = deliveryPkgInfo.getQuantity() == null ? 0 : deliveryPkgInfo.getQuantity();
            deliveryPkgInfo.setQuantity(alreadyPacked + quantity);
            productionPiece.setDeliveryPkgInfos(pkgInfos);
            updatePiecePackagingStateAfterTransfer(productionPiece, touchedOrderItemIds, orderItemsById);
            changedPieces.add(productionPiece);
        }
        DeliveryPkgTrace.run("批量更新生产件", () -> productionPieceService.batchUpdatePackagingState(changedPieces));
        refreshPackagingCompletionStatus(touchedOrderItemIds);
    }

    private void updatePiecePackagingStateAfterTransfer(ProductionPiece piece, java.util.Set<String> touchedOrderItemIds,
                                                        Map<String, OrderItem> orderItemsById) {
        if (piece == null) {
            return;
        }
        // 重做件只更新自身状态，不触发整单零件及订单项的打包完成状态同步。
        if (!Boolean.TRUE.equals(piece.getIsRedo())
                && touchedOrderItemIds != null
                && StringUtils.isNotBlank(piece.getOrderItemId())) {
            touchedOrderItemIds.add(piece.getOrderItemId());
        }
        boolean pieceFullyPacked = isPieceFullyPacked(piece,
                getOrderItemQuantity(orderItemsById.get(piece.getOrderItemId()), piece.getQuantity()));
        boolean flag = !TypesettingStatus.COMPLETED.getCode().equals(piece.getStatus());
        if (pieceFullyPacked && flag) {
            piece.setStatus(TypesettingStatus.COMPLETED.getCode());
            consolidateQuantitiesAtPackedNode(piece);
        }
    }

    /** 完成“已打包”状态转换时，将数量归拢到已打包节点并清零其余工艺节点。 */
    private void consolidateQuantitiesAtPackedNode(ProductionPiece piece) {
        if (piece.getProcedureFlow() == null || piece.getProcedureFlow().getNodes() == null) {
            return;
        }
        ProcedureFlowNode packedNode = piece.getProcedureFlow().getNodes().stream()
                .filter(Objects::nonNull)
                .filter(node -> NODE_ID_PACKED.equals(node.getNodeId()) || NODE_NAME_PACKED.equals(node.getNodeName()))
                .findFirst()
                .orElse(null);
        if (packedNode == null) {
            return;
        }
        int packedQuantity = piece.getQuantity() == null
                ? Math.max(packedNode.getPieceQuantity() == null ? 0 : packedNode.getPieceQuantity(), 0)
                : Math.max(piece.getQuantity(), 0);
        for (ProcedureFlowNode node : piece.getProcedureFlow().getNodes()) {
            if (node != null && node != packedNode) {
                node.setPieceQuantity(0);
            }
        }
        packedNode.setPieceQuantity(packedQuantity);
        packedNode.setNodeStatus(NodeStatus.ACTIVE);
    }

    private void refreshPackagingCompletionStatus(java.util.Set<String> touchedOrderItemIds) {
        if (PackagingOperation.active()) return;
        DeliveryPkgTrace.run("刷新订单项完成状态",
                () -> doRefreshPackagingCompletionStatus(touchedOrderItemIds));
    }

    private void doRefreshPackagingCompletionStatus(java.util.Set<String> touchedOrderItemIds) {
        if (touchedOrderItemIds == null || touchedOrderItemIds.isEmpty()) {
            return;
        }
        List<String> validOrderItemIds = touchedOrderItemIds.stream()
                .filter(StringUtils::isNotBlank)
                .distinct()
                .collect(Collectors.toList());
        if (validOrderItemIds.isEmpty()) {
            return;
        }

        Map<String, List<ProductionPiece>> piecesByOrderItemId = productionPieceService
                .findByOrderItemIds(validOrderItemIds).stream()
                .filter(piece -> StringUtils.isNotBlank(piece.getOrderItemId()))
                .collect(Collectors.groupingBy(ProductionPiece::getOrderItemId));
        Map<String, OrderItem> orderItemsById = orderItemService.findByOrderItemIds(validOrderItemIds).stream()
                .collect(Collectors.toMap(OrderItem::getOrderItemId, item -> item, (left, right) -> left));

        List<ProductionPiece> changedPieces = new ArrayList<>();
        List<OrderItem> changedOrderItems = new ArrayList<>();
        for (String orderItemId : validOrderItemIds) {
            List<ProductionPiece> orderItemPieces = piecesByOrderItemId.getOrDefault(orderItemId,
                    Collections.emptyList());
            List<ProductionPiece> nonRedoPieces = orderItemPieces.stream()
                    .filter(Objects::nonNull)
                    .filter(piece -> !Boolean.TRUE.equals(piece.getIsRedo()))
                    .collect(Collectors.toList());
            OrderItem orderItem = orderItemsById.get(orderItemId);
            Integer requiredPackedQuantity = getOrderItemQuantity(orderItem);
            boolean allPacked = arePiecesFullyPacked(nonRedoPieces, requiredPackedQuantity);
            if (!allPacked) {
                continue;
            }

            // 订单项完成打包只同步非重做件；重做件的状态仅由其自身的打包进度驱动。
            for (ProductionPiece piece : nonRedoPieces) {
                boolean changed = false;
                if (!TypesettingStatus.COMPLETED.getCode().equals(piece.getStatus())) {
                    piece.setStatus(TypesettingStatus.COMPLETED.getCode());
                    changed = true;
                }
                if (Boolean.TRUE.equals(piece.getIsUrgent())) {
                    piece.setIsUrgent(false);
                    changed = true;
                }
                if (changed) {
                    changedPieces.add(piece);
                }
            }

            if (orderItem != null) {
                boolean changed = false;
                if (orderItem.getStatus() != OrderStatus.PACKAGED) {
                    orderItem.setStatus(OrderStatus.PACKAGED);
                    changed = true;
                }
                if (Boolean.TRUE.equals(orderItem.getIsUrgent())) {
                    orderItem.setIsUrgent(false);
                    changed = true;
                }
                if (changed) {
                    changedOrderItems.add(orderItem);
                }
            }
        }
        DeliveryPkgTrace.run("批量更新生产件", () -> productionPieceService.batchUpdatePackagingState(changedPieces));
        DeliveryPkgTrace.run("批量更新订单项", () -> orderItemService.batchUpdateOrderItems(changedOrderItems));
    }

    private boolean arePiecesFullyPacked(List<ProductionPiece> pieces, Integer requiredPackedQuantity) {
        return requiredPackedQuantity != null && pieces != null && !pieces.isEmpty()
                && pieces.stream().allMatch(piece -> isPieceFullyPacked(piece, requiredPackedQuantity));
    }

    private boolean isPieceFullyPacked(ProductionPiece piece, Integer requiredPackedQuantity) {
        if (piece == null || requiredPackedQuantity == null || requiredPackedQuantity <= 0) {
            return false;
        }
        int packedQty = getNodeQuantity(piece, NODE_ID_PACKED, NODE_NAME_PACKED);
        return packedQty >= requiredPackedQuantity;
    }

    private Integer getOrderItemQuantity(OrderItem orderItem) {
        return getOrderItemQuantity(orderItem, null);
    }

    private Integer getOrderItemQuantity(OrderItem orderItem, Integer fallbackQuantity) {
        if (orderItem != null && orderItem.getQuantity() != null && orderItem.getQuantity() > 0) {
            return orderItem.getQuantity();
        }
        return fallbackQuantity;
    }

    private void revertPackagedOrderItems(java.util.Set<String> touchedOrderItemIds) {
        if (touchedOrderItemIds == null || touchedOrderItemIds.isEmpty()) {
            return;
        }
        for (String orderItemId : touchedOrderItemIds) {
            if (StringUtils.isBlank(orderItemId)) {
                continue;
            }
            OrderItem orderItem = orderItemService.findByOrderItemId(orderItemId);
            if (orderItem != null && orderItem.getStatus() == OrderStatus.PACKAGED) {
                orderItem.setStatus(OrderStatus.IN_PRODUCTION);
                orderItemService.updateOrderItem(orderItem);
            }
        }
    }


    private DeliveryPkg createAndSaveDeliveryPkg(DeliveryPkgAddRequest request, String orderId, String carrierId, String carrierName, String presetType, String kuaidiNum) {
        return createAndSaveDeliveryPkg(request, orderId, carrierId, carrierName, presetType, kuaidiNum, null);
    }

    private DeliveryPkg createAndSaveDeliveryPkg(DeliveryPkgAddRequest request, String orderId, String carrierId, String carrierName, String presetType, String kuaidiNum, String stablePkgId) {
        return createAndSaveDeliveryPkg(request, orderId, carrierId, carrierName, presetType, kuaidiNum, stablePkgId, null);
    }

    private DeliveryPkg createAndSaveDeliveryPkg(DeliveryPkgAddRequest request, String orderId, String carrierId,
                                                String carrierName, String presetType, String kuaidiNum,
                                                String stablePkgId, String remarks) {
        return DeliveryPkgTrace.stage("创建包裹",
                () -> {
                    DeliveryPkg pkg = doCreateAndSaveDeliveryPkg(request, orderId, carrierId, carrierName,
                            presetType, kuaidiNum, stablePkgId, remarks);
                    DeliveryPkgTrace.packageSaved(pkg.getDeliveryPkgId());
                    return pkg;
                });
    }

    private DeliveryPkg doCreateAndSaveDeliveryPkg(DeliveryPkgAddRequest request, String orderId, String carrierId,
                                                String carrierName, String presetType, String kuaidiNum,
                                                String stablePkgId, String remarks) {
        packagingSideEffect();
        DeliveryPkg deliveryPkg = new DeliveryPkg();
        String deliveryPkgId = StringUtils.isNotBlank(stablePkgId) ? stablePkgId
                : PackagingOperation.active()
                ? PackagingOperation.pkgId() : IdGenerator.generateId("DP");
        deliveryPkg.setDeliveryPkgId(deliveryPkgId);
        deliveryPkg.setDeliveryPkgCode(deliveryPkgId);
        deliveryPkg.setOrderId(orderId);
        deliveryPkg.setCarrierId(carrierId);
        deliveryPkg.setCarrierName(carrierName);
        deliveryPkg.setDeliveryWay(presetType);
        deliveryPkg.setPresetType(presetType);
        deliveryPkg.setDeliveryManId(request.getDeliveryManId());
        deliveryPkg.setDeliverySiidId(request.getDeliverySiidId());
        deliveryPkg.setSiid(resolveDeliveryPkgDefaultSiid(request));
        deliveryPkg.setManufacturerMetaId(request.getManufacturerMetaId());
        deliveryPkg.setRouteId(request.getRouteId());
        deliveryPkg.setRouteNodeId(request.getRouteNodeId());
        deliveryPkg.setKuaidiNum(kuaidiNum);
        OrderInfo orderInfo = StringUtils.isBlank(orderId) ? null : orderInfoService.findByOrderId(orderId);
        if (orderInfo != null) {
            deliveryPkg.setOrgInfo(orderInfo.getOrgInfo());
        }
        deliveryPkg.setRemarks(remarks != null ? remarks
                : buildDeliveryPkgRemarks(orderId, presetType, kuaidiNum, request.getPieces(), orderInfo));

        List<com.mes.domain.delivery.deliveryPkg.vo.DeliveryPkgItem> pkgItems = new ArrayList<>();
        for (DeliveryPkgAddRequest.DeliveryPkgPieceItem item : request.getPieces()) {
            com.mes.domain.delivery.deliveryPkg.vo.DeliveryPkgItem pkgItem = new com.mes.domain.delivery.deliveryPkg.vo.DeliveryPkgItem();
            pkgItem.setOrderItemId(item.getPiece().getOrderItemId());
            pkgItem.setProductionPieceId(Collections.singletonList(item.getPiece().getProductionPieceId()));
            pkgItem.setQuantity(item.getQuantity());
            if (item.getPiece().getPreviewUrl() != null) {
                pkgItem.setPreviewUrl(item.getPiece().getPreviewUrl());
            }
            pkgItems.add(pkgItem);
        }
        deliveryPkg.setDeliveryPkgItems(pkgItems);

        DeliveryPkgPieceVO firstPiece = request.getPieces().get(0).getPiece();
        OrderCustomer orderCustomer = firstPiece.getOrderCustomer();
        deliveryPkg.setRecipientName(resolveRecipientName(orderCustomer));
        if (isCustomPackagingPresetType(presetType)
                && orderInfo != null && "mftrial".equals(orderInfo.getPlatformCode())) {
            // 自主打印的试用平台包裹使用收件人名称，避免修改订单自身的企业信息。
            OrgInfo pkgOrgInfo = new OrgInfo();
            if (orderInfo.getOrgInfo() != null) {
                pkgOrgInfo.setOriName(orderInfo.getOrgInfo().getOriName());
            }
            pkgOrgInfo.setName(deliveryPkg.getRecipientName());
            deliveryPkg.setOrgInfo(pkgOrgInfo);
        }
        if (orderCustomer != null) {
            deliveryPkg.setRecipientPhone(orderCustomer.getCustomerPhone());
            if (orderCustomer.getAddress() != null) {
                Address address = orderCustomer.getAddress();
                String s = address.buildFullAddressString(worldRepository.loadWorld());
                deliveryPkg.setRecipientAddress(s);
            }
        }

        return deliveryPkgService.createDeliveryPkg(deliveryPkg);
    }

    private String resolveRecipientName(OrderCustomer orderCustomer) {
        if (orderCustomer == null || StringUtils.isBlank(orderCustomer.getCustomerName())) {
            return DEFAULT_RECIPIENT_NAME;
        }
        return orderCustomer.getCustomerName();
    }


    private String buildDeliveryPkgRemarks(String orderId, String presetType, String kuaidiNum,
                                           List<DeliveryPkgAddRequest.DeliveryPkgPieceItem> pieces, OrderInfo orderInfo) {
        List<String> remarkParts = new ArrayList<>();
        if (orderInfo == null && StringUtils.isNotBlank(orderId)) {
            orderInfo = orderInfoService.findByOrderId(orderId);
        }
        if (StringUtils.isNotBlank(orderId)) {
            remarkParts.add("订单:" + orderId);
        }
        if (orderInfo != null && StringUtils.isNotBlank(orderInfo.getRemark())) {
            remarkParts.add(orderInfo.getRemark());
        }
        addProductionImageFileNames(remarkParts, pieces);
        return String.join("\n", remarkParts);
    }


    private void addProductionImageFileNames(List<String> remarkParts, List<DeliveryPkgAddRequest.DeliveryPkgPieceItem> pieces) {
        if (remarkParts == null || pieces == null || pieces.isEmpty()) {
            return;
        }
        List<String> orderItemIds = pieces.stream()
                .filter(Objects::nonNull)
                .map(DeliveryPkgAddRequest.DeliveryPkgPieceItem::getPiece)
                .filter(Objects::nonNull)
                .map(DeliveryPkgPieceVO::getOrderItemId)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .toList();
        if (orderItemIds.isEmpty()) {
            return;
        }
        List<OrderItem> cachedRemarkItems = PackagingOperation.cachedRemarkItems();
        Map<String, OrderItem> itemsById = (cachedRemarkItems == null
                ? orderItemService.findByOrderItemIds(orderItemIds) : cachedRemarkItems).stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(OrderItem::getOrderItemId, item -> item, (left, right) -> left));
        // Preserve request order even when the database returns items in a different order.
        List<String> imageFileNames = orderItemIds.stream()
                .map(itemsById::get)
                .filter(Objects::nonNull)
                .map(OrderItem::getProductionImgFile)
                .map(this::getImageFileName)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .toList();
        if (!imageFileNames.isEmpty()) {
            remarkParts.add("文件:" + String.join(",", imageFileNames));
        }
    }


    private String getImageFileName(Object imageFile) {
        if (imageFile == null) {
            return null;
        }
        try {
            Object value = imageFile.getClass().getMethod("getName").invoke(imageFile);
            return value == null ? null : String.valueOf(value);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    public static class DeliveryPkgPrintResult {
        private final String taskId;
        private final String kuaidiNum;

        public DeliveryPkgPrintResult(String taskId, String kuaidiNum) {
            this.taskId = taskId;
            this.kuaidiNum = kuaidiNum;
        }

        public String getTaskId() {
            return taskId;
        }

        public String getKuaidiNum() {
            return kuaidiNum;
        }
    }

    public DeliveryPkg findByDeliveryPkgId(String deliveryPkgId) {
        if (StringUtils.isBlank(deliveryPkgId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "deliveryPkgId不能为空");
        }
        List<DeliveryPkg> deliveryPkgs = deliveryPkgService.findByDeliveryPkgId(deliveryPkgId);
        return deliveryPkgs.stream()
                .filter(pkg -> deliveryPkgId.equals(pkg.getDeliveryPkgId()))
                .findFirst()
                .orElseThrow(() -> new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹不存在"));
    }


    public AuthOrderResponse reprintKuaidi100Label(DeliveryPkgActionRequest request) {
        if (request == null || StringUtils.isBlank(request.getDeliveryPkgId())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "deliveryPkgId不能为空");
        }
        DeliveryPkg deliveryPkg = findByDeliveryPkgId(request.getDeliveryPkgId().trim());
        String taskId = deliveryPkg.getDeliveryPkgCode();
        if (StringUtils.isBlank(taskId)) {
            return buildKuaidi100ReprintFailure("请先申请打印再进行复打");
        }

        DeliveryRecord deliveryRecord = deliveryRecordRepository.findByTaskId(taskId);
        if (deliveryRecord == null) {
            return buildKuaidi100ReprintFailure("请先申请打印再进行复打");
        }

        String siid = request.getSiid();
        if (StringUtils.isBlank(siid)) {
            siid = deliveryPkg.getSiid();
        }
        if (StringUtils.isBlank(siid)) {
            siid = resolveKuaidi100Siid(deliveryRecord.getDeliverySiidId(), deliveryPkg.getManufacturerMetaId());
        }
        if (StringUtils.isBlank(siid)) {
            siid = resolveKuaidi100Siid(deliveryPkg.getDeliverySiidId(), deliveryPkg.getManufacturerMetaId());
        }
        if (StringUtils.isBlank(siid)) {
            return buildKuaidi100ReprintFailure("云打印设备不能为空");
        }

        AuthOrderResponse response = reprintKuaidi100Label(taskId, siid);
        if (response != null && Boolean.TRUE.equals(response.getSuccess()) && StringUtils.isNotBlank(deliveryRecord.getId())) {
            deliveryRecord.setReprintCount(deliveryRecord.getReprintCount() == null ? 1 : deliveryRecord.getReprintCount() + 1);
            deliveryRecordRepository.update(deliveryRecord);
        }
        return response;
    }


    private AuthOrderResponse reprintKuaidi100Label(String taskId, String siid) {
        if (isKuaidi100TestEnvironment()) {
            return buildTestKuaidi100OrderResponse();
        }
        Map<String, String> fdParam = new HashMap<>();
        fdParam.put("taskId", taskId);
        fdParam.put("siid", siid);
        String result = callPost("https://api.kuaidi100.com/label/order", JSON.toJSONString(fdParam), "printOld");
        AuthOrderResponse response;
        try {
            response = JSON.parseObject(result, AuthOrderResponse.class);
        } catch (RuntimeException ex) {
            log.warn("快递100复打响应解析失败 traceId={} taskId={} siid={} responseLength={} exceptionType={}",
                    DeliveryPkgTrace.currentTraceId(), taskId, siid, result == null ? 0 : result.length(),
                    ex.getClass().getSimpleName());
            throw ex;
        }
        if (response == null || !Boolean.TRUE.equals(response.getSuccess())) {
            String message = response == null ? null : response.getMessage();
            if (message != null) {
                message = message.replaceAll("[\\p{Cntrl}]", " ");
                if (message.length() > 200) {
                    message = message.substring(0, 197) + "...";
                }
            }
            log.warn("快递100复打失败 traceId={} taskId={} siid={} responsePresent={} success={} code={} message={} hasData={}",
                    DeliveryPkgTrace.currentTraceId(), taskId, siid, response != null,
                    response == null ? null : response.getSuccess(), response == null ? null : response.getCode(),
                    message,
                    response != null && response.getData() != null);
        } else {
            log.info("快递100复打成功 traceId={} taskId={} siid={} code={} hasData={}",
                    DeliveryPkgTrace.currentTraceId(), taskId, siid, response.getCode(), response.getData() != null);
        }
        return response;
    }

    private boolean isKuaidi100TestEnvironment() {
        return "test".equalsIgnoreCase(kuaidi100Environment);
    }

    private AuthOrderResponse buildTestKuaidi100OrderResponse() {
        AuthOrderResponse response = new AuthOrderResponse();
        response.setSuccess(true);
        response.setCode(ApiResponse.RepStatusCode.success);
        response.setMessage("测试环境快递100默认响应");
        AuthOrderResponse.OrderResult data = response.new OrderResult();
        data.setTaskId(TEST_KUAIDI100_TASK_ID);
        data.setKuaidinum(TEST_KUAIDI100_NUM);
        response.setData(data);
        return response;
    }

    public DeliveryPkgPrintResult preOrderKuaidi100Label(OrderInfo orderInfo) {
        return preOrderKuaidi100Label(orderInfo, null);
    }

    public DeliveryPkgPrintResult preOrderKuaidi100Label(OrderInfo orderInfo, List<OrderItem> orderItems) {
        if (orderInfo == null || orderInfo.getLogisticsCarrierInfo() == null
                || StringUtils.isBlank(orderInfo.getManufacturerId())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "快递100预打印订单物流或工厂信息不完整");
        }
        if (isCustomPackagingPresetType(orderInfo.getLogisticsCarrierInfo().getPresetType())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "自定义物流不支持快递100预打印");
        }
        String carrierId = orderInfo.getLogisticsCarrierInfo().getCarrierId();
        if (StringUtils.isBlank(carrierId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "快递100物流方式ID为空");
        }
        DeliveryMan deliveryMan = resolveDefaultDeliveryMan(orderInfo.getManufacturerId());
        DeliveryToken deliveryToken = deliveryTokenRepository.findByCarrierIdAndManufacturerMetaId(carrierId, orderInfo.getManufacturerId());
        if (deliveryMan == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError, "快递100发货人为空");
        }
        if (deliveryToken == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.serviceError, "快递100电子面单配置为空");
        }
        DeliveryPkgRequest request = new DeliveryPkgRequest();
        request.setOrderId(orderInfo.getOrderId());
        request.setCarrierId(carrierId);
        request.setCarrierName(orderInfo.getLogisticsCarrierInfo().getCarrierName());
        request.setDeliveryManId(deliveryMan.getDeliveryManId());
        request.setDeliverySiidId(PRE_ORDER_SIID);
        request.setManufacturerMetaId(orderInfo.getManufacturerId());
        request.setRemark(buildPreOrderKuaidi100Remark(orderInfo, orderItems));
        request.setProductionPieces(new ArrayList<>());
        return executePkg(request);
    }

    private String buildPreOrderKuaidi100Remark(OrderInfo orderInfo, List<OrderItem> orderItems) {
        List<String> remarkParts = new ArrayList<>();
        if (orderInfo != null && StringUtils.isNotBlank(orderInfo.getOrderId())) {
            remarkParts.add("订单:" + orderInfo.getOrderId());
        }
        addOrderItemProductionImageFileNames(remarkParts, orderItems);
        if (orderInfo != null && StringUtils.isNotBlank(orderInfo.getRemark())) {
            remarkParts.add(orderInfo.getRemark());
        }
        return String.join("\n", remarkParts);
    }

    private void addOrderItemProductionImageFileNames(List<String> remarkParts, List<OrderItem> orderItems) {
        if (remarkParts == null || orderItems == null || orderItems.isEmpty()) {
            return;
        }
        List<String> imageFileNames = orderItems.stream()
                .filter(Objects::nonNull)
                .map(OrderItem::getProductionImgFile)
                .map(this::getImageFileName)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .collect(Collectors.toList());
        if (!imageFileNames.isEmpty()) {
            remarkParts.add("文件:" + String.join(",", imageFileNames));
        }
    }

    private DeliveryMan resolveDefaultDeliveryMan(String manufacturerMetaId) {
        List<DeliveryMan> deliveryMen = deliveryManRepository.findByManufacturerMetaId(manufacturerMetaId);
        if (deliveryMen == null || deliveryMen.isEmpty()) {
            return null;
        }
        return deliveryMen.stream().filter(man -> Boolean.TRUE.equals(man.getIsDefault())).findFirst().orElse(deliveryMen.get(0));
    }

    private String resolveRequestSiid(DeliveryPkgRequest request) {
        if (request == null) {
            return null;
        }
        if (PRE_ORDER_SIID.equals(request.getDeliverySiidId())) {
            return PRE_ORDER_SIID;
        }
        return resolveKuaidi100Siid(request.getDeliverySiidId(), request.getManufacturerMetaId());
    }

    private String resolveDeliveryPkgDefaultSiid(DeliveryPkgAddRequest request) {
        if (request == null) {
            return null;
        }
        if (StringUtils.isNotBlank(request.getDeliverySiidId())) {
            return resolveKuaidi100Siid(request.getDeliverySiidId(), request.getManufacturerMetaId());
        }
        if (StringUtils.isNotBlank(request.getSiid())) {
            return request.getSiid().trim();
        }
        return null;
    }

    private String resolveKuaidi100SiidForAddPkg(DeliveryPkgAddRequest request, DeliveryToken deliveryToken) {
        if (request != null && StringUtils.isNotBlank(request.getDeliverySiidId())) {
            return resolveKuaidi100Siid(request.getDeliverySiidId(), request.getManufacturerMetaId());
        }
        return deliveryToken == null ? null : deliveryToken.getSiid();
    }

    private String resolveKuaidi100SiidForPkg(String deliverySiidId, String manufacturerMetaId, DeliveryToken deliveryToken) {
        if (StringUtils.isNotBlank(deliverySiidId)) {
            return resolveKuaidi100Siid(deliverySiidId, manufacturerMetaId);
        }
        return deliveryToken == null ? null : deliveryToken.getSiid();
    }

    private String resolveKuaidi100Siid(String deliverySiidId, String manufacturerMetaId) {
        if (StringUtils.isBlank(deliverySiidId)) {
            return null;
        }
        DeliverySiid deliverySiid = deliverySiidRepository.findByDeliverySiidIdAndManufacturerMetaId(deliverySiidId, manufacturerMetaId);
        if (deliverySiid == null) {
            return deliverySiidId;
        }
        return StringUtils.isBlank(deliverySiid.getSiid()) ? deliverySiidId : deliverySiid.getSiid();
    }

    private AuthOrderResponse buildKuaidi100ReprintFailure(String message) {
        AuthOrderResponse response = new AuthOrderResponse();
        response.setSuccess(false);
        response.setMessage(message);
        response.setCode(9999);
        return response;
    }

    public void releasePkg(String deliveryPkgId) {
        DeliveryPkg pkg = findByDeliveryPkgId(deliveryPkgId);
        packagingOperation.exclusive(pkg.getManufacturerMetaId(), pkg.getOrderId(), () -> {
            doReleasePkg(deliveryPkgId);
            return null;
        });
    }

    private void doReleasePkg(String deliveryPkgId) {
        DeliveryPkg deliveryPkg = findByDeliveryPkgId(deliveryPkgId);
        java.util.Set<String> touchedOrderItemIds = new java.util.HashSet<>();
        if (deliveryPkg.getDeliveryPkgItems() != null && !deliveryPkg.getDeliveryPkgItems().isEmpty()) {
            for (com.mes.domain.delivery.deliveryPkg.vo.DeliveryPkgItem pkgItem : deliveryPkg.getDeliveryPkgItems()) {
                if (pkgItem.getProductionPieceId() == null) {
                    continue;
                }
                for (String pieceId : pkgItem.getProductionPieceId()) {
                    ProductionPiece piece = productionPieceService.findByProductionPieceId(pieceId);
                    if (piece == null || piece.getProcedureFlow() == null || piece.getProcedureFlow().getNodes() == null) {
                        continue;
                    }
                    Optional<ProcedureFlowNode> pendingNodeOpt = piece.getProcedureFlow().getNodes().stream()
                            .filter(n -> NODE_NAME_PENDING_PACKING.equals(n.getNodeName()))
                            .findFirst();
                    Optional<ProcedureFlowNode> packedNodeOpt = piece.getProcedureFlow().getNodes().stream()
                            .filter(n -> NODE_NAME_PACKED.equals(n.getNodeName()))
                            .findFirst();
                    if (pendingNodeOpt.isEmpty() || packedNodeOpt.isEmpty()) {
                        continue;
                    }
                    ProcedureFlowNode pendingNode = pendingNodeOpt.get();
                    ProcedureFlowNode packedNode = packedNodeOpt.get();
                    int releaseQuantity = pkgItem.getQuantity() == null ? 0 : pkgItem.getQuantity();
                    if (releaseQuantity <= 0) {
                        continue;
                    }
                    int packedQty = packedNode.getPieceQuantity() == null ? 0 : packedNode.getPieceQuantity();
                    int pendingQty = pendingNode.getPieceQuantity() == null ? 0 : pendingNode.getPieceQuantity();
                    int actualReleaseQuantity = Math.min(releaseQuantity, packedQty);
                    if (actualReleaseQuantity <= 0) {
                        continue;
                    }
                    packedNode.setPieceQuantity(packedQty - actualReleaseQuantity);
                    pendingNode.setPieceQuantity(pendingQty + actualReleaseQuantity);
                    pendingNode.setNodeStatus(NodeStatus.ACTIVE);
                    if (packedNode.getPieceQuantity() <= 0) {
                        packedNode.setNodeStatus(NodeStatus.PENDING);
                    }
                    if (TypesettingStatus.COMPLETED.getCode().equals(piece.getStatus())) {
                        piece.setStatus(ProductionPieceStatus.PROCESSING.getCode());
                    }
                    if (StringUtils.isNotBlank(piece.getOrderItemId())) {
                        touchedOrderItemIds.add(piece.getOrderItemId());
                    }
                    productionPieceService.updateProductionPiece(piece);
                }
            }
        }

        revertPackagedOrderItems(touchedOrderItemIds);
        deliveryPkgService.deleteDeliveryPkg(deliveryPkg.getId());
    }

    private String callPost(String url,String paramStr,String method){
        HttpHeaders headers = new HttpHeaders();
        headers.add("Content-Type","application/x-www-form-urlencoded");
        MultiValueMap param = new LinkedMultiValueMap();
        long t = new Date().getTime();
        String sign = this.getSign(paramStr, t);
        param.add("method",method);
        param.add("key",DELIVERYKEY);
        param.add("sign",sign);
        param.add("t",t);
        param.add("param",paramStr);
        HttpEntity httpEntity = new HttpEntity<>(param,headers);
        RestTemplate restTemplate = new RestTemplate();
        long startedAt = System.nanoTime();
        log.info("快递100调用开始: method={}, url={}", method, url);
        try {
            var response = DeliveryPkgTrace.stage("快递100HTTP调用:" + method,
                    () -> restTemplate.postForEntity(url, httpEntity, String.class));
            log.info("快递100调用完成: method={}, url={}, traceId={}, httpStatus={}, elapsedMs={}",
                    method, url, DeliveryPkgTrace.currentTraceId(), response.getStatusCode().value(),
                    (System.nanoTime() - startedAt) / 1_000_000.0);
            return response.getBody();
        } catch (RuntimeException ex) {
            Integer httpStatus = ex instanceof RestClientResponseException responseException
                    ? responseException.getStatusCode().value() : null;
            log.warn("快递100调用失败: method={}, url={}, traceId={}, httpStatus={}, elapsedMs={}, exceptionType={}",
                    method, url, DeliveryPkgTrace.currentTraceId(), httpStatus,
                    (System.nanoTime() - startedAt) / 1_000_000.0,
                    ex.getClass().getSimpleName());
            throw ex;
        }
    }

    private String getSign(String paramStr,long t){
        String timeStr = String.valueOf(t);
        String signStr = paramStr+timeStr+DELIVERYKEY+DELIVERYSECRET;
        String sign = MD5Util.stringToMD5(signStr);
        return sign;
    }

    private String getMapSign(String paramStr){
        String key = DELIVERYKEY;
        String customer = DELIVERYCUSTOMER;
        String signStr = paramStr+key+customer;
        String sign = MD5Util.stringToMD5(signStr);
        return sign;
    }

    public static DeliveryRecord createDeliveryRecord(DeliveryPkgRequest request) {
        DeliveryRecord record = new DeliveryRecord();
        record.setOrderId(request.getOrderId());
        record.setCarrierId(request.getCarrierId());
        record.setCarrierName(request.getCarrierName());
        record.setDeliveryManId(request.getDeliveryManId());
        record.setDeliverySiidId(request.getDeliverySiidId());
        record.setUserId(request.getUserId());
        record.setManufacturerMetaId(request.getManufacturerMetaId());
        record.setRemark(request.getRemark());
        List<ProductionPiece> productionPieces = request.getProductionPieces();
        ArrayList<DeliveryRecord.ProductionPieceDTO> productionPieceDTOs = new ArrayList<DeliveryRecord.ProductionPieceDTO>();
        if (productionPieces == null) {
            productionPieces = new ArrayList<>();
        }
        for (ProductionPiece productionPiece : productionPieces) {
            DeliveryRecord.ProductionPieceDTO productionPieceDTO = new DeliveryRecord.ProductionPieceDTO();
            productionPieceDTO.setProductionPieceId(productionPiece.getId());
            productionPieceDTO.setQuantity(productionPiece.getQuantity());
            productionPieceDTOs.add(productionPieceDTO);
        }
        record.setPieces(productionPieceDTOs);
        return record;
    }

}
