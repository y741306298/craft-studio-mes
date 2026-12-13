package com.mes.application.command.typesetting;

import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningItem;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningParam;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Line;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Point;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.piliofpala.craftstudio.shared.domain.graphics.vo.Size3D;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.REMAINDER_BOARD;

/** 将自动排版时确定的折叠方案转换为规范化印版的全局开背线。 */
final class NormalizedBackSlot {
    private NormalizedBackSlot() {
    }

    static void plan(List<TypesettingResultInfo> boards) {
        // singleBoard 表示整单只有一个零件，这里的单张规则按实际排版结果数判断。
        boolean singleResult = boards.size() == 1;
        // 同批出现多张残版时，满版参考最高的一张，各残版分别按自身高度处理。
        BigDecimal remainderHeight = boards.stream()
                .filter(board -> REMAINDER_BOARD.equals(board.getBoardType()))
                .map(board -> board.getElement().getHeight())
                .max(BigDecimal::compareTo).orElse(null);
        for (TypesettingResultInfo board : boards) {
            board.setBackFold(REMAINDER_BOARD.equals(board.getBoardType())
                    ? BackFold.forRemainder(board.getElement().getHeight(), singleResult)
                    : BackFold.forFullBoard(remainderHeight));
        }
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
        BigDecimal thickness = fold == BackFold.TWO ? null : thicknessMm(board);
        for (BigDecimal offset : fold.slotOffsetsMm(element.getHeight(), thickness)) {
            // compbus 同宽纵向拼版，原板 x 不变。分组图形高度可能不含留白，不能替代原板高度。
            BigDecimal y = topMm.add(offset);
            Line line = new Line();
            line.setStart(point(BigDecimal.ZERO, y));
            line.setEnd(point(element.getWidth(), y));
            lines.add(line);
        }
    }

    private static BigDecimal thicknessMm(TypesettingResultInfo board) {
        var material = board.getMaterialConfig();
        if (material == null) {
            return null;
        }
        Size3D size;
        try {
            size = material.getUsageSize3D();
        } catch (NullPointerException missingSize) {
            // 旧版共享模型直接调用 usageSize3D.clone()，尺寸缺失时会抛出空指针异常。
            return null;
        }
        Number depth = size == null ? null : size.getDepth();
        return depth == null ? null : new BigDecimal(depth.toString()).movePointRight(1);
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
