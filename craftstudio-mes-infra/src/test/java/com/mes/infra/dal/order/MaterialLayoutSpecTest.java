package com.mes.infra.dal.order;

import com.mes.domain.manufacturer.materialLayoutSpec.entity.MaterialLayoutSpec;
import com.mes.domain.manufacturer.materialLayoutSpec.entity.MaterialLayoutSpec.BoardSize;
import com.mes.domain.manufacturer.materialLayoutSpec.service.MaterialLayoutSpecService;
import com.mes.infra.base.BasePO;
import com.mes.infra.dal.manufacurer.materialLayoutSpec.po.MaterialLayoutSpecPo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MaterialLayoutSpecTest {
    @Test
    void preservesPairsAndOrderAndIntersectsMaterials() {
        var a = new BoardSize(1000, 1600);
        var b = new BoardSize(1200, 2400);
        var service = new MaterialLayoutSpecService() {
            @Override
            public List<MaterialLayoutSpec> list(String id, String name, long current, int size) {
                var spec = new MaterialLayoutSpec();
                spec.setMaterialId(id);
                spec.setAutoLayoutSizes(switch (id) {
                    case "water" -> List.of(a, b, a);
                    case "other" -> List.of(b);
                    case "small" -> List.of(a);
                    case "invalid" -> List.of(new BoardSize(900, 1600));
                    default -> null;
                });
                return List.of(BasePO.fromDO(spec, MaterialLayoutSpecPo.class).toDO());
            }
        };
        assertEquals(6, service.autoLayoutSizes(List.of("legacy")).size());
        assertEquals(List.of(a, b), service.autoLayoutSizes(List.of("water", "water")));
        assertEquals(List.of(b), service.autoLayoutSizes(List.of("water", "other")));
        assertThrows(IllegalArgumentException.class, () -> service.autoLayoutSizes(List.of("small", "other")));
        assertThrows(IllegalArgumentException.class, () -> service.autoLayoutSizes(List.of("invalid")));
    }
}
