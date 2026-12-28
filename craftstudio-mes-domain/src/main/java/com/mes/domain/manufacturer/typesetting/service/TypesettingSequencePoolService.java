package com.mes.domain.manufacturer.typesetting.service;

import com.mes.domain.manufacturer.typesetting.enums.TypesettingSequenceUsageType;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingSequencePoolRepository;
import io.micrometer.common.util.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class TypesettingSequencePoolService {

    @Autowired
    private TypesettingSequencePoolRepository sequencePoolRepository;

    public int nextSequence(String manufacturerMetaId, TypesettingSequenceUsageType usageType) {
        if (StringUtils.isBlank(manufacturerMetaId)) {
            throw new IllegalArgumentException("manufacturerMetaId不能为空");
        }
        if (usageType == null) {
            throw new IllegalArgumentException("usageType不能为空");
        }
        if (usageType == TypesettingSequenceUsageType.NORMALIZED_PARCEL_NUMBER) {
            return sequencePoolRepository.nextNormalizedParcelNumber(manufacturerMetaId, 10_000);
        }
        return sequencePoolRepository.nextSequence(manufacturerMetaId, usageType.getCode());
    }
}
