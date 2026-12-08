package com.mes.interfaces.api.test;

import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.AppTypesettingService.AutoLayoutResult;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor;
import com.mes.interfaces.api.platform.manufacturerSide.typesettingResult.TypesettingResultController;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.DeferredResult;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@RestController
@RequiredArgsConstructor
public class TestController {
    private static final long TEST_LAYOUT_CALLBACK_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(2);

    private final AppTypesettingService appTypesettingService;
    private final TypesettingResultController typesettingResultController;
    private final ObjectProvider<CompbusGangingService> compbusGangingService;
    private final Map<String, DeferredResult<ResponseEntity<ApiResponse<JsonNode>>>> pendingTestLayouts =
            new ConcurrentHashMap<>();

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

    @PostMapping({"/api/manufacturerSide/test/normalizedShapedLayout",
            "/api/manufacturerSide/typesetting/test/normalizedShapedLayout"})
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

    @PostMapping({"/api/manufacturerSide/test/callback/generate_nested_files",
            "/api/manufacturerSide/typesetting/callback/generate_nested_files/test"})
    public ApiResponse<JsonNode> handleTestNestedFilesCallback(@RequestBody JsonNode response) {
        String requestId = response.path("id").asString("");
        if (StringUtils.isBlank(requestId)) {
            throw new IllegalArgumentException("回调 ID 不能为空");
        }
        ApiResponse<JsonNode> body = ApiResponse.success(response);
        DeferredResult<ResponseEntity<ApiResponse<JsonNode>>> pending = pendingTestLayouts.remove(requestId);
        if (pending != null) {
            pending.setResult(ResponseEntity.ok(body));
        }
        return body;
    }

    @PostMapping("/api/manufacturerSide/test/autoLayout")
    public ApiResponse<AutoLayoutResult> autoLayout(
            @RequestParam("orderId") String orderId,
            @RequestAttribute(name = ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, required = false)
            String authenticatedManufacturerMetaId) {
        return typesettingResultController.toLayoutByOrder(orderId, authenticatedManufacturerMetaId);
    }
}
