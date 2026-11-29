// Run once against the MES database before deploying the database-backed layout spec query.
// Re-running the script can finish a partial migration without restoring edited or deleted data.
(() => {
    const specialManufacturerMetaId = "6a26a93758a9abfcdc66d93c";
    const manufacturerMetaIds = [...new Set(db.manufacturerMeta.distinct("manufacturerMetaId", {deleteAt: null})
        .filter(id => typeof id === "string" && id.trim() !== "")
        .map(id => id.trim()))];
    const sizes = [
        {width: 900, height: 2440, specialSortOrder: 1},
        {width: 1050, height: 2440, specialSortOrder: 2},
        {width: 1220, height: 2440, specialSortOrder: 7},
        {width: 1200, height: 2400, specialSortOrder: 3},
        {width: 920, height: 2440, specialSortOrder: 4},
        {width: 1020, height: 2440, specialSortOrder: 5},
        {width: 1070, height: 2440, specialSortOrder: 6},
        {width: 920, height: 2000, specialSortOrder: 8},
        {width: 1070, height: 2000, specialSortOrder: 9},
        {width: 920, height: 1540},
        {width: 1220, height: 1540},
        {width: 1520, height: 1500}
    ];
    const now = new Date();
    const result = db.layoutSpec.bulkWrite(sizes.map(({width, height, specialSortOrder}, index) => ({
        updateOne: {
            filter: {_id: `layout-spec-fuban-${width}x${height}`},
            update: {
                $setOnInsert: {
                    name: `${width}*${height}`,
                    width,
                    height,
                    useType: "fuban",
                    manufacturerBindings: manufacturerMetaIds
                        .filter(id => id !== specialManufacturerMetaId || specialSortOrder !== undefined)
                        .map(manufacturerMetaId => ({
                            manufacturerMetaId,
                            enabled: true,
                            sortOrder: manufacturerMetaId === specialManufacturerMetaId ? specialSortOrder : index + 1
                        })),
                    createTime: now,
                    updateTime: now
                }
            },
            upsert: true
        }
    })));
    printjson({upsertedCount: result.upsertedCount, matchedCount: result.matchedCount, factories: manufacturerMetaIds.length});
})();
