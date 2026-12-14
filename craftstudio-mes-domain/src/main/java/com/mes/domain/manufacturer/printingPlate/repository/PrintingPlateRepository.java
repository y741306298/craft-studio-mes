package com.mes.domain.manufacturer.printingPlate.repository;

import com.mes.domain.base.repository.BaseRepository;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.vo.PrintCompletion;
import com.mes.domain.manufacturer.printingPlate.vo.PrintSource;
import com.mes.domain.manufacturer.printingPlate.vo.PrintingPlateGroup;

import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface PrintingPlateRepository extends BaseRepository<PrintingPlate> {
    List<PrintingPlate> findPage(Map<String, Object> filters, int current, int size);

    boolean assignGroup(String manufacturerMetaId, PrintingPlateGroup group);

    List<PrintingPlate> findForGangedGroup(String manufacturerMetaId, Collection<String> plateIds);

    boolean reserveGangedGroup(String manufacturerMetaId, PrintingPlateGroup group, String deviceCode, String deviceName);

    void openGangedGroupForPrinting(String manufacturerMetaId, PrintingPlateGroup group);

    boolean startPrinting(String manufacturerMetaId, String id);

    PrintCompletion beginCompletion(String manufacturerMetaId, String id);

    List<PrintSource> findPrintSources(String manufacturerMetaId, Collection<String> ids);

    boolean completePrinting(PrintCompletion completion);

    boolean compareAndSetPrintReport(String id, Integer expectedLeaveQuantity,
                                     int leaveQuantity, PrintingPlateStatus status, String remark);
}
