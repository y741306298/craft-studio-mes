package com.mes.application.command.typesetting;

import com.mes.domain.delivery.packagingBox.entity.PackagingBox;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.service.BoardPacking;
import com.mes.domain.manufacturer.typesettingResult.vo.BoardParcel;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.REMAINDER_BOARD;

final class NormalizedBoardPacking {
    private NormalizedBoardPacking() {
    }

    static void assign(List<TypesettingResultInfo> boards, List<? extends TypesettingInfo> existing,
                       IntSupplier nextParcelNumber, Function<BoardParcel, String> resolveBoxId,
                       Supplier<List<PackagingBox>> singleBoxes) {
        List<BoardPacking.Box> boxes;
        if (boards.size() == 1 && Boolean.TRUE.equals(boards.getFirst().getSingleBoard())
                && REMAINDER_BOARD.equals(boards.getFirst().getBoardType())) {
            boxes = List.of(BoardPacking.planSingleRemainder(boards.getFirst(), singleBoxes.get()));
        } else if (boards.stream().allMatch(b -> REMAINDER_BOARD.equals(b.getBoardType()))) {
            // 其他纯残版仍在拼版时领号。
            for (var board : boards) {
                board.setBackFold(BackFold.forRemainder(board.getElement().getHeight(), boards.size() == 1));
                board.setBoardParcel(null);
                board.setParcelNumber(null);
            }
            return;
        } else {
            boxes = BoardPacking.plan(boards);
        }

        // 同批箱长、箱宽固定。先查齐最多两种箱高，再领号，避免缺少箱规时留下半批结果。
        Map<Integer, String> idsByHeight = new HashMap<>();
        for (var box : boxes) {
            var parcel = box.parcel();
            idsByHeight.computeIfAbsent(parcel.heightMm(), height -> parcel.packagingBoxId() != null
                    ? parcel.packagingBoxId() : resolveBoxId.apply(parcel));
        }
        // 回调中断时，部分副版可能已保存。按箱序复用已领取的包裹号，不能整批共用第一个号。
        Map<Integer, Integer> numbers = new HashMap<>();
        Set<Integer> used = new HashSet<>();
        for (var info : existing) {
            if (info instanceof TypesettingResultInfo saved && saved.getParcelNumber() != null) {
                int index = saved.getBoardParcel() == null ? 1 : saved.getBoardParcel().boxIndex();
                if (!numbers.containsKey(index) && used.add(saved.getParcelNumber())) {
                    numbers.put(index, saved.getParcelNumber());
                }
            }
        }
        for (var box : boxes) {
            BoardParcel parcel = box.parcel().withPackagingBoxId(idsByHeight.get(box.parcel().heightMm()));
            int number = numbers.computeIfAbsent(parcel.boxIndex(), index -> {
                int next = nextParcelNumber.getAsInt();
                if (!used.add(next)) {
                    throw new IllegalStateException("本批次包裹号重复：" + next);
                }
                return next;
            });
            for (var item : box.items()) {
                item.board().setBackFold(item.fold());
                item.board().setBoardParcel(parcel);
                item.board().setParcelNumber(number);
            }
        }
    }
}
