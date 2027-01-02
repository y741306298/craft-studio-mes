package com.mes.interfaces.api.platform.manufacturerSide.typesetting;

import com.mes.application.command.graphics.GraphicsWorkflowException;
import com.mes.application.command.typesetting.AppTypesettingService.AutoLayoutResult;
import com.mes.application.command.typesetting.vo.LayoutConfirmResult;
import com.mes.domain.base.repository.ApiResponse;
import org.springframework.http.ResponseEntity;

/** 发布工作流后立即返回。只有已取得算法接单回执的幂等重放才返回 200。 */
public final class LayoutSubmissionResponses {
    private LayoutSubmissionResponses() {}

    public static ResponseEntity<ApiResponse<LayoutConfirmResult>> layout(LayoutConfirmResult result) {
        if (result.isSuccess()) return ResponseEntity.ok(ApiResponse.success(result));
        if (!Boolean.TRUE.equals(result.getAccepted())) {
            throw new GraphicsWorkflowException(400, result.getMessage());
        }
        return ResponseEntity.accepted().body(ApiResponse.accepted(result, result.getMessage()));
    }

    public static ResponseEntity<ApiResponse<AutoLayoutResult>> order(AutoLayoutResult result) {
        if (Boolean.TRUE.equals(result.success())) return ResponseEntity.ok(ApiResponse.success(result));
        if (!Boolean.TRUE.equals(result.accepted())) {
            throw new GraphicsWorkflowException(400, "排版任务未受理");
        }
        return ResponseEntity.accepted().body(ApiResponse.accepted(result, LayoutConfirmResult.PENDING_MESSAGE));
    }
}
