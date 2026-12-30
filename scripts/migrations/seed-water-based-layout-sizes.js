// MongoDB Compass > Open MongoDB Shell，先执行 use <实际 MES 库名>，再粘贴整段。
// 一条材料文档保存六个宽高对（mm）。保留已有快照、使用尺寸和非空规格。

(() => {
    if (["admin", "config", "local"].includes(db.getName())) {
        throw new Error("请先切换到 MES 数据库");
    }
    const materialId = "6b31fcb7da685b6557d17f8a";
    const active = {materialId, deleteAt: null};
    const existing = db.material_layout_spec.find(active, {_id: 1}).limit(2).toArray();
    if (existing.length > 1) {
        throw new Error("同一材料存在多条有效配置，请先合并：" + materialId);
    }
    const now = new Date();
    const autoLayoutSizes = [
        {width: 1200, height: 2400},
        {width: 1200, height: 1800},
        {width: 1200, height: 1600},
        {width: 1000, height: 2400},
        {width: 1000, height: 1800},
        {width: 1000, height: 1600}
    ];
    if (existing.length) {
        printjson(db.material_layout_spec.updateOne(
            {...active, _id: existing[0]._id, $or: [{autoLayoutSizes: null}, {autoLayoutSizes: {$size: 0}}]},
            {$set: {autoLayoutSizes, updateTime: now}}
        ));
    } else {
        printjson(db.material_layout_spec.updateOne(active, {
            $setOnInsert: {materialId, autoLayoutSizes, createTime: now, updateTime: now}
        }, {upsert: true}));
    }
    printjson(db.material_layout_spec.findOne(active, {materialId: 1, autoLayoutSizes: 1}));
})();
