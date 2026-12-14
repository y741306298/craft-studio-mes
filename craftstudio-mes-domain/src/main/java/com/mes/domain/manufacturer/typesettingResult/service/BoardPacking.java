package com.mes.domain.manufacturer.typesettingResult.service;

import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.vo.BoardParcel;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.FULL_BOARD;
import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.NORMALIZED_BOARD_HEIGHTS_MM;
import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.REMAINDER_BOARD;
import static com.mes.domain.manufacturer.typesettingResult.enums.BackFold.THICKNESS_MM;

/** 同一订单只有一种满版。折法优先，其次箱数，再优先装满前箱。 */
public final class BoardPacking {
    public static final List<Integer> WIDTHS_MM = List.of(1200, 1000);
    private static final int MAX_SUM_MM = 2000;
    private static final int BOX_LENGTH_STEP_MM = 5;

    private BoardPacking() {
    }

    public record Item(TypesettingResultInfo board, BackFold fold) {
    }

    public record Box(BoardParcel parcel, List<Item> items) {
    }

    /** 按实际回调中的来源板逐张计数。规划成功前不修改来源记录，也不领取包裹号。 */
    public static List<Box> plan(List<TypesettingResultInfo> boards) {
        var full = boards.stream().filter(b -> FULL_BOARD.equals(b.getBoardType())).toList();
        if (full.isEmpty()) {
            throw new IllegalArgumentException("满版装箱缺少满版");
        }
        var base = full.getFirst().getElement();
        for (var board : boards) {
            var size = board.getElement();
            if (size == null || size.getWidth() == null || size.getHeight() == null || size.getHeight().signum() <= 0
                    || WIDTHS_MM.stream().noneMatch(w -> size.getWidth().compareTo(BigDecimal.valueOf(w)) == 0)) {
                throw new IllegalArgumentException("装箱要求原板宽度为 1000 或 1200 mm、高度为正数：" + board.getTemplateCode());
            }
        }
        int width = base.getWidth().intValueExact();
        BigDecimal height = base.getHeight();
        if (NORMALIZED_BOARD_HEIGHTS_MM.stream().noneMatch(h -> height.compareTo(BigDecimal.valueOf(h)) == 0)
                || full.stream().anyMatch(b -> b.getElement().getWidth().compareTo(base.getWidth()) != 0
                || b.getElement().getHeight().compareTo(height) != 0)) {
            throw new IllegalArgumentException("同一订单的满版必须为同一种标准规格");
        }

        // 有残版时合计实际层数，只有一张满版且无残版时才必须四折。
        int maxLength = MAX_SUM_MM - width - LayerPacking.MIN_LAYERS * THICKNESS_MM;
        BackFold fullFold = boards.size() == 1 ? BackFold.FOUR
                : fit(height, BackFold.TWO, maxLength);
        int foldedLength = fullFold.foldedLengthMm(height);
        List<Item> items = new ArrayList<>(boards.size());
        for (var board : full) {
            items.add(new Item(board, fullFold));
        }
        for (var board : boards) {
            if (FULL_BOARD.equals(board.getBoardType())) {
                continue;
            }
            if (!REMAINDER_BOARD.equals(board.getBoardType())) {
                throw new IllegalArgumentException("未知装箱板型：" + board.getBoardType());
            }
            var size = board.getElement();
            if (size.getWidth().compareTo(base.getWidth()) > 0) {
                throw new IllegalArgumentException("残版宽度 " + size.getWidth() + " 超过满版宽度 " + width);
            }
            BigDecimal h = size.getHeight();
            BackFold minimum = BackFold.forRemainder(h, false);
            // 一张二折满版加一张不折残版仅三层，残版再折一次即可满足四层。
            if (boards.size() == 2 && fullFold == BackFold.TWO && minimum == BackFold.NONE) {
                minimum = BackFold.TWO;
            }
            items.add(new Item(board, fit(h, minimum, foldedLength)));
        }
        // 仅箱长取标准尺寸，残版不能借用箱内余量。按实际箱长计算可堆叠层数。
        int boxLength = Math.ceilDiv(foldedLength, BOX_LENGTH_STEP_MM) * BOX_LENGTH_STEP_MM;
        return distribute(items, boxLength, width);
    }

    private static BackFold fit(BigDecimal height, BackFold minimum, int maxLength) {
        for (BackFold fold : BackFold.values()) {
            if (fold.layers() >= minimum.layers() && fold.foldedLengthMm(height) <= maxLength) {
                return fold;
            }
        }
        throw new IllegalArgumentException("原板高度 " + height + " 四折后仍超过允许长度 " + maxLength + " mm");
    }

    private static List<Box> distribute(List<Item> items, int length, int width) {
        // 按层数分队列，同层的满版排在残版前面，回填时保留各自的原板身份。
        List<ArrayDeque<Item>> queues = List.of(new ArrayDeque<>(), new ArrayDeque<>(),
                new ArrayDeque<>(), new ArrayDeque<>());
        for (Item item : items) {
            queues.get(item.fold().layers() - 1).add(item);
        }
        int capacity = (MAX_SUM_MM - length - width) / THICKNESS_MM;
        var loads = LayerPacking.split(queues.stream().mapToInt(ArrayDeque::size).toArray(), capacity);
        List<Box> boxes = new ArrayList<>(loads.size());
        for (int[] load : loads) {
            List<Item> contents = new ArrayList<>();
            int fullCount = 0;
            int layers = 0;
            for (int i = load.length - 1; i >= 0; i--) {
                for (int j = 0; j < load[i]; j++) {
                    Item item = queues.get(i).removeFirst();
                    contents.add(item);
                    layers += item.fold().layers();
                    if (FULL_BOARD.equals(item.board().getBoardType())) {
                        fullCount++;
                    }
                }
            }
            var parcel = new BoardParcel(boxes.size() + 1, loads.size(), length, width, layers * THICKNESS_MM,
                    fullCount, contents.size() - fullCount, null);
            boxes.add(new Box(parcel, List.copyOf(contents)));
        }
        return List.copyOf(boxes);
    }
}
