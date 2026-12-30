// Compass > Open MongoDB Shell，先用 use 切换到 MES 数据库，再执行整段。
// 为所有现有有效工厂初始化水性板材。重复执行保留手工调整、停用和软删除。
(() => {
    const materialId = "6b31fcb7da685b6557d17f8a";
    const useType = "normalized_layout";
    const factories = [...new Set(db.manufacturerMeta.distinct("manufacturerMetaId", {deleteAt: null})
        .filter(id => typeof id === "string" && id.trim()).map(id => id.trim()))];
    if (!factories.length) {
        throw new Error("未找到有效工厂，请核对 MES 数据库和 manufacturerMeta 数据");
    }
    const sizes = [[1200, 2400], [1200, 1800], [1200, 1600],
                   [1000, 2400], [1000, 1800], [1000, 1600]];
    const now = new Date();
    const result = db.layoutSpec.bulkWrite(sizes.map(([width, height], index) => ({
        updateOne: {
            filter: {_id: `layout-spec-normalized-${materialId}-${width}x${height}`},
            update: {$setOnInsert: {
                name: `${width}*${height}`, width, height, useType,
                materialIds: [materialId],
                manufacturerBindings: factories.map(manufacturerMetaId => ({
                    manufacturerMetaId, enabled: true, sortOrder: index + 1
                })),
                createTime: now, updateTime: now
            }},
            upsert: true
        }
    })));
    printjson({database: db.getName(), factories: factories.length,
        inserted: result.upsertedCount, existing: result.matchedCount});
    printjson(db.layoutSpec.find({useType, materialIds: materialId, deleteAt: null},
        {name: 1, width: 1, height: 1, materialIds: 1, useType: 1}).toArray());
})();
