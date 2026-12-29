package com.mes.infra.db.mongodb;

import com.mes.infra.dal.delivery.packagingBox.po.PackagingBoxPo;
import com.mes.infra.dal.manufacurer.printingPlate.po.PrintingPlatePo;
import com.mes.infra.dal.manufacurer.typesetting.po.LayoutSpecPo;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.PartialIndexFilter;
import org.springframework.data.mongodb.core.query.Criteria;

/**
 * MongoDB index definitions required by application queries.
 */
@Configuration
public class MongoIndexConfig {

    @Autowired
    private MongoTemplate mongoTemplate;

    @PostConstruct
    public void ensureIndexes() {
        mongoTemplate.indexOps("deliveryPkg").ensureIndex(new Index().on("manufacturerMetaId", Sort.Direction.ASC)
                .on("orderId", Sort.Direction.ASC).named("idx_delivery_pkg_manufacturer_order"));
        mongoTemplate.indexOps("preOrderLabelTask").ensureIndex(new Index().on("orderId", Sort.Direction.ASC)
                .on("updateTime", Sort.Direction.DESC).named("idx_pre_order_label_order_update"));
        mongoTemplate.indexOps("deliveryPackagingTask").ensureIndex(new Index().on("state", Sort.Direction.ASC)
                .on("nextAttemptAt", Sort.Direction.ASC).named("idx_packaging_task_poll"));
        mongoTemplate.indexOps("deliveryPackagingTask").ensureIndex(new Index().on("state", Sort.Direction.ASC)
                .on("leaseUntil", Sort.Direction.ASC).named("idx_packaging_task_lease"));
        mongoTemplate.indexOps("deliveryPackagingTask").ensureIndex(new Index().on("state", Sort.Direction.ASC)
                .on("updatedAt", Sort.Direction.ASC).named("idx_packaging_task_recovery"));
        mongoTemplate.indexOps("deliveryPackagingTask").ensureIndex(new Index().on("orderKey", Sort.Direction.ASC)
                .on("state", Sort.Direction.ASC).named("idx_packaging_label_replacement")
                .partial(PartialIndexFilter.of(Criteria.where("replacedKuaidiNum").exists(true))));
        mongoTemplate.indexOps("orderInfo").ensureIndex(new Index().on("orderId", Sort.Direction.ASC)
                .on("deleteAt", Sort.Direction.ASC).named("idx_order_info_business_id_active"));
        mongoTemplate.indexOps(PackagingBoxPo.class).ensureIndex(new Index().on("code", Sort.Direction.ASC)
                .unique().named("uk_packaging_box_code"));
        var generationTasks = mongoTemplate.indexOps("productionPieceGenerationTask");
        generationTasks.ensureIndex(new Index().on("orderId", Sort.Direction.ASC)
                .on("manufacturerMetaId", Sort.Direction.ASC).named("idx_generation_order_factory"));
        generationTasks.ensureIndex(new Index().on("autoLayoutPending", Sort.Direction.ASC)
                .on("orderId", Sort.Direction.ASC)
                .partial(PartialIndexFilter.of(Criteria.where("autoLayoutPending").is(true)))
                .named("idx_generation_auto_layout"));
        ensureOrderItemIndexes();
        ensureProductionPieceIndexes();
        ensureTypesettingIndexes();
        ensurePrintingPlateIndexes();
        mongoTemplate.indexOps(LayoutSpecPo.class)
                .createIndex(new Index()
                        .on("manufacturerBindings.manufacturerMetaId", Sort.Direction.ASC)
                        .on("useType", Sort.Direction.ASC)
                        .on("deleteAt", Sort.Direction.ASC)
                        .named("idx_layout_spec_manufacturer_use_type"));
    }

    private void ensurePrintingPlateIndexes() {
        var plates = mongoTemplate.indexOps(PrintingPlatePo.class);
        plates.createIndex(plateIndex().on("createTime", Sort.Direction.DESC).on("_id", Sort.Direction.DESC)
                .named("idx_plate_created"));
        plates.createIndex(plateIndex().on("status", Sort.Direction.ASC)
                .on("createTime", Sort.Direction.DESC).on("_id", Sort.Direction.DESC).named("idx_plate_status_created"));
        plates.createIndex(plateIndex().on("orderId", Sort.Direction.ASC)
                .on("createTime", Sort.Direction.DESC).on("_id", Sort.Direction.DESC).named("idx_plate_order_created"));
        plates.createIndex(plateIndex().on("groupId", Sort.Direction.ASC)
                .on("groupOrder", Sort.Direction.ASC).on("_id", Sort.Direction.ASC).named("idx_plate_group_order"));
    }

    private Index plateIndex() {
        return new Index().on("manufacturerMetaId", Sort.Direction.ASC).on("deleteAt", Sort.Direction.ASC);
    }

    private void ensureOrderItemIndexes() {
        mongoTemplate.indexOps("orderItem").ensureIndex(new Index().on("manufacturerId", Sort.Direction.ASC)
                .on("deleteAt", Sort.Direction.ASC).named("idx_order_item_manufacturer_active"));
        mongoTemplate.indexOps("orderItem").ensureIndex(new Index().on("orderItemId", Sort.Direction.ASC)
                .on("deleteAt", Sort.Direction.ASC).named("idx_order_item_business_id_active"));
        mongoTemplate.indexOps("orderItem")
                .ensureIndex(new Index()
                        .on("orderId", Sort.Direction.ASC)
                        .on("orderItemId", Sort.Direction.ASC)
                        .on("manufacturerId", Sort.Direction.ASC)
                        .named("idx_order_item_import_deduplication"));
    }

    private void ensureProductionPieceIndexes() {
        mongoTemplate.indexOps("productionPiece").ensureIndex(new Index().on("productionPieceId", Sort.Direction.ASC)
                .on("deleteAt", Sort.Direction.ASC).named("idx_piece_business_id_active"));
        mongoTemplate.indexOps("productionPiece").ensureIndex(new Index().on("orderItemId", Sort.Direction.ASC)
                .on("deleteAt", Sort.Direction.ASC).named("idx_piece_order_item_active"));
        mongoTemplate.indexOps("productionPiece")
                .ensureIndex(new Index()
                        .on("manufacturerId", Sort.Direction.ASC)
                        .named("idx_production_piece_manufacturer_id"));
        mongoTemplate.indexOps("productionPiece")
                .ensureIndex(new Index()
                        .on("manufacturerId", Sort.Direction.ASC)
                        .on("orderItemId", Sort.Direction.ASC)
                        .on("deleteAt", Sort.Direction.ASC)
                        .on("updateTime", Sort.Direction.DESC)
                        .named("idx_production_piece_manufacturer_order_item_active_update"));
        mongoTemplate.indexOps("productionPiece")
                .ensureIndex(new Index()
                        .on("manufacturerId", Sort.Direction.ASC)
                        .on("orderItemId", Sort.Direction.ASC)
                        .on("deleteAt", Sort.Direction.ASC)
                        .on("procedureFlow.nodes.nodeName", Sort.Direction.ASC)
                        .on("procedureFlow.nodes.pieceQuantity", Sort.Direction.ASC)
                        .named("idx_production_piece_order_item_pending_packaging"));
        mongoTemplate.indexOps("productionPiece")
                .ensureIndex(new Index()
                        .on("manufacturerId", Sort.Direction.ASC)
                        .on("status", Sort.Direction.ASC)
                        .named("idx_production_piece_manufacturer_status"));
        mongoTemplate.indexOps("productionPiece")
                .ensureIndex(new Index()
                        .on("manufacturerId", Sort.Direction.ASC)
                        .on("status", Sort.Direction.ASC)
                        .on("procedureFlow.nodes.nodeName", Sort.Direction.ASC)
                        .on("procedureFlow.nodes.pieceQuantity", Sort.Direction.ASC)
                        .named("idx_production_piece_pending_node"));
        mongoTemplate.indexOps("productionPiece")
                .ensureIndex(new Index()
                        .on("manufacturerId", Sort.Direction.ASC)
                        .on("status", Sort.Direction.ASC)
                        .on("isUrgent", Sort.Direction.DESC)
                        .on("createTime", Sort.Direction.ASC)
                        .named("idx_production_piece_pending_sort"));
        mongoTemplate.indexOps("productionPiece")
                .ensureIndex(new Index()
                        .on("manufacturerId", Sort.Direction.ASC)
                        .on("status", Sort.Direction.ASC)
                        .on("materialConfig.materialSnapshot.name", Sort.Direction.ASC)
                        .on("isUrgent", Sort.Direction.DESC)
                        .on("createTime", Sort.Direction.ASC)
                        .named("idx_production_piece_pending_material_sort"));
    }

    private void ensureTypesettingIndexes() {
        mongoTemplate.indexOps("typesetting_sequence_pool")
                .ensureIndex(new Index()
                        .on("manufacturerMetaId", Sort.Direction.ASC)
                        .on("usageType", Sort.Direction.ASC)
                        .unique().partial(PartialIndexFilter.of(Criteria.where("deleteAt").is(null)))
                        .named("uk_typesetting_sequence_active"));
        // 两个集合都按同一 typesettingCells 元素的来源 ID 和类型核对历史占用。
        for (String collection : java.util.List.of("typesetting", "typesettingResult")) {
            mongoTemplate.indexOps(collection).ensureIndex(new Index()
                    .on("typesettingCells.sourceId", Sort.Direction.ASC)
                    .on("typesettingCells.sourceType", Sort.Direction.ASC)
                    .on("deleteAt", Sort.Direction.ASC)
                    .named("idx_layout_source_reservations"));
        }
        var results = mongoTemplate.indexOps("typesettingResult");
        results.ensureIndex(new Index().on("status", Sort.Direction.ASC).on("boardType", Sort.Direction.ASC)
                .on("deleteAt", Sort.Direction.ASC).on("manufacturerMetaId", Sort.Direction.ASC)
                .on("createTime", Sort.Direction.ASC).named("idx_pending_remainder_factory"));
        // 一个来源残版只能被一条有效的拼版结果占用，即使不同请求同时选中它。
        results.ensureIndex(new Index()
                .on("gangedSections.sourceResultId", Sort.Direction.ASC).unique()
                .partial(PartialIndexFilter.of(Criteria.where("gangedSections.sourceResultId").exists(true)
                        .and("deleteAt").is(null)))
                .named("uk_active_ganged_source"));
        results.ensureIndex(new Index().on("manufacturerMetaId", Sort.Direction.ASC)
                .on("gangedSections.orderId", Sort.Direction.ASC).on("status", Sort.Direction.ASC)
                .partial(PartialIndexFilter.of(Criteria.where("gangedSections.orderId").exists(true)))
                .named("idx_ganged_result_order"));
        results.ensureIndex(new Index().on("manufacturerMetaId", Sort.Direction.ASC)
                .on("orderId", Sort.Direction.ASC).on("boardType", Sort.Direction.ASC)
                .named("idx_typesetting_result_order_board"));
        mongoTemplate.indexOps("typesetting")
                .ensureIndex(new Index()
                        .on("manufacturerMetaId", Sort.Direction.ASC)
                        .named("idx_typesetting_manufacturer_meta_id"));
        mongoTemplate.indexOps("typesetting")
                .ensureIndex(new Index()
                        .on("manufacturerMetaId", Sort.Direction.ASC)
                        .on("status", Sort.Direction.ASC)
                        .named("idx_typesetting_manufacturer_status"));
        mongoTemplate.indexOps("typesetting")
                .ensureIndex(new Index()
                        .on("manufacturerMetaId", Sort.Direction.ASC)
                        .on("status", Sort.Direction.ASC)
                        .on("isUrgent", Sort.Direction.DESC)
                        .on("createTime", Sort.Direction.ASC)
                        .partial(PartialIndexFilter.of(Criteria.where("leaveQuantity").gt(0)))
                        .named("idx_typesetting_pending_sort"));
        mongoTemplate.indexOps("typesetting")
                .ensureIndex(new Index()
                        .on("manufacturerMetaId", Sort.Direction.ASC)
                        .on("status", Sort.Direction.ASC)
                        .on("materialConfig.materialSnapshot.name", Sort.Direction.ASC)
                        .on("isUrgent", Sort.Direction.DESC)
                        .on("createTime", Sort.Direction.ASC)
                        .partial(PartialIndexFilter.of(Criteria.where("leaveQuantity").gt(0)))
                        .named("idx_typesetting_pending_material_sort"));
    }
}
