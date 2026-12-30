package com.mes.infra.dal.manufacurer.typesetting.po;

import com.mes.domain.manufacturer.typesetting.entity.LayoutSpec;
import com.mes.domain.manufacturer.typesetting.entity.ManufacturerLayoutSpecBinding;
import com.mes.domain.manufacturer.typesetting.enums.LayoutSpecUseType;
import com.mes.infra.base.BasePO;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.List;

@EqualsAndHashCode(callSuper = true)
@Data
@Document(collection = "layoutSpec")
public class LayoutSpecPo extends BasePO<LayoutSpec> {
    private String name;
    private Integer width;
    private Integer height;
    private List<String> materialIds;
    private String useType;
    private List<ManufacturerLayoutSpecBinding> manufacturerBindings;

    @Override
    public LayoutSpec toDO() {
        LayoutSpec spec = new LayoutSpec();
        copyBaseFieldsToDO(spec);
        spec.setName(name);
        spec.setWidth(width);
        spec.setHeight(height);
        spec.setMaterialIds(materialIds);
        spec.setUseType(LayoutSpecUseType.getByCode(useType));
        return spec;
    }

    @Override
    protected BasePO<LayoutSpec> fromDO(LayoutSpec spec) {
        this.name = spec.getName();
        this.width = spec.getWidth();
        this.height = spec.getHeight();
        this.materialIds = spec.getMaterialIds();
        LayoutSpecUseType specUseType = spec.getUseType();
        this.useType = specUseType == null ? null : specUseType.getCode();
        return this;
    }
}
