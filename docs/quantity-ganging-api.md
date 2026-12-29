# 单图按指定尺寸和总数量拼版

`POST /api/manufacturerSide/normalizedLayout/gangUpByQuantity` 使用制造商端登录令牌，会提交正式生产任务。四个参数均为必填查询参数。

| 参数 | 类型 | 含义 |
| --- | --- | --- |
| `typesettingResultId` | 字符串 | 本厂规范化排版原始正面残版的 `typesettingResult._id` |
| `totalQuantity` | 正整数 | 需要的原图总张数，最大 2147483647 |
| `targetWidth` | 数值 | 目标画布宽度（mm），须与原图等宽 |
| `targetHeight` | 正整数 | 目标画布高度（mm），须为原图高度的整数倍，上限 2400 |

尺寸指制版留白前的 SVG 画布。纵向拼版不缩放、不旋转、不横向复制。原图高度须大于 3 mm。系统使用请求指定的尺寸，尺寸不符时返回 400，不自动改选其他板高。

来源须有材料、订单号、有效的 `element.nestedSvg` 和原始宽高。订单及工艺条件沿用[正式残版拼版](normalized-layout.md)。`pending_ganging` 来源检查占用情况，其他状态（包括 `completed`）使用独立副本，不覆盖原印版，也不重复划转原工件。

## 示例

原图为 1200 × 450 mm，目标为 1200 × 1800 mm，需要 1201 张。

```bash
curl -X POST -H "Authorization: Bearer ${TOKEN}" \
  "${MES_BASE_URL}/api/manufacturerSide/normalizedLayout/gangUpByQuantity?typesettingResultId=67405e8fa31b2cecf279c314&totalQuantity=1201&targetWidth=1200&targetHeight=1800"
```

成功入队返回 HTTP 200，以下为 `ApiResponse.data` 示例。

```json
{
  "typesettingResultId": "67405e8fa31b2cecf279c314",
  "totalQuantity": 1201,
  "capacity": 4,
  "sheetQuantity": 301,
  "directQuantity": 0,
  "sheetRecordId": "reprint-8d1ad1b0-8a21-4dfe-8157-6a138439a2a1",
  "directRecordId": null,
  "graphicsTaskId": "6f3b48d3-9241-450b-b2a9-7bde67e285e4"
}
```

## 定位点与子版间切割线

单面印版在板材左上、右上各放一个圆形定位点，并省略 `machiningMode.flip`。双面印版正面只放左上点，反面只放右上点，保留原有翻转设置。坐标见[规范化制版定位点](forme-generation-request-format.md#规范化制版定位点)。

按量拼版的 SP4 只切相邻子版的公共横边，整板四周不加外框。每条公共边正中留 3 mm 连接点，子版之间不增加间距。单张子版没有公共边，因此不追加 SP4。

以上例的 4 张子版为例，距画布顶部 450、900、1350 mm 各切一条横线。每条横线分两段走刀，共 6 段。正反面使用相同的分界高度，板宽与反面镜像规则见[制版请求格式](forme-generation-request-format.md)。

## 数量与打印任务

- 每版放 4 张相同子版。每面只生成一条印版，`quantity` 和初始 `leaveQuantity` 均为 301。最后一版多出的 3 个位置不计入工件划转和打印完成数量。总数量不足一版时印 1 版。
- 新请求不再生成尾版，兼容字段 `directQuantity` 为 0，`directRecordId` 为空。升级前已入队的工作流重试时沿用原版式。
- 每张印版生成一条打印任务和一条 PLT 切割任务。双面时反面主键追加 `-Mirror`，整组就绪后开放领取。用返回的 `sheetRecordId` 查询任务。

```javascript
db.typesetting_print_task.find(
  { typesettingCode: { $in: ["<sheetRecordId>", "<sheetRecordId>-Mirror"] } },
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
