package com.mes.interfaces.api.platform.configSide.layoutSpec;

import com.mes.application.command.manufacturerMeta.AppManufacturerMetaService;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.manufacturer.typesetting.enums.LayoutSpecUseType;
import com.mes.domain.manufacturer.typesetting.service.LayoutSpecService;
import com.mes.domain.manufacturer.typesetting.vo.ManufacturerLayoutSpec;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/configSide/manufacturerLayoutSpec")
@RequiredArgsConstructor
public class ManufacturerLayoutSpecController {
    private final LayoutSpecService layoutSpecService;
    private final AppManufacturerMetaService manufacturerMetaService;

    @GetMapping("/list")
    public ApiResponse<List<ManufacturerLayoutSpec>> list(@RequestParam String manufacturerMetaId,
                                                          @RequestParam(required = false) String useType,
                                                          @RequestParam(required = false) Boolean enabled) {
        return ApiResponse.success(layoutSpecService.listBindings(
                manufacturerMetaId, LayoutSpecUseType.parseCode(useType), enabled));
    }

    @PostMapping("/bind")
    public ApiResponse<String> bind(@RequestBody BindingRequest request) {
        String manufacturerMetaId = StringUtils.trimToNull(request.manufacturerMetaId());
        if (manufacturerMetaId == null) {
            throw new IllegalArgumentException("工厂 ID 不能为空");
        }
        if (manufacturerMetaService.findByManufacturerMetaId(manufacturerMetaId) == null) {
            throw new IllegalArgumentException("工厂不存在");
        }
        layoutSpecService.bind(request.layoutSpecId(), manufacturerMetaId, request.enabled(), request.sortOrder());
        return ApiResponse.success();
    }

    @PostMapping("/edit")
    public ApiResponse<String> edit(@RequestBody BindingRequest request) {
        layoutSpecService.editBinding(request.layoutSpecId(), request.manufacturerMetaId(), request.enabled(), request.sortOrder());
        return ApiResponse.success();
    }

    @DeleteMapping("/unbind")
    public ApiResponse<String> unbind(@RequestParam String manufacturerMetaId, @RequestParam String layoutSpecId) {
        layoutSpecService.unbind(layoutSpecId, manufacturerMetaId);
        return ApiResponse.success();
    }

    public record BindingRequest(String manufacturerMetaId, String layoutSpecId, Boolean enabled, Integer sortOrder) {
    }
}
