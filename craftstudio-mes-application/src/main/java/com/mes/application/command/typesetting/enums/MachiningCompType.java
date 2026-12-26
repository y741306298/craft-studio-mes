package com.mes.application.command.typesetting.enums;

/** 印版生成算法加工对象类型编码。 */
public enum MachiningCompType {
    /** 印版，预留类型。 */
    FORME("FORME"),
    /** 小块裁切零件。 */
    PART("PART"),
    /** 反面开槽或开背零件。 */
    SLOT("SLOT");

    private final String code;

    MachiningCompType(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
