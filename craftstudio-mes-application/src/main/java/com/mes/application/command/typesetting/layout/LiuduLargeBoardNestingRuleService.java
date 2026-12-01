package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.NestingRequest;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import org.springframework.stereotype.Service;

@Service
public class LiuduLargeBoardNestingRuleService implements NestingRequestRuleService {
    private static final int VERTICAL_MARGIN_MM = 10;

    @Override
    public TypesettingLayoutMode supportMode() {
        return TypesettingLayoutMode.XY_CUTTING_AUX_LINE_LIUDU_LARGE_BOARD;
    }

    @Override
    public void applyElementStyle(NestingRequest.Element element,
                                  boolean isBloodElement,
                                  boolean hasBloodElement,
                                  boolean hasTypesettingElement) {
        element.setVMargin(VERTICAL_MARGIN_MM);
    }
}
