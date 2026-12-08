package com.mes.interfaces.api.platform.manufacturerSide.printingPlate;

import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.vo.ConfirmPrintResult;
import com.mes.application.command.typesetting.vo.LayoutConfirmResult;
import com.mes.application.dto.req.typesetting.ConfirmLayoutRequest;
import com.mes.application.dto.req.typesetting.ConfirmPrintRequest;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/manufacturerSide/printingPlate")
@RequiredArgsConstructor
public class PrintingPlateController {
    private final AppTypesettingService appTypesettingService;
    private final TypesettingResultService typesettingResultService;

    @PostMapping("/confirmLayout")
    public ApiResponse<LayoutConfirmResult> confirmLayout(@Valid @RequestBody ConfirmLayoutRequest request) {
        LayoutConfirmResult result = appTypesettingService.confirmResultLayout(request.getId(), request.getLayoutMode());
        return result.isSuccess() ? ApiResponse.success(result)
                : ApiResponse.fail(ApiResponse.RepStatusCode.badParams, result.getMessage());
    }

    @PostMapping("/confirmPrint")
    public ApiResponse<ConfirmPrintResult> confirmPrint(@Valid @RequestBody ConfirmPrintRequest request) {
        return ApiResponse.success(appTypesettingService.confirmResultPrint(request));
    }

    @GetMapping("/listByTypesettingId")
    public ApiResponse<List<PrintingPlate>> listByTypesettingId(@RequestParam String manufacturerMetaId,
                                                                @RequestParam String typesettingId) {
        return ApiResponse.success(typesettingResultService.findPlates(manufacturerMetaId, typesettingId));
    }
}
