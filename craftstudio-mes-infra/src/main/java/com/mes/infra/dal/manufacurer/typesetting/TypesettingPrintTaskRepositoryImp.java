package com.mes.infra.dal.manufacurer.typesetting;

import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskStatus;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskType;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingPrintTaskRepository;
import com.mes.infra.base.BaseRepositoryImp;
import com.mes.infra.dal.manufacurer.typesetting.po.TypesettingPrintTaskPo;
import com.mes.infra.db.mongodb.SoftDeleteQuery;
import com.mongodb.ReadPreference;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.UUID;

@Repository
public class TypesettingPrintTaskRepositoryImp extends BaseRepositoryImp<TypesettingPrintTask, TypesettingPrintTaskPo>
        implements TypesettingPrintTaskRepository {

    @Override
    public Class<TypesettingPrintTaskPo> poClass() {
        return TypesettingPrintTaskPo.class;
    }

    @Override
    public List<TypesettingPrintTask> findForPlates(String manufacturerMetaId, List<String> plateIds,
                                                    TypesettingPrintTaskType type) {
        return readDownloads(plateTasks(manufacturerMetaId, plateIds, type));
    }

    @Override
    public List<TypesettingPrintTask> claimForPlates(String manufacturerMetaId, List<String> plateIds,
                                                     TypesettingPrintTaskType type) {
        String claimId = UUID.randomUUID().toString();
        Criteria pending = plateTasks(manufacturerMetaId, plateIds, type)
                .and("status").is(TypesettingPrintTaskStatus.PENDING.getCode());
        // 清空全部待领取设备，按本次领取标识回查，避免并发请求返回同一条任务。
        Update update = new Update().set("groupClaimId", claimId)
                .set("status", TypesettingPrintTaskStatus.CLAIMED.getCode())
                .set("deviceCode", List.of()).set("deviceInfoId", List.of()).set("updateTime", new Date());
        if (mongoTemplate.updateMulti(new SoftDeleteQuery(pending), update, poClass()).getModifiedCount() == 0) {
            return List.of();
        }
        return readDownloads(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("typesettingCode").in(plateIds).and("groupClaimId").is(claimId));
    }

    @Override
    public List<TypesettingPrintTask> findPltByCode(String typesettingCode) {
        return readDownloads(withDownloadFiles(Criteria.where("typesettingCode").is(typesettingCode),
                TypesettingPrintTaskType.PLT));
    }

    @Override
    public List<TypesettingPrintTask> findPltByCodes(Collection<String> typesettingCodes) {
        return readDownloads(withDownloadFiles(Criteria.where("typesettingCode").in(typesettingCodes),
                TypesettingPrintTaskType.PLT));
    }

    private Criteria plateTasks(String manufacturerMetaId, List<String> plateIds, TypesettingPrintTaskType type) {
        Criteria match = Criteria.where("manufacturerMetaId").is(manufacturerMetaId).and("typesettingCode").in(plateIds);
        return withDownloadFiles(match, type);
    }

    private Criteria withDownloadFiles(Criteria match, TypesettingPrintTaskType type) {
        String suffix = TypesettingPrintTaskType.PLT_SUFFIX + "$";
        Criteria file = Criteria.where("$regex").is("\\S");
        // 文件数组至少包含一个非空白地址，防止没有可下载文件的任务被标记为已领取。
        if (type == TypesettingPrintTaskType.PLT) {
            return match.and("typesettingInfoId").regex(suffix).and("data.plts").elemMatch(file);
        }
        return match.orOperator(Criteria.where("data.jsons").elemMatch(file),
                        Criteria.where("data.imamges").elemMatch(file), Criteria.where("data.marks").elemMatch(file))
                .and("typesettingInfoId").not().regex(suffix);
    }

    private List<TypesettingPrintTask> readDownloads(Criteria criteria) {
        Query query = new SoftDeleteQuery(criteria).withReadPreference(ReadPreference.primary())
                .with(Sort.by("createTime", "_id"));
        query.fields().include("typesettingCode").include("data");
        query.addCriteria(Criteria.where("status").ne(TypesettingPrintTaskStatus.WAITING_GROUP.getCode()));
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingPrintTaskPo::toDO).toList();
    }

    @Override
    public boolean updatePendingTargets(TypesettingPrintTask task, List<String> expectedDeviceCodes) {
        Query query = new SoftDeleteQuery(Criteria.where("_id").is(task.getId())
                .and("manufacturerMetaId").is(task.getManufacturerMetaId())
                .and("status").is(TypesettingPrintTaskStatus.PENDING.getCode())
                .and("deviceCode").is(expectedDeviceCodes));
        Update update = new Update().set("deviceCode", task.getDeviceCode()).set("deviceInfoId", task.getDeviceInfoId())
                .set("status", task.getStatus()).set("updateTime", new Date());
        return mongoTemplate.updateFirst(query, update, poClass()).getModifiedCount() == 1;
    }

    @Override
    public void insertGroupTasksIfAbsent(List<TypesettingPrintTask> tasks) {
        if (tasks.isEmpty()) {
            return;
        }
        Date now = new Date();
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.ORDERED, poClass());
        for (TypesettingPrintTask task : tasks) {
            // 同一批次可能有多张印版，以印版主键和批次号（PLT 含 _plt 后缀）共同标识任务。
            String id = "normalized:" + task.getTypesettingCode() + ":" + task.getTypesettingInfoId();
            bulk.upsert(Query.query(Criteria.where("_id").is(id)), new Update()
                    .setOnInsert("typesettingInfoId", task.getTypesettingInfoId())
                    .setOnInsert("typesettingCode", task.getTypesettingCode())
                    .setOnInsert("manufacturerMetaId", task.getManufacturerMetaId())
                    .setOnInsert("deviceInfoId", task.getDeviceInfoId())
                    .setOnInsert("deviceCode", task.getDeviceCode())
                    .setOnInsert("status", task.getStatus())
                    .setOnInsert("data", task.getData())
                    .setOnInsert("createTime", now).setOnInsert("updateTime", now));
            // 仅发布尚未分配设备的任务。回调并发或重试不能重置已领取任务。
            if (TypesettingPrintTaskStatus.PENDING.getCode().equals(task.getStatus())) {
                bulk.updateOne(Query.query(Criteria.where("_id").is(id)
                                .and("manufacturerMetaId").is(task.getManufacturerMetaId())
                                .and("status").is(TypesettingPrintTaskStatus.WAITING_GROUP.getCode())),
                        new Update().set("deviceInfoId", task.getDeviceInfoId()).set("deviceCode", task.getDeviceCode())
                                .set("status", task.getStatus()).set("data", task.getData()).set("updateTime", now));
            }
        }
        bulk.execute();
    }
}
