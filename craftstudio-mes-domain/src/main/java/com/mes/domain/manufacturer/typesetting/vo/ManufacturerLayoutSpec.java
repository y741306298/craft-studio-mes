package com.mes.domain.manufacturer.typesetting.vo;

import com.mes.domain.manufacturer.typesetting.entity.LayoutSpec;
import com.mes.domain.manufacturer.typesetting.entity.ManufacturerLayoutSpecBinding;

public record ManufacturerLayoutSpec(LayoutSpec layoutSpec, ManufacturerLayoutSpecBinding binding) {
}
