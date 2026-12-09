package com.mes.domain.manufacturer.typesettingResult.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public enum TypesettingResultStatus {
    PENDING("pending", "待排版"),
    LAYOUT_PROCESSING("layout_processing", "排版处理中"),
    IN_PROGRESS("in_progress", "排版中"),
    CONFIRMING("confirming", "待确认"),
    PENDING_GANGING("pending_ganging", "待拼版"),
    PENDING_FORME("pending_forme", "待制版"),
    CONFIRM_IN_PROGRESS("confirm_in_progress", "确认中"),
    CONFIRMED("confirmed", "已确认"),
    COMPLETED("completed", "已完成"),
    FAILED("failed", "处理失败");

    @Getter(onMethod_ = @JsonValue)
    private final String code;
    @Getter
    private final String description;

    public static TypesettingResultStatus getByCode(String code) {
        for (TypesettingResultStatus status : values()) {
            if (status.code.equalsIgnoreCase(code)) {
                return status;
            }
        }
        return null;
    }
}
