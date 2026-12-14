package com.mes.application.command.typesetting;

import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningItem;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningParam;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Line;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Point;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 将自动排版时确定的折叠方案转换为规范化印版的全局开背线。 */
final class NormalizedBackSlot {
    private NormalizedBackSlot() {
    }

    static GlobalMachining full(GlobalMachining configured, TypesettingResultInfo board) {
        List<Line> lines = new ArrayList<>();
        addLines(lines, board, board.getBackFold(), BigDecimal.ZERO);
        return withSlots(configured, lines);
    }

    static GlobalMachining ganged(GlobalMachining configured, List<GangedFormeSection> sections,
                                  List<TypesettingResultInfo> sources) {
        Map<String, TypesettingResultInfo> byId = sources.stream()
                .collect(Collectors.toMap(TypesettingResultInfo::getId, Function.identity()));
        List<Line> lines = new ArrayList<>();
        for (GangedFormeSection section : sections) {
            TypesettingResultInfo source = byId.get(section.sourceResultId());
            if (source == null || source.getElement() == null) {
                throw new IllegalArgumentException("拼版缺少来源残版或原板尺寸：" + section.sourceResultId());
            }
            BackFold fold = source.getBackFold();
            if (fold == null) {
                // 兼容上线前已经在待拼版队列中的来源板。
                fold = BackFold.forRemainder(source.getElement().getHeight(), "1/1".equals(source.getTemplateCode()));
            }
            addLines(lines, source, fold, section.topMm());
        }
        return withSlots(configured, lines);
    }

    private static void addLines(List<Line> lines, TypesettingResultInfo board, BackFold fold, BigDecimal topMm) {
        if (fold == BackFold.NONE) {
            return;
        }
        var element = board.getElement();
        if (element == null || element.getWidth() == null || element.getWidth().signum() <= 0) {
            throw new IllegalArgumentException("开背缺少有效的原板尺寸：" + board.getId());
        }
        for (BigDecimal offset : fold.slotOffsetsMm(element.getHeight())) {
            // compbus 同宽纵向拼版，原板 x 不变。分组图形高度可能不含留白，不能替代原板高度。
            BigDecimal y = topMm.add(offset);
            Line line = new Line();
            line.setStart(point(BigDecimal.ZERO, y));
            line.setEnd(point(element.getWidth(), y));
            lines.add(line);
        }
    }

    private static Point point(BigDecimal x, BigDecimal y) {
        Point point = new Point();
        point.setX(x);
        point.setY(y);
        return point;
    }

    private static GlobalMachining withSlots(GlobalMachining configured, List<Line> lines) {
        if (lines.isEmpty()) {
            return configured;
        }
        GlobalMachiningParam param = new GlobalMachiningParam();
        param.setType("LINES");
        param.setLines(lines);
        GlobalMachiningItem item = new GlobalMachiningItem();
        item.setMachiningType("SLOT");
        item.setKnife("SP11");
        item.setParams(List.of(param));

        // 配置是跨订单共享的，每次制版独立追加，重试时不会累加上一次的开背线。
        GlobalMachining machining = new GlobalMachining();
        List<GlobalMachiningItem> items = new ArrayList<>(configured.getItems());
        items.add(item);
        machining.setItems(items);
        return machining;
    }
}
