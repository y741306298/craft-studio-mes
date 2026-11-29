package com.mes.interfaces.api.platform.manufacturerSide.typesetting;

import com.mes.domain.shared.utils.JsonLogUtil;
import com.alibaba.fastjson.JSON;
import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.enums.TypesettingSourceType;
import com.mes.application.command.typesetting.vo.*;
import com.mes.application.dto.TypesettingQuery;
import com.mes.application.dto.req.typesetting.*;
import com.mes.application.command.api.resp.NestingResponse;
import com.mes.application.command.api.resp.FormeGenerationResponse;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.vo.ProcessingFlowCondition;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.piliofpala.craftstudio.shared.domain.base.exception.BusinessNotAllowException;
import com.piliofpala.craftstudio.shared.domain.base.repository.PagedResult;
import com.mes.application.command.typesetting.vo.TypesettingPiecesQueryResult;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.async.DeferredResult;
import tools.jackson.databind.JsonNode;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping("/api/manufacturerSide/typesetting")
@RequiredArgsConstructor
public class TypesettingController {

    @Autowired
    private AppTypesettingService appTypesettingService;

    @Autowired
    private OrderInfoService orderInfoService;

    Logger logger = Logger.getLogger(TypesettingController.class.getName());

    private static final java.util.Set<String> PREPROCESS_NODE_NAMES = new java.util.HashSet<>(Arrays.asList("预处理", "待排版", "排版中", "打印中", "待打包", "已打包"));
    private static final long TEST_LAYOUT_CALLBACK_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(2);
    private final Map<String, DeferredResult<ResponseEntity<ApiResponse<JsonNode>>>> pendingTestLayouts = new ConcurrentHashMap<>();

    /**
     * 统一查询排版和生产工件列表
     *
     * @param request 查询请求参数
     * @return 分页查询结果
     */
    @PostMapping("/list")
    public ApiResponse<TypesettingAndProductionPiecesResponse> listTypesettingAndProductionPieces(@RequestBody TypesettingQuery request) {
        TypesettingPiecesQueryResult result = timeListOperation("findTypesettingAndProductionPieces",
                () -> appTypesettingService.findTypesettingAndProductionPieces(request));
        List<TypesettingProductionPieceVO> items = new ArrayList<>((List<TypesettingProductionPieceVO>) result.getPagedResult().items());
        sanitizeProcedureFlow(items);
        TypesettingAndProductionPiecesResponse response = new TypesettingAndProductionPiecesResponse(
                items, result.getPagedResult().total(), result.getPagedResult().current(),
                null, null, buildSourceTypeList(), null);
        fillOrgInfo(response, request);
        ApiResponse<TypesettingAndProductionPiecesResponse> apiResponse = ApiResponse.success(response);
        log.info("listTypesettingAndProductionPieces response items: {}", JsonLogUtil.toJSONString(
                items.stream().map(TypesettingPieceLogItem::from).toList()));
        return apiResponse;
    }

    /**
     * 查询符合条件的全部待排版数据，并生成材料、工艺筛选项。
     */
    @PostMapping("/filters")
    public ApiResponse<TypesettingFilterOptionsResponse> listTypesettingFilterOptions(@RequestBody TypesettingQuery request) {
        List<TypesettingProductionPieceVO> allItems = timeListOperation("findAllTypesettingAndProductionPiecesForFilters",
                () -> appTypesettingService.findAllTypesettingAndProductionPieces(request));
        sanitizeProcedureFlow(allItems);
        return ApiResponse.success(new TypesettingFilterOptionsResponse(
                buildProcessingFlowList(allItems),
                buildMaterialList(allItems)
        ));
    }

    private <T> T timeListOperation(String operationName, Supplier<T> operation) {
        long start = System.nanoTime();
        try {
            return operation.get();
        } finally {
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            log.info("listTypesettingAndProductionPieces operation completed: operation={}, elapsedMs={}",
                    operationName, elapsedMs);
        }
    }

    /**
     * 按 typesettingId / orderId / orderItemId 之一全量查询排版对象或生产工件。
     */
    @PostMapping("/listById")
    public ApiResponse<TypesettingAndProductionPiecesResponse> listTypesettingAndProductionPiecesById(@RequestBody TypesettingQuery request) {
        List<TypesettingProductionPieceVO> items = appTypesettingService.findTypesettingAndProductionPiecesById(request);
        sanitizeProcedureFlow(items);
        TypesettingAndProductionPiecesResponse response = new TypesettingAndProductionPiecesResponse(
                items,
                (long) items.size(),
                1L,
                buildProcessingFlowList(items),
                buildMaterialList(items),
                buildSourceTypeList(),
                null
        );
        fillOrgInfo(response, request);
        return ApiResponse.success(response);
    }

    @GetMapping("/list/condition")
    public ApiResponse<TypesettingAndProductionPiecesResponse> listByCondition(
            @RequestParam String manufacturerMetaId,
            @RequestParam(required = false) String materialName,
            @RequestParam(required = false) String processingName,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") Date startTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") Date endTime,
            @RequestParam(required = false) String sourceType,
            @RequestParam(required = false) String routeId,
            @RequestParam(required = false, defaultValue = "1") Integer current,
            @RequestParam(required = false, defaultValue = "50") Integer size) {
        TypesettingQuery query = new TypesettingQuery();
        query.setManufacturerMetaId(manufacturerMetaId);
        query.setMaterialName(materialName);
        if (StringUtils.isNotBlank(processingName)) {
            ProcessingFlowCondition condition = new ProcessingFlowCondition();
            condition.setProcessName(processingName);
            query.setProcessingName(List.of(condition));
        }
        query.setStartTime(startTime);
        query.setEndTime(endTime);
        query.setSourceType(sourceType);
        query.setRouteId(routeId);
        query.setCurrent(current);
        query.setSize(size);
        TypesettingPiecesQueryResult result = appTypesettingService.findTypesettingAndProductionPieces(query);
        List<TypesettingProductionPieceVO> items = new ArrayList<>((List<TypesettingProductionPieceVO>) result.getPagedResult().items());
        sanitizeProcedureFlow(items);
        TypesettingAndProductionPiecesResponse response = new TypesettingAndProductionPiecesResponse(
                items, result.getPagedResult().total(), result.getPagedResult().current(),
                null, null, buildSourceTypeList(), null);
        fillOrgInfo(response, query);
        return ApiResponse.success(response);
    }



    /**
     * 分页查询排版处理中、排版中、待确认及处理失败的排版信息。
     *
     * @param manufacturerMetaId 厂商元数据ID
     * @param typesettingId 排版编号（支持模糊匹配）
     * @param materialId 材料 ID
     * @param current 当前页码（默认1）
     * @param size 每页大小（默认20，最大100）
     * @return 分页查询结果
     */
    @GetMapping("/confirming/list")
    public ApiResponse<PagedResult<TypesettingInfo>> listConfirmingTypesetting(
            @RequestParam String manufacturerMetaId,
            @RequestParam(required = false) String typesettingId,
            @RequestParam(required = false) String materialId,
            @RequestParam(required = false, defaultValue = "1") int current,
            @RequestParam(required = false, defaultValue = "20") int size,
            HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());

        PagedResult<TypesettingInfo> result = 
                appTypesettingService.findConfirmingTypesetting(manufacturerMetaId, typesettingId, materialId, current, size);
        
        return ApiResponse.success(result);
    }

    /**
     * 查询状态为待排版（pending）的印版所使用的全部材料。
     */
    @GetMapping("/pending/material/list")
    public ApiResponse<List<TypesettingMaterialVO>> listPendingTypesettingMaterials(
            @RequestParam String manufacturerMetaId) {
        return ApiResponse.success(appTypesettingService.findPendingTypesettingMaterials(manufacturerMetaId));
    }

    /**
     * 根据排版 ID 全量查询待确认排版信息，包含对应的 -Mirror 数据。
     */
    @GetMapping("/confirming/listByTypesettingId")
    public ApiResponse<List<TypesettingInfo>> listConfirmingTypesettingByTypesettingId(
            @RequestParam String manufacturerMetaId,
            @RequestParam String typesettingId) {
        return ApiResponse.success(appTypesettingService.findConfirmingTypesettingByTypesettingId(manufacturerMetaId, typesettingId));
    }

    /**
     * 开始排版：校验材料和工艺，并更新生产工件状态
     *
     * @param request 确认排版请求，包含生产工件 ID 列表和排版 API 地址
     * @return 排版结果
     */
    @PostMapping("/toLayout")
    public ApiResponse<LayoutConfirmResult> toLayout(@Valid @RequestBody ToLayoutRequest request) {
        logger.info("========== toLayout 入参开始 ==========");
        logger.info("response: " + JsonLogUtil.toJSONString(request));
        logger.info("========== toLayout 入参结束 ==========");
        LayoutConfirmResult result = appTypesettingService.toLayout(request.toLayoutConfirmRequest());
        if (!result.isSuccess()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, result.getMessage());
        }
        ApiResponse<LayoutConfirmResult> response = ApiResponse.success(result);
        logger.info("========== toLayout 出参开始 ==========");
        logger.info("response: " + JsonLogUtil.toJSONString(response));
        logger.info("========== toLayout 出参结束 ==========");
        return response;
    }

    /** 按订单提交规范异形排版测试并等待算法回调。 */
    @PostMapping("/test/normalizedShapedLayout")
    public DeferredResult<ResponseEntity<ApiResponse<JsonNode>>> testNormalizedShapedLayout(
            @RequestParam("orderId") String orderId,
            @RequestAttribute(name = ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, required = false)
            String authenticatedManufacturerMetaId) {
        String requestId = "LAYOUT-TEST-" + UUID.randomUUID();
        DeferredResult<ResponseEntity<ApiResponse<JsonNode>>> result = new DeferredResult<>(
                TEST_LAYOUT_CALLBACK_TIMEOUT_MS, ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT)
                        .body(ApiResponse.fail(HttpStatus.GATEWAY_TIMEOUT.value(), "等待排版算法回调超时")));
        pendingTestLayouts.put(requestId, result);
        result.onCompletion(() -> pendingTestLayouts.remove(requestId, result));
        try {
            appTypesettingService.testNormalizedShapedLayout(orderId, requestId, authenticatedManufacturerMetaId);
        } catch (RuntimeException | Error ex) {
            pendingTestLayouts.remove(requestId, result);
            throw ex;
        }
        return result;
    }

    /** Restricts list response logging to identifiers and state needed for diagnostics. */
    private record TypesettingPieceLogItem(String id, String orderItemId, String groupId,
                                           String sourceId, String sourceType, String status) {
        private static TypesettingPieceLogItem from(TypesettingProductionPieceVO item) {
            return new TypesettingPieceLogItem(item.getId(), item.getOrderItemId(), item.getGroupId(),
                    item.getSourceId(), item.getSourceType(), item.getStatus());
        }
    }

    /**
     * 确认排版。
     *
     * <p>入参直接使用 TypesettingInfo（至少包含 id，layoutMode 可选覆盖）。
     * 服务层会按 id 读取最新排版记录并构建 Forme 生成请求。
     */
    @PostMapping("/confirmLayout")
        public ApiResponse<LayoutConfirmResult> confirmLayout(@RequestBody TypesettingInfo request) {
        LayoutConfirmResult result = appTypesettingService.confirmLayout(request);
        if (!result.isSuccess()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, result.getMessage());
        }
        return ApiResponse.success(result);
    }


    @PostMapping("/confirmLayout/batch")
    public ApiResponse<LayoutConfirmResult> batchConfirmLayout(@RequestBody BatchConfirmLayoutRequest request) {
        LayoutConfirmResult result = appTypesettingService.batchConfirmLayout(request);
        if (!result.isSuccess()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, result.getMessage());
        }
        return ApiResponse.success(result);
    }

    /**
     * 扫描指定创建时间范围内待回调的印版，并按原确认操作重新提交印版生成请求。
     */
    @PostMapping("/forme/retryConfirmed")
    public ApiResponse<RetryFormeGenerationResult> retryConfirmedFormeGeneration(
            @Valid @RequestBody RetryConfirmedFormeRequest request) {
        return ApiResponse.success(appTypesettingService.retryAllConfirmedFormeGeneration(request));
    }

    /**
     * 确认打印：将排版数据根据状态机改为待打印状态
     *
     * @param request 确认打印请求，包含排版ID、设备编号
     * @return 操作结果
     */
    @PostMapping("/confirmPrint")
    public ApiResponse<ConfirmPrintResult> confirmPrint(@Valid @RequestBody ConfirmPrintRequest request) {
        logger.info("========== confirmPrint 入参开始 ==========");
        logger.info("response: " + JsonLogUtil.toJSONString(request));
        logger.info("========== confirmPrint 入参结束 ==========");
        if (request.getId() == null || request.getId().isBlank()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "排版ID不能为空");
        }
        if (request.getDeviceCode() == null || request.getDeviceCode().isBlank()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "设备编号不能为空");
        }
        ConfirmPrintResult result = appTypesettingService.confirmPrint(request);
        if (!result.isSuccess()) throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, result.getMessage());
        return ApiResponse.success(result);
    }


    @PostMapping("/confirmPrint/batch")
    public ApiResponse<ConfirmPrintResult> batchConfirmPrint(@Valid @RequestBody BatchConfirmPrintRequest request) {
        ConfirmPrintResult result = appTypesettingService.batchConfirmPrint(request);
        if (!result.isSuccess()) throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, result.getMessage());
        return ApiResponse.success(result);
    }

    /**
     * 开始打印：将排版数据根据状态机改为打印中状态
     *
     * @param request 开始打印请求，包含生产工件 ID 列表
     * @return 操作结果
     */
    @PostMapping("/startPrint")
    public ApiResponse<ConfirmPrintResult> startPrint(@Valid @RequestBody ConfirmPrintRequest request) {
        
        if (request.getProductionPieceIds() == null || request.getProductionPieceIds().isEmpty()) {
            ApiResponse<ConfirmPrintResult> failResponse = new ApiResponse<>();
            failResponse.setCode(ApiResponse.RepStatusCode.badParams);
            failResponse.setMessage("生产工件 ID 列表不能为空");
            return failResponse;
        }
        
        ConfirmPrintResult result = appTypesettingService.startPrint(request.getProductionPieceIds());
        
        return ApiResponse.success(result);
    }

    /**
     * 释放排版：删除排版文件，将参与的零件状态改回待排版状态
     *
     * @param request 释放排版请求，包含排版 ID 列表
     * @return 操作结果
     */
    @PostMapping("/releaseLayout")
    public ApiResponse<ReleaseLayoutResult> releaseLayout(@Valid @RequestBody ReleaseLayoutRequest request) {
        
        if (request.getIdList() == null || request.getIdList().isEmpty()) {
            ApiResponse<ReleaseLayoutResult> failResponse = new ApiResponse<>();
            failResponse.setCode(ApiResponse.RepStatusCode.badParams);
            failResponse.setMessage("排版 ID 列表不能为空");
            return failResponse;
        }
        
        ReleaseLayoutResult result = appTypesettingService.releaseLayout(request.getIdList());
        if (result != null && !result.isSuccess()) {
            return ApiResponse.fail(ApiResponse.RepStatusCode.badParams, result.getMessage());
        }
        
        return ApiResponse.success(result);
    }

    /**
     * 完全释放排版：递归删除当前排版及其引用的所有子印版，并将叶子零件的待打印、打印中数量全部退回待排版。
     */
    @PostMapping("/completeReleaseLayout")
    public ApiResponse<ReleaseLayoutResult> completeReleaseLayout(@Valid @RequestBody ReleaseLayoutRequest request) {
        if (request.getIdList() == null || request.getIdList().isEmpty()) {
            return ApiResponse.fail(ApiResponse.RepStatusCode.badParams, "排版 ID 列表不能为空");
        }

        ReleaseLayoutResult result = appTypesettingService.completeReleaseLayout(request.getIdList());
        if (result != null && !result.isSuccess()) {
            return ApiResponse.fail(ApiResponse.RepStatusCode.badParams, result.getMessage());
        }
        return ApiResponse.success(result);
    }

    /**
     * 生成二维码（Base64）
     */
    @PostMapping("/generateQrCode")
    public ApiResponse<GenerateQrCodeResult> generateQrCode(@RequestBody GenerateQrCodeRequest request) {
        return ApiResponse.success(appTypesettingService.generateQrCode(request));
    }

    /**
     * 生成临时码（循环数字）
     */
    @PostMapping("/generateTempCode")
    public ApiResponse<GenerateTempCodeResult> generateTempCode(@RequestBody GenerateTempCodeRequest request) {
        return ApiResponse.success(appTypesettingService.generateTempCode(request));
    }

    /**
     * 查询所有排版方式枚举
     */
    @GetMapping("/layoutModes")
    public ApiResponse<List<TypesettingLayoutModeVO>> listLayoutModes() {
        return ApiResponse.success(appTypesettingService.listLayoutModes());
    }

    /**
     * 查询排版规格
     */
    @PostMapping("/layoutSpecs")
    public ApiResponse<List<TypesettingLayoutSpecVO>> listLayoutSpecs(
            @Valid @RequestBody LayoutConfirmRequest request,
            @RequestAttribute(name = ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, required = false)
            String authenticatedManufacturerMetaId) {
        if (authenticatedManufacturerMetaId != null && StringUtils.isNotBlank(request.getManufacturerMetaId())
                && !authenticatedManufacturerMetaId.equals(request.getManufacturerMetaId().trim())) {
            throw new IllegalArgumentException("只能查询本工厂的排版规格");
        }
        return ApiResponse.success(appTypesettingService.listLayoutSpecs(request));
    }

    /**
     * 异形排版算法异步回调
     */
    @PostMapping("/callback/generate_nested_files")
    public ApiResponse<String> handleGenerateNestedFilesCallback(@RequestBody NestingResponse response) {
        logger.info("========== handleGenerateNestedFilesCallback 入参开始 ==========");
        logger.info("response: " + JsonLogUtil.toJSONString(response));
        logger.info("========== handleGenerateNestedFilesCallback 入参结束 ==========");
        appTypesettingService.handleNestingCallback(response);
        return ApiResponse.success("回调处理成功");
    }

    @PostMapping("/callback/generate_nested_files/test")
    public ApiResponse<JsonNode> handleTestNestedFilesCallback(@RequestBody JsonNode response) {
        String requestId = response.path("id").asString("");
        if (StringUtils.isBlank(requestId)) {
            throw new IllegalArgumentException("回调 ID 不能为空");
        }
        log.info("规范异形排版测试回调：{}", response);
        ApiResponse<JsonNode> body = ApiResponse.success(response);
        DeferredResult<ResponseEntity<ApiResponse<JsonNode>>> pending = pendingTestLayouts.remove(requestId);
        if (pending != null) {
            pending.setResult(ResponseEntity.ok(body));
        }
        return body;
    }

    /**
     * 网格排版算法异步回调
     */
    @PostMapping("/callback/generate_grid_nested_files")
    public ApiResponse<String> handleGenerateGridNestedFilesCallback(@RequestBody NestingResponse response) {
        logger.info("========== handleGenerateGridNestedFilesCallback 入参开始 ==========");
        logger.info("response: " + JsonLogUtil.toJSONString(response));
        logger.info("========== handleGenerateGridNestedFilesCallback 入参结束 ==========");
        appTypesettingService.handleNestingCallback(response);
        return ApiResponse.success("回调处理成功");
    }

    /**
     * 版式生成算法异步回调
     */
    @PostMapping("/callback/generate_forme")
    public ApiResponse<String> handleGenerateFormeCallback(@RequestBody FormeGenerationResponse response) {
        logger.info("========== handleGenerateFormeCallback 入参开始 ==========");
        logger.info("response: " + JsonLogUtil.toJSONString(response));
        logger.info("========== handleGenerateFormeCallback 入参结束 ==========");
        appTypesettingService.handleGenerateFormeCallback(response);
        return ApiResponse.success("回调处理成功");
    }



    private void fillOrgInfo(TypesettingAndProductionPiecesResponse response, TypesettingQuery request) {
        if (response == null || request == null || StringUtils.isBlank(request.getOrderId())) {
            return;
        }
        OrderInfo orderInfo = orderInfoService.findByOrderId(request.getOrderId());
        if (orderInfo != null) {
            response.setOrgInfo(orderInfo.getOrgInfo());
        }
    }

    private List<TypesettingAndProductionPiecesResponse.ProcessingFlowOption> buildProcessingFlowList(List<TypesettingProductionPieceVO> items) {
        return items.stream()
                .filter(Objects::nonNull)
                .map(TypesettingProductionPieceVO::getProcedureFlow)
                .filter(Objects::nonNull)
                .map(ProcedureFlow::getNodes)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .filter(Objects::nonNull)
                .map(node -> new TypesettingAndProductionPiecesResponse.ProcessingFlowOption(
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
            String getterName = "get" + Character.toUpperCase(fieldName.charAt(0)) + fieldName.substring(1);
            return target.getClass().getMethod(getterName).invoke(target);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private List<String> buildMaterialList(List<TypesettingProductionPieceVO> items) {
        return items.stream()
                .filter(Objects::nonNull)
                .map(TypesettingProductionPieceVO::getMaterialConfig)
                .filter(Objects::nonNull)
                .map(materialConfig -> materialConfig.getMaterialSnapshot())
                .filter(Objects::nonNull)
                .map(materialSnapshot -> materialSnapshot.getName())
                .filter(Objects::nonNull)
                .filter(name -> !name.isBlank())
                .collect(Collectors.toCollection(LinkedHashSet::new))
                .stream()
                .collect(Collectors.toList());
    }

    private List<TypesettingAndProductionPiecesResponse.SourceTypeOption> buildSourceTypeList() {
        return Arrays.stream(TypesettingSourceType.values())
                .map(type -> new TypesettingAndProductionPiecesResponse.SourceTypeOption(type.getCode(), type.getDescription()))
                .collect(Collectors.toList());
    }



    private void sanitizeProcedureFlow(List<TypesettingProductionPieceVO> items) {
        if (items == null) {
            return;
        }
        for (TypesettingProductionPieceVO item : items) {
            ProcedureFlow flow = item.getProcedureFlow();
            if (flow == null || flow.getNodes() == null) {
                continue;
            }
            List<ProcedureFlowNode> filteredNodes = flow.getNodes().stream()
                    .filter(Objects::nonNull)
                    .filter(node -> !PREPROCESS_NODE_NAMES.contains(node.getNodeName()))
                    .collect(Collectors.toList());
            flow.setNodes(filteredNodes);
            flow.setTotalNodes(filteredNodes.size());
            item.setProcedureFlow(flow);
        }
    }

}
