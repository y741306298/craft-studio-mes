package com.mes.domain.manufacturer.typesettingResult.vo;

/** 同一箱内的来源板共享此装箱快照。箱序从 1 开始，尺寸单位 mm。 */
public record BoardParcel(int boxIndex, int boxCount, int lengthMm, int widthMm, int heightMm,
                          int fullCount, int remainderCount, String packagingBoxId) {
    /** 每张来源板只计一次，和折叠后占用的层数无关。 */
    public int boardCount() {
        return fullCount + remainderCount;
    }

    public BoardParcel withPackagingBoxId(String id) {
        return new BoardParcel(boxIndex, boxCount, lengthMm, widthMm, heightMm, fullCount, remainderCount, id);
    }
}
