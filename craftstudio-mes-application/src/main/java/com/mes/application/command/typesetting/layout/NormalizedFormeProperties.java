package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.MachiningMode;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.PrintMode;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Margin;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Data
@Component
@ConfigurationProperties(prefix = "typesetting.normalized-forme")
public class NormalizedFormeProperties {
    private static final BigDecimal MIN_FORME_WIDTH_MM = BigDecimal.valueOf(1248);

    /** 印版标签与补宽仅计入 margin，加工外扩与平移保持为零。 */
    private GlobalMachining globalMachining = new GlobalMachining();
    private MachiningMode machiningMode = new MachiningMode();
    private PrintMode printMode = new PrintMode();

    public Margin marginFor(BigDecimal nestedWidthMm, boolean mirror) {
        BigDecimal label = BigDecimal.valueOf(NormalizedFormeLayoutBuildService.LABEL_WIDTH_MM);
        BigDecimal extra = MIN_FORME_WIDTH_MM.subtract(nestedWidthMm).subtract(label).max(BigDecimal.ZERO);
        return new Margin(mirror ? extra : label, BigDecimal.ZERO, mirror ? label : extra, BigDecimal.ZERO);
    }

    public MachiningMode buildMachiningMode(boolean duplex) {
        MachiningMode mode = new MachiningMode();
        mode.setRotation(machiningMode.getRotation());
        mode.setFlip(duplex ? machiningMode.getFlip() : null);
        return mode;
    }
}
