package com.mes.application.command.api.req;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mes.application.command.api.vo.CallbackConfig;
import com.mes.application.command.api.vo.UploadConfig;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Data
public class FormeGenerationRequest {
    private FormeInfo forme;
    private Outputs outputs;
    private UploadConfig uploadConfig;
    private CallbackConfig callbackConfig;

    @Data
    public static class FormeInfo {
        /**
         * 刀线类型，传给印版生成算法（例如：SP3）。
         */
        private String knife;
        private String svgUrl;
        private Margin margin;
        private List<Mark> marks;
        private List<AnchorPoint> anchorPoints;
        /** 加工清单；无小块裁切配置时 items 为空数组。 */
        private MachiningManifest machiningManifest = new MachiningManifest();
    }

    @Data
    public static class MachiningManifest {
        private List<MachiningItem> items = new ArrayList<>();
    }

    @Data
    public static class MachiningItem {
        private String compId;
        /** 加工对象类型编码，见 MachiningCompType。 */
        private String compType;
        /** 加工类型，例如 CUTTING 或 SLOT。 */
        private String machiningType;
        private String knife;
        private MachiningParam param;
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class MachiningParam {
        private String type;
        private List<BigDecimal> xs;
        private List<BigDecimal> ys;
        private List<Line> lines;
    }

    @Data
    public static class Line {
        private Point start;
        private Point end;
    }

    @Data
    public static class Point {
        private BigDecimal x = BigDecimal.ZERO;
        private BigDecimal y = BigDecimal.ZERO;
    }

    @Data
    public static class Margin {
        private Integer left;
        private Integer top;
        private Integer right;
        private Integer bottom;
    }

    @Data
    public static class Mark {
        private String img;
        private Size size;
        private Position position;
    }

    @Data
    public static class AnchorPoint {
        private String img;
        /**
         * 定位点类型，传给印版生成算法（例如：SP9）。
         */
        private String type;
        private String svg;
        private Size size;
        private Position position;
    }

    @Data
    public static class Size {
        private BigDecimal width;
        private BigDecimal height;
    }

    @Data
    public static class Position {
        private Integer x;
        private Integer y;
    }

    @Data
    public static class Outputs {
        private OutputConfig json;
        private OutputConfig plt;
        private OutputConfig formeSvg;
    }

    @Data
    public static class OutputConfig {
        private Object objectName;
        private String direction;
        private EnvConfig env;
    }

    /**
     * PLT 文件对象名配置（支持正常和旋转180度两种）
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PltObjectName {
        private String normal;
        private String reverse;
    }

    @Data
    public static class EnvConfig {
        private DtpConfig dtp;
        private String basePath;
    }

    @Data
    public static class DtpConfig {
        private String newpage;
        private String showmode;
        private String autoSaveFile;
        private String tpfSavePath;
    }

}
