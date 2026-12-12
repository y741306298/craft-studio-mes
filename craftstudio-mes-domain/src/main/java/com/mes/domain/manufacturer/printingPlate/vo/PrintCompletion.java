package com.mes.domain.manufacturer.printingPlate.vo;

/** 同一轮打印的并发请求和失败重试共用 completionId。 */
public record PrintCompletion(String plateId, String manufacturerMetaId, String typesettingId,
                              int leaveQuantity, String completionId) {
}
