package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

@Service
public class CaifuA30LargeBoardLayoutBuildService extends CaifuLayoutBuildService {
    private static final int EXPAND_TOP_MM = 5;
    private static final int EXPAND_BOTTOM_MM = 5;
    private static final int EXPAND_LEFT_MM = 9;
    private static final int EXPAND_RIGHT_MM = 4;

    private static final int MARK_A_WIDTH_MM = 3;
    private static final int MARK_B_WIDTH_MM = 8;
    private static final int MARK_B_HEIGHT_MM = 3;
    private static final int MARK_B_OFFSET_UP_MM = 430;

    public CaifuA30LargeBoardLayoutBuildService(OssTagUploadService ossTagUploadService) {
        super(ossTagUploadService);
    }

    @Override
    public TypesettingLayoutMode supportMode() {
        return TypesettingLayoutMode.XY_CUTTING_AUX_LINE_CAIFU_A30_LARGE_BOARD;
    }

    @Override
    public FormeLayoutBuildResult build(FormeBuildContext context) {
        int expandedWidth = context.getNestedWidth().intValue() + EXPAND_LEFT_MM + EXPAND_RIGHT_MM;
        double expandedHeight = context.getNestedHeight().doubleValue() + EXPAND_TOP_MM + EXPAND_BOTTOM_MM;
        Set<Integer> markBYs = resolveMarkBYs(context, expandedHeight);

        FormeLayoutBuildResult result = new FormeLayoutBuildResult();
        FormeGenerationRequest.Margin margin = new FormeGenerationRequest.Margin();
        margin.setLeft(EXPAND_LEFT_MM);
        margin.setTop(EXPAND_TOP_MM);
        margin.setRight(EXPAND_RIGHT_MM);
        margin.setBottom(EXPAND_BOTTOM_MM);
        result.setMargin(margin);

        String tagUploadSubDir = buildTagUploadSubDir(context);
        String elementA = ossTagUploadService.uploadTagPng(
                context.getBusinessId(),
                createBlackPng(MARK_A_WIDTH_MM, (int) Math.ceil(expandedHeight)),
                tagUploadSubDir
        );
        String elementB = ossTagUploadService.uploadTagPng(
                context.getBusinessId(),
                createBlackPng(MARK_B_WIDTH_MM, MARK_B_HEIGHT_MM),
                tagUploadSubDir
        );

        List<FormeGenerationRequest.Mark> marks = new ArrayList<>();
        marks.add(createMark(elementA, MARK_A_WIDTH_MM, expandedHeight, expandedWidth - MARK_A_WIDTH_MM, 0));
        for (int y : markBYs) {
            marks.add(createMark(elementB, MARK_B_WIDTH_MM, MARK_B_HEIGHT_MM, 0, y));
        }

        if (context.getTypesettingInfo() != null) {
            LinkedHashMap<String, String> markFiles = new LinkedHashMap<>();
            markFiles.put("elementA", elementA);
            markFiles.put("elementB", elementB);
            context.getTypesettingInfo().setMarks(markFiles);
        }

        result.setMarks(marks);
        result.setAnchorPoints(Collections.emptyList());
        result.setOutputs(buildDefaultOutputs(supportMode(), context));
        result.setUploadPath("forme/" + context.getBusinessId() + "/");
        return result;
    }

    private Set<Integer> resolveMarkBYs(FormeBuildContext context, double expandedHeight) {
        List<NestedSvgPlacement> placements = context.getNestedSvgPlacements();
        if (placements == null) {
            throw new IllegalArgumentException("裁赋 A30 大板缺少 nestedSvg 子图位置，无法定位辅助线");
        }
        Set<Integer> ys = new TreeSet<>();
        double bottom = Double.NEGATIVE_INFINITY;
        for (NestedSvgPlacement placement : placements) {
            addMarkBY(ys, placement.centerY(), expandedHeight);
            bottom = Math.max(bottom, placement.bottom());
        }
        if (!placements.isEmpty()) {
            addMarkBY(ys, bottom, expandedHeight);
        }
        return ys;
    }

    private void addMarkBY(Set<Integer> ys, double originalY, double expandedHeight) {
        // 原图与外扩印版均向下为正。B 的左上角在外扩后的参考线上方 430mm。
        double y = originalY + EXPAND_TOP_MM - MARK_B_OFFSET_UP_MM;
        long roundedY = Math.round(y);
        if (y >= 0 && y + MARK_B_HEIGHT_MM <= expandedHeight && roundedY + MARK_B_HEIGHT_MM <= expandedHeight) {
            ys.add((int) roundedY);
        }
    }
}
