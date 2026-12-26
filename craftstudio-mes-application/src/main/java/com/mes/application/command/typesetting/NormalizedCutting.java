package com.mes.application.command.typesetting;

import com.mes.application.command.api.req.FormeGenerationRequest.Line;
import com.mes.application.command.api.req.FormeGenerationRequest.MachiningParam;
import com.mes.application.command.api.req.FormeGenerationRequest.Point;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningItem;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Margin;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

final class NormalizedCutting {
    private NormalizedCutting() {
    }

    /** 每面沿扩边前的整张排版结果切一圈，拼版内部各段不单独切框。 */
    static GlobalMachining withLayoutBorder(GlobalMachining configured, TypesettingElement element, Margin margin) {
        BigDecimal left = margin.left();
        BigDecimal top = margin.top();
        BigDecimal right = left.add(element.getWidth());
        BigDecimal bottom = top.add(element.getHeight());
        return withLines(configured, "SP3", List.of(
                line(left, top, right, top),
                line(right, top, right, bottom),
                line(right, bottom, left, bottom),
                line(left, bottom, left, top)));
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
