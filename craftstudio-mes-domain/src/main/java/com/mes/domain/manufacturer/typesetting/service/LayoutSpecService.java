package com.mes.domain.manufacturer.typesetting.service;

import com.mes.domain.manufacturer.typesetting.entity.LayoutSpec;
import com.mes.domain.manufacturer.typesetting.entity.ManufacturerLayoutSpecBinding;
import com.mes.domain.manufacturer.typesetting.enums.LayoutSpecUseType;
import com.mes.domain.manufacturer.typesetting.repository.LayoutSpecRepository;
import com.mes.domain.manufacturer.typesetting.vo.ManufacturerLayoutSpec;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.List;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.NORMALIZED_BOARD_HEIGHTS_MM;
import static com.mes.domain.manufacturer.typesettingResult.service.BoardPacking.WIDTHS_MM;

@Service
@RequiredArgsConstructor
public class LayoutSpecService {
    private final LayoutSpecRepository repository;

    public List<LayoutSpec> list(LayoutSpecUseType useType, int current, int size) {
        if (current < 1 || size < 1 || size > 100) {
            throw new IllegalArgumentException("页码必须大于 0，每页条数必须在 1 到 100 之间");
        }
        return repository.list(useType, current, size);
    }

    public long total(LayoutSpecUseType useType) {
        return repository.total(useType);
    }

    public LayoutSpec findById(String id) {
        return repository.findById(required(id, "规格 ID"));
    }

    public LayoutSpec add(LayoutSpec spec) {
        validateSpec(spec);
        spec.setId(null);
        return repository.add(spec);
    }

    public void edit(LayoutSpec spec) {
        validateSpec(spec);
        spec.setId(required(spec.getId(), "规格 ID"));
        if (!repository.updateSpec(spec)) {
            throw new IllegalArgumentException("排版规格不存在");
        }
    }

    public void delete(String id) {
        repository.deleteSpec(required(id, "规格 ID"));
    }

    public List<ManufacturerLayoutSpec> listBindings(String manufacturerMetaId, LayoutSpecUseType useType, Boolean enabled) {
        return repository.listBindings(required(manufacturerMetaId, "工厂 ID"), useType, enabled);
    }

    /** 一次规范化排版共用一组容器，规格必须覆盖全部待排材料。 */
    public List<LayoutSpec> normalizedSpecs(String manufacturerMetaId, List<String> materialIds) {
        if (materialIds.isEmpty() || materialIds.stream().anyMatch(StringUtils::isBlank)) {
            throw new IllegalArgumentException("规范化排版缺少材料 ID");
        }
        var requiredIds = materialIds.stream().map(String::trim).distinct().toList();
        var specs = listBindings(manufacturerMetaId, LayoutSpecUseType.NORMALIZED_LAYOUT, true).stream()
                .map(ManufacturerLayoutSpec::layoutSpec)
                .filter(spec -> spec.getMaterialIds() != null && spec.getMaterialIds().containsAll(requiredIds))
                .toList();
        if (specs.isEmpty()) {
            throw new IllegalArgumentException("工厂 " + manufacturerMetaId + " 未启用适用于材料 " + requiredIds + " 的规范化排版规格");
        }
        specs.forEach(this::validateBoardSize);
        return specs;
    }

    // 装箱及满版判定目前只支持标准板材。
    private void validateBoardSize(LayoutSpec spec) {
        if (spec.getWidth() == null || spec.getHeight() == null
                || !WIDTHS_MM.contains(spec.getWidth()) || !NORMALIZED_BOARD_HEIGHTS_MM.contains(spec.getHeight())) {
            throw new IllegalArgumentException("不支持的规范化排版尺寸：" + spec.getWidth() + "*" + spec.getHeight());
        }
    }

    public void bind(String layoutSpecId, String manufacturerMetaId, Boolean enabled, Integer sortOrder) {
        String id = required(layoutSpecId, "规格 ID");
        var binding = new ManufacturerLayoutSpecBinding(required(manufacturerMetaId, "工厂 ID"),
                enabled == null || enabled, sortOrder == null ? 0 : sortOrder);
        if (!repository.bind(id, binding)) {
            throw new IllegalArgumentException("排版规格不存在或已关联该工厂");
        }
    }

    public void editBinding(String layoutSpecId, String manufacturerMetaId, Boolean enabled, Integer sortOrder) {
        if (enabled == null && sortOrder == null) {
            throw new IllegalArgumentException("请提供启用状态或排序值");
        }
        var binding = new ManufacturerLayoutSpecBinding(required(manufacturerMetaId, "工厂 ID"), enabled, sortOrder);
        if (!repository.editBinding(required(layoutSpecId, "规格 ID"), binding)) {
            throw new IllegalArgumentException("工厂规格关联不存在");
        }
    }

    public void unbind(String layoutSpecId, String manufacturerMetaId) {
        repository.unbind(required(layoutSpecId, "规格 ID"), required(manufacturerMetaId, "工厂 ID"));
    }

    private void validateSpec(LayoutSpec spec) {
        if (spec.getUseType() == null) {
            throw new IllegalArgumentException("用途类型不能为空");
        }
        if (spec.getWidth() == null || spec.getWidth() <= 0 || spec.getHeight() == null || spec.getHeight() <= 0) {
            throw new IllegalArgumentException("规格宽度和高度必须大于 0");
        }
        if (spec.getUseType() == LayoutSpecUseType.NORMALIZED_LAYOUT) {
            validateBoardSize(spec);
            var ids = spec.getMaterialIds();
            if (ids == null || ids.isEmpty() || ids.stream().anyMatch(StringUtils::isBlank)) {
                throw new IllegalArgumentException("规范化排版规格必须指定材料 ID");
            }
            spec.setMaterialIds(ids.stream().map(String::trim).distinct().toList());
        }
        String name = StringUtils.trimToNull(spec.getName());
        spec.setName(name == null ? spec.getWidth() + "*" + spec.getHeight() : name);
    }

    private String required(String value, String field) {
        String trimmed = StringUtils.trimToNull(value);
        if (trimmed == null) {
            throw new IllegalArgumentException(field + "不能为空");
        }
        return trimmed;
    }
}
