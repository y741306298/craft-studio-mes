package com.mes.interfaces.api.platform.manufacturerSide.manufacturer;

import com.mes.application.command.printingPlate.AppPrintingPlateService;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskType.PLT;
import static com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskType.PRINT;
import static com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE;

@RestController
@RequestMapping("/api/manufacturerSide/deviceCfg/factory/task/group")
@RequiredArgsConstructor
public class GroupDownloadTaskController {
    private final AppPrintingPlateService plates;

    public record GroupRequest(String groupId) {}

    @PostMapping("/print/claim")
    public ApiResponse<List<ManufacturerFactoryDownloadTaskResp>> claimPrint(
            @RequestBody GroupRequest request,
            @RequestAttribute(name = MANUFACTURER_META_ID_ATTRIBUTE, required = false) String factory) {
        return response(plates.claimGroupTasks(request.groupId(), factory, PRINT));
    }

    @PostMapping("/plt/claim")
    public ApiResponse<List<ManufacturerFactoryDownloadTaskResp>> claimPlt(
            @RequestBody GroupRequest request,
            @RequestAttribute(name = MANUFACTURER_META_ID_ATTRIBUTE, required = false) String factory) {
        return response(plates.claimGroupTasks(request.groupId(), factory, PLT));
    }

    @GetMapping("/print/download")
    public ApiResponse<List<ManufacturerFactoryDownloadTaskResp>> downloadPrint(
            @RequestParam(name = "groupId", required = false) String groupId,
            @RequestAttribute(name = MANUFACTURER_META_ID_ATTRIBUTE, required = false) String factory) {
        return response(plates.downloadGroupTasks(groupId, factory, PRINT));
    }

    @GetMapping("/plt/download")
    public ApiResponse<List<ManufacturerFactoryDownloadTaskResp>> downloadPlt(
            @RequestParam(name = "groupId", required = false) String groupId,
            @RequestAttribute(name = MANUFACTURER_META_ID_ATTRIBUTE, required = false) String factory) {
        return response(plates.downloadGroupTasks(groupId, factory, PLT));
    }

    private ApiResponse<List<ManufacturerFactoryDownloadTaskResp>> response(List<TypesettingDownloadTaskData> tasks) {
        return ApiResponse.success(tasks.stream().map(task -> {
            var item = new ManufacturerFactoryDownloadTaskResp();
            item.setId(task.getId());
            item.setImamges(task.getImamges());
            item.setJsons(task.getJsons());
            item.setPlts(task.getPlts());
            return item;
        }).toList());
    }
}
