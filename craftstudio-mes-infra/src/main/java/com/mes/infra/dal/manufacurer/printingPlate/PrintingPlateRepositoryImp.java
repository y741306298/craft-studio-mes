package com.mes.infra.dal.manufacurer.printingPlate;

import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.repository.PrintingPlateRepository;
import com.mes.infra.base.BasePO;
import com.mes.infra.base.BaseRepositoryImp;
import com.mes.infra.dal.manufacurer.printingPlate.po.PrintingPlatePo;
import com.mes.infra.db.mongodb.SoftDeleteQuery;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.util.Date;

@Repository
public class PrintingPlateRepositoryImp extends BaseRepositoryImp<PrintingPlate, PrintingPlatePo>
        implements PrintingPlateRepository {

    @Override
    public Class<PrintingPlatePo> poClass() {
        return PrintingPlatePo.class;
    }

    @Override
    public void update(PrintingPlate plate) {
        plate.setUpdateTime(new Date());
        SoftDeleteQuery query = new SoftDeleteQuery(Criteria.where("_id").is(plate.getId()));
        if (mongoTemplate.replace(query, BasePO.fromDO(plate, poClass())).getMatchedCount() == 0) {
            throw new IllegalStateException("印版不存在：" + plate.getId());
        }
    }

    @Override
    public boolean compareAndSetPrintReport(String id, Integer expectedLeaveQuantity,
                                            int leaveQuantity, PrintingPlateStatus status, String remark) {
        SoftDeleteQuery query = new SoftDeleteQuery(Criteria.where("_id").is(id)
                .and("leaveQuantity").is(expectedLeaveQuantity)
                .and("status").in(PrintingPlateStatus.PRINTING.getCode(),
                        PrintingPlateStatus.PRINTING_IN_PROGRESS.getCode()));
        Update update = new Update().set("leaveQuantity", leaveQuantity)
                .set("status", status.getCode()).set("updateTime", new Date());
        if (StringUtils.isNotBlank(remark)) {
            update.set("remark", remark);
        }
        return mongoTemplate.updateFirst(query, update, poClass()).getModifiedCount() == 1;
    }
}
