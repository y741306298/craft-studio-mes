package com.mes.domain.manufacturer.printingPlate.vo;

import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;

import java.util.List;

/** 只读取报备需要的来源和镜像标识。 */
public record PrintSource(String id, String typesettingId, List<TypesettingSourceCell> cells) {
    public static boolean isMirror(String id, String typesettingId) {
        return (id != null && id.endsWith("-Mirror")) || (typesettingId != null && typesettingId.endsWith("-Mirror"));
    }
}
