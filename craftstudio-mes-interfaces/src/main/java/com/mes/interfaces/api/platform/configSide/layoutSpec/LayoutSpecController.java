package com.mes.interfaces.api.platform.configSide.layoutSpec;

import com.mes.application.dto.resp.PagedApiResponse;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.manufacturer.typesetting.entity.LayoutSpec;
import com.mes.domain.manufacturer.typesetting.enums.LayoutSpecUseType;
import com.mes.domain.manufacturer.typesetting.service.LayoutSpecService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/configSide/layoutSpec")
@RequiredArgsConstructor
public class LayoutSpecController {
    private final LayoutSpecService layoutSpecService;

    @GetMapping("/list")
    public PagedApiResponse<LayoutSpec> list(@RequestParam(required = false) String useType,
                                            @RequestParam(defaultValue = "1") int current,
                                            @RequestParam(defaultValue = "20") int size) {
        LayoutSpecUseType type = LayoutSpecUseType.parseCode(useType);
        return PagedApiResponse.success(layoutSpecService.list(type, current, size), current, size,
                layoutSpecService.total(type));
    }

    @GetMapping("/useTypes")
    public ApiResponse<List<LayoutSpecUseTypeVO>> listUseTypes() {
        return ApiResponse.success(Arrays.stream(LayoutSpecUseType.values())
                .map(type -> new LayoutSpecUseTypeVO(type.getCode(), type.getChineseName()))
                .toList());
    }

    @GetMapping("/{id}")
    public ApiResponse<LayoutSpec> detail(@PathVariable String id) {
        LayoutSpec spec = layoutSpecService.findById(id);
        return spec == null ? ApiResponse.fail(ApiResponse.RepStatusCode.notFound, "排版规格不存在")
                : ApiResponse.success(spec);
    }

    @PostMapping("/add")
    public ApiResponse<LayoutSpec> add(@RequestBody LayoutSpecRequest request) {
        return ApiResponse.success(layoutSpecService.add(request.toLayoutSpec()));
    }

    @PostMapping("/edit")
    public ApiResponse<String> edit(@RequestBody LayoutSpecRequest request) {
        layoutSpecService.edit(request.toLayoutSpec());
        return ApiResponse.success();
    }

    @DeleteMapping("/delete/{id}")
    public ApiResponse<String> delete(@PathVariable String id) {
        layoutSpecService.delete(id);
        return ApiResponse.success();
    }

    public record LayoutSpecRequest(String id, String name, Integer width, Integer height, String useType,
                                    List<String> materialIds) {
        private LayoutSpec toLayoutSpec() {
            LayoutSpec spec = new LayoutSpec();
            spec.setId(id);
            spec.setName(name);
            spec.setWidth(width);
            spec.setHeight(height);
            spec.setMaterialIds(materialIds);
            spec.setUseType(LayoutSpecUseType.parseCode(useType));
            return spec;
        }
    }

    public record LayoutSpecUseTypeVO(String code, String chineseName) {
    }
}
