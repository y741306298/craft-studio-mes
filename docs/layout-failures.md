# 排版失败与客户释放

普通排版和规范化排版都使用同一条规则。**算法明确回调失败后，原印版保存错误，零件继续处于“排版中”。只有客户执行释放排版时，系统才将该印版占用的数量退回“待排版”。**

## 先区分失败阶段

| 场景 | MES 如何处理 | 客户端如何处理 |
| --- | --- | --- |
| HTTP 202，`accepted=true` | 已受理并占用数量，后台等待调度或提交算法 | 保存 `graphicsTaskId` 和 `layoutId`，结束页面等待。此时 `success=false` 也正常 |
| 图形准备失败、交接前失败，或仅包含零件且算法明确拒单 | 按工作流的占用凭据退量，清空本次来源明细，在印版上保留失败原因 | 核对错误与可用数量，再决定是否重新提交 |
| 已交接但响应超时、失联，或扣减来源印版后无法确认提交结果 | 保留占用，工作流进入 `RECOVERY_REQUIRED`，禁止直接重试 | 等待系统核对。没有证据时联系算法服务核单，避免重复投单 |
| 算法回调明确失败 | 原印版改为 `status=failed`、`nestingFailed=true`，将错误写入 `remark`，保留来源明细及数量 | 显示错误，提供“释放排版”。禁止重试已经应用的失败回调 |
| 回调接收后，MES 处理异常 | 回调工作流单独报错。若已有部分结果落库或无法写库，需核查实际印版 | 查询回调任务和印版，避免直接重排 |

同一批次收到迟到或冲突的回调时，已结束的印版不会被改写。算法没有提供具体错误时，失败备注使用“排版异步生成失败”。重复释放按印版的数据库 ID 去重。单机 MongoDB 上，部分零件已退回、其余写入失败时，可对仍在的印版再次执行释放。已写入释放凭据的零件和来源印版跳过退量。已经删除的印版再次请求会提示记录不存在。

## 查询与释放

以下请求使用工厂登录令牌 `Authorization: Bearer <token>`。路径都以 `/api/manufacturerSide` 开头。

1. 用最初的 `graphicsTaskId` 查询 `GET /graphics/workflows/{graphicsTaskId}?manufacturerMetaId={factory}`。提交与算法执行是两个阶段。已应用的回调显示在 `data.callback`。未出现此字段时，仍需以印版和回调工作流为准。
2. 用返回的 `layoutId` 作为 `typesettingId` 查询印版。普通排版使用 `GET /typesetting/confirming/list?manufacturerMetaId={factory}&typesettingId={layoutId}`，该列表支持模糊匹配，需再核对完整编号。规范化排版使用 `GET /typesettingResult/listByTypesettingId?manufacturerMetaId={factory}&typesettingId={layoutId}`。
3. 显示印版的 `remark`。客户确认释放后，使用印版记录的 `id` 调用以下接口。不要传入工作流编号或排版批次号。释放成功后刷新印版和零件列表。

```http
POST /api/manufacturerSide/typesetting/releaseLayout
Authorization: Bearer <token>
Content-Type: application/json

{"idList":["印版记录的 id"]}
```

例如，下方是提交已获接单、但排版失败时的查询结果节选。页面应优先展示回调失败信息。

```json
{
  "data": {
    "status": "SUCCEEDED",
    "layoutId": "LAYOUT-RESULT-1",
    "result": {"status": "SUBMITTED", "success": true},
    "callback": {"graphicsTaskId": "cb-1", "status": "FAILED", "error": "算法未能放入"}
  }
}
```

## 失败通知

登录后按工厂开一个连接，退出或切换工厂时关闭。服务端只使用登录令牌解析出的工厂身份。通知不包含原始业务请求或错误堆栈。具体原因可按通知中的任务编号查询。

- `GET /graphics/workflows/layout-alerts/stream` 以 SSE 推送 `layout-alert` 事件。服务端约每 3 秒检查一次，每实例最多 128 条连接。正常连接也会在约 110 秒后结束，请携带 `Last-Event-ID` 或 `?after={eventId}` 重连。反向代理应关闭该路径的响应缓冲。
- `GET /graphics/workflows/layout-alerts` 可用于断线补查。首次返回最近 50 条，按时间正序排列。将最后一条的 `eventId` 作为下一次的 `after` 参数，每批最多 50 条。同毫秒按工作流编号排序。
- `stage=SUBMISSION` 表示提交，`stage=CALLBACK` 表示回调。按 `eventId` 去重，使用 `layoutId` 定位印版。查询基于当前仍处于失败或待核对状态的工作流。已释放的历史回调仍可能出现在列表中，操作前应刷新印版。
- 工作流按现有 7 天 TTL 清理，通知和自动核对也受此期限限制。印版上的备注独立保存，直到客户释放。通知用于提示和补查，不能代替业务记录。

[浏览器订阅示例](layout-alerts-client.mjs) 使用带登录头的 `fetch` 读取事件流，支持断线续传。前端可将首次补查结果放入通知中心，避免集中弹窗。

```js
import { subscribeLayoutAlerts } from './layout-alerts-client.mjs'

const key = JSON.stringify(['layout-alerts', factoryId, userId])
const stop = subscribeLayoutAlerts({
  getToken: () => auth.token,
  after: sessionStorage.getItem(key),
  onAlert(item) {
    notifications.upsert(item.eventId, item)
    sessionStorage.setItem(key, item.eventId)
  }
})
// 退出登录或切换工厂时调用 stop()
```

## 提交结果核对与排查

原有工作流心跳清理临时凭据后，独立调度器默认每 15 秒核对至多 50 个待核对的排版提交，同一任务至少间隔 60 秒再次检查。轮询周期由 `graphics.workflow.review-ms` 控制。

仅使用本次提交保存的接单回执，或同工厂、完整排版号一致且在提交工作流创建后已实际应用的算法回调。失败回调也能证明算法收到请求。核对成功只修正提交任务，保留失败回调和印版。算法调用日志在发请求前生成，不能作为接单凭据。

当前没有算法侧按批次查询接单状态的接口。没有证据时，MES 不自动重发或退量。算法已接单但一直没有回调时，也不会生成虚假的失败回调。请按 `layoutId` 核对算法侧记录。查 MES 日志可搜索 `toLayout step=reconciled`、`排版算法返回失败`、`处理排版算法回调异常`、`释放排版完成回退零件数量`。更多耗时日志见[异步工作流接口](imgutil-async-api.md#排版提交耗时排查)。
