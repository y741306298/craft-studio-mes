package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/** 规范化印版左侧标签条及算法输出配置。 */
@Component
public class NormalizedFormeLayoutBuildService extends AbstractLayoutModeBuildService {
    public static final int LABEL_WIDTH_MM = 20;
    private static final String BOX_LABEL = "17号箱";

    @Override
    public TypesettingLayoutMode supportMode() {
        return TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING;
    }

    @Override
    public FormeLayoutBuildResult build(FormeBuildContext context) {
        TypesettingResultInfo resultInfo = (TypesettingResultInfo) context.getTypesettingInfo();
        String normalPlt = context.getPlateNameSupplier().get();
        String reversePlt = context.getPlateNameBBSupplier().get();
        BigDecimal boardHeight = context.getNestedHeight();
        BigDecimal labelWidth = BigDecimal.valueOf(LABEL_WIDTH_MM);
        String labelText = "%s  %s  %s  %s".formatted(
                resultInfo.getParcelNumber(), BOX_LABEL, resultInfo.getOrderId(), resultInfo.getTemplateCode());
        boolean multipleBoards = !"1/1".equals(resultInfo.getTemplateCode());

        // 圆码渲染器先把每段文字倒转。整条翻转后文字恢复横向，二维码位于文字之后。
        RemoteImage horizontal = RemoteGraphics.png("CIRCLE_TAG", RemoteGraphics.params(
                "businessId", context.getBusinessId(), "manufacturerMetaId", resultInfo.getManufacturerMetaId(),
                "typesettingId", resultInfo.getTypesettingId(), "elementA", labelText,
                "qrDataUri", multipleBoards ? context.getQrDataUriGenerator().apply(normalPlt) : null,
                "stripWidth", boardHeight, "tagContentMaxWidth", boardHeight, "stripHeight", labelWidth,
                "rotate180", true));
        String labelUrl = RemoteGraphics.transform(horizontal, -90, 0).url();

        FormeGenerationRequest.Margin margin = new FormeGenerationRequest.Margin();
        margin.setLeft(LABEL_WIDTH_MM);
        margin.setTop(0);
        margin.setRight(0);
        margin.setBottom(0);

        FormeGenerationRequest.Mark label = new FormeGenerationRequest.Mark();
        label.setImg(labelUrl);
        label.setSize(createSize(labelWidth, boardHeight));
        label.setPosition(createPosition(0, 0));

        FormeLayoutBuildResult layout = new FormeLayoutBuildResult();
        layout.setMargin(margin);
        layout.setMarks(List.of(label));
        layout.setAnchorPoints(List.of());
        layout.setOutputs(buildDefaultOutputs(supportMode(), context, normalPlt, reversePlt));
        layout.setUploadPath("printingplate/");
        return layout;
    }
}
