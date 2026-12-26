package com.mes.application.command.typesetting;

import com.mes.application.command.api.req.FormeGenerationRequest.Line;
import com.mes.application.command.api.req.FormeGenerationRequest.MachiningItem;
import com.mes.application.command.api.req.FormeGenerationRequest.MachiningParam;
import com.mes.application.command.api.req.FormeGenerationRequest.Point;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningItem;
import com.mes.application.command.typesetting.enums.MachiningCompType;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.service.BoardPacking;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import org.apache.commons.lang3.StringUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.REMAINDER_BOARD;

/** SP12 折叠线使用印版坐标，SP10 反面开槽使用零件局部坐标。 */
final class NormalizedBackSlot {
    private NormalizedBackSlot() {
    }

    static Set<String> ordersWithoutFolds(String manufacturerMetaId, Collection<OrderInfo> orders) {
        Set<String> ids = new LinkedHashSet<>();
        for (OrderInfo order : orders) {
            if (order.getLogisticsCarrierInfo() == null) {
                continue;
            }
            String factory = order.getManufacturerInfo() == null ? order.getManufacturerId()
                    : StringUtils.defaultIfBlank(order.getManufacturerInfo().getId(), order.getManufacturerId());
            if (StringUtils.isNotBlank(factory) && !factory.equals(manufacturerMetaId)) {
                continue;
            }
            String preset = order.getLogisticsCarrierInfo().getPresetType();
            if ("CUSTOM".equalsIgnoreCase(preset) || "DOOR_2_DOOR".equalsIgnoreCase(preset)) {
                ids.add(order.getOrderId());
            }
        }
        return ids;
    }

    static GlobalMachining full(GlobalMachining configured, TypesettingResultInfo board, BigDecimal leftMm,
                                Set<String> withoutFolds, Supplier<BigDecimal> legacyRemainderHeight) {
        if (withoutFolds.contains(board.getOrderId())) {
            return configured;
        }
        if (REMAINDER_BOARD.equals(board.getBoardType())) {
            board.setBackFold(BoardPacking.remainderFold(board));
        } else if (board.getBackFold() == null) {
            // 仅历史满版需要回查原排版批次来恢复折法。
            board.setBackFold(BackFold.forFullBoard(legacyRemainderHeight.get()));
        }
        List<Line> lines = new ArrayList<>();
        addLines(lines, board, board.getBackFold(), leftMm, BigDecimal.ZERO);
        return withFolds(configured, lines);
    }

    static GlobalMachining ganged(GlobalMachining configured, List<GangedFormeSection> sections,
                                  List<TypesettingResultInfo> sources, BigDecimal leftMm, Set<String> withoutFolds) {
        Map<String, TypesettingResultInfo> byId = sources.stream()
                .collect(Collectors.toMap(TypesettingResultInfo::getId, Function.identity()));
        List<Line> lines = new ArrayList<>();
        for (GangedFormeSection section : sections) {
            TypesettingResultInfo source = byId.get(section.sourceResultId());
            if (source == null || source.getElement() == null) {
                throw new IllegalArgumentException("拼版缺少来源残版或原板尺寸：" + section.sourceResultId());
            }
            if (withoutFolds.contains(section.orderId())) {
                continue;
            }
            addLines(lines, source, BoardPacking.remainderFold(source), leftMm, section.topMm());
        }
        return withFolds(configured, lines);
    }

    static List<MachiningItem> procedureSlots(Collection<ProductionPiece> pieces) {
        List<MachiningItem> items = new ArrayList<>();
        for (ProductionPiece piece : pieces) {
            String pieceId = piece.getId();
            var flow = piece.getProcedureFlow();
            if (pieceId == null || pieceId.isBlank() || flow == null || flow.getNodes() == null) {
                continue;
            }
            // 同一零件的多组槽线合并到一个 param，不跨零件去重，也不叠加拼版偏移。
            Set<Line> lines = new LinkedHashSet<>();
            for (var node : flow.getNodes()) {
                if (node == null || !"反面开槽".equals(node.getNodeName()) || node.getParamConfigs() == null) {
                    continue;
                }
                for (var config : node.getParamConfigs()) {
                    var param = config == null ? null : config.getParam();
                    if (param != null && "LINES".equals(param.get("type"))) {
                        addSlotLines(lines, param.get("lines"), pieceId);
                    }
                }
            }
            if (!lines.isEmpty()) {
                MachiningItem item = new MachiningItem();
                item.setCompId(pieceId);
                item.setCompType(MachiningCompType.SLOT.getCode());
                item.setMachiningType("SLOT");
                item.setKnife("SP10");
                item.setParam(lineParam(List.copyOf(lines)));
                items.add(item);
            }
        }
        return items;
    }

    private static void addSlotLines(Set<Line> lines, Object value, String pieceId) {
        if (!(value instanceof List<?> segments) || segments.isEmpty()) {
            throw new IllegalArgumentException("反面开槽缺少线段：" + pieceId);
        }
        for (Object segment : segments) {
            if (!(segment instanceof Map<?, ?> line)) {
                throw new IllegalArgumentException("反面开槽线段格式错误：" + pieceId);
            }
            Line slot = new Line();
            slot.setStart(slotPoint(line.get("start"), pieceId));
            slot.setEnd(slotPoint(line.get("end"), pieceId));
            lines.add(slot);
        }
    }

    private static Point slotPoint(Object value, String pieceId) {
        if (!(value instanceof Map<?, ?> point)) {
            throw new IllegalArgumentException("反面开槽缺少端点：" + pieceId);
        }
        return point(toMm(point.get("x"), pieceId), toMm(point.get("y"), pieceId));
    }

    private static BigDecimal toMm(Object value, String pieceId) {
        // 兼容 MongoDB 数值和导出的扩展 JSON，避免经由 float 丢失小数精度。
        Object cm = value instanceof Map<?, ?> decimal ? decimal.get("$numberDecimal") : value;
        try {
            return new BigDecimal(String.valueOf(cm)).movePointRight(1);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("反面开槽坐标无效：" + pieceId, ex);
        }
    }

    private static void addLines(List<Line> lines, TypesettingResultInfo board, BackFold fold,
                                 BigDecimal leftMm, BigDecimal topMm) {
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
            // 按本面原图在印版上的实际左缘定位，镜像由算法处理。纵向拼版保留来源板的分段偏移。
            Line line = new Line();
            if (vertical) {
                BigDecimal x = leftMm.add(offset);
                line.setStart(point(x, topMm));
                line.setEnd(point(x, topMm.add(element.getHeight())));
            } else {
                BigDecimal y = topMm.add(offset);
                line.setStart(point(leftMm, y));
                line.setEnd(point(leftMm.add(element.getWidth()), y));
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

    private static MachiningParam lineParam(List<Line> lines) {
        MachiningParam param = new MachiningParam();
        param.setType("LINES");
        param.setLines(lines);
        return param;
    }

    private static GlobalMachining withFolds(GlobalMachining configured, List<Line> folds) {
        if (folds.isEmpty()) {
            return configured;
        }
        GlobalMachiningItem item = new GlobalMachiningItem();
        item.setMachiningType("CUTTING");
        item.setKnife("SP12");
        item.setParams(List.of(lineParam(folds)));

        // 配置是跨订单共享的，每次制版独立追加，重试时不会累加上一次的开背线。
        GlobalMachining machining = new GlobalMachining();
        List<GlobalMachiningItem> items = new ArrayList<>(configured.getItems());
        items.add(item);
        machining.setItems(items);
        return machining;
    }
}
