package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.MachiningMode;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.PrintMode;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "typesetting.normalized-forme")
public class NormalizedFormeProperties {
    /** 全局切线与外扩、位移均按算法使用的 mm 配置。 */
    private GlobalMachining globalMachining = new GlobalMachining();
    private MachiningMode machiningMode = new MachiningMode();
    private PrintMode printMode = new PrintMode();
}
