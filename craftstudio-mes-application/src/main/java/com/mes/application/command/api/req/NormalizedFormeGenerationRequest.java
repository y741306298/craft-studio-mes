package com.mes.application.command.api.req;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mes.application.command.api.req.FormeGenerationRequest.Point;
import com.mes.application.command.api.vo.CallbackConfig;
import com.mes.application.command.api.vo.UploadConfig;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class NormalizedFormeGenerationRequest {
    private FormeInfo forme;
    private FormeGenerationRequest.Outputs outputs;
    private UploadConfig uploadConfig;
    private CallbackConfig callbackConfig;

    @Data
    public static class FormeInfo {
        private String knife;
        private String svgUrl;
        private Margin margin;
        private List<FormeGenerationRequest.Mark> marks;
        private List<FormeGenerationRequest.AnchorPoint> anchorPoints;
        private MachiningManifest machiningManifest;
        private MachiningMode machiningMode;
        private PrintMode printMode;
    }

    /** 印版和 PLT 分别扩边，保留拼版宽度和设备配置的小数毫米。 */
    public record Margin(BigDecimal left, BigDecimal top, BigDecimal right, BigDecimal bottom) {
        public static Margin from(MachiningMode mode) {
            Point origin = mode.getTranslation();
            Point expand = mode.getExpand();
            return new Margin(origin.getX(), origin.getY(),
                    expand.getX().subtract(origin.getX()), expand.getY().subtract(origin.getY()));
        }
    }

    public record MachiningManifest(List<FormeGenerationRequest.MachiningItem> items, GlobalMachining globalMachining) {
    }

    @Data
    public static class GlobalMachining {
        private List<GlobalMachiningItem> items = List.of();
    }

    @Data
    public static class GlobalMachiningItem {
        private String machiningType;
        private String knife;
        private List<FormeGenerationRequest.MachiningParam> params;
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class MachiningMode {
        private Point expand = new Point();
        private Point translation = new Point();
        private BigDecimal rotation = BigDecimal.ZERO;
        private Flip flip = new Flip();
        public boolean isMicroJoint() {
            return true;
        }
    }

    @Data
    public static class Flip {
        private String axis = "x";
    }

    @Data
    public static class PrintMode {
        private Point expand = new Point();
        private BigDecimal rotation = BigDecimal.valueOf(270);
    }
}
