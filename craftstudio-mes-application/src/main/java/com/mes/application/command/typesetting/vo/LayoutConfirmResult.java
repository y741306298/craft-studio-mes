package com.mes.application.command.typesetting.vo;

import lombok.Data;

@Data
public class LayoutConfirmResult {
    public static final String PENDING_MESSAGE = "排版任务已受理，仍在等待算法接单，请按工作流编号查询，勿重复提交";

    /** 接收成功并不代表图形、排版或制版已经完成。 */
    private String graphicsTaskId;
    /** Whether a durable workflow was accepted; inspect status for the final outcome. */
    private Boolean accepted;
    private String status;
    private boolean success;
    private String layoutId;
    private String layoutUrl;
    private Integer productionPieceCount;
    private String message;

    public static LayoutConfirmResult failed(String message) {
        LayoutConfirmResult result = new LayoutConfirmResult();
        result.setSuccess(false);
        result.setMessage(message);
        return result;
    }

}
