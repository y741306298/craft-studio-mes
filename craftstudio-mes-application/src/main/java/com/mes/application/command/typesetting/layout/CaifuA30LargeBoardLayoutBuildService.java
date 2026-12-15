package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

@Service
public class CaifuA30LargeBoardLayoutBuildService extends CaifuLayoutBuildService {
    private static final int EXPAND_LEFT_MM = 9;
    private static final int EXPAND_RIGHT_MM = 4;

    private static final int MARK_A_WIDTH_MM = 3;
    private static final int MARK_B_WIDTH_MM = 8;
    private static final int MARK_B_HEIGHT_MM = 3;
    private static final int MARK_B_OFFSET_UP_MM = 425;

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
        double boardHeight = context.getNestedHeight().doubleValue();
        Set<Integer> markBYs = resolveMarkBYs(context, boardHeight);

        FormeLayoutBuildResult result = new FormeLayoutBuildResult();
        FormeGenerationRequest.Margin margin = new FormeGenerationRequest.Margin();
        margin.setLeft(EXPAND_LEFT_MM);
        margin.setTop(0);
        margin.setRight(EXPAND_RIGHT_MM);
        margin.setBottom(0);
        result.setMargin(margin);

        String tagUploadSubDir = buildTagUploadSubDir(context);
        String elementA = ossTagUploadService.uploadTagPng(
                context.getBusinessId(),
                createBlackPng(MARK_A_WIDTH_MM, (int) Math.ceil(boardHeight)),
                tagUploadSubDir
        );
        String elementB = ossTagUploadService.uploadTagPng(
                context.getBusinessId(),
                createBlackPng(MARK_B_WIDTH_MM, MARK_B_HEIGHT_MM),
                tagUploadSubDir
        );

        List<FormeGenerationRequest.Mark> marks = new ArrayList<>();
        marks.add(createMark(elementA, MARK_A_WIDTH_MM, boardHeight, expandedWidth - MARK_A_WIDTH_MM, 0));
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

    private Set<Integer> resolveMarkBYs(FormeBuildContext context, double boardHeight) {
        Set<Integer> ys = new TreeSet<>();
        TypesettingElement element = context.getTypesettingInfo() == null ? null : context.getTypesettingInfo().getElement();
        TypesettingElement.GridLines grid = element == null ? null : element.getGridLines();
        if (grid != null && grid.getYs() != null) {
            for (Double y : grid.getYs()) {
                if (y != null && Double.isFinite(y)) {
                    addMarkBY(ys, y, boardHeight);
                }
            }
        }
        // 无网格线时仍以印版底边为参考，已有底边时按最终坐标去重。
        addMarkBY(ys, boardHeight, boardHeight);
        return ys;
    }

    private void addMarkBY(Set<Integer> ys, double referenceY, double boardHeight) {
        double y = referenceY - MARK_B_OFFSET_UP_MM;
        long roundedY = Math.round(y);
        if (y >= 0 && y + MARK_B_HEIGHT_MM <= boardHeight && roundedY + MARK_B_HEIGHT_MM <= boardHeight) {
            ys.add((int) roundedY);
        }
    }
}
