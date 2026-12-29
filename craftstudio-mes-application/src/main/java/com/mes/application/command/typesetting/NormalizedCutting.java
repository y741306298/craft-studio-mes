package com.mes.application.command.typesetting;

import com.mes.application.command.api.req.FormeGenerationRequest.Line;
import com.mes.application.command.api.req.FormeGenerationRequest.MachiningParam;
import com.mes.application.command.api.req.FormeGenerationRequest.Point;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningItem;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Margin;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

final class NormalizedCutting {
    static final BigDecimal BORDER_GAP_MM = BigDecimal.valueOf(3);

    private NormalizedCutting() {
    }

    /** 正面从左缘起切，反面沿印版右缘镜像，确保两面都保留 Mark。 */
    static GlobalMachining withLayoutBorder(GlobalMachining configured, TypesettingElement element,
                                           Margin margin, boolean mirror, List<GangedFormeSection> sections) {
        return layoutCuts(configured, element, margin, mirror, sections, false);
    }

    /** 按量拼版只切相邻子版的公共边，不切整板外周。 */
    static GlobalMachining withSectionSeparators(GlobalMachining configured, TypesettingElement element,
                                                Margin margin, boolean mirror, List<GangedFormeSection> sections) {
        if (sections.size() < 2) {
            return configured;
        }
        return layoutCuts(configured, element, margin, mirror, sections, true);
    }

    private static GlobalMachining layoutCuts(GlobalMachining configured, TypesettingElement element,
                                              Margin margin, boolean mirror, List<GangedFormeSection> sections,
                                              boolean separatorsOnly) {
        BigDecimal width = BackFold.stockWidthMm(element.getWidth());
        BigDecimal right = mirror ? margin.left().add(element.getWidth()).add(margin.right()) : width;
        BigDecimal left = mirror ? right.subtract(width) : BigDecimal.ZERO;
        BigDecimal top = margin.top();
        BigDecimal horizontal = width.subtract(BORDER_GAP_MM).divide(BigDecimal.TWO);
        BigDecimal gapLeft = left.add(horizontal);
        BigDecimal gapRight = right.subtract(horizontal);

        if (separatorsOnly) {
            List<Line> cuts = new ArrayList<>(2 * (sections.size() - 1));
            for (int i = 1; i < sections.size(); i++) {
                BigDecimal seam = margin.top().add(sections.get(i).topMm());
                addHorizontalCut(cuts, seam, left, right, gapLeft, gapRight);
            }
            return withLines(configured, "SP3", cuts);
        }

        // 整版只画一次顶边。此后每段的底边同时是下一段的顶边，公共边只走刀一次。
        int count = Math.max(1, sections.size());
        List<Line> lines = new ArrayList<>(6 * count + 2);
        lines.add(line(left, top, gapLeft, top));
        lines.add(line(gapRight, top, right, top));
        for (int i = 0; i < count; i++) {
            // heightMm 是图形包围盒高度，可能不含留白。以相邻画布起点和合拼图底部为界。
            BigDecimal end = i + 1 < count ? sections.get(i + 1).topMm() : element.getHeight();
            BigDecimal bottom = margin.top().add(end);
            BigDecimal height = bottom.subtract(top);
            if (height.compareTo(BORDER_GAP_MM) <= 0) {
                throw new IllegalArgumentException("SP3 第 " + (i + 1) + " 段外框高度必须大于 " + BORDER_GAP_MM + " mm");
            }
            BigDecimal vertical = height.subtract(BORDER_GAP_MM).divide(BigDecimal.TWO);
            BigDecimal gapTop = top.add(vertical);
            BigDecimal gapBottom = bottom.subtract(vertical);
            lines.add(line(right, top, right, gapTop));
            lines.add(line(right, gapBottom, right, bottom));
            addHorizontalCut(lines, bottom, left, right, gapLeft, gapRight);
            lines.add(line(left, bottom, left, gapBottom));
            lines.add(line(left, gapTop, left, top));
            top = bottom;
        }
        return withLines(configured, "SP3", lines);
    }

    private static void addHorizontalCut(List<Line> lines, BigDecimal y, BigDecimal left, BigDecimal right,
                                         BigDecimal gapLeft, BigDecimal gapRight) {
        lines.add(line(right, y, gapRight, y));
        lines.add(line(gapLeft, y, left, y));
    }

    static Line line(BigDecimal x1, BigDecimal y1, BigDecimal x2, BigDecimal y2) {
        Line line = new Line();
        line.setStart(point(x1, y1));
        line.setEnd(point(x2, y2));
        return line;
    }

    static Point point(BigDecimal x, BigDecimal y) {
        Point point = new Point();
        point.setX(x);
        point.setY(y);
        return point;
    }

    static MachiningParam lineParam(List<Line> lines) {
        MachiningParam param = new MachiningParam();
        param.setType("LINES");
        param.setLines(lines);
        return param;
    }

    static GlobalMachining withLines(GlobalMachining configured, String knife, List<Line> lines) {
        if (lines.isEmpty()) {
            return configured;
        }
        GlobalMachiningItem item = new GlobalMachiningItem();
        item.setMachiningType("CUTTING");
        item.setKnife(knife);
        item.setParams(List.of(lineParam(lines)));

        // 配置是跨订单共享的，每次制版独立追加，重试时不会累加上一次的切割线。
        GlobalMachining machining = new GlobalMachining();
        List<GlobalMachiningItem> items = new ArrayList<>(configured.getItems());
        items.add(item);
        machining.setItems(items);
        return machining;
    }
}
