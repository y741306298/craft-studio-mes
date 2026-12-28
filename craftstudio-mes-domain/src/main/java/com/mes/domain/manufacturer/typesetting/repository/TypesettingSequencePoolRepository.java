package com.mes.domain.manufacturer.typesetting.repository;

import com.mes.domain.base.repository.BaseRepository;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingSequencePool;

public interface TypesettingSequencePoolRepository extends BaseRepository<TypesettingSequencePool> {
    int nextSequence(String manufacturerMetaId, String usageType);

    int nextNormalizedParcelNumber(String manufacturerMetaId, int max);
}
