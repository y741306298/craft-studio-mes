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

[单个排版结果按总数量拼版](quantity-ganging-api.md)会等待本次所有制版回调成功，再把大版和原尺寸尾版按顺序编入同一组。相同版面共用一条印版记录，初始 `quantity` 和 `leaveQuantity` 均为该版面的印刷张数。

规范化双面印版须等正反两面制版完成。分组时正面在前，`-Mirror` 反面紧随其后，二者使用同一组和设备。例如满版 A 有反面，满版 B 为单面，拼版 C 有反面，组内顺序为 `A, A-Mirror, B, C, C-Mirror`。反面独立生成打印和切割任务，不重复划转工件数量。

自动分组按本厂设备列表的默认顺序选第一台设备，创建时间较新的排在前面。组内印版记录相同的 `deviceCode` 和 `deviceName`。缺少设备、首台设备已失效或缺少设备编号或设备信息 ID 时，下发失败，修正设备配置后可以重试制版回调。

工件数量划转后，每张印版在 `typesetting_print_task` 中生成两条待领取任务。`typesettingCode` 和 `data.id` 均为印版主键，方便区分同一排版批次下的多张印版。

| 任务 | `typesettingInfoId` | 文件 | 领取设备 |
| --- | --- | --- | --- |
| 打印 | 排版批次 ID，缺失时使用印版主键 | 印版 JSON、图片和标记，拼版包含各来源残版的资源 | 组内选定的设备 |
| 切割 | 打印任务的 `typesettingInfoId` 加 `_plt` | 印版正反面 PLT | 本厂切割设备，缺少切割设备时由组内选定的设备领取 |

任务写入后，印版进入 `printing` 待打印，无需再调用 `/confirmPrint`。如果写入中断，重试制版回调会沿用已分配的设备并补齐缺失任务，已领取的任务保持原状态。

## 按印版下载 PLT 文件

| 端 | 方法 | 完整路径 | 鉴权 |
| --- | --- | --- | --- |
| 制造商端 | GET | `/api/manufacturerSide/deviceCfg/factory/task/plt/download?code=plate-A` | 沿用单张印版下载接口，无需登录令牌 |
| 配置端 | GET | `/api/configSide/deviceCfg/factory/task/plt/download?code=plate-A` | `Authorization: Bearer <配置端登录令牌>` |

只需传查询参数 `code`，值为印版主键 `printingPlate._id`。服务端精确匹配 `typesetting_print_task.typesettingCode`，只汇总该印版的 PLT 任务，按顺序去重并忽略空白地址。无需设备 ID、绑定版本或组 ID。

已领取和待领取的任务都可以重复下载。请求不会修改领取状态、待领取设备列表或印版状态。缺少 `code`、值为空白或没有匹配的有效 PLT 文件时返回 HTTP 400。

成功响应的 `data` 是单个印版对象，沿用原有字段拼写。

```json
{"id":"plate-A","imamges":[],"jsons":[],"plts":["a.plt","a-reverse.plt"]}
```

原设备轮询 `POST /factory/task/claim`、制造商端单版全量下载 `GET /factory/task/download?id=plate-A` 和按组接口保持不变。

## 按组领取与重复下载

以下四个接口使用路径前缀 `/api/manufacturerSide/deviceCfg/factory/task/group`。请求头携带 `Authorization: Bearer <登录令牌>`，工厂从登录信息获取。业务参数只需要 `groupId`。

| 方法 | 路径 | 参数 | 对领取状态的影响 |
| --- | --- | --- | --- |
| POST | `/print/claim` | JSON 请求体 `{"groupId":"g1"}` | 领取待领取的打印任务 |
| POST | `/plt/claim` | JSON 请求体 `{"groupId":"g1"}` | 领取待领取的 PLT 任务 |
| GET | `/print/download` | 查询参数 `?groupId=g1` | 查询全部打印任务，状态不变 |
| GET | `/plt/download` | 查询参数 `?groupId=g1` | 查询全部 PLT 任务，状态不变 |

POST 只返回本次成功领取的任务，将它们标为已领取并清空剩余领取设备，包括广播给多台切割设备的 PLT 任务。对应设备后续轮询将跳过这些任务。两类任务独立领取，均不改变印版状态或工件数量。如果响应丢失，可用相应的 GET 接口重新下载。

接口按登录工厂和 `groupId` 查找印版，用印版主键匹配 `typesetting_print_task.typesettingCode`。返回的 `data` 数组按 `groupOrder`、印版主键升序排列，每张有匹配文件的印版一项，同一印版内的文件去重。组不存在、属于其他工厂或没有匹配任务时返回空数组。缺少或传入空白 `groupId` 时返回 HTTP 400。

打印任务的 `imamges` 沿用设备接口的字段拼写，包含图片和标记。以下分别为打印和 PLT 接口的 `data` 示例。

```json
[{"id":"plate-A","imamges":["a.png","mark.png"],"jsons":["a.json"],"plts":[]}]
```

```json
[{"id":"plate-A","imamges":[],"jsons":[],"plts":["a.plt","a-reverse.plt"]}]
```

## 手动按顺序分组

调用 `POST /group` 时，按希望的组内顺序提交同一制造商的印版。规范化双面印版必须同时选择两面，服务端会将反面移到对应正面之后。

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

- 未传起止时间、订单号和组号时，默认查询请求时刻往前 **72 小时**内创建的印版。只传状态也使用这个范围。空白的订单号、组号视为未传。
- 显式传入任一时间边界时，只使用传入的边界。按 `orderId` 或 `groupId` 精确查找且未传时间时，可查询全部历史记录。
- `total` 和 `items` 使用同一组时间边界。如需在翻页期间固定时间范围，请每页传入相同的 `startTime` 和 `endTime`。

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

按印版分页，默认第 1 页，每页 20 条，最多 100 条。组内按 `groupOrder`、`_id` 升序排列，筛选后保留原序号。未指定 `groupId` 时，各组按筛选后组内最新印版的创建时间倒序排列，未分组印版按自身创建时间参与排序。先排好组内顺序再分页，双面印版跨页时正面在前，反面紧随其后。

`data.items` 每项沿用 `POST /api/manufacturerSide/print/pending/list` 的待打印数据结构，并保留印版的 `groupId`、`groupOrder`、`orderId`、`parcelNumber`、`typesettingCode` 和 `haveBlood`。同组印版各占一条，未分组时分组字段为空。

- `id` 为印版主键。状态、设备、数量、备注和时间以印版为准。`isUrgent` 缺省为 `false`。
- `element` 包含印版的 `json`、`plt`、`formeSvg` 以及排版结果的 `nestedSvg`、`nestedMirrorSvg`、`gridLines`。宽高和利用率优先取印版值，缺失时取排版值。宽高向上取整，顶层 `jsonfile` 取 `element.json` 的文件名。
- `materialConfig`、`materialConfigs`、`processingFlow`、`procedureFlow`、`typesettingCells` 和 `maskSvg` 来自同厂同主键的排版结果。找不到有效排版结果时仍返回印版，缺失的字段为空。

MongoDB 先按筛选条件计数，越界页仅计数。指定组号时直接按组内顺序分页。其他查询先按创建时间倒序读取到当前页末尾，并包含与末条记录同一时间创建的印版，再对候选组中符合筛选条件的所有成员和候选未分组印版排序分页。页末位置或并列记录使候选范围超过 2000 条时，直接对筛选结果聚合分页，避免过大的候选列表。仅用当前页的印版主键批量读取上述排版字段。

## 开始与完成

1. `POST /startById?id=plate-B&manufacturerMetaId=factory-1` 只允许从 `printing` 进入 `printing_in_progress`。
2. `POST /completeById?id=plate-B&manufacturerMetaId=factory-1` 只允许从 `printing_in_progress` 进入 `completed`。按当前 `leaveQuantity` 整版报备，成功后剩余量为 0，无需提交数量。

工件的划转量等于印版剩余量乘以引用路径上的各级用量，同一工件的多条路径累加。镜像印版及镜像分支不重复划转。排版来源按层批量读取，工件从“打印中”转到“待打包”后，才更新印版状态。排版结果的完成状态保持不变。

状态不允许、工件缺失或节点数量不足时返回 HTTP 400。单机 MongoDB 跨文档更新可能部分成功。若发生版本冲突或请求中断，先刷新印版状态，仍在打印中时可再次调用 `/completeById`，已划转的工件会被跳过。请勿对同一轮打印并行使用旧的部分报备接口。

## 验证

运行 `PrintingPlateControllerTest` 验证查询时间范围、手动分组、分页和打印接口。运行 `PrintingPlateListRepositoryTest` 验证组内排序、同时间并列、筛选及跨页结果。运行 `AutomaticPrintTaskTest` 验证自动分组的等待条件、任务文件、设备分配和失败处理。

`GroupDownloadTaskControllerTest` 验证四个接口的请求参数、组内顺序和文件分类。`GroupDownloadTaskRepositoryTest` 使用内存 MongoDB 验证工厂隔离、并发领取、重复下载和空文件任务的处理。
