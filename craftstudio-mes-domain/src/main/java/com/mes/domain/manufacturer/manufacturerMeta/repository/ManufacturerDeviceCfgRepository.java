package com.mes.domain.manufacturer.manufacturerMeta.repository;

import com.mes.domain.base.repository.BaseRepository;
import com.mes.domain.manufacturer.manufacturerMeta.entity.ManufacturerDeviceCfg;

import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface ManufacturerDeviceCfgRepository extends BaseRepository<ManufacturerDeviceCfg> {
    /** 精确匹配本厂设备，按设备配置列表的默认顺序返回。 */
    List<ManufacturerDeviceCfg> findForPrintDispatch(String manufacturerMetaId);

    Map<String, Long> countByManufacturerMetaIds(Collection<String> manufacturerMetaIds);
}
