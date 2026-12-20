package com.mes.interfaces.api.platform.manufacturerSide.typesettingResult;

import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.AppTypesettingService.AutoLayoutResult;
import com.mes.application.command.typesetting.vo.LayoutConfirmResult;
import com.mes.application.dto.req.typesetting.ToLayoutRequest;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/manufacturerSide/typesettingResult")
@RequiredArgsConstructor
public class TypesettingResultController {
    private final AppTypesettingService appTypesettingService;
    private final TypesettingResultService typesettingResultService;

    @PostMapping(value = "/toLayout", params = "!orderId")
    public ApiResponse<LayoutConfirmResult> toLayout(@Valid @RequestBody ToLayoutRequest request) {
        LayoutConfirmResult result = appTypesettingService.toLayoutResult(request.toLayoutConfirmRequest());
        if (Boolean.TRUE.equals(result.getAccepted()) && !result.isSuccess()) {
            return ApiResponse.accepted(result, result.getMessage());
        }
        return result.isSuccess() ? ApiResponse.success(result)
                : ApiResponse.fail(ApiResponse.RepStatusCode.badParams, result.getMessage());
    }

    @PostMapping(value = "/toLayout", params = "orderId")
    public ApiResponse<AutoLayoutResult> toLayoutByOrder(
            @RequestParam("orderId") String orderId,
            @RequestAttribute(name = ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, required = false)
            String authenticatedManufacturerMetaId) {
        AutoLayoutResult result = appTypesettingService.autoNormalizedLayout(orderId, authenticatedManufacturerMetaId);
        if (Boolean.TRUE.equals(result.accepted()) && Boolean.FALSE.equals(result.success())) {
            return ApiResponse.accepted(result, "已受理，等待排版算法提交结果");
        }
        return ApiResponse.success(result);
    }

    @GetMapping("/listByTypesettingId")
    public ApiResponse<List<TypesettingResult>> listByTypesettingId(@RequestParam String manufacturerMetaId,
                                                                    @RequestParam String typesettingId) {
        return ApiResponse.success(typesettingResultService.findResults(manufacturerMetaId, typesettingId));
    }
}
