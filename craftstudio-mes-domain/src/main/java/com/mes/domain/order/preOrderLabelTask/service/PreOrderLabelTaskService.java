package com.mes.domain.order.preOrderLabelTask.service;

import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.preOrderLabelTask.entity.PreOrderLabelTask;
import com.mes.domain.order.preOrderLabelTask.enums.PreOrderLabelTaskStatus;
import com.mes.domain.order.preOrderLabelTask.repository.PreOrderLabelTaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class PreOrderLabelTaskService {
    private static final int DEFAULT_PENDING_PAGE_SIZE = 100;

    @Autowired
    private PreOrderLabelTaskRepository preOrderLabelTaskRepository;

    public static boolean skipsPreOrderLabel(OrderInfo orderInfo) {
        if (orderInfo == null || orderInfo.getLogisticsCarrierInfo() == null) {
            return false;
        }
        String presetType = orderInfo.getLogisticsCarrierInfo().getPresetType();
        return "CUSTOM".equalsIgnoreCase(presetType) || "DOOR_2_DOOR".equalsIgnoreCase(presetType);
    }

    public PreOrderLabelTask createFromOrderInfo(OrderInfo orderInfo) {
        if (orderInfo == null || skipsPreOrderLabel(orderInfo)) {
            return null;
        }
        PreOrderLabelTask task = new PreOrderLabelTask();
        task.setOrderId(orderInfo.getOrderId());
        task.setChannel(orderInfo.getChannel());
        task.setStatus(PreOrderLabelTaskStatus.PENDING);
        task.setLogisticsCarrierInfo(orderInfo.getLogisticsCarrierInfo());
        return preOrderLabelTaskRepository.add(task);
    }

    public List<PreOrderLabelTask> findPendingTasks() {
        return findPendingTasks(1, DEFAULT_PENDING_PAGE_SIZE);
    }

    public PreOrderLabelTask findById(String id) {
        return preOrderLabelTaskRepository.findById(id);
    }

    public PreOrderLabelTask findByOrderId(String orderId) {
        List<PreOrderLabelTask> tasks = preOrderLabelTaskRepository.filterList(1, 1, Map.of("orderId", orderId));
        return tasks.isEmpty() ? null : tasks.get(0);
    }

    public List<PreOrderLabelTask> findPendingTasks(long current, int size) {
        Map<String, Object> filters = new HashMap<>();
        filters.put("status", PreOrderLabelTaskStatus.PENDING.getCode());
        return preOrderLabelTaskRepository.filterList(current, size, filters);
    }

    public void delete(PreOrderLabelTask task) {
        if (task != null) {
            preOrderLabelTaskRepository.delete(task);
        }
    }

    public void markProcessed(PreOrderLabelTask task, String kuaidiNum) {
        markProcessed(task, kuaidiNum, null);
    }

    /**
     * 将任务标记为已处理，并记录未打印或未通知成功的原因。
     *
     * @param task 预下单任务
     * @param kuaidiNum 已生成的快递单号
     * @param failureReason 处理失败原因；完全成功时为空
     */
    public void markProcessed(PreOrderLabelTask task, String kuaidiNum, String failureReason) {
        if (task == null) {
            return;
        }
        task.setStatus(PreOrderLabelTaskStatus.PROCESSED);
        task.setKuaidiNum(kuaidiNum);
        task.setFailureReason(failureReason);
        preOrderLabelTaskRepository.update(task);
    }

    /**
     * 将任务标记为失败，使其不再被后续待处理批次重复执行。
     */
    public void markFailed(PreOrderLabelTask task, String kuaidiNum, String failureReason) {
        if (task == null) {
            return;
        }
        task.setStatus(PreOrderLabelTaskStatus.FAILED);
        task.setKuaidiNum(kuaidiNum);
        task.setFailureReason(failureReason);
        preOrderLabelTaskRepository.update(task);
    }
}
