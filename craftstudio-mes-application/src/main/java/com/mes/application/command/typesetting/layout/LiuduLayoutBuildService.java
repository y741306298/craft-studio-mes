package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class LiuduLayoutBuildService extends CaifuLayoutBuildService {
    private static final int EXPAND_TOP_MM = 20;
    private static final int EXPAND_LEFT_MM = 21;
    private static final int EXPAND_RIGHT_MM = 11;

    private static final int ELEMENT_A_WIDTH_MM = 3;
    private static final int ELEMENT_A_X_MM = 8;
    private static final int ELEMENT_B_WIDTH_MM = 10;
    private static final int ELEMENT_B_FIRST_OFFSET_Y_MM = 70;
    private static final int ELEMENT_B_SECOND_OFFSET_Y_MM = 90;
    private static final int ELEMENT_C_WIDTH_MM = 5;
    private static final int ELEMENT_C_OFFSET_UP_MM = 510;
    private static final int ELEMENT_D_WIDTH_MM = 1;
    private static final int BLOCK_HEIGHT_MM = 10;
    private static final int TOP_REFERENCE_Y_MM = 10;

    public LiuduLayoutBuildService(OssTagUploadService ossTagUploadService) {
        super(ossTagUploadService);
    }

    /** XY切割-六渡大板模式构建器。 */
    @Override
    public TypesettingLayoutMode supportMode() {
        return TypesettingLayoutMode.XY_CUTTING_AUX_LINE_LIUDU_LARGE_BOARD;
    }

    @Override
    public FormeLayoutBuildResult build(FormeBuildContext context) {
        BigDecimal expandedHeight = context.getNestedHeight().add(BigDecimal.valueOf(EXPAND_TOP_MM));
        int pngHeight = expandedHeight.setScale(0, RoundingMode.CEILING).intValueExact();
        double bottomY = expandedHeight.doubleValue();
        // 印版接口使用左上角原点和整数坐标，右侧标记向下取整以留在版面内。
        int svgRightX = EXPAND_LEFT_MM + context.getNestedWidth().setScale(0, RoundingMode.FLOOR).intValueExact();
        int leftBX = EXPAND_LEFT_MM - ELEMENT_B_WIDTH_MM;
        int rightDX = svgRightX + EXPAND_RIGHT_MM - ELEMENT_D_WIDTH_MM;

        FormeLayoutBuildResult result = new FormeLayoutBuildResult();
        FormeGenerationRequest.Margin margin = new FormeGenerationRequest.Margin();
        margin.setLeft(EXPAND_LEFT_MM);
        margin.setTop(EXPAND_TOP_MM);
        margin.setRight(EXPAND_RIGHT_MM);
        margin.setBottom(0);
        result.setMargin(margin);

        String businessId = context.getBusinessId();
        String subDir = buildTagUploadSubDir(context);
        String elementA = ossTagUploadService.uploadTagPng(businessId, createBlackPng(ELEMENT_A_WIDTH_MM, pngHeight), subDir);
        String elementB = ossTagUploadService.uploadTagPng(businessId, createBlackPng(ELEMENT_B_WIDTH_MM, BLOCK_HEIGHT_MM), subDir);
        String elementC = ossTagUploadService.uploadTagPng(businessId, createBlackPng(ELEMENT_C_WIDTH_MM, BLOCK_HEIGHT_MM), subDir);
        String elementD = ossTagUploadService.uploadTagPng(businessId, createBlackPng(ELEMENT_D_WIDTH_MM, pngHeight), subDir);

        TypesettingInfo typesettingInfo = context.getTypesettingInfo();
        Set<Integer> elementBYs = new LinkedHashSet<>();
        Set<Integer> elementCYs = new LinkedHashSet<>();
        for (Double y : collectReferenceYs(typesettingInfo, bottomY)) {
            if (y == null || !Double.isFinite(y)) {
                continue;
            }
            addBlockY(elementCYs, y - ELEMENT_C_OFFSET_UP_MM, bottomY);
            addBlockY(elementBYs, y + ELEMENT_B_FIRST_OFFSET_Y_MM, bottomY);
            addBlockY(elementBYs, y + ELEMENT_B_SECOND_OFFSET_Y_MM, bottomY);
        }

        List<FormeGenerationRequest.Mark> marks = new ArrayList<>();
        for (int y : elementCYs) {
            marks.add(createMark(elementC, ELEMENT_C_WIDTH_MM, BLOCK_HEIGHT_MM, 0, y));
        }
        marks.add(createFullHeightMark(elementA, ELEMENT_A_WIDTH_MM, expandedHeight, ELEMENT_A_X_MM));
        for (int y : elementBYs) {
            marks.add(createMark(elementB, ELEMENT_B_WIDTH_MM, BLOCK_HEIGHT_MM, leftBX, y));
            marks.add(createMark(elementB, ELEMENT_B_WIDTH_MM, BLOCK_HEIGHT_MM, svgRightX, y));
        }
        marks.add(createFullHeightMark(elementD, ELEMENT_D_WIDTH_MM, expandedHeight, rightDX));

        if (typesettingInfo != null) {
            LinkedHashMap<String, String> markFiles = new LinkedHashMap<>();
            if (typesettingInfo.getMarks() != null) {
                markFiles.putAll(typesettingInfo.getMarks());
            }
            markFiles.put("elementA", elementA);
            markFiles.put("elementB", elementB);
            markFiles.put("elementC", elementC);
            markFiles.put("elementD", elementD);
            typesettingInfo.setMarks(markFiles);
        }

        result.setMarks(marks);
        result.setAnchorPoints(Collections.emptyList());
        result.setOutputs(buildDefaultOutputs(supportMode(), context));
        result.setUploadPath("forme/" + businessId + "/");
        return result;
    }

    private Set<Double> collectReferenceYs(TypesettingInfo typesettingInfo, double bottomY) {
        Set<Double> ys = new LinkedHashSet<>();
        ys.add((double) TOP_REFERENCE_Y_MM);
        TypesettingElement element = typesettingInfo == null ? null : typesettingInfo.getElement();
        if (element != null && element.getGridLines() != null && element.getGridLines().getYs() != null) {
            // 网格线的 y 原值与顶部、底部参考线一起用于计算标记偏移。
            ys.addAll(element.getGridLines().getYs());
        }
        ys.add(bottomY);
        return ys;
    }

    private void addBlockY(Set<Integer> positions, double y, double bottomY) {
        long roundedY = Math.round(y);
        if (y >= 0 && y + BLOCK_HEIGHT_MM <= bottomY && roundedY + BLOCK_HEIGHT_MM <= bottomY) {
            positions.add((int) roundedY);
        }
    }

    private FormeGenerationRequest.Mark createFullHeightMark(String img, int width, BigDecimal height, int x) {
        FormeGenerationRequest.Mark mark = new FormeGenerationRequest.Mark();
        mark.setImg(img);
        mark.setSize(createSize(BigDecimal.valueOf(width), height));
        mark.setPosition(createPosition(x, 0));
        return mark;
    }
}
