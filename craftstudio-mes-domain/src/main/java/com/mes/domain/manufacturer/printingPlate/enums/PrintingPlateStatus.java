package com.mes.domain.manufacturer.printingPlate.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public enum PrintingPlateStatus {
    GENERATED("pending", "已生成"),
    PENDING_GROUPING("pending_grouping", "待分组"),
    WAITING("waiting", "等待中"),
    DISPATCHING("dispatching", "下发中"),
    PRINTING("printing", "待打印"),
    PRINTING_IN_PROGRESS("printing_in_progress", "打印中"),
    COMPLETED("completed", "已完成"),
    FAILED("failed", "处理失败");

    @Getter(onMethod_ = @JsonValue)
    private final String code;
    @Getter
    private final String description;

    public static PrintingPlateStatus getByCode(String code) {
        for (PrintingPlateStatus status : values()) {
            if (status.code.equalsIgnoreCase(code)) {
                return status;
            }
        }
        return null;
    }
}
