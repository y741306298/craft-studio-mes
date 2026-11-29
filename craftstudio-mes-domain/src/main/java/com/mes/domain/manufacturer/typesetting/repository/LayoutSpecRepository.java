package com.mes.domain.manufacturer.typesetting.repository;

import com.mes.domain.manufacturer.typesetting.entity.LayoutSpec;
import com.mes.domain.manufacturer.typesetting.entity.ManufacturerLayoutSpecBinding;
import com.mes.domain.manufacturer.typesetting.enums.LayoutSpecUseType;
import com.mes.domain.manufacturer.typesetting.vo.ManufacturerLayoutSpec;

import java.util.List;

public interface LayoutSpecRepository {
    LayoutSpec add(LayoutSpec spec);

    LayoutSpec findById(String id);

    List<LayoutSpec> list(LayoutSpecUseType useType, int current, int size);

    long total(LayoutSpecUseType useType);

    boolean updateSpec(LayoutSpec spec);

    void deleteSpec(String id);

    List<ManufacturerLayoutSpec> listBindings(String manufacturerMetaId, LayoutSpecUseType useType, Boolean enabled);

    boolean bind(String layoutSpecId, ManufacturerLayoutSpecBinding binding);

    boolean editBinding(String layoutSpecId, ManufacturerLayoutSpecBinding binding);

    void unbind(String layoutSpecId, String manufacturerMetaId);
}
