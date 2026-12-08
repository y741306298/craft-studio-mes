package com.mes.application.dto.req.typesetting;

import com.mes.application.dto.req.base.ApiRequest;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class ConfirmLayoutRequest extends ApiRequest {
    private String id;
    private String layoutMode;

    @Override
    public boolean isValid() {
        return id != null && !id.isBlank();
    }

    @Override
    public String getValidationMessage() {
        return "排版ID不能为空";
    }
}
