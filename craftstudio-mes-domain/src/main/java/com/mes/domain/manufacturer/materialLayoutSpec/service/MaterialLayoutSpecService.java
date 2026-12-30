package com.mes.domain.manufacturer.materialLayoutSpec.service;

import com.mes.domain.manufacturer.materialLayoutSpec.entity.MaterialLayoutSpec;
import com.mes.domain.manufacturer.materialLayoutSpec.repository.MaterialLayoutSpecRepository;
import io.micrometer.common.util.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.mes.domain.manufacturer.materialLayoutSpec.entity.MaterialLayoutSpec.BoardSize;
import com.mes.domain.manufacturer.typesettingResult.service.BoardPacking;
import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.NORMALIZED_BOARD_HEIGHTS_MM;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class MaterialLayoutSpecService {

    @Autowired
    private MaterialLayoutSpecRepository materialLayoutSpecRepository;

    private static final List<BoardSize> DEFAULT_SIZES = BoardPacking.WIDTHS_MM.stream()
            .flatMap(width -> NORMALIZED_BOARD_HEIGHTS_MM.stream().map(height -> new BoardSize(width, height)))
            .toList();

    // 后续装箱和满版判定仅支持标准板材，不能把数据库中的宽高重新做笛卡尔积。
    private static List<BoardSize> validatedSizes(MaterialLayoutSpec spec) {
        var sizes = spec.getAutoLayoutSizes();
        if (sizes == null || sizes.isEmpty()) {
            return DEFAULT_SIZES;
        }
        if (sizes.stream().anyMatch(size -> size == null || !DEFAULT_SIZES.contains(size))) {
            throw new IllegalArgumentException("材料包含不支持的自动排版规格：" + spec.getMaterialId());
        }
        return sizes.stream().distinct().toList();
    }

    public List<BoardSize> autoLayoutSizes(List<String> materialIds) {
        List<BoardSize> common = null;
        for (String id : materialIds.stream().filter(StringUtils::isNotBlank).distinct().sorted().toList()) {
            var specs = list(id, null, 1, 1);
            if (specs.isEmpty()) {
                continue;
            }
            var sizes = validatedSizes(specs.getFirst());
            common = common == null ? sizes : common.stream().filter(sizes::contains).toList();
            if (common.isEmpty()) {
                throw new IllegalArgumentException("订单材料没有共同的自动排版规格");
            }
        }
        return common == null ? DEFAULT_SIZES : common;
    }

    public MaterialLayoutSpec add(MaterialLayoutSpec spec) {
        validatedSizes(spec);
        return materialLayoutSpecRepository.add(spec);
    }

    public void update(MaterialLayoutSpec spec) {
        validatedSizes(spec);
        materialLayoutSpecRepository.update(spec);
    }

    public void delete(MaterialLayoutSpec spec) {
        materialLayoutSpecRepository.delete(spec);
    }

    public MaterialLayoutSpec findById(String id) {
        return materialLayoutSpecRepository.findById(id);
    }

    public List<MaterialLayoutSpec> list(String materialId, String materialName, long current, int size) {
        Map<String, Object> filters = buildFilters(materialId, materialName);
        if (filters.isEmpty()) {
            return materialLayoutSpecRepository.list(current, size);
        }
        return materialLayoutSpecRepository.filterList(current, size, filters);
    }

    public long total(String materialId, String materialName) {
        Map<String, Object> filters = buildFilters(materialId, materialName);
        if (filters.isEmpty()) {
            return materialLayoutSpecRepository.total();
        }
        return materialLayoutSpecRepository.filterTotal(filters);
    }

    private Map<String, Object> buildFilters(String materialId, String materialName) {
        Map<String, Object> filters = new HashMap<>();
        if (StringUtils.isNotBlank(materialId)) {
            filters.put("materialId", materialId);
        }
        if (StringUtils.isNotBlank(materialName)) {
            filters.put("materialSnapshot.name_like", materialName);
        }
        return filters;
    }
}
