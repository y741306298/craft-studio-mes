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

    public MachiningMode machiningModeFor(BigDecimal formeWidthMm, boolean mirror) {
        // 正反面和重试共用配置，按本次印版宽度补足外扩，避免修改原配置。
        var expand = machiningMode.getExpand();
        var translation = machiningMode.getTranslation();
        BigDecimal extra = MACHINING_WIDTH_MM.subtract(formeWidthMm).subtract(expand.getX()).max(BigDecimal.ZERO);

        MachiningMode mode = new MachiningMode();
        mode.getExpand().setX(expand.getX().add(extra));
        mode.getExpand().setY(expand.getY());
        mode.getTranslation().setX(mirror ? translation.getX().add(extra) : translation.getX());
        mode.getTranslation().setY(translation.getY());
        mode.setRotation(machiningMode.getRotation());
        mode.setFlip(machiningMode.getFlip());
        return mode;
    }
}
