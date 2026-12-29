package com.mes.application.command.delivery;

import com.mes.domain.order.enums.OrderChannelType;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.infra.mq.LogisticsOrderInfo;
import com.mes.infra.mq.LogisticsOrderProducer;
import com.piliofpala.craftstudio.shared.infra.mq.message.Message;
import io.micrometer.common.util.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Service;

/** 预打印、打包即时出单和手工补发共用同一物流通知协议。 */
@Slf4j
@Service
public class LogisticsOrderNotifier {
    private static final String TOPIC = "mes-logistics";
    private static final int MAX_LENGTH = 64;
    private final LogisticsOrderProducer producer;
    private final ObjectProvider<RocketMQTemplate> rocketMQTemplateProvider;

    public LogisticsOrderNotifier(LogisticsOrderProducer producer, ObjectProvider<RocketMQTemplate> rocketMQTemplateProvider) {
        this.producer = producer;
        this.rocketMQTemplateProvider = rocketMQTemplateProvider;
    }

    /** 预打印最终失败时，单号字段按原协议承载失败原因。发送成功返回 null，失败返回原因。 */
    public String notifyLogisticsOrderInfo(OrderInfo order, String kuaidiNum) {
        if (StringUtils.isBlank(kuaidiNum)) {
            return "MQ通知失败：kuaidiNum为空";
        }
        if (order == null || StringUtils.isBlank(order.getOrderId())
                || (order.getChannel() != null && order.getChannel().getType() == OrderChannelType.GATHER_PLATFORM
                && StringUtils.isBlank(order.getChannel().getOrderId()))) {
            return "MQ通知失败：订单ID为空";
        }
        if (StringUtils.isBlank(order.getPlatformCode())) {
            return "MQ通知失败：platformCode为空";
        }
        try {
            if (rocketMQTemplateProvider.getIfAvailable() == null) {
                return "MQ通知失败：RocketMQTemplate未配置";
            }
            LogisticsOrderInfo payload = new LogisticsOrderInfo();
            payload.setOrderId(Long.valueOf(order.getOrderId()));
            payload.setLogisticsOrderId(truncateLogisticsOrderId(kuaidiNum));
            producer.send(new Message<>(TOPIC, order.getPlatformCode(), payload));
            log.info("已发送物流订单信息 MQ 通知: tag={}, orderId={}, logisticsOrderId={}, manufacturerMetaId={}",
                    order.getPlatformCode(), payload.getOrderId(), payload.getLogisticsOrderId(), order.getManufacturerId());
            return null;
        } catch (Exception ex) {
            log.error("物流订单信息 MQ 通知失败: orderId={}, kuaidiNum={}", order.getOrderId(), kuaidiNum, ex);
            Throwable cause = NestedExceptionUtils.getMostSpecificCause(ex);
            return "MQ通知失败：" + (StringUtils.isBlank(cause.getMessage())
                    ? cause.getClass().getSimpleName() : cause.getMessage());
        }
    }

    private static String truncateLogisticsOrderId(String value) {
        if (value.codePointCount(0, value.length()) <= MAX_LENGTH) {
            return value;
        }
        return value.substring(0, value.offsetByCodePoints(0, MAX_LENGTH));
    }
}
