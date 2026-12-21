package com.mes.interfaces.api.test;

import com.mes.application.command.api.resp.FormeGenerationResponse;
import com.mes.application.command.api.resp.NestingResponse;
import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.AppTypesettingService.AutoLayoutResult;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor;
import com.mes.interfaces.api.platform.manufacturerSide.typesettingResult.TypesettingResultController;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.DeferredResult;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** 提供 Python 拼版测试、规范化排版预览和按订单提交正式排版的接口。 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class TestController {
    private static final String PREVIEW_LAYOUT_ID_PREFIX = "LAYOUT-TEST-";
    private static final long TEST_LAYOUT_CALLBACK_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(2);

    private final AppTypesettingService appTypesettingService;
    private final TypesettingResultController typesettingResultController;
    private final ObjectProvider<CompbusGangingService> compbusGangingService;
    private final RemainderBoardGangingService remainderBoardGangingService;
    private final JsonMapper jsonMapper;
    private final Map<String, DeferredResult<ResponseEntity<ApiResponse<JsonNode>>>> pendingTestLayouts =
            new ConcurrentHashMap<>();

    /**
     * 调用 Python compbus 合并两份 SVG，并以 {@code image/svg+xml} 下载 {@code gang_up.svg}。
     *
     * @param request JSON 请求体。{@code firstSvgPath} 和 {@code secondSvgPath} 为 MES 配置的 OSS SVG HTTPS 地址，
     *                {@code direction} 默认为 VERTICAL，也支持 HORIZONTAL。间距固定为 0，兼容旧字段 {@code spacing}。
     * @param response 文件下载响应。compbus 服务未启用时返回 HTTP 404
     */
    @PostMapping(value = {"/api/configSide/test/compbus/gang-up", "/api/configSide/typesetting/compbus/gang-up"},
            consumes = MediaType.APPLICATION_JSON_VALUE)
    public void gangUp(@RequestBody CompbusGangingService.GangingRequest request, HttpServletResponse response)
            throws IOException, InterruptedException {
        CompbusGangingService service = compbusGangingService.getIfAvailable();
        if (service == null) {
            response.sendError(HttpStatus.NOT_FOUND.value());
            return;
        }
        service.gangUp(request, response);
    }

    /** 将待拼版残版纵向拼接，上传 SVG，并为每个拼版组合提交制版任务。 */
    @PostMapping("/api/manufacturerSide/test/gangUpRemainderBoards")
    public ResponseEntity<ApiResponse<RemainderBoardGangingService.UploadResult>> gangUpRemainderBoards(
            @RequestParam("manufacturerMetaId") String manufacturerMetaId,
            @RequestParam("startTime") @DateTimeFormat(pattern = "uuuu-MM-dd HH:mm:ss") LocalDateTime startTime,
            @RequestParam("endTime") @DateTimeFormat(pattern = "uuuu-MM-dd HH:mm:ss") LocalDateTime endTime,
            @RequestAttribute(name = ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, required = false)
            String authenticatedManufacturerMetaId) throws InterruptedException {
        String requested = StringUtils.trimToNull(manufacturerMetaId);
        String authenticated = StringUtils.trimToNull(authenticatedManufacturerMetaId);
        if (requested == null) {
            return ResponseEntity.badRequest()
                    .body(ApiResponse.fail(HttpStatus.BAD_REQUEST.value(), "manufacturerMetaId 不能为空"));
        }
        if (authenticated != null && !authenticated.equals(requested)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.fail(HttpStatus.FORBIDDEN.value(), "只能拼版本工厂的残版"));
        }
        if (startTime.isAfter(endTime)) {
            return ResponseEntity.badRequest()
                    .body(ApiResponse.fail(HttpStatus.BAD_REQUEST.value(), "startTime 不能晚于 endTime"));
        }
        CompbusGangingService compbus = compbusGangingService.getIfAvailable();
        if (compbus == null) {
            return ResponseEntity.notFound().build();
        }
        ZoneOffset beijing = ZoneOffset.ofHours(8);
        var preview = remainderBoardGangingService.prepare(requested,
                Date.from(startTime.toInstant(beijing)), Date.from(endTime.toInstant(beijing)));
        return ResponseEntity.ok(ApiResponse.success(remainderBoardGangingService.uploadPreview(preview, compbus)));
    }

    /**
     * 按订单预览规范化排版。预览只提交算法试算，工件数量和排版记录保持原样。
     *
     * @param orderId 订单 ID，从请求查询参数传入
     * @param authenticatedManufacturerMetaId 登录工厂 ID，由鉴权拦截器注入
     * @return 异步返回算法回调的原始 JSON，最长等待两分钟，超时返回 HTTP 504
     */
    @PostMapping({"/api/manufacturerSide/test/normalizedShapedLayout",
            "/api/manufacturerSide/typesetting/test/normalizedShapedLayout"})
    public DeferredResult<ResponseEntity<ApiResponse<JsonNode>>> testNormalizedShapedLayout(
            @RequestParam("orderId") String orderId,
            @RequestAttribute(name = ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, required = false)
            String authenticatedManufacturerMetaId) {
        String requestId = PREVIEW_LAYOUT_ID_PREFIX + UUID.randomUUID();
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

    /**
     * 接收规范化排版算法回调。预览批次返回原始结果，正式批次提交异步落库。
     *
     * @param response 算法回调 JSON，顶层 {@code id} 为请求 ID 或排版结果批次 ID
     * @return 预览回调的原始 JSON 或正式排版的受理结果
     */
    @PostMapping({AppTypesettingService.NORMALIZED_LAYOUT_CALLBACK_PATH,
            "/api/manufacturerSide/test/callback/generate_nested_files",
            "/api/manufacturerSide/typesetting/callback/generate_nested_files/test",
            "/api/manufacturerSide/test/callback/auto_layout",
            "/api/manufacturerSide/typesetting/callback/generate_nested_files/auto_layout"})
    public ApiResponse<?> handleNormalizedLayoutCallback(@RequestBody JsonNode response) {
        String requestId = response.path("id").asString("");
        log.info("收到规范化排版算法回调，typesettingId={}, status={}, resultCount={}, requestBody={}",
                requestId, response.path("status").asString(""), response.path("results").size(), response);
        if (StringUtils.isBlank(requestId)) {
            throw new IllegalArgumentException("回调 ID 不能为空");
        }
        if (requestId.startsWith(PREVIEW_LAYOUT_ID_PREFIX) && requestId.length() > PREVIEW_LAYOUT_ID_PREFIX.length()) {
            ApiResponse<JsonNode> body = ApiResponse.success(response);
            DeferredResult<ResponseEntity<ApiResponse<JsonNode>>> pending = pendingTestLayouts.remove(requestId);
            if (pending != null) {
                pending.setResult(ResponseEntity.ok(body));
                log.info("规范化排版预览已返回，typesettingId={}", requestId);
            } else {
                log.info("规范化排版预览请求已结束，typesettingId={}", requestId);
            }
            return body;
        }
        if (!AppTypesettingService.isResultLayoutId(requestId)) {
            return ApiResponse.fail(ApiResponse.RepStatusCode.badParams, "规范化排版回调缺少有效的批次 ID");
        }
        NestingResponse nestingResponse = jsonMapper.readerFor(NestingResponse.class)
                .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(response);
        appTypesettingService.handleNormalizedNestingCallback(nestingResponse);
        return ApiResponse.success("回调已受理");
    }

    /** 接收自动排版和残版拼版的规范化制版回调，保存 JSON、双向 PLT 和印版 SVG。 */
    @PostMapping(AppTypesettingService.NORMALIZED_FORME_CALLBACK_PATH)
    public ApiResponse<String> handleNormalizedFormeCallback(@RequestBody FormeGenerationResponse response) {
        log.info("收到规范化制版算法回调，requestBody={}", jsonMapper.writeValueAsString(response));
        appTypesettingService.handleNormalizedFormeCallback(response);
        return ApiResponse.success("回调处理成功");
    }

    /**
     * 复用 {@code /api/manufacturerSide/typesettingResult/toLayout} 的按订单入口，提交该订单待排版工件。
     * 逐版按 SVG 高度判定板型。高度为 2400、1800 或 1600 mm 的标记为满版，其余标记为残版。
     * 只有一个订单项且只含一个生产零件的订单标记 singleBoard。残版进入待拼版，单板满版制版后进入待分组。
     * 其他满版制版后，同订单有待拼版残版则进入等待中，否则进入待分组。
     *
     * @param orderId 订单 ID，从请求查询参数传入
     * @param authenticatedManufacturerMetaId 登录工厂 ID，由鉴权拦截器注入
     * @return 任务受理信息，包含排版批次 ID、工厂 ID 和图形工作流任务 ID
     */
    @PostMapping("/api/manufacturerSide/test/autoLayout")
    public DeferredResult<ResponseEntity<ApiResponse<AutoLayoutResult>>> autoLayout(
            @RequestParam("orderId") String orderId,
            @RequestAttribute(name = ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, required = false)
            String authenticatedManufacturerMetaId) {
        return typesettingResultController.toLayoutByOrder(orderId, authenticatedManufacturerMetaId);
    }
}
