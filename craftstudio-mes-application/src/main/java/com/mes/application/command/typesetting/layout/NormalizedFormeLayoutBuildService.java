package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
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
        boolean multipleBoards = !"1/1".equals(resultInfo.getTemplateCode());
        FormeGenerationRequest.Mark mark = renderLabel(context,
                labelText(resultInfo.getParcelNumber(), resultInfo.getOrderId(), resultInfo.getTemplateCode()),
                context.getNestedHeight(), 0, multipleBoards ? context.getQrDataUriGenerator().apply(normalPlt) : null);
        return buildLayout(context, normalPlt, reversePlt, List.of(mark));
    }

    public FormeLayoutBuildResult buildGanged(FormeBuildContext context, List<GangedFormeSection> sections) {
        String normalPlt = context.getPlateNameSupplier().get();
        String reversePlt = context.getPlateNameBBSupplier().get();
        GangedFormeSection top = sections.stream().min(Comparator.comparing(GangedFormeSection::topMm)).orElseThrow();
        String qrData = context.getQrDataUriGenerator().apply(normalPlt);
        // 制版算法的 position 使用整数毫米，标签尺寸保留 SVG 分组的实际高度。
        List<FormeGenerationRequest.Mark> marks = sections.stream()
                .map(section -> renderLabel(context, labelText(section.parcelNumber(), section.orderId(), section.templateCode()),
                        section.heightMm(), section.topMm().setScale(0, RoundingMode.HALF_UP).intValueExact(),
                        section == top ? qrData : null))
                .toList();
        return buildLayout(context, normalPlt, reversePlt, marks);
    }

    private String labelText(Integer parcelNumber, String orderId, String templateCode) {
        return "%s  %s  %s  %s".formatted(parcelNumber, BOX_LABEL, orderId, StringUtils.trimToEmpty(templateCode)).stripTrailing();
    }

    private FormeGenerationRequest.Mark renderLabel(FormeBuildContext context, String text, BigDecimal height,
                                                     int topMm, String qrData) {
        var resultInfo = context.getTypesettingInfo();
        BigDecimal labelWidth = BigDecimal.valueOf(LABEL_WIDTH_MM);
        // 圆码渲染器先把每段文字倒转。整条翻转后文字恢复横向，二维码位于文字之后。
        RemoteImage horizontal = RemoteGraphics.png("CIRCLE_TAG", RemoteGraphics.params(
                "businessId", context.getBusinessId(), "manufacturerMetaId", resultInfo.getManufacturerMetaId(),
                "typesettingId", resultInfo.getTypesettingId(), "elementA", text,
                "qrDataUri", qrData,
                "stripWidth", height, "tagContentMaxWidth", height, "stripHeight", labelWidth,
                "rotate180", true));

        FormeGenerationRequest.Mark label = new FormeGenerationRequest.Mark();
        label.setImg(RemoteGraphics.transform(horizontal, -90, 0).url());
        label.setSize(createSize(labelWidth, height));
        label.setPosition(createPosition(0, topMm));
        return label;
    }

    private FormeLayoutBuildResult buildLayout(FormeBuildContext context, String normalPlt, String reversePlt,
                                               List<FormeGenerationRequest.Mark> marks) {
        FormeGenerationRequest.Margin margin = new FormeGenerationRequest.Margin();
        margin.setLeft(LABEL_WIDTH_MM);
        margin.setTop(0);
        margin.setRight(0);
        margin.setBottom(0);

        FormeLayoutBuildResult layout = new FormeLayoutBuildResult();
        layout.setMargin(margin);
        layout.setMarks(marks);
        layout.setAnchorPoints(List.of());
        layout.setOutputs(buildDefaultOutputs(supportMode(), context, normalPlt, reversePlt));
        layout.setUploadPath("printingplate/");
        return layout;
    }
}
