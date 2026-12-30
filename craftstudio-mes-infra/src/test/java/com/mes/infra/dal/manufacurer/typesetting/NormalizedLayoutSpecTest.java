package com.mes.infra.dal.manufacurer.typesetting;

import com.mes.domain.manufacturer.typesetting.entity.LayoutSpec;
import com.mes.domain.manufacturer.typesetting.entity.ManufacturerLayoutSpecBinding;
import com.mes.domain.manufacturer.typesetting.repository.LayoutSpecRepository;
import com.mes.domain.manufacturer.typesetting.service.LayoutSpecService;
import com.mes.domain.manufacturer.typesetting.vo.ManufacturerLayoutSpec;
import com.mes.infra.base.BasePO;
import com.mes.infra.dal.manufacurer.typesetting.po.LayoutSpecPo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.mes.domain.manufacturer.typesetting.enums.LayoutSpecUseType.NORMALIZED_LAYOUT;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NormalizedLayoutSpecTest {
    private final LayoutSpecRepository repository = mock(LayoutSpecRepository.class);
    private final LayoutSpecService service = new LayoutSpecService(repository);

    private ManufacturerLayoutSpec board(int width, int height, int order, String... materials) {
        var spec = new LayoutSpec();
        spec.setUseType(NORMALIZED_LAYOUT);
        spec.setWidth(width);
        spec.setHeight(height);
        spec.setMaterialIds(List.of(materials));
        var stored = BasePO.fromDO(spec, LayoutSpecPo.class).toDO();
        assertEquals(NORMALIZED_LAYOUT, stored.getUseType());
        return new ManufacturerLayoutSpec(stored, new ManufacturerLayoutSpecBinding("factory", true, order));
    }

    @Test
    void selectsEnabledFactoryBindingsInOrderForAllMaterials() {
        var water = board(1000, 1600, 1, "water");
        var shared = board(1200, 2400, 2, "water", "other");
        when(repository.listBindings("factory", NORMALIZED_LAYOUT, true)).thenReturn(List.of(water, shared));
        assertEquals(List.of(water.layoutSpec(), shared.layoutSpec()),
                service.normalizedSpecs("factory", List.of("water", "water")));
        assertEquals(List.of(shared.layoutSpec()), service.normalizedSpecs("factory", List.of("other", "water")));
        assertThrows(IllegalArgumentException.class, () -> service.normalizedSpecs("factory", List.of("unknown")));
        assertThrows(IllegalArgumentException.class, () -> service.normalizedSpecs("unbound", List.of("water")));
    }

    @Test
    void rejectsMissingMaterialsAndUnsupportedBoardSizes() {
        assertThrows(IllegalArgumentException.class, () -> service.normalizedSpecs("factory", List.of(" ")));
        assertThrows(IllegalArgumentException.class, () -> service.add(board(1200, 2400, 1).layoutSpec()));
        var invalid = board(900, 1600, 1, "water");
        when(repository.listBindings("factory", NORMALIZED_LAYOUT, true)).thenReturn(List.of(invalid));
        assertThrows(IllegalArgumentException.class, () -> service.normalizedSpecs("factory", List.of("water")));
    }
}
