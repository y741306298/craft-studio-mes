package com.mes.application.dto.req.printingPlate;

import java.util.List;

public record PrintingPlateGroupRequest(String manufacturerMetaId, List<String> plateIds) {
}
