package com.mes.domain.manufacturer.typesettingResult.vo;

/** 正面制版时保存标签内容。反面可在独立重试时换色绘制，仍使用同一个箱序和二维码。 */
public record NormalizedLabel(String text, String pltName, boolean redo) {
}
