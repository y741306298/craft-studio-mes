package com.mes.domain.manufacturer.typesetting.repository;

import com.mes.domain.manufacturer.typesetting.entity.LayoutSpec;
import com.mes.domain.manufacturer.typesetting.entity.ManufacturerLayoutSpecBinding;
import com.mes.domain.manufacturer.typesetting.vo.ManufacturerLayoutSpec;

import java.util.List;

public interface LayoutSpecRepository {
    LayoutSpec add(LayoutSpec spec);

    LayoutSpec findById(String id);

    List<LayoutSpec> list(String useType, int current, int size);

    long total(String useType);

    boolean updateSpec(LayoutSpec spec);

    void deleteSpec(String id);

    List<ManufacturerLayoutSpec> listBindings(String manufacturerMetaId, String useType, Boolean enabled);

    boolean bind(String layoutSpecId, ManufacturerLayoutSpecBinding binding);

    boolean editBinding(String layoutSpecId, ManufacturerLayoutSpecBinding binding);

    void unbind(String layoutSpecId, String manufacturerMetaId);
}
