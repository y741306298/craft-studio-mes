package com.mes.infra.dal.graphics;

import com.mes.domain.shared.graphics.GraphicsWorkflow;
import com.mongodb.ReadPreference;
import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.*;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.stereotype.Repository;
import java.util.*;
import java.time.Duration;

@Repository
public class GraphicsWorkflowRepository {
    private static final String COLLECTION="graphics_workflow";
    private static final String GANGING_SOURCES = "pendingGangingSourceIds";
    private final MongoTemplate mongo;
    public GraphicsWorkflowRepository(MongoTemplate mongo){this.mongo=mongo;}
    @PostConstruct public void indexes(){
        mongo.indexOps(COLLECTION).ensureIndex(new Index().on(GANGING_SOURCES, Sort.Direction.ASC).unique().sparse()
                .named("uk_pending_ganging_source"));
        mongo.indexOps(COLLECTION).ensureIndex(new Index().on("dedupKey",Sort.Direction.ASC).unique());
        mongo.indexOps(COLLECTION).ensureIndex(new Index().on("status",Sort.Direction.ASC).on("createdAt",Sort.Direction.ASC));
        mongo.indexOps(COLLECTION).ensureIndex(new Index().on("expireAt",Sort.Direction.ASC).expire(Duration.ZERO));
        mongo.indexOps(COLLECTION).ensureIndex(new Index().on("manufacturerMetaId",Sort.Direction.ASC).on("businessId",Sort.Direction.ASC));
    }
    public GraphicsWorkflow insert(String id,String tenant,String kind,String business,String payload,String dedup){
        return insert(id, tenant, kind, business, payload, dedup, "QUEUED");
    }

    public GraphicsWorkflow prepareConfirmation(String id, String tenant, String kind, String business,
                                                String payload, String dedup) {
        return insert(id, tenant, kind, business, payload, dedup, "PREPARING");
    }

    private GraphicsWorkflow insert(String id, String tenant, String kind, String business,
                                    String payload, String dedup, String status) {
        Date now = new Date();
        Document doc = new Document("_id", id).append("manufacturerMetaId", tenant).append("kind", kind)
                .append("businessId", business).append("status", status).append("payload", payload)
                .append("dedupKey", dedup).append("createdAt", now).append("updatedAt", now);
        // 从工作流入队到拼版结果落库之前，也不能让另一个批次占用同一来源残版。
        if ("NORMALIZED_FORME".equals(kind)) {
            Document ganging = Document.parse(payload).get("ganging", Document.class);
            if (ganging != null) {
                doc.put(GANGING_SOURCES, ganging.getList("sections", Document.class).stream()
                        .map(section -> section.getString("sourceResultId")).toList());
            }
        }
        try { mongo.insert(doc, COLLECTION); return view(doc); }
        catch (DuplicateKeyException e) {
            GraphicsWorkflow existing = findByDedupKey(dedup);
            if (existing != null) {
                return existing;
            }
            if (doc.containsKey(GANGING_SOURCES)) {
                throw new IllegalStateException("来源残版已有待处理的拼版任务", e);
            }
            throw e;
        }
    }

    public static Set<String> pendingGangingSources(MongoTemplate mongo, Collection<String> sourceIds) {
        Query query = Query.query(Criteria.where(GANGING_SOURCES).in(sourceIds))
                .withReadPreference(ReadPreference.primary());
        return new HashSet<>(mongo.findDistinct(query, GANGING_SOURCES, COLLECTION, String.class));
    }

    public GraphicsWorkflow publishConfirmation(String id) {
        Document job = mongo.findAndModify(inState(id, "PREPARING"),
                new Update().set("status", "QUEUED").set("updatedAt", new Date()),
                FindAndModifyOptions.options().returnNew(true), Document.class, COLLECTION);
        if (job == null) {
            throw new IllegalStateException("图形确认工作流已结束接收");
        }
        return view(job);
    }

    public boolean cancelConfirmationPreparation(String id, String reason) {
        return mongo.updateFirst(inState(id, "PREPARING"), cancelPreparation(reason), COLLECTION)
                .getModifiedCount() == 1;
    }

    public List<GraphicsWorkflow> findCancelledConfirmations() {
        Query expired = Query.query(Criteria.where("status").is("PREPARING")
                .and("updatedAt").lt(new Date(System.currentTimeMillis() - 120_000)));
        mongo.updateMulti(expired, cancelPreparation("接收图形确认工作流超时"), COLLECTION);
        return mongo.find(Query.query(Criteria.where("status").is("CANCELLING")).limit(100),
                Document.class, COLLECTION).stream().map(this::view).toList();
    }

    public void finishCancelledConfirmation(String id) {
        Date now = new Date();
        mongo.updateFirst(inState(id, "CANCELLING"), new Update().set("status", "FAILED")
                .set("updatedAt", now).set("expireAt", new Date(now.getTime() + Duration.ofDays(7).toMillis())), COLLECTION);
    }

    private Query inState(String id, String state) {
        return Query.query(Criteria.where("_id").is(id).and("status").is(state));
    }

    private Update cancelPreparation(String reason) {
        return new Update().set("status", "CANCELLING").set("error", reason).set("updatedAt", new Date());
    }

    public GraphicsWorkflow findByDedupKey(String dedup) {
        Document doc = mongo.findOne(Query.query(Criteria.where("dedupKey").is(dedup)).withReadPreference(ReadPreference.primary()), Document.class, COLLECTION);
        return doc == null ? null : view(doc);
    }
    public GraphicsWorkflow claim(String owner){
        Date now=new Date();
        Query query=Query.query(Criteria.where("status").is("QUEUED")).with(Sort.by("createdAt"));
        Document doc=mongo.findAndModify(query,new Update().set("status","RUNNING").set("owner",owner).set("updatedAt",now).set("leaseUntil",new Date(now.getTime()+120000)),FindAndModifyOptions.options().returnNew(true),Document.class,COLLECTION);
        return doc==null?null:view(doc);
    }
    public void finish(String id,String owner,String result,String error){
        Query query=Query.query(Criteria.where("_id").is(id).and("status").is("RUNNING").and("owner").is(owner));
        Date now=new Date();
        mongo.updateFirst(query,new Update().set("status",error==null?"SUCCEEDED":"FAILED").set("result",result).set("error",error).set("updatedAt",now).set("expireAt",new Date(now.getTime()+Duration.ofDays(7).toMillis())).unset("leaseUntil").unset(GANGING_SOURCES),COLLECTION);
    }
    public void heartbeat(String owner,Collection<String> ids){if(!ids.isEmpty())mongo.updateMulti(Query.query(Criteria.where("_id").in(ids).and("owner").is(owner).and("status").is("RUNNING")),new Update().set("leaseUntil",new Date(System.currentTimeMillis()+120000)),COLLECTION);}
    public void failAbandoned(){
        Date now=new Date();
        // Do not replay a possibly committed production write automatically after a process crash.
        mongo.updateMulti(Query.query(Criteria.where("status").is("RUNNING").and("leaseUntil").lt(now)),
                new Update().set("status", "RECOVERY_REQUIRED")
                        .set("restoreUnsubmitted", true).unset(GANGING_SOURCES)
                        .set("error", "执行进程失联；请核对业务结果后重试，避免重复生产片或制版提交")
                        .set("updatedAt", now).set("expireAt", new Date(now.getTime() + Duration.ofDays(7).toMillis())),
                COLLECTION);
    }
    public List<GraphicsWorkflow> findUnsubmittedRecoveries() {
        Query query = Query.query(Criteria.where("status").is("RECOVERY_REQUIRED").and("restoreUnsubmitted").is(true))
                .limit(100);
        return mongo.find(query, Document.class, COLLECTION).stream().map(this::view).toList();
    }

    public void finishUnsubmittedRecovery(String id) {
        mongo.updateFirst(inState(id, "RECOVERY_REQUIRED"), new Update().unset("restoreUnsubmitted"), COLLECTION);
    }

    public GraphicsWorkflow find(String id,String tenant){Document doc=mongo.findOne(Query.query(Criteria.where("_id").is(id).and("manufacturerMetaId").is(tenant))
            .withReadPreference(ReadPreference.primary()),Document.class,COLLECTION);return doc==null?null:view(doc);}
    public List<GraphicsWorkflow> list(String business,String tenant){return mongo.find(Query.query(Criteria.where("manufacturerMetaId").is(tenant).and("businessId").is(business)).with(Sort.by(Sort.Direction.DESC,"createdAt")).limit(100),Document.class,COLLECTION).stream().map(this::view).toList();}
    private GraphicsWorkflow view(Document d){return new GraphicsWorkflow(d.getString("_id"),d.getString("manufacturerMetaId"),d.getString("kind"),d.getString("businessId"),d.getString("status"),d.getString("payload"),d.getString("result"),d.getString("error"),d.getDate("createdAt"),d.getDate("updatedAt"),d.getString("owner"));}
}
