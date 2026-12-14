package com.mes.interfaces.api.platform.manufacturerSide.printingPlate;

import com.mes.application.command.printingPlate.AppPrintingPlateService;
import com.mes.application.command.printingPlate.vo.PrintingPlateListItemVO;
import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.vo.ConfirmPrintResult;
import com.mes.application.command.typesetting.vo.LayoutConfirmResult;
import com.mes.application.dto.req.printingPlate.PrintingPlateGroupRequest;
import com.mes.application.dto.req.printingPlate.PrintingPlateListRequest;
import com.mes.application.dto.req.typesetting.ConfirmLayoutRequest;
import com.mes.application.dto.req.typesetting.ConfirmPrintRequest;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.vo.PrintingPlateGroup;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.piliofpala.craftstudio.shared.domain.base.repository.PagedResult;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

import static com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE;

@RestController
@RequestMapping("/api/manufacturerSide/printingPlate")
@RequiredArgsConstructor
public class PrintingPlateController {
    private final AppTypesettingService appTypesettingService;
    private final TypesettingResultService typesettingResultService;
    private final AppPrintingPlateService printingPlateService;

    public record StatusOption(String code, String description) {}

    @GetMapping("/status")
    public ApiResponse<List<StatusOption>> status() {
        return ApiResponse.success(Arrays.stream(PrintingPlateStatus.values())
                .map(status -> new StatusOption(status.getCode(), status.getDescription())).toList());
    }

    @PostMapping("/list")
    public ApiResponse<PagedResult<PrintingPlateListItemVO>> list(
            @RequestBody PrintingPlateListRequest request,
            @RequestAttribute(name = MANUFACTURER_META_ID_ATTRIBUTE, required = false) String manufacturerId) {
        return ApiResponse.success(printingPlateService.list(request, manufacturerId));
    }

    @PostMapping("/group")
    public ApiResponse<PrintingPlateGroup> group(
            @RequestBody PrintingPlateGroupRequest request,
            @RequestAttribute(name = MANUFACTURER_META_ID_ATTRIBUTE, required = false) String manufacturerId) {
        return ApiResponse.success(printingPlateService.group(request, manufacturerId));
    }

    @PostMapping("/startById")
    public ApiResponse<Boolean> startById(
            @RequestParam(required = false) String id, @RequestParam(required = false) String manufacturerMetaId,
            @RequestAttribute(name = MANUFACTURER_META_ID_ATTRIBUTE, required = false) String manufacturerId) {
        printingPlateService.startById(manufacturerMetaId, id, manufacturerId);
        return ApiResponse.success(true);
    }

    @PostMapping("/completeById")
    public ApiResponse<Boolean> completeById(
            @RequestParam(required = false) String id, @RequestParam(required = false) String manufacturerMetaId,
            @RequestAttribute(name = MANUFACTURER_META_ID_ATTRIBUTE, required = false) String manufacturerId) {
        printingPlateService.completeById(manufacturerMetaId, id, manufacturerId);
        return ApiResponse.success(true);
    }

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
