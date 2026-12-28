package com.mes.domain.manufacturer.typesetting.entity;

import com.mes.domain.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

@EqualsAndHashCode(callSuper = true)
@Data
public class TypesettingSequencePool extends BaseEntity {
    private String manufacturerMetaId;
    private String usageType;
    private Integer lastSequence;
    // 旧版号池，首次原子取号后移除。
    private List<Integer> sequenceArray;
}
