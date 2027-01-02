# /toLayout 性能优化上线检查

## 取号切换

排版 ID、PLT 文件名和血位分组共用 `typesetting_sequence_pool`。新版按厂家、用途执行单文档原子更新，使用 MongoDB 4.2 起支持的更新管道。首次调用取旧数组首项，同时写入 `lastSequence` 并移除数组。空池从 1 开始，10000 后回到 1。

上线前在目标库运行以下只读检查。若有结果，先核对每组的最新发号记录，保留一个正确的有效池，否则启动时创建唯一索引会失败。不要直接删除重复记录或按最大号码推断进度，因为号码会循环。

```javascript
db.typesetting_sequence_pool.aggregate([
  { $match: { deleteAt: null } },
  { $group: {
      _id: { manufacturerMetaId: "$manufacturerMetaId", usageType: "$usageType" },
      count: { $sum: 1 }, ids: { $push: "$_id" }
  } },
  { $match: { count: { $gt: 1 } } }
])
```

切换时暂停所有旧版取号方，包括订单预处理，等在途请求结束后备份号池，统一切换版本。旧版只读取数组，混跑可能从 1 重新取号。回退前也要暂停写入，对已迁移的池根据最新 `lastSequence` 重建循环数组，从 `lastSequence % 10000 + 1` 开始，到 `lastSequence` 结束。不要用切换前的旧快照覆盖已发出的号码。

## 索引与查询计划

应用启动时由 `MongoIndexConfig` 创建索引。历史排版表很大时可在低峰期提前按相同定义建索引，以免构建过程拖慢启动。启动后检查 `uk_typesetting_sequence_active` 和 `idx_layout_source_reservations`。把示例 ID 替换为本次请求中的零件记录 ID，数量和实际慢请求保持一致。

```javascript
db.typesetting_sequence_pool.getIndexes()
db.typesetting.getIndexes()
const ids = ["零件记录ID1", "零件记录ID2"]
db.typesetting.find({
  deleteAt: null,
  typesettingCells: { $elemMatch: { sourceType: "PRODUCTION_PIECE", sourceId: { $in: ids } } }
}, {
  typesettingId: 1, "typesettingCells.sourceId": 1,
  "typesettingCells.sourceType": 1, "typesettingCells.quantity": 1
}).explain("executionStats")
```

查看 `winningPlan` 中的索引名，并对照 `totalDocsExamined`、`totalKeysExamined` 和 `nReturned`。本地 MongoDB 6.0 合成数据中，10000 条记录各含两个零件，查询三个零件 ID，建索引前后均返回 6 条，扫描文档数从 10000 降至 6。实际数据分布和请求规模会影响执行计划。

## 异步排版上线检查

前端需识别 HTTP 202 和响应体 `code=202`，按 `accepted=true` 提示任务已受理。用 `graphicsTaskId` [查询工作流](imgutil-async-api.md#三查询工作流)，用 `layoutId` 跟踪排版成品。请先确认前端不会将待接单的 `success=false` 当作提交失败重试。

在预打单批次运行期间提交排版，核对 `mes-preorder-label-*` 仍在运行时排版线程能否领取任务。以 `queued` 检查受理耗时，比较同一任务 `queued` 和 `claimed` 日志时间戳估算排队耗时。后者还会受执行槽位和数据库负载影响。原 HTTP 等待回执逻辑已移除。

## 慢请求定位

搜索 `toLayout step=`，按 taskId 或 layoutId 关联。关注 loadSources、checkReservations、workerLock、prepare、buildNestingRequest、compose、ossAuth、persist 和 workerTotal 的 elapsedMs。旧式 LAYOUT 编号路径另按 manufacturerMetaId 记录 sequence，使用全局批次号的路径不走此取号逻辑。algorithmPostStart 的 recordMs 和 algorithmPostEnd 的 elapsedMs 可区分提交准备与 HTTP 等待。

## 本地回归

在配置好项目私有依赖和 JDK 22 的环境中执行以下命令。MongoDB 用例仅连接本机指定端口，在随机命名的临时库中运行并清理。省略端口时跳过这三个用例。

```bash
mvn -Dmaven.compiler.release=22 -Dmes.test.mongo.port=27017 test
```
