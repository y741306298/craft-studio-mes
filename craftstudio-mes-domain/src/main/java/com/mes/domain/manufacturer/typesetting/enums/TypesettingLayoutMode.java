package com.mes.domain.manufacturer.typesetting.enums;


import io.micrometer.common.util.StringUtils;

/**
 * 排版方式枚举：
 * 决定文件输出要求（json/plt/svg）以及二维码、订单号、临时码与定位点策略。
 */
public enum TypesettingLayoutMode {

    /**
     * 异形切割（plt二维码）-圆形定位点：
     * 需要 json/plt/svg，码位策略为 plt_qr，临时码格式 xxx。
     */
    SHAPED_CUTTING_PLT_QR_CIRCLE(
            "shaped_cutting_plt_qr_circle",
            "异形切割（plt二维码）-圆形定位点",
            "shaped_typesetting",
            true, true, true,
            "plt_qr",
            "xxx",
            "circle",
            2,
            true
    ),
    NORMALIZED_SHAPED_TYPESETTING(
            "normalized_shaped_typesetting",
            "规范异形排版",
            "shaped_typesetting",
            true, true, true,
            "plt_qr",
            "xxx",
            "circle",
            2,
            true
    ),
    /**
     * 异形切割（plt二维码）-十字定位点：
     * 需要 json/plt/svg，码位策略为 plt_qr，临时码格式 xxx。
     */
    SHAPED_CUTTING_PLT_QR_CROSS(
            "shaped_cutting_plt_qr_cross",
            "异形切割（plt二维码）-十字定位点",
            "shaped_typesetting",
            true, true, true,
            "plt_qr",
            "xxx",
            "cross",
            2,
            true
    ),

    SHAPED_CUTTING_PLT_QR_CIRCLE_5MM(
            "shaped_cutting_plt_qr_circle_5mm",
            "铣刀异形间距5mm-圆形定位点",
            SHAPED_CUTTING_PLT_QR_CIRCLE,
            5
    ),

    SHAPED_CUTTING_PLT_QR_CROSS_5MM(
            "shaped_cutting_plt_qr_cross_5mm",
            "铣刀异形间距5mm-十字定位点",
            SHAPED_CUTTING_PLT_QR_CROSS,
            5
    ),

    /**
     * 矩形排版（plt二维码）-圆形定位点：
     * 需要 json/plt/svg，码位策略为 plt_qr，临时码格式 xxx。
     */
    RECT_TYPESETTING_PLT_QR_CIRCLE(
            "rect_typesetting_plt_qr_circle",
            "矩形排版（plt二维码）-圆形定位点",
            "rect_typesetting",
            true, true, true,
            "plt_qr",
            "xxx",
            "circle",
            0,
            true
    ),
    /**
     * 矩形排版（plt二维码）-十字定位点：
     * 需要 json/plt/svg，码位策略为 plt_qr，临时码格式 xxx。
     */
    RECT_TYPESETTING_PLT_QR_CROSS(
            "rect_typesetting_plt_qr_cross",
            "矩形排版（plt二维码）-十字定位点",
            "rect_typesetting",
            true, true, true,
            "plt_qr",
            "xxx",
            "cross",
            0,
            true
    ),
    /**
     * 双面对裱排版模式：
     * 需要 json/svg，不需要 plt；标签使用左右箭头，不生成二维码。
     */
    DOUBLE_SIDE_MOUNTING_LAYOUT(
            "double_side_mounting_layout",
            "双面对裱排版模式",
            "shaped_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "circle",
            2,
            false
    ),
    /**
     * 网格排版（plt二维码）-圆形定位点：
     * 需要 json/plt/svg，码位策略为 plt_qr，临时码格式 xxx。
     */
    GRID_TYPESETTING_PLT_QR_CIRCLE(
            "grid_typesetting_plt_qr_circle",
            "网格排版（plt二维码）-圆形定位点",
            "grid_typesetting",
            true, true, true,
            "plt_qr",
            "xxx",
            "circle",
            0,
            true
    ),
    /**
     * 网格排版（plt二维码）-十字定位点：
     * 需要 json/plt/svg，码位策略为 plt_qr，临时码格式 xxx。
     */
    GRID_TYPESETTING_PLT_QR_CROSS(
            "grid_typesetting_plt_qr_cross",
            "网格排版（plt二维码）-十字定位点",
            "grid_typesetting",
            true, true, true,
            "plt_qr",
            "xxx",
            "cross",
            0,
            true
    ),
    /**
     * 基础网格排版：
     * 仅按 grid_typesetting 归类，确认排版时不需要额外印版放置处理。
     */
    GRID_TYPESETTING_BASIC(
            "grid_typesetting",
            "基础网格排版",
            "grid_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            0,
            true
    ),

    /**
     * 基础矩形排版：
     * 仅按 rect_typesetting 归类，确认排版时不需要额外印版放置处理。
     */
    RECT_TYPESETTING_BASIC(
            "rect_typesetting",
            "基础矩形排版",
            "rect_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            0,
            true
    ),

    /**
     * xy切割(切割辅助线-裁赋A20PR0）：
     * 需要 json/svg，不需要 plt，码位策略为 side_aux_line。
     */
    XY_CUTTING_AUX_LINE_CAIFU_A20PR0(
            "xy_cutting_aux_line_caifu_a20pr0",
            "xy切割(切割辅助线-裁赋A20PR0）",
            "vertical_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            5,
            false
    ),
    /**
     * xy切割(切割辅助线-裁赋A30小图）：
     * 需要 json/svg，不需要 plt，码位策略为 side_aux_line。
     */
    XY_CUTTING_AUX_LINE_CAIFU_A30_SMALL_GRAPH(
            "xy_cutting_aux_line_caifu_a30_small_graph",
            "xy切割(切割辅助线-裁赋A30小图）",
            "vertical_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            10,
            false
    ),
    /**
     * xy切割(切割辅助线-裁赋A30大板）：
     * 需要 json/svg，不需要 plt，码位策略为 side_aux_line。
     */
    XY_CUTTING_AUX_LINE_CAIFU_A30_LARGE_BOARD(
            "xy_cutting_aux_line_caifu_a30_large_board",
            "xy切割(切割辅助线-裁赋A30大板）",
            "vertical_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            10,
            false
    ),
    /**
     * xy切割(切割辅助线-裁赋开背A30H覆膜）：
     * 需要 json/svg，不需要 plt，码位策略为 side_aux_line。
     */
    XY_CUTTING_AUX_LINE_CAIFU_OPEN_BACK_A30H_FILM(
            "xy_cutting_aux_line_caifu_open_back_a30h_film",
            "xy切割(切割辅助线-裁赋开背A30H覆膜）",
            "vertical_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            6,
            true
    ),
    /**
     * xy切割(切割辅助线-裁赋开背A30H不覆膜）：
     * 需要 json/svg，不需要 plt，码位策略为 side_aux_line。
     */
    XY_CUTTING_AUX_LINE_CAIFU_OPEN_BACK_A30H_NO_FILM(
            "xy_cutting_aux_line_caifu_open_back_a30h_no_film",
            "xy切割(切割辅助线-裁赋开背A30H不覆膜）",
            "vertical_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            6,
            true
    ),
    /** 裁赋开背 A30pro 不覆膜，沿用开背套版规则，输出 json/svg。 */
    XY_CUTTING_AUX_LINE_CAIFU_OPEN_BACK_A30PRO_NO_FILM(
            "xy_cutting_aux_line_caifu_open_back_a30pro_no_film",
            "xy切割(切割辅助线-裁赋开背A30pro不覆膜）",
            "vertical_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            6,
            true
    ),
    /**
     * xy切割(切割辅助线-九段）：
     * 需要 json/svg，不需要 plt，码位策略为 side_aux_line。
     */
    XY_CUTTING_AUX_LINE_NINE_SEGMENT(
            "xy_cutting_aux_line_nine_segment",
            "xy切割(切割辅助线-九段）",
            "grid_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            10,
            false
    ),
    /** 九段卷材：默认 XY 排版，输出 json/svg，不生成定位点或二维码。 */
    XY_CUTTING_AUX_LINE_NINE_SEGMENT_ROLL(
            "xy_cutting_aux_line_nine_segment_roll",
            "九段：卷材",
            "vertical_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            10,
            true
    ),
    /**
     * xy切割(切割辅助线-六渡大板模式）：
     * 需要 json/svg，不需要 plt，码位策略为 side_aux_line。
     */
    XY_CUTTING_AUX_LINE_LIUDU_LARGE_BOARD(
            "xy_cutting_aux_line_liudu_large_board",
            "xy切割(切割辅助线-六渡大板模式）",
            "grid_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            10,
            false
    ),
    /**
     * xy切割(切割辅助线-六渡小图模式）：
     * 需要 json/svg，不需要 plt，码位策略为 side_aux_line。
     */
    XY_CUTTING_AUX_LINE_LIUDU_SMALL_GRAPH(
            "xy_cutting_aux_line_liudu_small_graph",
            "xy切割(切割辅助线-六渡小图模式）",
            "grid_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            10,
            false
    ),
    /**
     * xy切割(切割辅助线-全自动打扣）：
     * 需要 json/svg，不需要 plt，码位策略为 side_aux_line。
     */
    XY_CUTTING_AUX_LINE_FULL_AUTO_BUCKLE(
            "xy_cutting_aux_line_full_auto_buckle",
            "xy切割(切割辅助线-全自动打扣）",
            "grid_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            10,
            false
    ),
    /**
     * 竖直排版：
     * 需要 json/svg，不需要 plt，码位策略为 side_aux_line。
     */
    XY_VERTICAL_NESTING(
            "xy_vertical_nesting",
            "xy竖直排版",
            "vertical_typesetting",
            true, false, true,
            "side_aux_line",
            null,
            "none",
            10,
            false
    ),
    /** 大视觉排版：异形排版，间隔 4mm，不添加二维码或定位标记。 */
    LARGE_VISION_LAYOUT(
            "large_vision_layout",
            "大视觉排版",
            "shaped_typesetting",
            true, true, true,
            "plt_qr",
            null,
            "none",
            4,
            true
    );

    private final String code;
    private final String description;
    private final String layoutCategory;
    private final boolean requireJsonFile;
    private final boolean requirePltFile;
    private final boolean requireSvgFile;
    private final String codeGenerateType;
    private final String tempCodeFormat;
    private final String anchorPointShape;
    private final int nestingSpacingMm;
    private final boolean queryable;

    TypesettingLayoutMode(String code, String description, String layoutCategory,
                          boolean requireJsonFile, boolean requirePltFile, boolean requireSvgFile,
                          String codeGenerateType, String tempCodeFormat, String anchorPointShape, int nestingSpacingMm,
                          boolean queryable) {
        this.code = code;
        this.description = description;
        this.layoutCategory = layoutCategory;
        this.requireJsonFile = requireJsonFile;
        this.requirePltFile = requirePltFile;
        this.requireSvgFile = requireSvgFile;
        this.codeGenerateType = codeGenerateType;
        this.tempCodeFormat = tempCodeFormat;
        this.anchorPointShape = anchorPointShape;
        this.nestingSpacingMm = nestingSpacingMm;
        this.queryable = queryable;
    }

    TypesettingLayoutMode(String code, String description, TypesettingLayoutMode baseMode, int nestingSpacingMm) {
        this(code, description, baseMode.layoutCategory, baseMode.requireJsonFile, baseMode.requirePltFile,
                baseMode.requireSvgFile, baseMode.codeGenerateType, baseMode.tempCodeFormat,
                baseMode.anchorPointShape, nestingSpacingMm, baseMode.queryable);
    }

    public static TypesettingLayoutMode fromCode(String code) {
        if (StringUtils.isBlank(code)) {
            return SHAPED_CUTTING_PLT_QR_CIRCLE;
        }
        for (TypesettingLayoutMode mode : values()) {
            if (mode.code.equalsIgnoreCase(code)) {
                return mode;
            }
        }
        if ("shaped_cutting_plt_qr_square".equalsIgnoreCase(code)) {
            return SHAPED_CUTTING_PLT_QR_CROSS;
        }
        if ("xy_cutting_aux_line_caifu".equalsIgnoreCase(code)) {
            return XY_CUTTING_AUX_LINE_CAIFU_A20PR0;
        }
        if ("xy_cutting_aux_line_liudu".equalsIgnoreCase(code)) {
            return XY_CUTTING_AUX_LINE_LIUDU_LARGE_BOARD;
        }
        if ("xy_vertical".equalsIgnoreCase(code)) {
            return XY_VERTICAL_NESTING;
        }
        throw new IllegalArgumentException("未知排版方式：" + code);
    }

    public String getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    public String getLayoutCategory() {
        return layoutCategory;
    }

    public boolean isRequireJsonFile() {
        return requireJsonFile;
    }

    public boolean isRequirePltFile() {
        return requirePltFile;
    }

    public boolean isRequireSvgFile() {
        return requireSvgFile;
    }

    public String getCodeGenerateType() {
        return codeGenerateType;
    }

    public String getTempCodeFormat() {
        return tempCodeFormat;
    }

    public String getAnchorPointShape() {
        return anchorPointShape;
    }

    public int getNestingSpacingMm() {
        return nestingSpacingMm;
    }

    public boolean isQueryable() {
        return queryable;
    }
}
