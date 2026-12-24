package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.MachiningMode;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.PrintMode;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Data
@Component
@ConfigurationProperties(prefix = "typesetting.normalized-forme")
public class NormalizedFormeProperties {
    private static final BigDecimal MACHINING_WIDTH_MM = BigDecimal.valueOf(1250);

    /** 全局切线与外扩、位移均按算法使用的 mm 配置。 */
    private GlobalMachining globalMachining = new GlobalMachining();
    private MachiningMode machiningMode = new MachiningMode();
    private PrintMode printMode = new PrintMode();

    public MachiningMode machiningModeFor(BigDecimal nestedWidthMm, boolean mirror) {
        // expand = (左 + 右, 上 + 下)，translation = (左, 上)。两面总宽相同。
        var expand = machiningMode.getExpand();
        var translation = machiningMode.getTranslation();
        BigDecimal labelWidth = BigDecimal.valueOf(NormalizedFormeLayoutBuildService.LABEL_WIDTH_MM);
        BigDecimal expandX = expand.getX().add(labelWidth);
        BigDecimal extra = MACHINING_WIDTH_MM.subtract(nestedWidthMm).subtract(expandX).max(BigDecimal.ZERO);

        // 正面左侧放标签、右侧补宽，反面左侧补宽、右侧放标签。保留原有设备边距。
        MachiningMode mode = new MachiningMode();
        mode.getExpand().setX(expandX.add(extra));
        mode.getExpand().setY(expand.getY());
        mode.getTranslation().setX(translation.getX().add(mirror ? extra : labelWidth));
        mode.getTranslation().setY(translation.getY());
        mode.setRotation(machiningMode.getRotation());
        mode.setFlip(machiningMode.getFlip());
        return mode;
    }
}
