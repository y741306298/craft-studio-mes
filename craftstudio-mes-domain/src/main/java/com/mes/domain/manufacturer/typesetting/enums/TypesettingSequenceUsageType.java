package com.mes.domain.manufacturer.typesetting.enums;

public enum TypesettingSequenceUsageType {
    LAYOUT_ID("layout_id", "排版ID生成"),
    PLT_FILE_NAME("plt_file_name", "印版PLT文件名生成"),
    NORMALIZED_PARCEL_NUMBER("normalized_parcel_number", "规范化排版包裹号"),
    SUBLIMATION_TRACE("sublimation_trace", "热升华订单溯源号"),
    BLOOD("blood", "血位分组号生成");

    private final String code;
    private final String desc;

    TypesettingSequenceUsageType(String code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public String getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }

    public static TypesettingSequenceUsageType parseCode(String code) {
        for (TypesettingSequenceUsageType value : values()) {
            if (value.code.equals(code)) {
                return value;
            }
        }
        throw new IllegalArgumentException("未知 usageType: " + code);
    }
}
