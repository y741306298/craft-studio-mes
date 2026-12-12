# 印版分组与打印

制造商端路径前缀为 `/api/manufacturerSide/printingPlate`。以下接口沿用 `ApiResponse` 包装，表中列出成功时的 `data`。

| 方法 | 路径 | 入参 | 返回 |
| --- | --- | --- | --- |
| GET | `/status` | 无 | `PrintingPlateStatus` 的全部 `code`、`description` |
| POST | `/group` | JSON 请求体 | `groupId` 和按提交顺序排列的 `plateIds` |
| POST | `/list` | JSON 请求体 | `items`、`total`、`current`、`size` |
| POST | `/startById` | 查询参数 `id`、`manufacturerMetaId` | `true` |
| POST | `/completeById` | 查询参数 `id`、`manufacturerMetaId` | `true` |

登录令牌已绑定制造商时可以省略 `manufacturerMetaId`。显式传入时必须与登录制造商一致。无制造商上下文的授权调用须在请求体或查询参数中提供该值。分组和打印操作均使用印版主键 `id`。

## 按顺序分组

调用 `POST /group` 时，按希望的组内顺序提交同一制造商的印版。

```json
{
  "manufacturerMetaId": "factory-1",
  "plateIds": ["plate-B", "plate-A"]
}
```

服务端生成 `groupId`，示例中两张印版的 `groupOrder` 分别为 1 和 2。空列表、空 ID、重复 ID、已分组、已删除和其他制造商的印版均会被拒绝。

| 组前状态 | 分组后 | 后续操作 |
| --- | --- | --- |
| `pending_grouping` 待分组 | `pending` 已生成 | 用已有 `/confirmPrint` 下发 |
| `pending` 已生成 | 不变 | 用已有 `/confirmPrint` 下发 |
| `printing` 待打印 | 不变 | 可直接开始打印 |

其他状态不参与分组。分组保留订单、设备和数量，可以包含多笔订单。组内序号用于排序，打印状态按单张印版独立切换。

## 分页查询

`POST /list` 的所有筛选条件取交集。省略 `status` 查询全部状态，指定时传 `/status` 返回的单个编码。`orderId` 和 `groupId` 精确匹配。`startTime`、`endTime` 按印版的 `createTime` 查询，均含边界，可单独使用。

```json
{
  "manufacturerMetaId": "factory-1",
  "status": "printing",
  "startTime": "2026-12-01T00:00:00+08:00",
  "endTime": "2026-12-12T23:59:59.999+08:00",
  "groupId": "a1d78c69-4c48-4ac0-bbdf-e01e93e57047",
  "orderId": "order-1",
  "current": 1,
  "size": 20
}
```

按印版分页，默认第 1 页，每页 20 条，最多 100 条。传入 `groupId` 时按 `groupOrder`、`_id` 升序排列，筛选后保留原序号。未指定组时按 `createTime`、`_id` 降序排列。历史未分组数据无需迁移。MongoDB 直接计数、排序和分页，每页最多执行一次计数和一次列表读取。

## 开始与完成

1. `POST /startById?id=plate-B&manufacturerMetaId=factory-1` 只允许从 `printing` 进入 `printing_in_progress`。
2. `POST /completeById?id=plate-B&manufacturerMetaId=factory-1` 只允许从 `printing_in_progress` 进入 `completed`。按当前 `leaveQuantity` 整版报备，成功后剩余量为 0，无需提交数量。

工件的划转量等于印版剩余量乘以引用路径上的各级用量，同一工件的多条路径累加。镜像印版及镜像分支不重复划转。排版来源按层批量读取，工件从“打印中”转到“待打包”后，才更新印版状态。排版结果的完成状态保持不变。

状态不允许、工件缺失或节点数量不足时返回 HTTP 400。单机 MongoDB 跨文档更新可能部分成功。若发生版本冲突或请求中断，先刷新印版状态，仍在打印中时可再次调用 `/completeById`，已划转的工件会被跳过。请勿对同一轮打印并行使用旧的部分报备接口。

## 验证

运行 `PrintingPlateControllerTest` 验证接口。设置 `MES_TEST_MONGO_PORT` 为本机测试 MongoDB 端口后，`PrintingPlateMongoTest` 会使用随机临时数据库，检查分页命令数量、组内顺序、并发和失败重试。测试结束后删除本次创建的临时库。
