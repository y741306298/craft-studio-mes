package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.typesetting.enums.FormeGenerationElementType;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.domain.delivery.packagingBox.service.PackagingBoxService;
import com.mes.domain.manufacturer.printingPlate.vo.PrintSource;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.BoardParcel;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.NormalizedLabel;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 规范化印版标签条及算法输出配置。 */
@Component
public class NormalizedFormeLayoutBuildService extends AbstractLayoutModeBuildService {
    public static final int LABEL_WIDTH_MM = 15;
    private static final int ANCHOR_INSET_MM = 1;
    private final PackagingBoxService packagingBoxService;
    private final TypesettingResultService results;
    private final QrLayoutRedoResolver redoResolver;

    public NormalizedFormeLayoutBuildService(PackagingBoxService packagingBoxService, TypesettingResultService results,
                                             QrLayoutRedoResolver redoResolver) {
        this.redoResolver = redoResolver;
        this.packagingBoxService = packagingBoxService;
        this.results = results;
    }

    @Override
    public TypesettingLayoutMode supportMode() {
        return TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING;
    }

    @Override
    public FormeLayoutBuildResult build(FormeBuildContext context) {
        TypesettingResultInfo resultInfo = (TypesettingResultInfo) context.getTypesettingInfo();
        String normalPlt = context.getPlateNameSupplier().get();
        String reversePlt = context.getPlateNameBBSupplier().get();
        var parcel = resultInfo.getBoardParcel();
        Integer position = 1;
        boolean remainder = TypesettingResult.REMAINDER_BOARD.equals(resultInfo.getBoardType());
        if (hasBox(parcel) && remainder && parcel.remainderCount() == 1) {
            position = parcel.boardCount();
        } else if (hasBox(parcel) && (remainder ? parcel.remainderCount() : parcel.fullCount()) > 1) {
            position = results.parcelBoardPositions(resultInfo.getManufacturerMetaId(), List.of(resultInfo.getOrderId()),
                    List.of(resultInfo.getParcelNumber())).get(PrintSource.frontId(resultInfo.getId()));
        }
        NormalizedLabel label = new NormalizedLabel(
                labelText(resultInfo.getParcelNumber(), resultInfo.getOrderId(), resultInfo.getTemplateCode(),
                        boxLabel(parcel, position, resultInfo.getManufacturerMetaId(), new HashMap<>())),
                normalPlt, redoResolver.hasRedoProductionPiece(resultInfo));
        resultInfo.setNormalizedLabels(Map.of("elementF", label));
        var mark = renderLabel(context, label, context.getNestedHeight(), BigDecimal.ZERO);
        return buildLayout(context, normalPlt, reversePlt, List.of(mark));
    }

    public FormeLayoutBuildResult buildGanged(FormeBuildContext context, List<GangedFormeSection> sections,
                                              List<TypesettingResultInfo> sources) {
        // 合版中各来源的标签独立判断，避免把正常残版也标为重做。
        Set<String> redoIds = sources.stream().filter(redoResolver::hasRedoProductionPiece)
                .map(TypesettingResultInfo::getId).collect(Collectors.toSet());
        String normalPlt = context.getPlateNameSupplier().get();
        String reversePlt = context.getPlateNameBBSupplier().get();
        GangedFormeSection top = sections.stream().min(Comparator.comparing(GangedFormeSection::topMm)).orElseThrow();
        String manufacturerId = context.getTypesettingInfo().getManufacturerMetaId();
        Map<String, String> names = new HashMap<>();
        // 同箱仅一张残版时它一定排在最后。多张时一次取回各来源箱的顺序，不能按 SVG 分段顺序重排。
        var multiple = sections.stream().filter(s -> hasBox(s.boardParcel()) && s.boardParcel().remainderCount() > 1)
                .toList();
        Map<String, Integer> positions = multiple.isEmpty() ? Map.of() : results.parcelBoardPositions(manufacturerId,
                multiple.stream().map(GangedFormeSection::orderId).distinct().toList(),
                multiple.stream().map(GangedFormeSection::parcelNumber).distinct().toList());
        var result = (TypesettingResultInfo) context.getTypesettingInfo();
        Map<String, NormalizedLabel> labels = new HashMap<>();
        for (int i = 0; i < sections.size(); i++) {
            var section = sections.get(i);
            var parcel = section.boardParcel();
            Integer position = positions.get(section.sourceResultId());
            if (parcel != null && parcel.remainderCount() == 1) {
                position = parcel.boardCount();
            }
            String text = labelText(section.parcelNumber(), section.orderId(), section.templateCode(),
                    boxLabel(parcel, position, manufacturerId, names));
            labels.put(result.gangingMarkKey(section, i), new NormalizedLabel(text,
                    section == top ? normalPlt : null, redoIds.contains(section.sourceResultId())));
        }
        result.setNormalizedLabels(labels);
        return buildLayout(context, normalPlt, reversePlt, renderSections(context, sections, labels));
    }

    /** 单面占位没有反面标签，按来源匹配正面内容，使用反面分段的实际尺寸。 */
    public FormeLayoutBuildResult buildMirror(FormeBuildContext context, List<GangedFormeSection> sections,
                                               Map<String, NormalizedLabel> frontLabels) {
        var marks = sections == null || sections.isEmpty()
                ? List.of(renderLabel(context, frontLabels.get("elementF"), context.getNestedHeight(), BigDecimal.ZERO))
                : renderSections(context, sections, frontLabels);
        return buildLayout(context, context.getPlateNameSupplier().get(), context.getPlateNameBBSupplier().get(), marks);
    }

    private List<FormeGenerationRequest.Mark> renderSections(FormeBuildContext context, List<GangedFormeSection> sections,
                                                              Map<String, NormalizedLabel> labels) {
        var result = (TypesettingResultInfo) context.getTypesettingInfo();
        List<FormeGenerationRequest.Mark> marks = new ArrayList<>(sections.size());
        for (var section : sections) {
            var label = labels.get(result.gangingMarkKey(section, marks.size()));
            marks.add(renderLabel(context, label, section.heightMm(), section.topMm()));
        }
        return marks;
    }

    private static boolean hasBox(BoardParcel parcel) {
        return parcel != null && StringUtils.isNotBlank(parcel.packagingBoxId());
    }

    private String boxLabel(BoardParcel parcel, Integer position, String manufacturerId, Map<String, String> names) {
        // 纯残版和历史记录可能没有箱规，保留其余标签内容。
        if (!hasBox(parcel)) {
            return "";
        }
        if (position == null || position < 1 || position > parcel.boardCount()) {
            throw new IllegalStateException("无法确定箱内印版序号，箱序：" + parcel.boxIndex());
        }
        String name = names.computeIfAbsent(parcel.packagingBoxId(), id -> {
            var box = packagingBoxService.findById(id);
            if (StringUtils.isBlank(manufacturerId) || !manufacturerId.equals(box.getManufacturerId())
                    || StringUtils.isBlank(box.getBoxName())) {
                throw new IllegalArgumentException("包装箱不属于本厂或缺少箱名：" + id);
            }
            return box.getBoxName();
        });
        return name + " " + position + "/" + parcel.boardCount();
    }

    private String labelText(Integer parcelNumber, String orderId, String templateCode, String boxName) {
        String box = boxName.isEmpty() ? "" : boxName + "  ";
        return "%s  %s%s  %s".formatted(parcelNumber, box, orderId, StringUtils.trimToEmpty(templateCode)).stripTrailing();
    }

    private FormeGenerationRequest.Mark renderLabel(FormeBuildContext context, NormalizedLabel content,
                                                     BigDecimal height, BigDecimal topMm) {
        if (content == null) {
            throw new IllegalStateException("缺少印版标签内容：" + context.getBusinessId());
        }
        String text = content.text();
        String pltName = content.pltName();
        var resultInfo = context.getTypesettingInfo();
        BigDecimal labelWidth = BigDecimal.valueOf(LABEL_WIDTH_MM);
        boolean mirror = PrintSource.isMirror(resultInfo.getId(), resultInfo.getTypesettingId());
        String qrData = null;
        if (pltName != null) {
            text += "  " + pltName;
            qrData = context.getQrDataUriGenerator().apply(pltName);
        }
        // 圆码渲染器先把每段文字倒转。整条翻转后文字恢复横向，二维码位于文字之后。
        RemoteImage horizontal = RemoteGraphics.png("CIRCLE_TAG", RemoteGraphics.params(
                "businessId", context.getBusinessId(), "manufacturerMetaId", resultInfo.getManufacturerMetaId(),
                "typesettingId", resultInfo.getTypesettingId(), "elementA", text,
                "qrDataUri", qrData, "normalizedSide", mirror ? "BACK" : "FRONT",
                "stripWidth", height, "tagContentMaxWidth", height, "stripHeight", labelWidth,
                "rotate180", true, "hasRedoProductionPiece", content.redo()));

        return placeLabel(context, RemoteGraphics.transform(horizontal, -90, 0).url(), height, topMm);
    }

    private FormeGenerationRequest.Mark placeLabel(FormeBuildContext context, String image, BigDecimal height,
                                                    BigDecimal topMm) {
        if (StringUtils.isBlank(image)) {
            throw new IllegalStateException("缺少印版标签，无法放置标记：" + context.getBusinessId());
        }
        var resultInfo = context.getTypesettingInfo();
        BigDecimal labelWidth = BigDecimal.valueOf(LABEL_WIDTH_MM);
        FormeGenerationRequest.Mark label = new FormeGenerationRequest.Mark();
        label.setImg(image);
        label.setSize(createSize(labelWidth, height));
        // Mark 的左上角按印版绝对坐标定位，正面紧贴原图左侧，反面紧贴原图右侧。
        var margin = context.getNormalizedMargin();
        BigDecimal labelX = PrintSource.isMirror(resultInfo.getId(), resultInfo.getTypesettingId())
                ? margin.left().add(context.getNestedWidth())
                : margin.left().subtract(labelWidth);
        int x = labelX.setScale(0, RoundingMode.HALF_UP).intValueExact();
        int y = margin.top().add(topMm).setScale(0, RoundingMode.HALF_UP).intValueExact();
        label.setPosition(createPosition(x, y));
        return label;
    }

    private FormeLayoutBuildResult buildLayout(FormeBuildContext context, String normalPlt, String reversePlt,
                                               List<FormeGenerationRequest.Mark> marks) {
        FormeLayoutBuildResult layout = new FormeLayoutBuildResult();
        layout.setMarks(marks);
        var info = (TypesettingResultInfo) context.getTypesettingInfo();
        var anchor = new FormeGenerationRequest.AnchorPoint();
        anchor.setImg("basetag-circle.png");
        anchor.setType(FormeGenerationElementType.ANCHOR_POINT_CIRCLE.getCode());
        anchor.setSvg("https://craftstudio-mes-test.oss-cn-hangzhou.aliyuncs.com/basetag/basetag-circle.svg");
        anchor.setSize(createSize(BigDecimal.ONE, BigDecimal.ONE));
        // 反面定位点以扩边后的画布右缘为基准，包含板材之外的补白。
        int x = ANCHOR_INSET_MM;
        if (PrintSource.isMirror(info.getId(), info.getTypesettingId())) {
            var margin = context.getNormalizedMargin();
            var canvasWidth = margin.left().add(context.getNestedWidth()).add(margin.right());
            x = canvasWidth.setScale(0, RoundingMode.HALF_UP).intValueExact() - ANCHOR_INSET_MM;
        }
        anchor.setPosition(createPosition(x, ANCHOR_INSET_MM));
        layout.setAnchorPoints(List.of(anchor));
        layout.setOutputs(buildDefaultOutputs(supportMode(), context, normalPlt, reversePlt));
        layout.setUploadPath("printingplate/");
        return layout;
    }
}
