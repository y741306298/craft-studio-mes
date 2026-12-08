package com.mes.domain.manufacturer.printingPlate.repository;

import com.mes.domain.base.repository.BaseRepository;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;

public interface PrintingPlateRepository extends BaseRepository<PrintingPlate> {
    boolean compareAndSetPrintReport(String id, Integer expectedLeaveQuantity,
                                     int leaveQuantity, PrintingPlateStatus status, String remark);
}
