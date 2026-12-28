package com.mes.application.dto.resp.order;

import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.vo.OrderChannelInfo;
import com.mes.domain.order.orderInfo.vo.OrderCustomer;
import lombok.Data;

/**
 * 订单信息响应 DTO
 */
@Data
public class OrderInfoResponse {
    private String id;
    private String orderId;
    /** 订单份数 */
    private Integer count;
    private OrderCustomer customer;
    private String deliveryWay;
    private String deliveryAddress;
    private String status;
    private OrderChannelInfo channel;

    public static OrderInfoResponse from(OrderInfo orderInfo) {
        OrderInfoResponse response = new OrderInfoResponse();
        response.setId(orderInfo.getId());
        response.setOrderId(orderInfo.getOrderId());
        response.setCount(orderInfo.getCount());
        response.setCustomer(orderInfo.getCustomer());
        response.setDeliveryAddress(orderInfo.getDeliveryAddress());
        response.setStatus(orderInfo.getStatus() != null ? orderInfo.getStatus().getCode() : null);
        response.setChannel(orderInfo.getChannel());
        return response;
    }
}
