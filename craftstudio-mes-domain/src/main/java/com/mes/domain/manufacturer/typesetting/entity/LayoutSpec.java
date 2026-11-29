package com.mes.domain.manufacturer.typesetting.entity;

import com.mes.domain.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class LayoutSpec extends BaseEntity {
    public static final String COVER_BOARD_USE_TYPE = "fuban";

    private String name;
    private Integer width;
    private Integer height;
    private String useType;
}
