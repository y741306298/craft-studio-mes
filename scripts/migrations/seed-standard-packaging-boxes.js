// 在 MongoDB Compass 的 mongosh 中选中 MES 数据库后执行。单位 mm。
(() => {
    const boxes = db.getCollection("packaging_box");
    const manufacturerId = "69f956c00ff1ad90a9611464";
    const ranges = [
        [400,1000,20], [450,1000,20], [600,1000,20], [800,1000,200], [900,1000,100],
        [400,1200,20], [450,1200,20], [535,1200,265], [600,1200,200]
    ];
    const rows = [];
    for (const [l,w,max] of ranges) {
        for (let h = 20; h <= max; h += 5) {
            const code = String(rows.length + 1);
            rows.push({
                code, boxName: "标准规格" + code + "号", manufacturerId,
                boxLength: String(l), boxWidth: String(w), height: String(h),
                cuttingKnife: "SP3", rollingCutter: "SP9", grindingKnife: "SP7"
            });
        }
    }

    // code 全局唯一（含软删除）。同厂同尺寸也必须能唯一匹配。
    const dims = ["boxLength", "boxWidth", "height"];
    const key = b => dims.map(k => String(b[k]).replace(/[.]0+$/, "")).join("x");
    const sizes = new Set(rows.map(key));
    const pending = new Map(rows.map(b => [b.code, b]));
    const existing = boxes.find({$or: [
        {code: {$in: [...pending.keys()]}}, {manufacturerId, deleteAt: null}
    ]}).toArray();
    for (const b of existing) {
        const spec = pending.get(b.code);
        if (spec && b.deleteAt == null && key(b) === key(spec) && dims.every(k => typeof b[k] === "string") &&
            ["manufacturerId","boxName","cuttingKnife","rollingCutter","grindingKnife"]
                .every(k => b[k] === spec[k])) {
            pending.delete(b.code);
        } else if (spec || (b.manufacturerId === manufacturerId && b.deleteAt == null && sizes.has(key(b)))) {
            throw new Error("已有编码或尺寸冲突，未写入。code=" + b.code + "，_id=" + b._id);
        }
    }
    const now = new Date();
    const docs = [...pending.values()].map(b => ({...b, createTime: now, updateTime: now, deleteAt: null}));
    if (docs.length) boxes.insertMany(docs);
    printjson({database: db.getName(), inserted: docs.length, skipped: rows.length - docs.length});
})();
