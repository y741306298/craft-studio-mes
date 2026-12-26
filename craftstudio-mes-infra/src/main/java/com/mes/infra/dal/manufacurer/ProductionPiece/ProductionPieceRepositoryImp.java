package com.mes.infra.dal.manufacurer.ProductionPiece;

import com.mes.domain.manufacturer.procedureFlow.vo.ProcessingFlowCondition;
import com.mes.domain.manufacturer.procedureFlow.enums.NodeStatus;
import com.mes.domain.manufacturer.productionPiece.entity.PrintedPieceTransfer;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.repository.ProductionPieceRepository;
import com.mes.infra.base.BaseRepositoryImp;
import com.mongodb.ReadPreference;
import com.mongodb.client.result.UpdateResult;
import com.mes.infra.db.mongodb.SoftDeleteQuery;
import com.mes.infra.dal.manufacurer.ProductionPiece.po.ProductionPiecePo;
import com.mes.domain.order.orderInfo.vo.OrderChannelInfo;
import com.piliofpala.craftstudio.shared.domain.file.vo.ImageFile;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.mongodb.core.aggregation.AggregationExpression;
import org.springframework.data.mongodb.core.aggregation.AggregationUpdate;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

@Repository
@Slf4j
public class ProductionPieceRepositoryImp extends BaseRepositoryImp<ProductionPiece, ProductionPiecePo> implements ProductionPieceRepository {

    /** Reject stale complete-entity writes that would undo an asynchronous packaging transfer or erase its receipt. */
    @Override
    public void update(ProductionPiece piece) {
        Long expected = piece.getPackagingRevision();
        piece.setPackagingRevision(expected == null ? 1L : expected + 1);
        piece.setUpdateTime(new Date());
        ProductionPiecePo replacement = com.mes.infra.base.BasePO.fromDO(piece, poClass());
        ProductionPiecePo previous = mongoTemplate.findAndReplace(
                new SoftDeleteQuery(Criteria.where("_id").is(piece.getId()).and("packagingRevision").is(expected)), replacement,
                org.springframework.data.mongodb.core.FindAndReplaceOptions.options());
        if (previous == null) {
            piece.setPackagingRevision(expected);
            throw new org.springframework.dao.OptimisticLockingFailureException("Production piece changed; reload before saving");
        }
    }

    @Override
    public void batchUpdate(List<ProductionPiece> pieces) {
        if (pieces == null || pieces.isEmpty()) return;
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, poClass());
        for (ProductionPiece piece : pieces) {
            Long expected = piece.getPackagingRevision();
            piece.setPackagingRevision(expected == null ? 1L : expected + 1);
            piece.setUpdateTime(new Date());
            bulk.replaceOne(new SoftDeleteQuery(Criteria.where("_id").is(piece.getId()).and("packagingRevision").is(expected)),
                    com.mes.infra.base.BasePO.fromDO(piece, poClass()), org.springframework.data.mongodb.core.FindAndReplaceOptions.options());
        }
        if (bulk.execute().getMatchedCount() != pieces.size())
            throw new org.springframework.dao.OptimisticLockingFailureException("Production pieces changed; reload before retrying batch");
    }

    private static final String PENDING_PACKAGING_NODE_ID = "NODE_PENDING_PACKING";
    private static final String PENDING_PACKAGING_NODE_NAME = "待打包";

    @Override
    public long reservePendingTypesettingQuantities(Map<String, Integer> requiredQuantities) {
        return reserveLayoutPieces(null, requiredQuantities);
    }

    /** 命中快照时只核对当前工厂、版本、工艺数量和本次占用凭据，不能用缓存证明仍有占用。 */
    @Override
    public Map<String, ProductionPiece> findLayoutReservationStates(Collection<String> ids, String workflowId) {
        if (ids.isEmpty()) return Map.of();
        Query query = new SoftDeleteQuery(Criteria.where("_id").in(ids))
                .withReadPreference(ReadPreference.primary());
        query.fields().include("manufacturerId", "packagingRevision", "procedureFlow",
                "layoutReservations." + workflowId);
        Map<String, ProductionPiece> states = new HashMap<>();
        for (ProductionPiecePo po : mongoTemplate.find(query, poClass())) {
            states.put(po.getId(), po.toDO());
        }
        return states;
    }

    @Override
    public long reserveLayoutPieces(String workflowId, Map<String, Integer> requiredQuantities) {
        if (requiredQuantities == null || requiredQuantities.isEmpty()) {
            return 0;
        }
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.ORDERED, poClass());
        int operationCount = 0;
        Date updateTime = new Date();
        for (Map.Entry<String, Integer> entry : requiredQuantities.entrySet()) {
            String id = entry.getKey();
            Integer required = entry.getValue();
            if (id == null || id.isBlank() || required == null || required <= 0) {
                continue;
            }
            // 两个条件互斥，因此同一零件只会命中一次。数量恰好用尽时同步完成“待排版”节点。
            for (boolean exhausting : new boolean[]{true, false}) {
                Query query = pendingTypesettingReservationQuery(id, required, exhausting);
                Update update = pendingTypesettingReservationUpdate(required, updateTime);
                if (exhausting) update.set("procedureFlow.nodes.$[pendingNode].nodeStatus", NodeStatus.COMPLETED);
                if (workflowId != null) {
                    String receipt = "layoutReservations." + workflowId;
                    query.addCriteria(Criteria.where(receipt).exists(false));
                    update.set(receipt, required).inc("packagingRevision", 1L);
                }
                bulk.updateOne(query, update);
            }
            operationCount++;
        }
        if (operationCount == 0) {
            return 0;
        }
        return bulk.execute().getMatchedCount();
    }

    // standalone MongoDB 无跨文档事务。数量和凭据在同一条更新里写入或撤销，部分成功也可安全重试。
    @Override
    public void releaseLayoutPieces(String workflowId, Map<String, Integer> quantities) {
        if (quantities.isEmpty()) return;
        String receipt = "layoutReservations." + workflowId;
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, poClass());
        quantities.forEach((id, count) -> {
            Query query = new SoftDeleteQuery(Criteria.where("_id").is(id).and(receipt).is(count).andOperator(
                    Criteria.where("procedureFlow.nodes").elemMatch(Criteria.where("nodeName").is("待排版")),
                    Criteria.where("procedureFlow.nodes").elemMatch(
                            Criteria.where("nodeName").is("排版中").and("pieceQuantity").gte(count))));
            bulk.updateOne(query, pendingTypesettingReservationUpdate(-count, new Date())
                    .set("procedureFlow.nodes.$[pendingNode].nodeStatus", NodeStatus.PENDING)
                    .unset(receipt).inc("packagingRevision", 1L));
        });
        bulk.execute();
        Query remaining = Query.query(Criteria.where("_id").in(quantities.keySet()).and(receipt).exists(true))
                .withReadPreference(ReadPreference.primary());
        if (mongoTemplate.exists(remaining, poClass())) {
            throw new IllegalStateException("排版节点异常，部分零件无法回退：" + workflowId);
        }
    }

    @Override
    public void commitLayoutPieces(String workflowId, Collection<String> ids) {
        if (ids.isEmpty()) return;
        String receipt = "layoutReservations." + workflowId;
        mongoTemplate.updateMulti(Query.query(Criteria.where("_id").in(ids).and(receipt).exists(true)),
                new Update().unset(receipt).inc("packagingRevision", 1L), poClass());
    }

    private Query pendingTypesettingReservationQuery(String id, int required, boolean exhausting) {
        Criteria pendingQuantity = Criteria.where("nodeName").is("待排版").and("pieceQuantity");
        if (exhausting) {
            pendingQuantity.is(required);
        } else {
            pendingQuantity.gt(required);
        }
        return new SoftDeleteQuery(Criteria.where("_id").is(id).andOperator(
                Criteria.where("procedureFlow.nodes").elemMatch(pendingQuantity),
                Criteria.where("procedureFlow.nodes").elemMatch(Criteria.where("nodeName").is("排版中"))));
    }

    private Update pendingTypesettingReservationUpdate(int required, Date updateTime) {
        return new Update()
                .inc("procedureFlow.nodes.$[pendingNode].pieceQuantity", -required)
                .inc("procedureFlow.nodes.$[inProgressNode].pieceQuantity", required)
                .set("procedureFlow.nodes.$[inProgressNode].nodeStatus",
                        com.mes.domain.manufacturer.procedureFlow.enums.NodeStatus.PENDING)
                .set("updateTime", updateTime)
                .filterArray(Criteria.where("pendingNode.nodeName").is("待排版"))
                .filterArray(Criteria.where("inProgressNode.nodeName").is("排版中"));
    }

    @Override
    public long transferTypesettingQuantitiesToPrinting(Map<String, Integer> requiredQuantities) {
        if (requiredQuantities == null || requiredQuantities.isEmpty()) {
            return 0;
        }
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.ORDERED, poClass());
        int operationCount = 0;
        Date updateTime = new Date();
        for (Map.Entry<String, Integer> entry : requiredQuantities.entrySet()) {
            String id = entry.getKey();
            Integer required = entry.getValue();
            if (id == null || id.isBlank() || required == null || required <= 0) {
                continue;
            }
            Query exhaustingQuery = quantityTransferQuery(id, required, true);
            Update exhaustingUpdate = quantityTransferUpdate(required, updateTime)
                    .set("procedureFlow.nodes.$[typesettingNode].nodeStatus",
                            com.mes.domain.manufacturer.procedureFlow.enums.NodeStatus.COMPLETED);
            bulk.updateOne(exhaustingQuery, exhaustingUpdate);
            bulk.updateOne(quantityTransferQuery(id, required, false), quantityTransferUpdate(required, updateTime));
            operationCount++;
        }
        if (operationCount == 0) {
            return 0;
        }
        return bulk.execute().getMatchedCount();
    }

    private Query quantityTransferQuery(String id, int required, boolean exhausting) {
        Criteria quantity = Criteria.where("nodeName").is("排版中").and("pieceQuantity");
        if (exhausting) {
            quantity.is(required);
        } else {
            quantity.gt(required);
        }
        return new SoftDeleteQuery(Criteria.where("_id").is(id).andOperator(
                Criteria.where("procedureFlow.nodes").elemMatch(quantity),
                Criteria.where("procedureFlow.nodes").elemMatch(Criteria.where("nodeName").is("打印中"))));
    }

    @Override
    public boolean preparePlateQuantitiesForPrinting(String manufacturerId, String plateId, Map<String, Integer> quantities) {
        if (quantities.isEmpty()) {
            return true;
        }
        Query pending = new SoftDeleteQuery(Criteria.where("manufacturerId").is(manufacturerId)
                .and("_id").in(quantities.keySet()).and("printPreparationIds").ne(plateId))
                .withReadPreference(ReadPreference.primary());
        pending.fields().include("packagingRevision");
        List<ProductionPiecePo> unprepared = mongoTemplate.find(pending, poClass());
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.ORDERED, poClass());
        Date now = new Date();
        for (ProductionPiecePo piece : unprepared) {
            int required = quantities.get(piece.getId());
            Long revision = piece.getPackagingRevision();
            long nextRevision = revision == null ? 1L : revision + 1;
            Query exhausting = unpreparedPlatePiece(quantityTransferQuery(piece.getId(), required, true), manufacturerId, plateId, revision);
            Query partial = unpreparedPlatePiece(quantityTransferQuery(piece.getId(), required, false), manufacturerId, plateId, revision);
            bulk.updateOne(exhausting, quantityTransferUpdate(required, now)
                    .set("procedureFlow.nodes.$[typesettingNode].nodeStatus", NodeStatus.COMPLETED)
                    .set("packagingRevision", nextRevision)
                    .addToSet("printPreparationIds", plateId));
            bulk.updateOne(partial, quantityTransferUpdate(required, now)
                    .set("packagingRevision", nextRevision).addToSet("printPreparationIds", plateId));
        }
        if (!unprepared.isEmpty() && bulk.execute().getMatchedCount() == quantities.size()) {
            return true;
        }
        // 已划转和本次成功划转的工件都应具有同一个印版标识。
        Query prepared = new SoftDeleteQuery(Criteria.where("manufacturerId").is(manufacturerId)
                .and("_id").in(quantities.keySet()).and("printPreparationIds").is(plateId))
                .withReadPreference(ReadPreference.primary());
        return mongoTemplate.count(prepared, poClass()) == quantities.size();
    }

    private Query unpreparedPlatePiece(Query query, String manufacturerId, String plateId, Long revision) {
        return query.addCriteria(Criteria.where("manufacturerId").is(manufacturerId)
                .and("printPreparationIds").ne(plateId).and("packagingRevision").is(revision));
    }

    private Update quantityTransferUpdate(int required, Date updateTime) {
        return new Update()
                .inc("procedureFlow.nodes.$[typesettingNode].pieceQuantity", -required)
                .inc("procedureFlow.nodes.$[printingNode].pieceQuantity", required)
                .set("procedureFlow.nodes.$[printingNode].nodeStatus",
                        com.mes.domain.manufacturer.procedureFlow.enums.NodeStatus.PENDING)
                .set("updateTime", updateTime)
                .filterArray(Criteria.where("typesettingNode.nodeName").is("排版中"))
                .filterArray(Criteria.where("printingNode.nodeName").is("打印中"));
    }

    @Override
    public Class<ProductionPiecePo> poClass() {
        return ProductionPiecePo.class;
    }

    @Override
    public List<ProductionPiece> findByProductionPieceIds(Collection<String> productionPieceIds) {
        if (productionPieceIds == null || productionPieceIds.isEmpty()) {
            return Collections.emptyList();
        }
        Query query = new SoftDeleteQuery(new Criteria().orOperator(
                Criteria.where("productionPieceId").in(productionPieceIds),
                Criteria.where("_id").in(productionPieceIds)));
        return mongoTemplate.find(query, poClass()).stream().map(ProductionPiecePo::toDO).toList();
    }

    @Override
    public List<ProductionPiece> findForPrintCompletion(String manufacturerId, Collection<String> ids) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerId").is(manufacturerId).orOperator(
                Criteria.where("_id").in(ids), Criteria.where("productionPieceId").in(ids)));
        query.fields().include("productionPieceId").include("quantity").include("packagingRevision")
                .include("printCompletionIds").include("procedureFlow.nodes.nodeId")
                .include("procedureFlow.nodes.pieceQuantity");
        return mongoTemplate.find(query, poClass()).stream().map(ProductionPiecePo::toDO).toList();
    }

    @Override
    public boolean transferPrintedPieces(String manufacturerId, String completionId, List<PrintedPieceTransfer> transfers) {
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, poClass());
        Date now = new Date();
        for (PrintedPieceTransfer transfer : transfers) {
            Criteria expected = Criteria.where("_id").is(transfer.pieceId()).and("manufacturerId").is(manufacturerId)
                    .and("packagingRevision").is(transfer.revision()).and("printCompletionIds").ne(completionId)
                    .andOperator(nodeWithQuantity(PrintedPieceTransfer.PRINTING, transfer.printing()),
                            nodeWithQuantity(PrintedPieceTransfer.PACKING, transfer.packing()));
            Update update = new Update().set("procedureFlow.nodes.$[printing].pieceQuantity", transfer.remaining())
                    .set("procedureFlow.nodes.$[packing].pieceQuantity", transfer.pendingPacking())
                    .set("procedureFlow.nodes.$[packing].nodeStatus", NodeStatus.PENDING)
                    .filterArray(Criteria.where("printing.nodeId").is(PrintedPieceTransfer.PRINTING))
                    .filterArray(Criteria.where("packing.nodeId").is(PrintedPieceTransfer.PACKING))
                    .addToSet("printCompletionIds", completionId)
                    .set("packagingRevision", transfer.revision() == null ? 1L : transfer.revision() + 1)
                    .set("updateTime", now);
            if (transfer.remaining() == 0) {
                update.set("procedureFlow.nodes.$[printing].nodeStatus", NodeStatus.COMPLETED);
            }
            bulk.updateOne(new SoftDeleteQuery(expected), update);
        }
        return bulk.execute().getMatchedCount() == transfers.size();
    }

    private Criteria nodeWithQuantity(String nodeId, Integer quantity) {
        return Criteria.where("procedureFlow.nodes").elemMatch(Criteria.where("nodeId").is(nodeId)
                .and("pieceQuantity").is(quantity));
    }

    @Override
    public List<ProductionPiece> findByOrderItemIds(Collection<String> orderItemIds) {
        if (orderItemIds == null || orderItemIds.isEmpty()) {
            return Collections.emptyList();
        }
        Query query = new SoftDeleteQuery(Criteria.where("orderItemId").in(orderItemIds));
        return mongoTemplate.find(query, poClass()).stream().map(ProductionPiecePo::toDO).toList();
    }

    @Override
    public List<ProductionPiece> findPendingPackagingPiecesByOrderItemIds(String manufacturerId,
            Collection<String> orderItemIds, String materialName) {
        if (orderItemIds == null || orderItemIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<Criteria> criteria = new ArrayList<>();
        criteria.add(Criteria.where("manufacturerId").is(manufacturerId));
        criteria.add(Criteria.where("orderItemId").in(orderItemIds));
        Criteria pendingPackagingNode = new Criteria().andOperator(
                new Criteria().orOperator(
                        Criteria.where("nodeId").is(PENDING_PACKAGING_NODE_ID),
                        Criteria.where("nodeName").is(PENDING_PACKAGING_NODE_NAME)),
                Criteria.where("pieceQuantity").gt(0));
        criteria.add(Criteria.where("procedureFlow.nodes").elemMatch(pendingPackagingNode));
        if (materialName != null && !materialName.isBlank()) {
            criteria.add(Criteria.where("materialConfig.materialSnapshot.name")
                    .regex(Pattern.quote(materialName), "i"));
        }
        Query query = new SoftDeleteQuery(new Criteria().andOperator(criteria.toArray(new Criteria[0])));
        long start = System.nanoTime();
        List<ProductionPiecePo> pos = mongoTemplate.find(query, poClass());
        log.info("MongoDB query findPendingPackagingPiecesByOrderItemIds completed: manufacturerId={}, orderItemIds={}, results={}, elapsedMs={}",
                manufacturerId, orderItemIds.size(), pos.size(), (System.nanoTime() - start) / 1_000_000.0);
        return pos.stream().map(ProductionPiecePo::toDO).toList();
    }

    @Override
    public List<ProductionPiece> findPendingTypesettingPiecesByOrderItemIds(String manufacturerId,
            Collection<String> orderItemIds, String materialName,
            List<ProcessingFlowCondition> processNames, String routeId, Date startTime, Date endTime) {
        if (orderItemIds == null || orderItemIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<Criteria> criteria = new ArrayList<>();
        criteria.add(Criteria.where("manufacturerId").is(manufacturerId));
        criteria.add(Criteria.where("orderItemId").in(orderItemIds));
        criteria.add(Criteria.where("procedureFlow.nodes").elemMatch(
                Criteria.where("nodeName").is("待排版").and("pieceQuantity").gt(0)));
        if (materialName != null && !materialName.isBlank()) {
            criteria.add(Criteria.where("materialConfig.materialSnapshot.name")
                    .regex(Pattern.quote(materialName.trim()), "i"));
        }
        if (routeId != null && !routeId.isBlank()) {
            criteria.add(Criteria.where("routeId").is(routeId));
        }
        if (startTime != null) {
            criteria.add(Criteria.where("createTime").gte(startTime));
        }
        if (endTime != null) {
            criteria.add(Criteria.where("createTime").lte(endTime));
        }
        if (processNames != null) {
            processNames.stream().filter(Objects::nonNull)
                    .filter(condition -> condition.getProcessName() != null
                            && !condition.getProcessName().isBlank())
                    .forEach(condition -> {
                        Criteria node = Criteria.where("nodeName").is(condition.getProcessName());
                        if (condition.getAccessoryName() != null && !condition.getAccessoryName().isBlank()) {
                            node.and("paramConfigs.param.accessorySnapshot.name").is(condition.getAccessoryName());
                        }
                        criteria.add(Criteria.where("procedureFlow.nodes").elemMatch(node));
                    });
        }
        Query query = new SoftDeleteQuery(new Criteria().andOperator(criteria.toArray(new Criteria[0])));
        query.with(Sort.by(Sort.Order.asc("createTime")));
        return mongoTemplate.find(query, poClass()).stream().map(ProductionPiecePo::toDO).toList();
    }

    @Override
    public long clearRouteBindingsByOrderItemIds(Collection<String> orderItemIds) {
        if (orderItemIds == null || orderItemIds.isEmpty()) {
            return 0;
        }
        Query query = new SoftDeleteQuery(Criteria.where("orderItemId").in(orderItemIds));
        Update update = new Update()
                .unset("routeId")
                .unset("routeNodeId")
                .set("updateTime", new Date());
        return mongoTemplate.updateMulti(query, update, poClass()).getModifiedCount();
    }
    
    @Override
    public void updateByProductionPieceId(ProductionPiece productionPiece) {
        if (productionPiece == null || productionPiece.getProductionPieceId() == null) {
            throw new IllegalArgumentException("productionPiece 和 productionPieceId 不能为空");
        }
        
        // 先根据 productionPieceId 查询现有记录
        java.util.Map<String, Object> filters = new java.util.HashMap<>();
        filters.put("productionPieceId", productionPiece.getProductionPieceId());
        java.util.List<ProductionPiece> existingList = filterList(1, 1, filters);
        
        if (existingList.isEmpty()) {
            throw new IllegalArgumentException("生产工件不存在：" + productionPiece.getProductionPieceId());
        }
        
        // 获取现有记录的 id（MongoDB 的_id）
        ProductionPiece existing = existingList.get(0);
        
        // 设置 id 后调用父类的 update 方法
        productionPiece.setId(existing.getId());
        update(productionPiece);
    }

    @Override
    public void updateUrgentByOrderItemId(String orderItemId, Boolean isUrgent) {
        if (orderItemId == null || orderItemId.isBlank()) {
            throw new IllegalArgumentException("订单项目 ID 不能为空");
        }
        if (isUrgent == null) {
            throw new IllegalArgumentException("加急状态不能为空");
        }

        Query query = new SoftDeleteQuery(Criteria.where("orderItemId").is(orderItemId));
        Update update = new Update()
                .set("isUrgent", isUrgent)
                .set("updateTime", new Date());
        mongoTemplate.updateMulti(query, update, poClass());
    }

    @Override
    public long updateChannelByIds(Collection<String> ids, OrderChannelInfo channel) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        Query query = new SoftDeleteQuery(Criteria.where("_id").in(ids));
        Update update = new Update().set("channel", channel).set("updateTime", new Date());
        return mongoTemplate.updateMulti(query, update, poClass()).getModifiedCount();
    }

    @Override
    public boolean updateAutoLayoutPadding(ProductionPiece source, double width, double height, ImageFile mask) {
        Long revision = source.getPackagingRevision();
        String originalMask = source.getMaskImageFile() == null ? null : source.getMaskImageFile().getRawFile();
        Query query = new SoftDeleteQuery(Criteria.where("_id").is(source.getId())
                .and("packagingRevision").is(revision)
                .and("width").is(source.getWidth())
                .and("height").is(source.getHeight())
                .and("routeSvg").is(source.getRouteSvg())
                .and("maskImageFile.rawFile").is(originalMask));
        Update update = new Update()
                .set("width", width)
                .set("height", height)
                .set("routeSvg", mask.getRawFile())
                .set("maskImageFile", mask)
                .set("autoLayoutPaddedSvg", mask.getRawFile())
                .set("packagingRevision", revision == null ? 1L : revision + 1)
                .set("updateTime", new Date());
        if (source.getTrueWidth() != null) {
            update.set("trueWidth", width);
        }
        if (source.getTrueHeight() != null) {
            update.set("trueHeight", height);
        }
        return mongoTemplate.updateFirst(query, update, poClass()).getMatchedCount() == 1;
    }

    @Override
    public long deleteByOrderItemId(String orderItemId) {
        if (orderItemId == null || orderItemId.isBlank()) {
            throw new IllegalArgumentException("订单项目 ID 不能为空");
        }

        Query query = new SoftDeleteQuery(Criteria.where("orderItemId").is(orderItemId));
        Update update = new Update()
                .set(SoftDeleteQuery.DELETED_AT, new Date())
                .set("updateTime", new Date());
        UpdateResult result = mongoTemplate.updateMulti(query, update, poClass());
        return result.getModifiedCount();
    }

    @Override
    public long deleteByOrderItemIds(Collection<String> orderItemIds) {
        if (orderItemIds == null || orderItemIds.isEmpty()) {
            return 0;
        }

        Date now = new Date();
        Query query = new SoftDeleteQuery(Criteria.where("orderItemId").in(orderItemIds));
        Update update = new Update()
                .set(SoftDeleteQuery.DELETED_AT, now)
                .set("updateTime", now);
        return mongoTemplate.updateMulti(query, update, poClass()).getModifiedCount();
    }

    @Override
    public long resetToPendingTypesettingByOrderItemIds(Collection<String> orderItemIds) {
        if (orderItemIds == null || orderItemIds.isEmpty()) {
            return 0;
        }

        Query query = new SoftDeleteQuery(Criteria.where("orderItemId").in(orderItemIds));
        AggregationExpression resetNodeQuantities = context -> new org.bson.Document("$map",
                new org.bson.Document("input", "$procedureFlow.nodes")
                        .append("as", "node")
                        .append("in", new org.bson.Document("$mergeObjects", List.of(
                                "$$node",
                                new org.bson.Document("pieceQuantity",
                                        new org.bson.Document("$cond", List.of(
                                                new org.bson.Document("$eq", List.of("$$node.nodeName", "待排版")),
                                                1,
                                                0)))))));
        AggregationUpdate update = AggregationUpdate.update()
                .set("status").toValue(
                        com.mes.domain.manufacturer.productionPiece.enums.ProductionPieceStatus.PROCESSING.getCode())
                .set("procedureFlow.nodes").toValue(resetNodeQuantities)
                .set("updateTime").toValue(new Date());
        return mongoTemplate.updateMulti(query, update, poClass()).getModifiedCount();
    }

    @Override
    public List<ProductionPiece> listPendingPackagingPiecesByConditions(String manufacturerId, String materialName, List<ProcessingFlowCondition> processNames, Double width, String routeId) {
        List<Criteria> criteriaList = new ArrayList<>();
        criteriaList.add(Criteria.where("manufacturerId").is(manufacturerId));
        criteriaList.add(Criteria.where("status").is(com.mes.domain.manufacturer.productionPiece.enums.ProductionPieceStatus.PROCESSING.getCode()));
        criteriaList.add(Criteria.where("procedureFlow.nodes").elemMatch(
                Criteria.where("nodeName").is("待打包").and("pieceQuantity").gt(0)
        ));

        if (materialName != null && !materialName.isBlank()) {
            criteriaList.add(Criteria.where("materialConfig.materialSnapshot.name").is(materialName));
        }
        List<Criteria> processCriteria = processNames == null ? List.of() : processNames.stream()
                .filter(Objects::nonNull)
                .filter(condition -> condition.getProcessName() != null && !condition.getProcessName().isBlank())
                .map(condition -> {
                    Criteria nodeCriteria = Criteria.where("nodeName").is(condition.getProcessName().trim());
                    if (condition.getAccessoryName() != null && !condition.getAccessoryName().isBlank()) {
                        nodeCriteria.and("paramConfigs.param.accessorySnapshot.name").is(condition.getAccessoryName().trim());
                    }
                    return Criteria.where("procedureFlow.nodes").elemMatch(nodeCriteria);
                })
                .toList();
        criteriaList.addAll(processCriteria);
        if (width != null) {
            criteriaList.add(Criteria.where("width").is(width));
        }
        if (routeId != null && !routeId.isBlank()) {
            criteriaList.add(Criteria.where("routeId").is(routeId));
        }

        Query query = new Query(new Criteria().andOperator(criteriaList.toArray(new Criteria[0])));
        query.addCriteria(Criteria.where("deleteAt").is(null));
        long start = System.nanoTime();
        List<ProductionPiecePo> pos = mongoTemplate.find(query, ProductionPiecePo.class);
        log.info("MongoDB query listPendingPackagingPiecesByConditions completed: manufacturerId={}, results={}, elapsedMs={}",
                manufacturerId, pos.size(), (System.nanoTime() - start) / 1_000_000.0);
        return pos.stream().map(ProductionPiecePo::toDO).toList();
    }

    @Override
    public List<ProductionPiece> listPendingTypesettingPiecesByConditions(String manufacturerId, String materialName,
            List<ProcessingFlowCondition> processNames, String orderItemId, Collection<String> orderItemIds, String routeId, Date startTime, Date endTime,
            boolean urgent, long offset, int size) {
        int pageSize = Math.max(1, size);
        Query query = pendingTypesettingQuery(manufacturerId, materialName, processNames, orderItemId, orderItemIds, routeId,
                startTime, endTime, urgent);
        query.with(Sort.by(Sort.Order.asc("createTime")))
                .skip(Math.max(0, offset))
                .limit(pageSize);
        return mongoTemplate.find(query, ProductionPiecePo.class).stream().map(ProductionPiecePo::toDO).toList();
    }

    @Override
    public long countPendingTypesettingPiecesByConditions(String manufacturerId, String materialName,
            List<ProcessingFlowCondition> processNames, String orderItemId, Collection<String> orderItemIds, String routeId, Date startTime, Date endTime,
            boolean urgent) {
        return mongoTemplate.count(pendingTypesettingQuery(manufacturerId, materialName, processNames, orderItemId, orderItemIds,
                routeId, startTime, endTime, urgent), ProductionPiecePo.class);
    }

    private Query pendingTypesettingQuery(String manufacturerId, String materialName,
            List<ProcessingFlowCondition> processNames, String orderItemId, Collection<String> orderItemIds, String routeId, Date startTime, Date endTime,
            boolean urgent) {
        List<Criteria> criteriaList = new ArrayList<>();
        criteriaList.add(Criteria.where("manufacturerId").is(manufacturerId));
        criteriaList.add(Criteria.where("status").is(com.mes.domain.manufacturer.productionPiece.enums.ProductionPieceStatus.PROCESSING.getCode()));
        criteriaList.add(urgent ? Criteria.where("isUrgent").is(true) : Criteria.where("isUrgent").ne(true));
        criteriaList.add(Criteria.where("procedureFlow.nodes").elemMatch(
                Criteria.where("nodeName").is("待排版").and("pieceQuantity").gt(0)));
        if (materialName != null && !materialName.isBlank()) {
            criteriaList.add(Criteria.where("materialConfig.materialSnapshot.name").is(materialName.trim()));
        }
        if (processNames != null) {
            processNames.stream().filter(Objects::nonNull)
                    .filter(condition -> condition.getProcessName() != null && !condition.getProcessName().isBlank())
                    .forEach(condition -> {
                        Criteria node = Criteria.where("nodeName").is(condition.getProcessName().trim());
                        if (condition.getAccessoryName() != null && !condition.getAccessoryName().isBlank()) {
                            node.and("paramConfigs.param.accessorySnapshot.name").is(condition.getAccessoryName().trim());
                        }
                        criteriaList.add(Criteria.where("procedureFlow.nodes").elemMatch(node));
                    });
        }
        if (orderItemId != null && !orderItemId.isBlank()) {
            criteriaList.add(Criteria.where("orderItemId").is(orderItemId));
        }
        if (orderItemIds != null) {
            criteriaList.add(Criteria.where("orderItemId").in(orderItemIds));
        }
        if (routeId != null && !routeId.isBlank()) {
            criteriaList.add(Criteria.where("routeId").is(routeId));
        }
        if (startTime != null) {
            criteriaList.add(Criteria.where("createTime").gte(startTime));
        }
        if (endTime != null) {
            criteriaList.add(Criteria.where("createTime").lte(endTime));
        }
        Query query = new Query(new Criteria().andOperator(criteriaList.toArray(new Criteria[0])));
        query.addCriteria(Criteria.where("deleteAt").is(null));
        return query;
    }

    @Override
    public long normalizeInProgressStatuses(String manufacturerId, String packedStatus) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerId").is(manufacturerId)
                .and("status").nin(
                        com.mes.domain.manufacturer.productionPiece.enums.ProductionPieceStatus.PROCESSING.getCode(),
                        com.mes.domain.manufacturer.productionPiece.enums.ProductionPieceStatus.RETURNED.getCode(),
                        packedStatus));
        Update update = new Update()
                .set("status", com.mes.domain.manufacturer.productionPiece.enums.ProductionPieceStatus.PROCESSING.getCode())
                .set("updateTime", new Date());
        return mongoTemplate.updateMulti(query, update, ProductionPiecePo.class).getModifiedCount();
    }
}
