package com.mes.application.command.typesetting;

import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningItem;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningParam;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Line;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Point;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 折叠开背和工艺开槽分别使用 SP12 和 SP21，坐标均以原板左上角为起点。 */
final class NormalizedBackSlot {
    private NormalizedBackSlot() {
    }

    static GlobalMachining full(GlobalMachining configured, TypesettingResultInfo board,
                                Map<String, ProductionPiece> pieces) {
        List<Line> lines = new ArrayList<>();
        addLines(lines, board, board.getBackFold(), BigDecimal.ZERO);
        return withSlots(configured, lines, procedureSlots(board, BigDecimal.ZERO, pieces));
    }

    static GlobalMachining ganged(GlobalMachining configured, List<GangedFormeSection> sections,
                                  List<TypesettingResultInfo> sources, Map<String, ProductionPiece> pieces) {
        Map<String, TypesettingResultInfo> byId = sources.stream()
                .collect(Collectors.toMap(TypesettingResultInfo::getId, Function.identity()));
        List<Line> lines = new ArrayList<>();
        List<GlobalMachiningParam> slots = new ArrayList<>();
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
            slots.addAll(procedureSlots(source, section.topMm(), pieces));
        }
        return withSlots(configured, lines, slots);
    }

    private static List<GlobalMachiningParam> procedureSlots(TypesettingResultInfo board, BigDecimal topMm,
                                                            Map<String, ProductionPiece> pieces) {
        // 排版只保留公共工艺前缀。优先读取本板实际零件，避免混排时遗漏开槽或套用其他板的参数。
        Set<GlobalMachiningParam> params = new LinkedHashSet<>();
        if (board.getTypesettingCells() != null) {
            for (var cell : board.getTypesettingCells()) {
                if (cell == null || cell.getSourceId() == null) {
                    continue;
                }
                ProductionPiece piece = pieces.get(cell.getSourceId());
                if (piece != null) {
                    addProcedureSlots(params, piece.getProcedureFlow(), topMm, board.getId());
                }
            }
        }
        if (params.isEmpty()) {
            addProcedureSlots(params, board.getProcedureFlow(), topMm, board.getId());
        }
        return List.copyOf(params);
    }

    private static void addProcedureSlots(Set<GlobalMachiningParam> params, ProcedureFlow flow,
                                          BigDecimal topMm, String boardId) {
        if (flow == null || flow.getNodes() == null) {
            return;
        }
        for (var node : flow.getNodes()) {
            if (node == null || !"反面开槽".equals(node.getNodeName()) || node.getParamConfigs() == null) {
                continue;
            }
            for (var config : node.getParamConfigs()) {
                var param = config == null ? null : config.getParam();
                if (param == null || !"LINES".equals(param.get("type"))) {
                    continue;
                }
                if (!(param.get("lines") instanceof List<?> lines) || lines.isEmpty()) {
                    throw new IllegalArgumentException("反面开槽缺少线段：" + boardId);
                }
                List<Line> converted = new ArrayList<>();
                for (Object value : lines) {
                    if (!(value instanceof Map<?, ?> line)) {
                        throw new IllegalArgumentException("反面开槽线段格式错误：" + boardId);
                    }
                    Line slot = new Line();
                    slot.setStart(slotPoint(line.get("start"), topMm, boardId));
                    slot.setEnd(slotPoint(line.get("end"), topMm, boardId));
                    converted.add(slot);
                }
                params.add(lineParam(converted));
            }
        }
    }

    private static Point slotPoint(Object value, BigDecimal topMm, String boardId) {
        if (!(value instanceof Map<?, ?> point)) {
            throw new IllegalArgumentException("反面开槽缺少端点：" + boardId);
        }
        return point(toMm(point.get("x"), boardId), toMm(point.get("y"), boardId).add(topMm));
    }

    private static BigDecimal toMm(Object value, String boardId) {
        // 兼容 MongoDB 数值和导出的扩展 JSON，避免经由 float 丢失小数精度。
        Object cm = value instanceof Map<?, ?> decimal ? decimal.get("$numberDecimal") : value;
        try {
            return new BigDecimal(String.valueOf(cm)).movePointRight(1);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("反面开槽坐标无效：" + boardId, ex);
        }
    }

    private static void addLines(List<Line> lines, TypesettingResultInfo board, BackFold fold, BigDecimal topMm) {
        if (fold == BackFold.NONE) {
            return;
        }
        var element = board.getElement();
        if (element == null || element.getWidth() == null || element.getWidth().signum() <= 0
                || element.getHeight() == null || element.getHeight().signum() <= 0) {
            throw new IllegalArgumentException("开背缺少有效的原板尺寸：" + board.getId());
        }
        boolean vertical = fold == BackFold.FOUR_VERTICAL;
        for (BigDecimal offset : fold.slotOffsetsMm(vertical ? element.getWidth() : element.getHeight())) {
            // 按来源板画布计算，分组的图形高度可能不含留白。纵向拼版只平移 y。
            Line line = new Line();
            if (vertical) {
                line.setStart(point(offset, topMm));
                line.setEnd(point(offset, topMm.add(element.getHeight())));
            } else {
                BigDecimal y = topMm.add(offset);
                line.setStart(point(BigDecimal.ZERO, y));
                line.setEnd(point(element.getWidth(), y));
            }
            lines.add(line);
        }
    }

    private static Point point(BigDecimal x, BigDecimal y) {
        Point point = new Point();
        point.setX(x);
        point.setY(y);
        return point;
    }

    private static GlobalMachiningParam lineParam(List<Line> lines) {
        GlobalMachiningParam param = new GlobalMachiningParam();
        param.setType("LINES");
        param.setLines(lines);
        return param;
    }

    private static GlobalMachiningItem slotItem(String knife, List<GlobalMachiningParam> params) {
        GlobalMachiningItem item = new GlobalMachiningItem();
        item.setMachiningType("SLOT");
        item.setKnife(knife);
        item.setParams(params);
        return item;
    }

    private static GlobalMachining withSlots(GlobalMachining configured, List<Line> folds,
                                             List<GlobalMachiningParam> slots) {
        if (folds.isEmpty() && slots.isEmpty()) {
            return configured;
        }
        // 配置是跨订单共享的，每次制版独立追加，重试时不会累加上一次的开背线。
        GlobalMachining machining = new GlobalMachining();
        List<GlobalMachiningItem> items = new ArrayList<>(configured.getItems());
        if (!folds.isEmpty()) {
            items.add(slotItem("SP12", List.of(lineParam(folds))));
        }
        if (!slots.isEmpty()) {
            items.add(slotItem("SP21", slots));
        }
        machining.setItems(items);
        return machining;
    }
}
