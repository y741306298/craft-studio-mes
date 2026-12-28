package com.mes.application.command.typesetting;

import com.mes.application.command.api.req.FormeGenerationRequest.Line;
import com.mes.application.command.api.req.FormeGenerationRequest.MachiningParam;
import com.mes.application.command.api.req.FormeGenerationRequest.Point;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningItem;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Margin;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

final class NormalizedCutting {
    private static final BigDecimal BORDER_GAP_MM = BigDecimal.valueOf(3);

    private NormalizedCutting() {
    }

    /** 正面从左缘起切，反面沿印版右缘镜像，确保两面都保留 Mark。 */
    static GlobalMachining withLayoutBorder(GlobalMachining configured, TypesettingElement element,
                                           Margin margin, boolean mirror) {
        BigDecimal width = BackFold.stockWidthMm(element.getWidth());
        BigDecimal height = element.getHeight();
        if (height.compareTo(BORDER_GAP_MM) <= 0) {
            throw new IllegalArgumentException("SP3 外框高度必须大于 " + BORDER_GAP_MM + " mm");
        }
        BigDecimal right = mirror ? margin.left().add(element.getWidth()).add(margin.right()) : width;
        BigDecimal left = mirror ? right.subtract(width) : BigDecimal.ZERO;
        BigDecimal top = margin.top();
        BigDecimal bottom = top.add(height);

        // 从每条边的两端各切相同长度，在整张印版的外框上居中留桥。
        BigDecimal horizontal = width.subtract(BORDER_GAP_MM).divide(BigDecimal.TWO);
        BigDecimal vertical = height.subtract(BORDER_GAP_MM).divide(BigDecimal.TWO);
        return withLines(configured, "SP3", List.of(
                line(left, top, left.add(horizontal), top),
                line(right.subtract(horizontal), top, right, top),
                line(right, top, right, top.add(vertical)),
                line(right, bottom.subtract(vertical), right, bottom),
                line(right, bottom, right.subtract(horizontal), bottom),
                line(left.add(horizontal), bottom, left, bottom),
                line(left, bottom, left, bottom.subtract(vertical)),
                line(left, top.add(vertical), left, top)));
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
