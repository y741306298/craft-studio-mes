package com.mes.domain.manufacturer.typesetting.service;

import com.mes.domain.manufacturer.procedureFlow.vo.ProcessingFlowCondition;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingStatus;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingRepository;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.piliofpala.craftstudio.shared.domain.base.exception.BusinessNotAllowException;
import io.micrometer.common.util.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class TypesettingService {

    @Autowired
    private TypesettingRepository typesettingRepository;

    @Autowired
    private TypesettingResultService typesettingResultService;

    /**
     * 根据多条件查询排版信息（支持分页）
     * @param status 状态
     * @param material 材质
     * @param nodeName 工序节点名称
     * @param current 当前页码
     * @param size 每页大小
     * @return 排版信息列表
     */
    public List<TypesettingInfo> findTypesettingByConditions(
            String manufacturerMetaId,
            String status,
            String materialName,
            String processingName,
            Date startTime,
            Date endTime,
            String deviceCode,
            int current,
            int size) {
        ProcessingFlowCondition condition = null;
        if (StringUtils.isNotBlank(processingName)) {
            condition = new ProcessingFlowCondition();
            condition.setProcessName(processingName);
        }
        return findTypesettingByProcessingConditions(manufacturerMetaId, status, materialName,
                condition == null ? null : java.util.List.of(condition), startTime, endTime, deviceCode, current, size);
    }

    public List<TypesettingInfo> findTypesettingByConditions(
            String manufacturerMetaId,
            String status,
            String materialName,
            String materialId,
            String processingName,
            Date startTime,
            Date endTime,
            String deviceCode,
            int current,
            int size) {
        return findTypesettingByStatuses(manufacturerMetaId, status == null ? null : List.of(status), materialName,
                materialId, startTime, endTime, deviceCode, current, size);
    }

    public List<TypesettingInfo> findTypesettingByStatuses(
            String manufacturerMetaId, Collection<String> statuses, String materialName, String materialId,
            Date startTime, Date endTime, String deviceCode, int current, int size) {
        Map<String, Object> filters = new HashMap<>();
        filters.put("manufacturerMetaId", manufacturerMetaId);
        if (statuses != null) {
            filters.put("status_in", statuses);
        }
        if (StringUtils.isNotBlank(materialName)) {
            filters.put("materialConfig.materialSnapshot.name_like", materialName);
        }
        if (StringUtils.isNotBlank(materialId)) {
            filters.put("materialConfig.materialId", materialId.trim());
        }
        if (StringUtils.isNotBlank(deviceCode)) {
            filters.put("deviceCode", deviceCode);
        }
        if (startTime != null) {
            filters.put("createTime_gte", startTime);
        }
        if (endTime != null) {
            filters.put("createTime_lte", endTime);
        }
        return typesettingRepository.filterList(current, size, filters);
    }

    public List<TypesettingInfo> findByStatusesFromPrimary(String manufacturerMetaId, Collection<String> statuses,
                                                           String materialId) {
        return typesettingRepository.findByStatusesFromPrimary(manufacturerMetaId, statuses, materialId);
    }

    public List<TypesettingInfo> findPrintableMaterials(String manufacturerMetaId, String deviceCode,
                                                         Date startTime, Date endTime) {
        return typesettingRepository.findPrintableMaterials(manufacturerMetaId, deviceCode, startTime, endTime);
    }

    public List<TypesettingInfo> findMaterialsByStatuses(String manufacturerMetaId, Collection<String> statuses) {
        return typesettingRepository.findMaterialsByStatuses(manufacturerMetaId, statuses);
    }

    public List<TypesettingInfo> findTypesettingByConditions(
            String manufacturerMetaId,
            String status,
            String materialName,
            String processingName,
            String deviceCode,
            int current,
            int size) {
        return findTypesettingByConditions(
                manufacturerMetaId, status, materialName, processingName, null, null, deviceCode, current, size
        );
    }

    public List<TypesettingInfo> findTypesettingByConditions(
            String manufacturerMetaId,
            String status,
            String materialName,
            String processingName,
            int current,
            int size) {
        return findTypesettingByConditions(
                manufacturerMetaId, status, materialName, processingName, null, null, null, current, size
        );
    }

    public List<TypesettingInfo> findTypesettingByProcessingConditions(
            String manufacturerMetaId,
            String status,
            String materialName,
            List<ProcessingFlowCondition> processingName,
            String deviceCode,
            int current,
            int size) {
        return findTypesettingByProcessingConditions(
                manufacturerMetaId,
                status,
                materialName,
                processingName,
                null,
                null,
                deviceCode,
                current,
                size
        );
    }

    public List<TypesettingInfo> findTypesettingByProcessingConditions(
            String manufacturerMetaId,
            String status,
            String materialName,
            List<ProcessingFlowCondition> processingName,
            Date startTime,
            Date endTime,
            String deviceCode,
            int current,
            int size) {

        Map<String, Object> filters = new HashMap<>();
        filters.put("manufacturerMetaId", manufacturerMetaId);
        if (status != null) {
            filters.put("status", status);
        }
        if (StringUtils.isNotBlank(materialName)) {
            filters.put("materialConfig.materialSnapshot.name_like", materialName);
        }
        if (StringUtils.isNotBlank(deviceCode)) {
            filters.put("deviceCode", deviceCode);
        }
        if (startTime != null) {
            filters.put("createTime_gte", startTime);
        }
        if (endTime != null) {
            filters.put("createTime_lte", endTime);
        }
        if (processingName != null && !processingName.isEmpty()) {
            List<Map<String, Object>> processingFilters = processingName.stream()
                    .filter(Objects::nonNull)
                    .filter(condition -> StringUtils.isNotBlank(condition.getProcessName()))
                    .map(condition -> {
                        Map<String, Object> nodeFilter = new HashMap<String, Object>();
                        nodeFilter.put("nodeName", condition.getProcessName());
                        if (StringUtils.isNotBlank(condition.getAccessoryName())) {
                            nodeFilter.put("paramConfigs.param.accessorySnapshot.name", condition.getAccessoryName());
                        }
                        return nodeFilter;
                    })
                    .collect(Collectors.toList());
            if (!processingFilters.isEmpty()) {
                filters.put("procedureFlow.nodes_elemMatchAll", processingFilters);
            }
        }
        
        List<TypesettingInfo> allItems = typesettingRepository.filterList(current, size, filters);
        return allItems;
    }

    public List<TypesettingInfo> findPendingTypesettingByProcessingConditions(
            String manufacturerMetaId, String materialName, List<ProcessingFlowCondition> processingNames,
            Date startTime, Date endTime, Boolean urgent, boolean includeConfirmInProgress, long offset, int size) {
        return typesettingRepository.findPendingByConditions(manufacturerMetaId, materialName, processingNames,
                startTime, endTime, urgent, includeConfirmInProgress, offset, size);
    }

    public long countPendingTypesettingByProcessingConditions(
            String manufacturerMetaId, String materialName, List<ProcessingFlowCondition> processingNames,
            Date startTime, Date endTime, Boolean urgent, boolean includeConfirmInProgress) {
        return typesettingRepository.countPendingByConditions(manufacturerMetaId, materialName, processingNames,
                startTime, endTime, urgent, includeConfirmInProgress);
    }

    public List<TypesettingInfo> findPendingByTypesettingId(String manufacturerMetaId, String typesettingId,
            String materialName, List<ProcessingFlowCondition> processingNames, Date startTime, Date endTime) {
        return typesettingRepository.findPendingByTypesettingId(manufacturerMetaId, typesettingId, materialName,
                processingNames, startTime, endTime);
    }

    
    public List<TypesettingInfo> findTypesettingByProcessingConditions(
            String manufacturerMetaId,
            String status,
            String materialName,
            List<ProcessingFlowCondition> processingName,
            int current,
            int size) {
        return findTypesettingByProcessingConditions(manufacturerMetaId, status, materialName, processingName, null, null, null, current, size);
    }

    /**
     * 根据多条件查询排版信息总数
     * @param status 状态
     * @param material 材质
     * @param nodeName 工序节点名称
     * @return 总数
     */
    public long countTypesettingByConditions(
            String status,
            String material, 
            String nodeName) {
        return countTypesettingByConditions(null, status, material, nodeName, null);
    }
    /**
     * 根据多条件查询排版信息总数
     * @param manufacturerMetaId 厂商元数据ID
     * @param status 状态
     * @param material 材质
     * @param nodeName 工序节点名称
     * @return 总数
     */
    public long countTypesettingByConditions(
            String manufacturerMetaId,
            String status,
            String material,
            String nodeName,
            String deviceCode) {
        Map<String, Object> filters = new HashMap<>();

        if (StringUtils.isNotBlank(manufacturerMetaId)) {
            filters.put("manufacturerMetaId", manufacturerMetaId);
        }
        if (status != null) {
            filters.put("status", status);
        }
        if (StringUtils.isNotBlank(material)) {
            filters.put("material", material);
        }
        if (StringUtils.isNotBlank(deviceCode)) {
            filters.put("deviceCode", deviceCode);
        }
        
        long total = typesettingRepository.filterTotal(filters);
        
        if (StringUtils.isNotBlank(nodeName)) {
            List<TypesettingInfo> allItems = typesettingRepository.filterList(1, Integer.MAX_VALUE, filters);
            return allItems.stream()
                .filter(item -> {
                    if (item.getProcedureFlow() != null && item.getProcedureFlow().getNodes() != null) {
                        return item.getProcedureFlow().getNodes().stream()
                            .anyMatch(node -> nodeName.equals(node.getNodeName()));
                    }
                    return false;
                })
                .count();
        }
        
        return total;
    }

    public long countTypesettingByConditions(
            String manufacturerMetaId,
            String status,
            String material,
            String nodeName) {
        return countTypesettingByConditions(manufacturerMetaId, status, material, nodeName, null);
    }

    /**
     * 根据排版文件 ID 查询排版信息
     * @param typesettingId 排版文件 ID
     * @return 排版信息列表
     */
    public TypesettingInfo findTypesettingByTypesettingId(String typesettingId) {

        Map<String, String> searchFilters = new HashMap<>();
        searchFilters.put("typesettingId", typesettingId);
        List<TypesettingInfo> typesettingInfos = typesettingRepository.fuzzySearch(searchFilters, 1, 100);
        if (typesettingInfos.size() > 0) {
            return typesettingInfos.get(0);
        }
        return StringUtils.isBlank(typesettingId) ? null
                : typesettingResultService.findInfoByTemplate(null, typesettingId, null);
    }

    /**
     * 根据排版文件 ID 与模板编号精确查询排版信息。
     */
    public TypesettingInfo findTypesettingByTypesettingIdAndTemplateCode(String typesettingId, String templateCode) {
        if (StringUtils.isBlank(typesettingId)) {
            return null;
        }
        Map<String, Object> filters = new HashMap<>();
        filters.put("typesettingId", typesettingId);
        if (StringUtils.isNotBlank(templateCode)) {
            filters.put("templateCode", templateCode);
        }
        List<TypesettingInfo> typesettingInfos = typesettingRepository.filterList(1, 1, filters);
        if (typesettingInfos != null && !typesettingInfos.isEmpty()) {
            return typesettingInfos.get(0);
        }
        return typesettingResultService.findInfoByTemplate(null, typesettingId, templateCode);
    }

    /**
     * 根据排版文件 ID 查询排版信息列表
     * @param typesettingId 排版文件 ID
     * @return 排版信息列表
     */
    public List<TypesettingInfo> findTypesettingListByTypesettingId(String typesettingId) {
        if (StringUtils.isBlank(typesettingId)) {
            return Collections.emptyList();
        }
        Map<String, String> searchFilters = new HashMap<>();
        searchFilters.put("typesettingId", typesettingId);
        List<TypesettingInfo> infos = typesettingRepository.fuzzySearch(searchFilters, 1, 1000);
        return infos.isEmpty() ? new ArrayList<>(typesettingResultService.findInfosByTypesettingId(typesettingId)) : infos;
    }

    public List<TypesettingInfo> findByExactTypesettingIdFromPrimary(String typesettingId) {
        if (StringUtils.isBlank(typesettingId)) {
            return Collections.emptyList();
        }
        List<TypesettingInfo> infos = typesettingRepository.findByExactTypesettingIdFromPrimary(typesettingId);
        return infos.isEmpty() ? new ArrayList<>(typesettingResultService.findInfosByTypesettingId(typesettingId)) : infos;
    }

    public List<TypesettingInfo> findByProductionPieceSourceIds(Collection<String> sourceIds) {
        if (sourceIds == null || sourceIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<TypesettingInfo> layouts = new ArrayList<>(typesettingRepository.findByProductionPieceSourceIds(sourceIds));
        Set<String> ids = layouts.stream().map(TypesettingInfo::getId).collect(Collectors.toSet());
        typesettingResultService.findByProductionPieceSourceIds(sourceIds).stream()
                .filter(result -> ids.add(result.getId()))
                .forEach(layouts::add);
        return layouts;
    }

    /**
     * 根据材质查询排版信息（支持分页）
     * @param material 材质
     * @param current 当前页码
     * @param size 每页大小
     * @return 排版信息列表
     */
    public List<TypesettingInfo> findTypesettingByMaterial(String material, int current, int size) {

        if (size <= 0 || size > 100) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "每页大小必须在 1-100 之间");
        }
        if (StringUtils.isBlank(material)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "材质不能为空");
        }

        Map<String, String> searchFilters = new HashMap<>();
        searchFilters.put("material", material);
        return typesettingRepository.fuzzySearch(searchFilters, current, size);
    }

    /**
     * 根据状态查询排版信息（支持分页）
     * @param status 排版状态
     * @param current 当前页码
     * @param size 每页大小
     * @return 排版信息列表
     */
    public List<TypesettingInfo> findTypesettingByStatus(TypesettingStatus status, int current, int size) {

        if (size <= 0 || size > 100) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "每页大小必须在 1-100 之间");
        }
        if (status == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "排版状态不能为空");
        }

        Map<String, String> searchFilters = new HashMap<>();
        searchFilters.put("status", status.getCode());
        return typesettingRepository.fuzzySearch(searchFilters, current, size);
    }

    public List<TypesettingInfo> findAllByStatusesAndCreateTime(Collection<TypesettingStatus> statuses, Date startTime, Date endTime) {
        if (statuses == null || statuses.isEmpty()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "排版状态不能为空");
        }
        if (startTime == null || endTime == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "开始时间和结束时间不能为空");
        }
        if (startTime.after(endTime)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "开始时间不能晚于结束时间");
        }
        List<String> statusCodes = statuses.stream().map(TypesettingStatus::getCode).toList();
        return typesettingRepository.findByStatusesAndCreateTime(statusCodes, startTime, endTime);
    }

    /**
     * 获取排版信息总数
     * @param typesettingId 排版文件 ID，可为空
     * @return 总数
     */
    public long getTotalCount(String typesettingId) {
        if (StringUtils.isNotBlank(typesettingId)) {
            Map<String, String> searchFilters = new HashMap<>();
            searchFilters.put("typesettingId", typesettingId);
            return typesettingRepository.totalByFuzzySearch(searchFilters);
        } else {
            return typesettingRepository.total();
        }
    }

    /**
     * 获取指定状态的排版信息总数
     * @param status 排版状态
     * @return 总数
     */
    public long getCountByStatus(TypesettingStatus status) {
        if (status == null) {
            return typesettingRepository.total();
        }
        
        Map<String, Object> filters = new HashMap<>();
        filters.put("status", status.getCode());
        return typesettingRepository.filterTotal(filters);
    }

    /**
     * 添加排版信息
     * @param typesettingInfo 排版信息实体
     * @return 添加后的实体
     */
    public TypesettingInfo addTypesetting(TypesettingInfo typesettingInfo) {
        if (typesettingInfo == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "排版信息不能为空");
        }
        if (StringUtils.isBlank(typesettingInfo.getTypesettingId())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "排版文件 ID 不能为空");
        }
        
        if (typesettingInfo.getStatus() == null) {
            typesettingInfo.setStatus(TypesettingStatus.PENDING.getCode());
        }
        
        if (typesettingInfo.getQuantity() != null && typesettingInfo.getQuantity() < 0) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "数量不能为负数");
        }
        
        if (typesettingInfo.getLeaveQuantity() != null && typesettingInfo.getLeaveQuantity() < 0) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "剩余数量不能为负数");
        }
        typesettingInfo.applyLayoutModeConfig();
        if (typesettingInfo instanceof TypesettingResultInfo resultInfo) {
            return typesettingResultService.add(resultInfo);
        }
        return typesettingRepository.add(typesettingInfo);
    }

    /**
     * 更新排版信息
     * @param typesettingInfo 排版信息实体
     */
    public void updateTypesetting(TypesettingInfo typesettingInfo) {
        updateTypesetting(typesettingInfo, false);
    }

    public void saveGeneratedPlate(TypesettingInfo typesettingInfo) {
        updateTypesetting(typesettingInfo, true);
    }

    private void updateTypesetting(TypesettingInfo typesettingInfo, boolean generatedPlate) {
        if (typesettingInfo == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "排版信息不能为空");
        }
        if (StringUtils.isBlank(typesettingInfo.getId())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "排版信息 ID 不能为空");
        }
        
        if (typesettingInfo.getQuantity() != null && typesettingInfo.getQuantity() < 0) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "数量不能为负数");
        }
        
        if (typesettingInfo.getLeaveQuantity() != null && typesettingInfo.getLeaveQuantity() < 0) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "剩余数量不能为负数");
        }

        typesettingInfo.applyLayoutModeConfig();
        if (typesettingInfo instanceof TypesettingResultInfo resultInfo) {
            typesettingResultService.update(resultInfo, generatedPlate);
        } else {
            typesettingRepository.update(typesettingInfo);
        }
    }

    public boolean reserveConfirmation(String id, String manufacturerMetaId, TypesettingStatus status, String workflowId) {
        return reserveConfirmation(id, manufacturerMetaId, TypesettingStatus.CONFIRMING.getCode(), status.getCode(), workflowId);
    }

    public boolean reserveConfirmation(String id, String manufacturerMetaId, String previousStatus, String status,
                                       String workflowId) {
        return typesettingRepository.reserveConfirmation(id, manufacturerMetaId, previousStatus, status, workflowId);
    }

    public boolean reserveConfirmation(TypesettingInfo info, String previousStatus, String status, String workflowId) {
        if (info instanceof TypesettingResultInfo result) {
            return typesettingResultService.reserveConfirmation(result, previousStatus, workflowId);
        }
        return reserveConfirmation(info.getId(), info.getManufacturerMetaId(), previousStatus, status, workflowId);
    }

    public void restoreConfirmation(TypesettingInfo info, String workflowId, String reason) {
        if (info != null && workflowId != null && workflowId.equals(info.getConfirmationWorkflowId())) {
            if (info instanceof TypesettingResultInfo result) {
                typesettingResultService.restoreConfirmation(result, workflowId, reason);
            } else {
                typesettingRepository.restoreConfirmation(info.getId(), workflowId, info.getConfirmationPreviousStatus(), reason);
            }
        }
    }

    public void restoreUnsubmittedConfirmations(String workflowId, String reason) {
        typesettingRepository.restoreUnsubmittedConfirmations(workflowId, reason);
        typesettingResultService.restoreUnsubmittedConfirmations(workflowId, reason);
    }

    /**
     * 按当前剩余数量原子更新打印报备，避免并发或重试请求重复扣减和划转工件数量。
     */
    public boolean compareAndSetPrintReport(TypesettingInfo info, Integer expectedLeaveQuantity, int leaveQuantity,
                                            String status, String remark) {
        if (info instanceof TypesettingResultInfo) {
            return typesettingResultService.compareAndSetPrintReport(
                    info.getId(), expectedLeaveQuantity, leaveQuantity, status, remark);
        }
        return typesettingRepository.compareAndSetPrintReport(
                info.getId(), expectedLeaveQuantity, leaveQuantity, status, remark);
    }

    /**
     * 更新排版状态
     * @param id 排版信息 ID
     * @param status 新排版状态
     */
    public void updateTypesettingStatus(String id, TypesettingStatus status) {
        if (StringUtils.isBlank(id)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "排版信息 ID 不能为空");
        }
        if (status == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "排版状态不能为空");
        }
        
        TypesettingInfo typesettingInfo = findById(id);
        if (typesettingInfo != null) {
            typesettingInfo.setStatus(status.getCode());
            updateTypesetting(typesettingInfo);
        }
    }

    /**
     * 更新剩余数量
     * @param id 排版信息 ID
     * @param leaveQuantity 剩余数量
     */
    public void updateLeaveQuantity(String id, Integer leaveQuantity) {
        if (StringUtils.isBlank(id)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "排版信息 ID 不能为空");
        }
        if (leaveQuantity == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "剩余数量不能为空");
        }
        if (leaveQuantity < 0) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "剩余数量不能为负数");
        }
        
        TypesettingInfo typesettingInfo = findById(id);
        if (typesettingInfo != null) {
            if (typesettingInfo.getQuantity() != null && leaveQuantity > typesettingInfo.getQuantity()) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "剩余数量不能大于排版数量");
            }
            typesettingInfo.setLeaveQuantity(leaveQuantity);
            updateTypesetting(typesettingInfo);
        }
    }

    /**
     * 将排版状态更新为待排版
     * @param id 排版信息 ID
     */
    public void markAsPending(String id) {
        updateTypesettingStatus(id, TypesettingStatus.PENDING);
    }

    /**
     * 将排版状态更新为排版中
     * @param id 排版信息 ID
     */
    public void markAsInProgress(String id) {
        updateTypesettingStatus(id, TypesettingStatus.IN_PROGRESS);
    }

    /**
     * 将排版状态更新为确认中
     * @param id 排版信息 ID
     */
    public void markAsConfirming(String id) {
        updateTypesettingStatus(id, TypesettingStatus.CONFIRMING);
    }

    /**
     * 将排版状态更新为已下达
     * @param id 排版信息 ID
     */
    public void markAsPrinting(String id) {
        updateTypesettingStatus(id, TypesettingStatus.PRINTING);
    }

    /**
     * 删除排版信息
     * @param id 排版信息 ID
     */
    public void deleteTypesetting(String id) {
        if (StringUtils.isBlank(id)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "ID 不能为空");
        }
        
        TypesettingInfo typesettingInfo = findById(id);
        if (typesettingInfo instanceof TypesettingResultInfo resultInfo) {
            typesettingResultService.delete(resultInfo);
        } else if (typesettingInfo != null) {
            typesettingRepository.delete(typesettingInfo);
        }
    }

    /** 与 findById 一致，旧印版优先，未命中时读取新版排版结果和印版。 */
    public Map<String, TypesettingInfo> findLayoutSources(Collection<String> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<String, TypesettingInfo> sources = new HashMap<>(typesettingRepository.findByIds(ids));
        Set<String> remaining = new LinkedHashSet<>(ids);
        remaining.removeAll(sources.keySet());
        if (!remaining.isEmpty()) sources.putAll(typesettingResultService.findInfoByIds(remaining));
        return sources;
    }

    /**
     * 根据 ID 获取排版信息
     * @param id 排版信息 ID
     * @return 排版信息实体
     */
    public TypesettingInfo findById(String id) {
        if (StringUtils.isBlank(id)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "ID 不能为空");
        }
        TypesettingInfo info = typesettingRepository.findById(id);
        return info == null ? typesettingResultService.findInfoById(id) : info;
    }

    /** Updates only callback failure fields, preserving marks and concurrent document changes. */
    public void batchUpdateCallbackFailure(Collection<TypesettingInfo> items, String reason) {
        if (items == null || items.isEmpty()) {
            return;
        }
        Set<String> resultIds = new LinkedHashSet<>();
        Set<String> legacyIds = new LinkedHashSet<>();
        for (TypesettingInfo item : items) {
            if (item != null && StringUtils.isNotBlank(item.getId())) {
                (item instanceof TypesettingResultInfo ? resultIds : legacyIds).add(item.getId());
            }
        }
        String remark = StringUtils.isNotBlank(reason) ? reason : "印版处理失败";
        if (!legacyIds.isEmpty()) {
            typesettingRepository.batchUpdateCallbackFailure(legacyIds, TypesettingStatus.FAILED.getCode(), remark);
        }
        if (!resultIds.isEmpty()) {
            typesettingResultService.markFailed(resultIds, remark);
        }
    }
}
