package com.mes.domain.manufacturer.typesettingResult.service;

import com.mes.domain.delivery.packagingBox.entity.PackagingBox;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.vo.BoardParcel;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.FULL_BOARD;
import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.NORMALIZED_BOARD_HEIGHTS_MM;
import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.REMAINDER_BOARD;
import static com.mes.domain.manufacturer.typesettingResult.enums.BackFold.THICKNESS_MM;

/** 单板残版按四折后的尺寸选箱。含满版时折法优先，其次箱数，再优先装满前箱。 */
public final class BoardPacking {
    public static final List<Integer> WIDTHS_MM = List.of(1200, 1000);
    public static final int SINGLE_BOX_HEIGHT_MM = BackFold.FOUR.layers() * THICKNESS_MM;
    private static final int MAX_SUM_MM = 2000;
    private static final int BOX_LENGTH_STEP_MM = 5;

    private BoardPacking() {
    }

    public record Item(TypesettingResultInfo board, BackFold fold) {
    }

    public record Box(BoardParcel parcel, List<Item> items) {
    }

    private static final Comparator<BoardParcel> BY_BASE_SIZE = Comparator
            .comparingInt((BoardParcel p) -> p.lengthMm() * p.widthMm())
            .thenComparingInt(BoardParcel::lengthMm).thenComparingInt(BoardParcel::widthMm);

    /** 看来源版序，不能用拼版结果的 1/1 或本轮参与拼版的张数代替。 */
    public static boolean isSingleRemainder(TypesettingResultInfo source) {
        String code = source.getTemplateCode();
        return REMAINDER_BOARD.equals(source.getBoardType()) && ("1/1".equals(code)
                || ((code == null || code.isBlank()) && Boolean.TRUE.equals(source.getSingleBoard())));
    }

    /** 单板残版独占一箱。按箱底面积选箱，同一箱能装下两种折法时优先竖线。 */
    public static Box planSingleRemainder(TypesettingResultInfo board, List<PackagingBox> boxes) {
        var size = board.getElement();
        if (size == null || size.getWidth() == null || size.getWidth().signum() <= 0
                || size.getHeight() == null || size.getHeight().signum() <= 0) {
            throw new IllegalArgumentException("单板残版缺少有效的原板尺寸：" + board.getId());
        }
        BigDecimal width = size.getWidth();
        BigDecimal height = size.getHeight();
        List<Box> choices = new ArrayList<>();
        for (var box : boxes) {
            if (box.getHeight() == null || box.getHeight().compareTo(BigDecimal.valueOf(SINGLE_BOX_HEIGHT_MM)) != 0
                    || !wholeMm(box.getBoxLength()) || !wholeMm(box.getBoxWidth())
                    || box.getBoxLength().add(box.getBoxWidth()).add(box.getHeight()).compareTo(BigDecimal.valueOf(MAX_SUM_MM)) > 0) {
                continue;
            }
            int boxLength = box.getBoxLength().intValueExact();
            int boxWidth = box.getBoxWidth().intValueExact();
            BackFold fold = fourFold(width, height, boxLength, boxWidth);
            if (fold != null) {
                var parcel = new BoardParcel(1, 1, boxLength, boxWidth, SINGLE_BOX_HEIGHT_MM, 0, 1, box.getId());
                var item = new Item(board, fold);
                choices.add(new Box(parcel, List.of(item)));
            }
        }
        if (choices.isEmpty()) {
            throw new IllegalArgumentException("单板残版 " + width + " × " + height
                    + " mm 横竖四折后均无可用的 " + SINGLE_BOX_HEIGHT_MM + " mm 高包装箱：" + board.getId());
        }
        choices.sort(Comparator.comparing(Box::parcel, BY_BASE_SIZE));
        var chosen = choices.getFirst();
        var parcel = chosen.parcel();
        if (choices.size() > 1 && BY_BASE_SIZE.compare(parcel, choices.get(1).parcel()) == 0) {
            throw new IllegalArgumentException("存在多个同规格包装箱：" + parcel.lengthMm() + " × "
                    + parcel.widthMm() + " × " + parcel.heightMm() + " mm");
        }
        return chosen;
    }

    private static boolean wholeMm(BigDecimal dimension) {
        return dimension != null && dimension.signum() > 0 && dimension.stripTrailingZeros().scale() <= 0;
    }

    /** 历史单板有箱规但折法为空或为旧的 NONE/TWO 时，按原箱规恢复方向。 */
    public static BackFold remainderFold(TypesettingResultInfo source) {
        BackFold fold = source.getBackFold();
        var size = source.getElement();
        if (!isSingleRemainder(source)) {
            return fold != null ? fold : BackFold.forMultiBoardRemainder(size.getHeight());
        }
        if (fold == BackFold.FOUR || fold == BackFold.FOUR_VERTICAL) {
            return fold;
        }
        var box = source.getBoardParcel();
        if (box != null && box.heightMm() == SINGLE_BOX_HEIGHT_MM) {
            BackFold recovered = fourFold(size.getWidth(), size.getHeight(), box.lengthMm(), box.widthMm());
            if (recovered != null) {
                return recovered;
            }
        }
        throw new IllegalStateException("单板残版缺少有效的四折装箱方案：" + source.getId());
    }

    private static BackFold fourFold(BigDecimal width, BigDecimal height, int length, int boxWidth) {
        if (fitsFour(BackFold.FOUR_VERTICAL, width, height, length, boxWidth)) {
            return BackFold.FOUR_VERTICAL;
        }
        return fitsFour(BackFold.FOUR, height, width, length, boxWidth) ? BackFold.FOUR : null;
    }

    private static boolean fitsFour(BackFold fold, BigDecimal span, BigDecimal other, int length, int width) {
        if (fold == BackFold.FOUR && span.compareTo(BigDecimal.valueOf(2 * THICKNESS_MM)) <= 0) {
            return false;
        }
        int folded = fold.foldedLengthMm(span);
        return (folded <= length && other.compareTo(BigDecimal.valueOf(width)) <= 0)
                || (folded <= width && other.compareTo(BigDecimal.valueOf(length)) <= 0);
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
            BackFold minimum = BackFold.forMultiBoardRemainder(h);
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
        for (BackFold fold : List.of(BackFold.NONE, BackFold.TWO, BackFold.THREE, BackFold.FOUR)) {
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
