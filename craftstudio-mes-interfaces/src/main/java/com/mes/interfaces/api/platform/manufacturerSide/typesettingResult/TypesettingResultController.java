package com.mes.interfaces.api.platform.manufacturerSide.typesettingResult;

import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.AppTypesettingService.AutoLayoutResult;
import com.mes.application.command.typesetting.vo.LayoutConfirmResult;
import com.mes.application.dto.req.typesetting.ToLayoutRequest;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor;
import com.mes.interfaces.api.platform.manufacturerSide.typesetting.LayoutSubmissionResponses;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.async.DeferredResult;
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
    private final LayoutSubmissionResponses layoutResponses;

    @PostMapping(value = "/toLayout", params = "!orderId")
    public DeferredResult<ResponseEntity<ApiResponse<LayoutConfirmResult>>> toLayout(
            @Valid @RequestBody ToLayoutRequest request) {
        LayoutConfirmResult result = appTypesettingService.toLayoutResult(request.toLayoutConfirmRequest());
        return layoutResponses.layout(request.getManufacturerMetaId(), result);
    }

    @PostMapping(value = "/toLayout", params = "orderId")
    public DeferredResult<ResponseEntity<ApiResponse<AutoLayoutResult>>> toLayoutByOrder(
            @RequestParam("orderId") String orderId,
            @RequestAttribute(name = ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, required = false)
            String authenticatedManufacturerMetaId) {
        AutoLayoutResult result = appTypesettingService.autoNormalizedLayout(orderId, authenticatedManufacturerMetaId);
        return layoutResponses.order(result);
    }

    @GetMapping("/listByTypesettingId")
    public ApiResponse<List<TypesettingResult>> listByTypesettingId(@RequestParam String manufacturerMetaId,
                                                                    @RequestParam String typesettingId) {
        return ApiResponse.success(typesettingResultService.findResults(manufacturerMetaId, typesettingId));
    }
}
