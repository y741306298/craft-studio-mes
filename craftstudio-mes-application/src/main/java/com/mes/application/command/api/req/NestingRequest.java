package com.mes.application.command.api.req;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mes.application.command.api.vo.CallbackConfig;
import com.mes.application.command.api.vo.UploadConfig;
import lombok.Data;
import java.util.List;
import java.util.Map;

@Data
public class NestingRequest {
    private NestManifest nestManifest;
    private UploadConfig uploadConfig;
    private CallbackConfig callbackConfig;

    @Data
    public static class NestManifest {
        private Integer spacing;
        /** 启用折叠规范化。 */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        private Boolean foldNorm;
        /**
         * 是否需要生成 plt 结果
         */
        private Boolean requirePlt;
        private List<Container> containers;
        private List<Element> elements;
    }

    @Data
    public static class Container {
        private Integer width;
        private Integer height;
    }

    @Data
    public static class Element {
        private String id;
        private String img;
        /**
         * 反面配置。普通元素使用零件 ID；整体 SVG 元素使用其内部实际画面分组 ID。
         */
        private Map<String, ElementMirrorConfig> mirrorConfig;
        /**
         * 兼容算法侧字段命名
         */
        private String imgFile;
        private Boolean forme;
        /**
         * 整体排版标记。带 marks 的生产工件使用该字段通知算法按整体元素处理。
         */
        private Boolean whole;
        private String svg;
        private Integer counts;
        /**
         * 竖向边距（竖向重力方向固定为 top）
         */
        private Integer vMargin;
        /**
         * 横向重力方向：left / right
         */
        private String hGravity;
        /**
         * 横向边距
         */
        private Integer hMargin;
        /**
         * 算法侧对齐方式：left / right
         */
        private String align;
        /**
         * 安全距离
         */
        private Double safeDistance;
        /**
         * 固定旋转角度（单位：度）
         */
        private Integer rotation;
    }

    @Data
    public static class ElementMirrorConfig {
        /** 镜像原图地址。 */
        private String img;
        /** 是否为该镜像图生成 plt，默认为 true。 */
        private Boolean requirePlt = Boolean.TRUE;
    }


    @Data
    public static class OssConfig {
        private StsToken stsToken;
        private String bucket;
        private String region;
    }

    @Data
    public static class StsToken {
        private String accessKeyId;
        private String accessKeySecret;
        private String expiration;
        private String securityToken;
    }


}
