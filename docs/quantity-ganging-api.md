# 单个排版结果按总数量拼版

`POST /api/manufacturerSide/normalizedLayout/gangUpByQuantity` 使用一张规范化排版的原图，按最大可用板高纵向拼版。相同的大版只生成一条正面印版记录，印刷份数保存在 `quantity` 和 `leaveQuantity`。剩余原图直接制版，与大版一起下发。

## 请求

使用制造商端登录令牌，两个参数都通过查询字符串传入。此接口会提交正式生产任务。

| 参数 | 类型 | 含义 |
| --- | --- | --- |
| `typesettingResultId` | 字符串，必填 | 正面排版结果的 `typesettingResult._id`。可从 `GET /api/manufacturerSide/typesettingResult/listByTypesettingId` 返回的 `id` 获取 |
| `totalQuantity` | 正整数，必填 | 需要印出的原图总张数，范围为 1 到 2147483647。原图中包含的零件数保持不变 |

来源须为本厂规范化排版的原始正面残版，有材料、订单号、有效的 `element.nestedSvg` 和原始宽高。订单及工艺条件沿用[正式残版拼版](normalized-layout.md)。接口按来源记录确定工厂，登录工厂须与其一致。来源状态不限，支持 `completed`。

- `pending_ganging` 仍沿用原任务流程，校验占用情况，有余数时沿用来源主键。
- 其他状态按原图重新制版，每次提交生成独立副本，原排版和原印版保持不变。尾版主键以响应中的 `directRecordId` 为准。重复提交会创建新任务。

```bash
curl -X POST \
  -H "Authorization: Bearer ${TOKEN}" \
  "${MES_BASE_URL}/api/manufacturerSide/normalizedLayout/gangUpByQuantity?typesettingResultId=67405e8fa31b2cecf279c314&totalQuantity=1201"
```

## 1200 × 400 mm 的单面示例（待拼来源）

最大板高为 2400 mm，每版可放 6 张。1201 张需要印 200 张大版，剩下的 1 张直接使用原图。成功入队返回 HTTP 200，以下为 `ApiResponse.data` 示例。

```json
{
  "typesettingResultId": "67405e8fa31b2cecf279c314",
  "totalQuantity": 1201,
  "capacity": 6,
  "sheetQuantity": 200,
  "directQuantity": 1,
  "sheetRecordId": "8d1ad1b0-8a21-4dfe-8157-6a138439a2a1",
  "directRecordId": "67405e8fa31b2cecf279c314",
  "graphicsTaskId": "6f3b48d3-9241-450b-b2a9-7bde67e285e4"
}
```

制版成功回调后，`printingPlate` 中有两条记录。两者的 `groupId` 相同。

| 组内顺序 | 印版主键 | 排版画布 | 每版内容 | quantity | 初始 leaveQuantity |
| ---: | --- | --- | --- | ---: | ---: |
| 1 | `sheetRecordId` | 1200 × 2400 mm | 同一来源的 6 张子版，每张用量为 1 | 200 | 200 |
| 2 | `directRecordId` | 1200 × 400 mm | 原图 1 张，沿用来源主键 | 1 | 1 |

大版的 `typesettingCells` 和 `gangedSections` 各有 6 项，分别对应 0、400、800、1200、1600、2000 mm 六个起点。总计 `6 × 200 + 1 = 1201` 张。表中画布尺寸未加制版留白，按现有配置制版后两张印版宽度均为 1248 mm。

## 数量和分组规则

- `capacity` 取最大标准板高除以原图高度后向下取整，原图高度须大于 3 mm 的 SP3 留桥尺寸且不超过 2400 mm。无间距、无缩放。板型仍按实际拼出高度和标准板高判定。
- 能拼至少一张大版时，Compbus 对每面只拼一次。商为 `sheetQuantity`，余数为 `directQuantity`。例如 1205 张得到 200 张大版和 5 张原尺寸尾版，仍只保存两条单面印版记录。
- 恰好整除时只生成大版，`directQuantity` 为 0，`directRecordId` 为空。总数不足一张大版或每版只能放一张时，全部按原图直接制版，`sheetQuantity` 为 0，`sheetRecordId` 为空。
- 余数沿用超时残版的原图、尺寸、包裹、标签和切割规则，无需等待 2 分钟，也不再参与自动拼版。装箱、SP3 和 SP12 规则详见[制版请求格式](forme-generation-request-format.md)。
- 同一次请求共用一个 `NORMALIZED_FORME` 工作流。所有印版制版完成后，按大版、原尺寸尾版的顺序自动分组。双面时每张正面后紧跟对应的 `-Mirror` 反面，反面沿用正面的数量，不重复划转工件。
- 待拼来源的[自动下发和打印完成](printing-plate-api.md)仍按每张印版的剩余量乘以各子版用量累计工件。请确保原工件的“排版中”数量足够。其他状态的副本独立分组，自动下发和打印完成时不重复划转原工件。接口不会增加订单或工件库存。

## 打印任务

每张印版制版成功后，系统按印版主键在 `typesetting_print_task` 写入一条打印任务和一条 PLT 切割任务。单面 1201 张示例共 4 条任务。满版先完成时可先查到 2 条，状态为“待分组”，设备还不能领取。整组制版完成并分配设备后，任务转为“待领取”。重复回调不会重置已领取的任务。

在 MongoDB 中将两个 ID 换成接口实际返回值，省略为空的 ID。双面印版还需加入对应的 `-Mirror` 主键。

```javascript
db.typesetting_print_task.find(
  { typesettingCode: { $in: ["<sheetRecordId>", "<directRecordId>"] } },
  { typesettingCode: 1, typesettingInfoId: 1, status: 1, deviceCode: 1 }
)
```

## 查询与失败处理

返回 `graphicsTaskId` 表示任务已入队。使用[图形工作流查询与重试接口](imgutil-async-api.md)跟踪提交状态，制版回调后用 `POST /api/manufacturerSide/printingPlate/list` 按订单或组号核对印版、数量和打印状态。工作流提交成功与算法回调完成是两个阶段。

| HTTP 状态 | 处理方式 |
| --- | --- |
| 400 | 检查主键、数量、来源版型、工厂、工艺及原图尺寸。来源已占用时先查询已有任务 |
| 429 | 图形队列积压，稍后重试 |
| 502 | 检查 Compbus 执行日志和来源 SVG 的 OSS 下载 |
| 503 | 需要合拼时配置 `mes.compbus.python` 和 `craftstudio-compbus`。仅原尺寸直接制版无需 Compbus |

合拼或正反面对齐失败时，整组不入队。已入队的任务若制版失败，核对状态后用原工作流编号重试。已生成的印版会被复用，重试只提交仍处于待制版状态的面。
