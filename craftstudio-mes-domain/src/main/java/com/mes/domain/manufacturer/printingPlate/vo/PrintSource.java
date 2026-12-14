package com.mes.domain.manufacturer.printingPlate.vo;

import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;

import java.util.List;
import java.util.Map;

/** 自动下发和报备共用的排版来源，包含残版自己的标记。 */
public record PrintSource(String id, String typesettingId, List<TypesettingSourceCell> cells, Map<String, String> marks) {
    public static boolean isMirror(String id, String typesettingId) {
        return (id != null && id.endsWith("-Mirror")) || (typesettingId != null && typesettingId.endsWith("-Mirror"));
    }
}
