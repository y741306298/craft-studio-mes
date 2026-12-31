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

    /** 印版四边留白，单位为毫米。 */
    public record Margin(BigDecimal left, BigDecimal top, BigDecimal right, BigDecimal bottom) {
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
        private Shrink shrink = new Shrink(2, 2);

        public boolean isMicroJoint() {
            return false;
        }
    }

    public record Shrink(int outContourDistance, int innerContourDistance) {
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
