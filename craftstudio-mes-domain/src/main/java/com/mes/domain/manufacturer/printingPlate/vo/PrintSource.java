package com.mes.domain.manufacturer.printingPlate.vo;

import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;

import java.util.List;
import java.util.Map;

/** 自动下发和报备共用的排版来源，包含残版自己的标记。 */
public record PrintSource(String id, String typesettingId, List<TypesettingSourceCell> cells, Map<String, String> marks,
                          Integer requestedCopies) {
    public PrintSource(String id, String typesettingId, List<TypesettingSourceCell> cells, Map<String, String> marks) {
        this(id, typesettingId, cells, marks, null);
    }

    public static final String REPRINT_PREFIX = "reprint-";

    public static boolean isReprint(String id) {
        return id != null && id.startsWith(REPRINT_PREFIX);
    }

    public static String mirrorId(String frontId) {
        return frontId + "-Mirror";
    }

    public static String frontId(String id) {
        return isMirror(id, null) ? id.substring(0, id.length() - "-Mirror".length()) : id;
    }

    public static boolean isMirror(String id, String typesettingId) {
        return (id != null && id.endsWith("-Mirror")) || (typesettingId != null && typesettingId.endsWith("-Mirror"));
    }
}
