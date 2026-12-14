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

## 自动分组与下发

`autoLayout` 和 `gangUpRemainderBoards` 在制版成功回调保存印版后触发自动分组。单张满版可直接成组。同一订单有多张满版时，等待各满版制版完成。存在待拼残版时，满版等拼版完成后与拼好的印版一起成组，原始残版不单独下发。

自动分组按本厂设备列表的默认顺序选第一台设备，创建时间较新的排在前面。组内印版记录相同的 `deviceCode` 和 `deviceName`。缺少设备、首台设备已失效或缺少设备编号或设备信息 ID 时，下发失败，修正设备配置后可以重试制版回调。

工件数量划转后，每张印版在 `typesetting_print_task` 中生成两条待领取任务。`typesettingCode` 和 `data.id` 均为印版主键，方便区分同一排版批次下的多张印版。

| 任务 | `typesettingInfoId` | 文件 | 领取设备 |
| --- | --- | --- | --- |
| 打印 | 排版批次 ID，缺失时使用印版主键 | 印版 JSON、图片和标记，拼版包含各来源残版的资源 | 组内选定的设备 |
| 切割 | 打印任务的 `typesettingInfoId` 加 `_plt` | 印版正反面 PLT | 本厂切割设备，缺少切割设备时由组内选定的设备领取 |

任务写入后，印版进入 `printing` 待打印，无需再调用 `/confirmPrint`。如果写入中断，重试制版回调会沿用已分配的设备并补齐缺失任务，已领取的任务保持原状态。

## 手动按顺序分组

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

运行 `PrintingPlateControllerTest` 验证手动分组、分页和打印接口。运行 `AutomaticPrintTaskTest` 验证自动分组的等待条件、任务文件、设备分配和失败处理。
