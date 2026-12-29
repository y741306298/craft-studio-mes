package com.mes.domain.delivery.deliveryPkg.service;

import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.delivery.deliveryPkg.entity.DeliveryPkg;
import com.mes.domain.delivery.deliveryPkg.enums.DeliveryPkgStatus;
import com.mes.domain.delivery.deliveryPkg.repository.DeliveryPkgRepository;
import com.piliofpala.craftstudio.shared.domain.base.exception.BusinessNotAllowException;
import io.micrometer.common.util.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

/**
 * 包裹服务类
 */
@Service
public class DeliveryPkgService {

    private static final ZoneId BEIJING_ZONE = ZoneId.of("Asia/Shanghai");

    @Autowired
    private DeliveryPkgRepository deliveryPkgRepository;

    public boolean hasWaybillForOrder(String manufacturerMetaId, String orderId) {
        return deliveryPkgRepository.hasWaybillForOrder(manufacturerMetaId, orderId);
    }

    /**
     * 创建包裹
     */
    public DeliveryPkg createDeliveryPkg(DeliveryPkg deliveryPkg) {
        if (deliveryPkg == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹信息不能为空");
        }

        if (StringUtils.isBlank(deliveryPkg.getRecipientName())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "收件人姓名不能为空");
        }

        if (StringUtils.isBlank(deliveryPkg.getRecipientPhone())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "收件人电话不能为空");
        }

        if (StringUtils.isBlank(deliveryPkg.getRecipientAddress())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "收件地址不能为空");
        }

        if (deliveryPkg.getDeliveryPkgItems() == null || deliveryPkg.getDeliveryPkgItems().isEmpty()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹物品不能为空");
        }

        deliveryPkg.setDeliveryPkgStatus(DeliveryPkgStatus.PENDING_PACKING);
        deliveryPkg.setCreateTime(new Date());
        deliveryPkg.setUpdateTime(new Date());

        return deliveryPkgRepository.add(deliveryPkg);
    }

    /**
     * 根据 ID 查询包裹
     */
    public DeliveryPkg findById(String id) {
        if (StringUtils.isBlank(id)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹 ID 不能为空");
        }
        return deliveryPkgRepository.findById(id);
    }

    /**
     * 根据包裹编码查询
     */
    public List<DeliveryPkg> findByDeliveryPkgCode(String deliveryPkgCode) {
        if (StringUtils.isBlank(deliveryPkgCode)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹编码不能为空");
        }
        return deliveryPkgRepository.findByDeliveryPkgCode(deliveryPkgCode);
    }

    /**
     * 根据包裹ID查询
     */
    public List<DeliveryPkg> findByDeliveryPkgId(String deliveryPkgId) {
        if (StringUtils.isBlank(deliveryPkgId)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹ID不能为空");
        }
        return deliveryPkgRepository.findByDeliveryPkgId(deliveryPkgId);
    }

    /**
     * 根据运单号查询
     */
    public List<DeliveryPkg> findByTrackingNumber(String trackingNumber) {
        if (StringUtils.isBlank(trackingNumber)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "运单号不能为空");
        }
        return deliveryPkgRepository.findByTrackingNumber(trackingNumber);
    }

    /**
     * 更新包裹信息
     */
    public DeliveryPkg updateDeliveryPkg(DeliveryPkg deliveryPkg) {
        if (deliveryPkg == null || StringUtils.isBlank(deliveryPkg.getId())) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹信息或 ID 不能为空");
        }

        DeliveryPkg existingPkg = findById(deliveryPkg.getId());
        if (existingPkg == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹不存在：" + deliveryPkg.getId());
        }

        deliveryPkg.setUpdateTime(new Date());
        deliveryPkgRepository.update(deliveryPkg);
        return deliveryPkg;
    }

    /**
     * 删除包裹
     */
    public void deleteDeliveryPkg(String id) {
        if (StringUtils.isBlank(id)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹 ID 不能为空");
        }

        DeliveryPkg deliveryPkg = findById(id);
        if (deliveryPkg == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹不存在：" + id);
        }

        if (deliveryPkg.getDeliveryPkgStatus() == DeliveryPkgStatus.DELIVERED) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "已发货的包裹不能删除");
        }

        deliveryPkgRepository.delete(deliveryPkg);
    }

    /**
     * 开始打包
     */
    public void startPacking(String id) {
        DeliveryPkg deliveryPkg = findById(id);
        if (deliveryPkg == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹不存在：" + id);
        }

        if (!deliveryPkg.getDeliveryPkgStatus().canStartPacking()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "当前状态不能开始打包，当前状态：" +
                    deliveryPkg.getDeliveryPkgStatus().getDescription());
        }

        deliveryPkg.setDeliveryPkgStatus(DeliveryPkgStatus.PACKING);
        deliveryPkg.setPackingStartTime(new Date());
        deliveryPkg.setUpdateTime(new Date());
        deliveryPkgRepository.update(deliveryPkg);
    }

    /**
     * 完成打包
     */
    public void completePacking(String id) {
        DeliveryPkg deliveryPkg = findById(id);
        if (deliveryPkg == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹不存在：" + id);
        }

        if (!deliveryPkg.getDeliveryPkgStatus().canCompletePacking()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "当前状态不能完成打包，当前状态：" +
                    deliveryPkg.getDeliveryPkgStatus().getDescription());
        }

        deliveryPkg.setDeliveryPkgStatus(DeliveryPkgStatus.PENDING_DELIVERY);
        deliveryPkg.setPackingEndTime(new Date());
        deliveryPkg.setUpdateTime(new Date());
        deliveryPkgRepository.update(deliveryPkg);
    }

    /**
     * 确认发货
     */
    public void confirmDelivery(String id, String trackingNumber) {
        DeliveryPkg deliveryPkg = findById(id);
        if (deliveryPkg == null) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "包裹不存在：" + id);
        }

        if (!deliveryPkg.getDeliveryPkgStatus().canDeliver()) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "当前状态不能发货，当前状态：" +
                    deliveryPkg.getDeliveryPkgStatus().getDescription());
        }

        if (StringUtils.isBlank(trackingNumber)) {
            throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "运单号不能为空");
        }

        deliveryPkg.setDeliveryPkgStatus(DeliveryPkgStatus.DELIVERED);
        deliveryPkg.setTrackingNumber(trackingNumber);
        deliveryPkg.setDeliveryTime(new Date());
        deliveryPkg.setUpdateTime(new Date());
        deliveryPkgRepository.update(deliveryPkg);
    }

    /**
     * 查询待打包的包裹
     */
    public List<DeliveryPkg> findPendingPacking() {
        return deliveryPkgRepository.findPendingPacking();
    }

    /**
     * 查询已发货的包裹
     */
    public List<DeliveryPkg> findDelivered() {
        return deliveryPkgRepository.findDelivered();
    }

    /**
     * 根据多条件查询包裹
     */
    public List<DeliveryPkg> queryByConditions(
            DeliveryPkgStatus status,
            String manufacturerMetaId,
            String orgName,
            String orderId,
            String recipientName,
            String recipientPhone,
            String kuaidiNum,
            String createDateStart,
            String createDateEnd,
            long current,
            int size) {
        Map<String, Object> filters = buildFilters(status, manufacturerMetaId, orgName, orderId, recipientName,
                recipientPhone, kuaidiNum, toDateInstant(createDateStart, false),
                toDateInstant(createDateEnd, true));
        if (filters.isEmpty()) {
            return deliveryPkgRepository.list(current, size);
        }
        return deliveryPkgRepository.filterList(current, size, filters);
    }

    /**
     * 根据条件全量查询包裹，不通过分页方法截断结果。
     */
    public List<DeliveryPkg> queryAllByConditions(
            DeliveryPkgStatus status,
            String manufacturerMetaId,
            String orgName,
            String orderId,
            String recipientName,
            String recipientPhone,
            String kuaidiNum,
            String createTimeStart,
            String createTimeEnd) {
        Map<String, Object> filters = buildFilters(status, manufacturerMetaId, orgName, orderId, recipientName,
                recipientPhone, kuaidiNum, toDateInstant(createTimeStart, false),
                toDateInstant(createTimeEnd, true));
        return deliveryPkgRepository.findAllByConditions(filters);
    }

    private String toDateInstant(String date, boolean endOfDay) {
        if (StringUtils.isBlank(date)) {
            return date;
        }
        try {
            String value = date.trim();
            LocalDate localDate = value.indexOf('T') >= 0
                    ? OffsetDateTime.parse(value).toLocalDate()
                    : LocalDate.parse(value);
            return (endOfDay ? localDate.atTime(LocalTime.MAX) : localDate.atStartOfDay())
                    .atZone(BEIJING_ZONE)
                    .toInstant()
                    .toString();
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("日期格式错误，应为 yyyy-MM-dd 或 ISO-8601", e);
        }
    }

    /**
     * 统计包裹数量
     */
    public long countByConditions(
            DeliveryPkgStatus status,
            String manufacturerMetaId,
            String orgName,
            String orderId,
            String recipientName,
            String recipientPhone,
            String kuaidiNum,
            String createDateStart,
            String createDateEnd) {
        Map<String, Object> filters = buildFilters(status, manufacturerMetaId, orgName, orderId, recipientName,
                recipientPhone, kuaidiNum, toDateInstant(createDateStart, false),
                toDateInstant(createDateEnd, true));
        if (filters.isEmpty()) {
            return deliveryPkgRepository.total();
        }
        return deliveryPkgRepository.filterTotal(filters);
    }

    private Map<String, Object> buildFilters(
            DeliveryPkgStatus status,
            String manufacturerMetaId,
            String orgName,
            String orderId,
            String recipientName,
            String recipientPhone,
            String kuaidiNum,
            String createTimeStart,
            String createTimeEnd) {
        Map<String, Object> filters = new HashMap<>();

        if (status != null) {
            filters.put("deliveryPkgStatus", status);
        }
        if (StringUtils.isNotBlank(manufacturerMetaId)) {
            filters.put("manufacturerMetaId", manufacturerMetaId);
        }
        if (StringUtils.isNotBlank(orgName)) {
            filters.put("orgInfo.name_like", orgName.trim());
        }
        if (StringUtils.isNotBlank(orderId)) {
            filters.put("orderId_like", orderId.trim());
        }
        if (StringUtils.isNotBlank(recipientName)) {
            filters.put("recipientName", recipientName);
        }
        if (StringUtils.isNotBlank(recipientPhone)) {
            filters.put("recipientPhone", recipientPhone);
        }
        if (StringUtils.isNotBlank(kuaidiNum)) {
            filters.put("kuaidiNum_like", kuaidiNum.trim());
        }
        if (StringUtils.isNotBlank(createTimeStart)) {
            filters.put("createTime_gte", Date.from(Instant.parse(createTimeStart)));
        }
        if (StringUtils.isNotBlank(createTimeEnd)) {
            filters.put("createTime_lte", Date.from(Instant.parse(createTimeEnd)));
        }
        return filters;
    }
}
