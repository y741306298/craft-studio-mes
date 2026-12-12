package com.mes.application.dto.req.printingPlate;

import java.util.Date;

public record PrintingPlateListRequest(String manufacturerMetaId, String status, Date startTime, Date endTime,
                                       String groupId, String orderId, Integer current, Integer size) {
}
