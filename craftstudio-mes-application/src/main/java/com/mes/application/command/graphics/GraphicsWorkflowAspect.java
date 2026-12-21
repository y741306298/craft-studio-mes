package com.mes.application.command.graphics;

import com.alibaba.fastjson2.JSON;
import com.mes.application.command.api.resp.NestingResponse;
import lombok.extern.slf4j.Slf4j;
import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.AppTypesettingService.AutoLayoutResult;
import com.mes.application.command.typesetting.vo.*;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.*;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.*;
import java.util.*;

/** Existing application APIs enqueue durable workflows; worker re-entry executes the original business guards. */
@Slf4j
@Aspect
@Component
public class GraphicsWorkflowAspect {
    private final GraphicsWorkflowService workflows;
    public GraphicsWorkflowAspect(GraphicsWorkflowService workflows){this.workflows=workflows;}
    @Around("execution(public * com.mes.application.command.typesetting.AppTypesettingService.toLayout(..))"
            + " || execution(public * com.mes.application.command.typesetting.AppTypesettingService.toLayoutResult(..))"
            + " || execution(public * com.mes.application.command.typesetting.AppTypesettingService.autoNormalizedLayout(..))"
            + " || execution(public * com.mes.application.command.typesetting.AppTypesettingService.confirmResultLayout(..))"
            + " || execution(public * com.mes.application.command.typesetting.AppTypesettingService.confirmResultPrint(..))"
            + " || execution(public * com.mes.application.command.typesetting.AppTypesettingService.testNormalizedShapedLayout(..))"
            + " || execution(public * com.mes.application.command.typesetting.AppTypesettingService.handleNormalizedNestingCallback(..))"
            + " || execution(public * com.mes.application.command.typesetting.AppTypesettingService.confirmLayout(..)) || execution(public * com.mes.application.command.typesetting.AppTypesettingService.confirmPrint(..)) || execution(public * com.mes.application.command.typesetting.AppTypesettingService.batchConfirmLayout(..)) || execution(public * com.mes.application.command.typesetting.AppTypesettingService.batchConfirmPrint(..)) || execution(public * com.mes.application.command.typesetting.AppTypesettingService.handleNestingCallback(..)) || execution(public * com.mes.application.command.orderPreprocessing.AppOrderPreprocessingService.preprocessOrder(..)) || execution(public * com.mes.application.command.orderPreprocessing.AppOrderPreprocessingService.handleGenerateMaskFilesCallback(..))")
    public Object enqueue(ProceedingJoinPoint call)throws Throwable {
        if(RemoteGraphics.active())return call.proceed();
        String method=call.getSignature().getName();Object[] args=call.getArgs();
        if(method.equals("preprocessOrder")){
            if(args[0]==null)return null;
            for(Object value:(List<?>)args[0]){
                OrderItem item=(OrderItem)value;if(item==null)continue;
                var job = workflows.submit("PREPROCESS",RemoteGraphics.params("orderItemId",item.getOrderItemId(),"preprocessRequestId",item.getPreprocessRequestId()),"preprocess:"+item.getOrderItemId()+":"+item.getPreprocessRequestId());
                log.info("订单预处理工作流已受理: orderItemId={}, preprocessRequestId={}, graphicsTaskId={}, workflowStatus={}",
                        item.getOrderItemId(), item.getPreprocessRequestId(), job.id(), job.status());
            }
            return null;
        }
        if (method.equals("testNormalizedShapedLayout")) {
            AppTypesettingService service = (AppTypesettingService) call.getTarget();
            String orderId = (String) args[0];
            String tenant = service.normalizedLayoutRequest(orderId, (String) args[2]).getManufacturerMetaId();
            workflows.submit("NORMALIZED_PREVIEW", RemoteGraphics.params(
                    "orderId", orderId, "requestId", args[1], "manufacturerMetaId", tenant), null);
            return null;
        }
        String kind=switch(method){case "toLayout"->"TO_LAYOUT";
            case "toLayoutResult", "autoNormalizedLayout" -> "RESULT_TO_LAYOUT";
            case "confirmResultLayout" -> "RESULT_CONFIRM_LAYOUT";
            case "confirmResultPrint" -> "RESULT_CONFIRM_PRINT";case "confirmLayout"->"CONFIRM_LAYOUT";case "confirmPrint"->"CONFIRM_PRINT";case "batchConfirmLayout"->"BATCH_LAYOUT";case "batchConfirmPrint"->"BATCH_PRINT";case "handleNestingCallback"->"NESTING_CALLBACK";
            case "handleNormalizedNestingCallback" -> "NORMALIZED_NESTING_CALLBACK";
            default->"MASK_CALLBACK";};
        Object input = switch (method) {
            case "autoNormalizedLayout" -> ((AppTypesettingService) call.getTarget())
                    .normalizedLayoutRequest((String) args[0], (String) args[1]);
            case "confirmResultLayout" -> {
                TypesettingInfo request = new TypesettingInfo();
                request.setId((String) args[0]);
                request.setLayoutMode((String) args[1]);
                yield request;
            }
            default -> kind.equals("MASK_CALLBACK") ? RemoteGraphics.params("response", args[0], "callbackId", args[1]) : args[0];
        };
        String key=requestId();
        if(kind.endsWith("CALLBACK"))key=kind+":"+JSON.toJSONString(input);
        var job=workflows.submit(kind,input,key);
        if ("NORMALIZED_NESTING_CALLBACK".equals(kind) && input instanceof NestingResponse response) {
            log.info("排版结果回调任务已受理，typesettingId={}, graphicsTaskId={}, workflowStatus={}",
                    response.getId(), job.id(), job.status());
        }
        if (kind.equals("TO_LAYOUT") || kind.equals("RESULT_TO_LAYOUT")) {
            // toLayout 的 HTTP 状态由异步响应决定，入队时不能提前写入 202。
            LayoutConfirmResult result = GraphicsWorkflowService.layoutSubmissionResult(job);
            if (method.equals("autoNormalizedLayout")) {
                return new AutoLayoutResult(result.getLayoutId(), job.manufacturerMetaId(), job.id(),
                        result.getStatus(), true, result.isSuccess());
            }
            return result;
        }
        respond(job.status().equals("SUCCEEDED") ? 200 : 202);
        if(kind.endsWith("CALLBACK"))return null;
        if(kind.equals("CONFIRM_PRINT")||kind.equals("BATCH_PRINT")||kind.equals("RESULT_CONFIRM_PRINT")){
            ConfirmPrintResult result=!kind.startsWith("BATCH_") && job.status().equals("SUCCEEDED") && job.result()!=null ? JSON.parseObject(job.result(),ConfirmPrintResult.class) : new ConfirmPrintResult();
            result.setSuccess(true);result.setAccepted(true);result.setStatus(job.status());result.setGraphicsTaskId(job.id());
            if(job.status().equals("SUCCEEDED") && kind.startsWith("BATCH_"))result.setMessage("工作流已完成，请查询逐项结果");
            if(!job.status().equals("SUCCEEDED"))result.setMessage("图形工作流已接收，请查询工作流状态；尚未完成制版或下发");return result;
        }
        LayoutConfirmResult result=!kind.startsWith("BATCH_") && job.status().equals("SUCCEEDED") && job.result()!=null ? JSON.parseObject(job.result(),LayoutConfirmResult.class) : new LayoutConfirmResult();
        result.setSuccess(true);
        result.setAccepted(true);
        result.setStatus(job.status());
        result.setGraphicsTaskId(job.id());
        if(job.status().equals("SUCCEEDED") && kind.startsWith("BATCH_"))result.setMessage("工作流已完成，请查询逐项结果");
        if(!job.status().equals("SUCCEEDED"))result.setMessage("图形工作流已接收，请查询工作流状态；尚未完成排版或制版");return result;
    }
    private String requestId(){var attributes=RequestContextHolder.getRequestAttributes();return attributes instanceof ServletRequestAttributes a?a.getRequest().getHeader("X-Graphics-Request-Id"):null;}
    private void respond(int status){var attributes=RequestContextHolder.getRequestAttributes();if(attributes instanceof ServletRequestAttributes a && a.getResponse()!=null)a.getResponse().setStatus(status);}
}
