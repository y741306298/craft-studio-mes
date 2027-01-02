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
        mongo.indexOps(COLLECTION).ensureIndex(new Index().on("kind",Sort.Direction.ASC)
                .on("status",Sort.Direction.ASC).on("createdAt",Sort.Direction.ASC));
        mongo.indexOps(COLLECTION).ensureIndex(new Index().on("expireAt",Sort.Direction.ASC).expire(Duration.ZERO));
        mongo.indexOps(COLLECTION).ensureIndex(new Index().on("manufacturerMetaId",Sort.Direction.ASC).on("businessId",Sort.Direction.ASC));
        mongo.indexOps(COLLECTION).ensureIndex(new Index().on("status", Sort.Direction.ASC)
                .on("submitting", Sort.Direction.ASC).on("nextReviewAt", Sort.Direction.ASC));
        mongo.indexOps(COLLECTION).ensureIndex(new Index().on("manufacturerMetaId", Sort.Direction.ASC)
                .on("status", Sort.Direction.ASC).on("updatedAt", Sort.Direction.DESC).on("_id", Sort.Direction.DESC));
    }
    public GraphicsWorkflow insert(String id,String tenant,String kind,String business,String payload,String dedup){
        return insert(id, tenant, kind, business, payload, dedup, "QUEUED", null);
    }

    public GraphicsWorkflow prepareConfirmation(String id, String tenant, String kind, String business,
                                                String payload, String dedup) {
        return insert(id, tenant, kind, business, payload, dedup, "PREPARING", null);
    }

    public GraphicsWorkflow prepareLayout(String id, String tenant, String kind, String business,
                                          String payload, String dedup, String layoutId) {
        return insert(id, tenant, kind, business, payload, dedup, "PREPARING", layoutId);
    }

    private GraphicsWorkflow insert(String id, String tenant, String kind, String business,
                                    String payload, String dedup, String status, String layoutId) {
        Date now = new Date();
        Document doc = new Document("_id", id).append("manufacturerMetaId", tenant).append("kind", kind)
                .append("businessId", business).append("status", status).append("payload", payload)
                .append("dedupKey", dedup).append("createdAt", now).append("updatedAt", now);
        if (layoutId != null) doc.put("layoutId", layoutId);
        // 从工作流入队到拼版结果落库之前，也不能让另一个批次占用同一来源残版。
        if ("NORMALIZED_FORME".equals(kind)) {
            Document ganging = Document.parse(payload).get("ganging", Document.class);
            if (ganging != null) {
                doc.put(GANGING_SOURCES, ganging.getList("sections", Document.class).stream()
                        .map(section -> section.getString("sourceResultId")).distinct().toList());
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
            throw new IllegalStateException("图形工作流已结束接收");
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
        mongo.updateMulti(expired, cancelPreparation("接收图形工作流超时"), COLLECTION);
        return mongo.find(Query.query(Criteria.where("status").is("CANCELLING")).limit(100),
                Document.class, COLLECTION).stream().map(this::view).toList();
    }

    public void finishCancelledConfirmation(String id) {
        Date now = new Date();
        mongo.updateFirst(inState(id, "CANCELLING"), new Update().set("status", "FAILED").unset("submitting")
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
    public GraphicsWorkflow claim(String owner) {
        return claim(owner, Set.of(), 900_000L);
    }

    public GraphicsWorkflow claim(String owner, Set<String> kinds, long timeoutMs) {
        Date now = new Date();
        Criteria queued = Criteria.where("status").is("QUEUED");
        if (!kinds.isEmpty()) queued.and("kind").in(kinds);
        Query query = Query.query(queued).with(Sort.by("createdAt"));
        Update start = new Update().set("status", "RUNNING").set("owner", owner).set("updatedAt", now)
                .set("leaseUntil", new Date(now.getTime() + 120_000))
                .set("deadlineAt", new Date(now.getTime() + timeoutMs));
        Document doc = mongo.findAndModify(query, start, FindAndModifyOptions.options().returnNew(true),
                Document.class, COLLECTION);
        return doc == null ? null : view(doc);
    }

    public long queuedCount(Set<String> kinds) {
        return mongo.count(Query.query(Criteria.where("status").in("QUEUED", "PREPARING").and("kind").in(kinds))
                .withReadPreference(ReadPreference.primary()), COLLECTION);
    }

    // 在不可逆的算法交接前抢占提交权。回退、超时和提交互斥。
    public boolean beginLayoutSubmission(String id, String owner) {
        Query query = inState(id, "RUNNING").addCriteria(Criteria.where("owner").is(owner)
                .and("deadlineAt").gt(new Date()).and("submitting").ne(true));
        return mongo.updateFirst(query, new Update().set("submitting", true), COLLECTION).getModifiedCount() == 1;
    }

    public boolean cancelRunningLayout(String id, String owner, String error) {
        Query query = inState(id, "RUNNING").addCriteria(Criteria.where("owner").is(owner).and("submitting").ne(true));
        return mongo.updateFirst(query, cancelPreparation(error), COLLECTION).getModifiedCount() == 1;
    }

    public boolean cancelRejectedLayout(String id, String owner, String error) {
        Query query = inState(id, "RUNNING").addCriteria(Criteria.where("owner").is(owner).and("submitting").is(true));
        return mongo.updateFirst(query, cancelPreparation(error), COLLECTION).getModifiedCount() == 1;
    }

    public void markUncertain(String id, String owner, String reason) {
        mongo.updateFirst(inState(id, "RUNNING").addCriteria(Criteria.where("owner").is(owner)),
                new Update().set("status", "RECOVERY_REQUIRED").set("error", reason)
                        .set("restoreUnsubmitted", true)
                        .set("updatedAt", new Date()).unset("leaseUntil")
                        .set("expireAt", new Date(System.currentTimeMillis() + Duration.ofDays(7).toMillis())), COLLECTION);
    }
    public void recordLayoutAcceptance(String id, String owner) {
        // 可能刚刚超出执行期限；只记录同一 worker 发出的这一笔请求。
        Query query = Query.query(Criteria.where("_id").is(id).and("owner").is(owner)
                .and("submitting").is(true).and("status").in("RUNNING", "RECOVERY_REQUIRED"));
        mongo.updateFirst(query, new Update().set("algorithmAcceptedAt", new Date()), COLLECTION);
    }

    public void finish(String id, String owner, String result, String error) {
        finish(id, owner, result, error, false);
    }

    public void finishNestingCallback(String id, String owner, String result, String error) {
        finish(id, owner, result, error, true);
    }

    private void finish(String id, String owner, String result, String error, boolean callbackApplied) {
        Query query = Query.query(Criteria.where("_id").is(id).and("status").is("RUNNING").and("owner").is(owner));
        Date now = new Date();
        Update update = new Update().set("status", error == null ? "SUCCEEDED" : "FAILED")
                .set("result", result).set("error", error).set("updatedAt", now)
                .set("expireAt", new Date(now.getTime() + Duration.ofDays(7).toMillis()))
                .unset("leaseUntil").unset(GANGING_SOURCES);
        if (callbackApplied) update.set("callbackApplied", true);
        mongo.updateFirst(query, update, COLLECTION);
    }

    /** 未经处理、处理异常、已忽略的重复回调均不能证明提交结果。 */
    public GraphicsWorkflow findLayoutCallback(String factory, String layoutId, Date createdAt) {
        var query = Query.query(Criteria.where("manufacturerMetaId").is(factory).and("businessId").is(layoutId)
                        .and("kind").in("NESTING_CALLBACK", "NORMALIZED_NESTING_CALLBACK")
                        .and("callbackApplied").is(true).and("createdAt").gte(createdAt))
                .withReadPreference(ReadPreference.primary()).with(Sort.by("createdAt", "_id"));
        query.fields().include("manufacturerMetaId", "businessId", "kind", "status", "error", "updatedAt");
        Document doc = mongo.findOne(query, Document.class, COLLECTION);
        return doc == null ? null : view(doc);
    }

    /** 直接从持久化的工作流读取，跨实例可补查。相同毫秒用任务 ID 分页。 */
    public List<GraphicsWorkflow> layoutFailures(String factory, Date after, String afterId) {
        Criteria criteria = Criteria.where("manufacturerMetaId").is(factory)
                .and("kind").in("TO_LAYOUT", "RESULT_TO_LAYOUT", "NESTING_CALLBACK", "NORMALIZED_NESTING_CALLBACK")
                .and("status").in("FAILED", "RECOVERY_REQUIRED");
        if (after != null) {
            criteria.orOperator(Criteria.where("updatedAt").gt(after),
                    Criteria.where("updatedAt").is(after).and("_id").gt(afterId));
        }
        var direction = after == null ? Sort.Direction.DESC : Sort.Direction.ASC;
        Query query = Query.query(criteria).withReadPreference(ReadPreference.primary())
                .with(Sort.by(direction, "updatedAt", "_id")).limit(50);
        query.fields().include("manufacturerMetaId", "kind", "businessId", "layoutId", "status", "updatedAt");
        List<Document> docs = mongo.find(query, Document.class, COLLECTION);
        return (after == null ? docs.reversed() : docs).stream().map(this::view).toList();
    }

    public record Review(String id, String factory, String layoutId, Date createdAt, boolean accepted) {}

    private Criteria pendingReview() {
        return Criteria.where("status").is("RECOVERY_REQUIRED").and("submitting").is(true)
                .and("kind").in("TO_LAYOUT", "RESULT_TO_LAYOUT")
                .and("restoreUnsubmitted").exists(false);
    }

    /** 原子延迟下次检查，避免无回执的旧任务阻塞后续批次或多实例同时核对。 */
    public Review claimLayoutReview() {
        Date now = new Date();
        Query query = Query.query(pendingReview().and("layoutId").ne(null).orOperator(Criteria.where("nextReviewAt").exists(false),
                        Criteria.where("nextReviewAt").lte(now))).with(Sort.by("nextReviewAt"));
        query.fields().include("manufacturerMetaId", "layoutId", "createdAt", "algorithmAcceptedAt");
        Document doc = mongo.findAndModify(query, new Update().set("nextReviewAt", new Date(now.getTime() + 60_000)),
                Document.class, COLLECTION);
        return doc == null ? null : new Review(doc.getString("_id"), doc.getString("manufacturerMetaId"),
                doc.getString("layoutId"), doc.getDate("createdAt"), doc.getDate("algorithmAcceptedAt") != null);
    }

    public boolean resolveLayoutReview(Review review, String result, String callbackId) {
        var criteria = pendingReview().and("_id").is(review.id()).and("manufacturerMetaId").is(review.factory())
                .and("layoutId").is(review.layoutId());
        if (callbackId == null) criteria.and("algorithmAcceptedAt").exists(true);
        var update = new Update().set("status", "SUCCEEDED").set("result", result)
                .set("reconciledBy", callbackId == null ? "HTTP" : callbackId).set("updatedAt", new Date())
                .unset("nextReviewAt").unset("error");
        return mongo.updateFirst(Query.query(criteria), update, COLLECTION).getModifiedCount() == 1;
    }

    public void heartbeat(String owner,Collection<String> ids){if(!ids.isEmpty())mongo.updateMulti(Query.query(Criteria.where("_id").in(ids).and("owner").is(owner).and("status").is("RUNNING")),new Update().set("leaseUntil",new Date(System.currentTimeMillis()+120000)),COLLECTION);}
    public void failAbandoned(){
        Date now=new Date();
        // Do not replay a possibly committed production write automatically after a process crash.
        mongo.updateMulti(Query.query(Criteria.where("status").is("RUNNING").orOperator(
                        Criteria.where("leaseUntil").lt(now), Criteria.where("deadlineAt").lt(now))),
                new Update().set("status", "RECOVERY_REQUIRED")
                        .set("restoreUnsubmitted", true).unset(GANGING_SOURCES)
                        .set("error", "工作流超时或执行进程失联；请核对业务结果后重试，避免重复生产片或制版提交")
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

    /** 客户端按工厂查询工作流进度，无需加载最大 10 MiB 的原始请求或占用凭据。 */
    public GraphicsWorkflow findStatus(String id, String tenant) {
        Query query = Query.query(Criteria.where("_id").is(id).and("manufacturerMetaId").is(tenant))
                .withReadPreference(ReadPreference.primary());
        query.fields().include("manufacturerMetaId", "kind", "businessId", "status", "layoutId",
                "createdAt", "updatedAt", "submitting", "result", "error");
        Document job = mongo.findOne(query, Document.class, COLLECTION);
        return job == null ? null : view(job);
    }

    public GraphicsWorkflow find(String id,String tenant){Document doc=mongo.findOne(Query.query(Criteria.where("_id").is(id).and("manufacturerMetaId").is(tenant))
            .withReadPreference(ReadPreference.primary()),Document.class,COLLECTION);return doc==null?null:view(doc);}
    public List<GraphicsWorkflow> list(String business,String tenant){return mongo.find(Query.query(Criteria.where("manufacturerMetaId").is(tenant).and("businessId").is(business)).with(Sort.by(Sort.Direction.DESC,"createdAt")).limit(100),Document.class,COLLECTION).stream().map(this::view).toList();}
    private GraphicsWorkflow view(Document d){return new GraphicsWorkflow(d.getString("_id"),d.getString("manufacturerMetaId"),d.getString("kind"),d.getString("businessId"),d.getString("status"),d.getString("payload"),d.getString("result"),d.getString("error"),d.getDate("createdAt"),d.getDate("updatedAt"),d.getString("owner"),
            d.getString("layoutId"), Boolean.TRUE.equals(d.getBoolean("submitting")));}
}
