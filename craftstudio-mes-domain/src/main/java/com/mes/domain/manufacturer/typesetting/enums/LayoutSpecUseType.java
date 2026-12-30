package com.mes.domain.manufacturer.typesetting.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import org.apache.commons.lang3.StringUtils;

public enum LayoutSpecUseType {
    COVER_BOARD("fuban", "覆板"),
    STANDARD_PRINT("standard_print", "规范打印"),
    NORMALIZED_LAYOUT("normalized_layout", "规范化排版");

    private final String code;
    private final String chineseName;

    LayoutSpecUseType(String code, String chineseName) {
        this.code = code;
        this.chineseName = chineseName;
    }

    @JsonValue
    public String getCode() {
        return code;
    }

    public String getChineseName() {
        return chineseName;
    }

    public static LayoutSpecUseType getByCode(String code) {
        for (LayoutSpecUseType useType : values()) {
            if (useType.code.equals(code)) {
                return useType;
            }
        }
        return null;
    }

    public static LayoutSpecUseType parseCode(String code) {
        String normalizedCode = StringUtils.trimToNull(code);
        if (normalizedCode == null) {
            return null;
        }
        LayoutSpecUseType useType = getByCode(normalizedCode);
        if (useType == null) {
            throw new IllegalArgumentException("无效的规格用途类型");
        }
        return useType;
    }
}
