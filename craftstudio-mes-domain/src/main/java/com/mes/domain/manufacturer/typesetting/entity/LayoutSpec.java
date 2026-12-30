package com.mes.domain.manufacturer.typesetting.entity;

import com.mes.domain.base.BaseEntity;
import com.mes.domain.manufacturer.typesetting.enums.LayoutSpecUseType;
import java.util.List;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class LayoutSpec extends BaseEntity {
    private String name;
    private Integer width;
    private Integer height;
    private List<String> materialIds;
    private LayoutSpecUseType useType;
}
