package com.mes.application.dto.resp.materialLayoutSpec;

import com.mes.domain.manufacturer.materialLayoutSpec.entity.MaterialLayoutSpec;
import com.mes.domain.order.orderInfo.vo.MaterialConfig;
import com.piliofpala.craftstudio.shared.domain.graphics.vo.Size3D;
import lombok.Data;
import java.util.List;
import com.mes.domain.manufacturer.materialLayoutSpec.entity.MaterialLayoutSpec.BoardSize;

import java.util.Date;

@Data
public class MaterialLayoutSpecResponse {
    private String id;
    private Date createTime;
    private Date updateTime;
    private String materialId;
    private MaterialConfig.MaterialSnapshot materialSnapshot;
    private Size3D usageSize3D;

    /** 规范化排版候选板材，单位 mm。未配置时沿用默认规格。 */
    private List<BoardSize> autoLayoutSizes;

    public static MaterialLayoutSpecResponse from(MaterialLayoutSpec spec) {
        if (spec == null) {
            return null;
        }
        MaterialLayoutSpecResponse response = new MaterialLayoutSpecResponse();
        response.setId(spec.getId());
        response.setCreateTime(spec.getCreateTime());
        response.setUpdateTime(spec.getUpdateTime());
        response.setMaterialId(spec.getMaterialId());
        response.setMaterialSnapshot(spec.getMaterialSnapshot());
        response.setUsageSize3D(spec.getUsageSize3D());
        response.setAutoLayoutSizes(spec.getAutoLayoutSizes());
        return response;
    }
}
