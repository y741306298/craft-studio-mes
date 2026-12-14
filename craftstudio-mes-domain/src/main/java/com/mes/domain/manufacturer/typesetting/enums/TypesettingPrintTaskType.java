package com.mes.domain.manufacturer.typesetting.enums;

/** 同一印版的两种下载任务，PLT 任务在排版批次号后追加固定后缀。 */
public enum TypesettingPrintTaskType {
    PRINT, PLT;

    public static final String PLT_SUFFIX = "_plt";
}
