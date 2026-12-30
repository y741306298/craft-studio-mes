# 彩白彩图像转换

通过 `AlgorithmCoreApiService` 调用外部算法，复用 JSON POST、调用记录和 OSS 临时授权上传模型。

## 地址配置

在项目使用的外部配置源中添加完整接口地址：

```properties
external.api.convertColorWhiteColorUrl=https://test-cr-palette-thgxsboxut.cn-hangzhou.fcapp.run/convert
```

以上为测试地址，正式地址待提供。配置默认留空，未配置时调用会报“算法服务地址未配置”，不会默认请求测试环境。

## 调用方式

- 同步：`convertColorWhiteColor(ColorWhiteColorRequest)`，等待处理完成，返回 `ColorWhiteColorResponse`。
- 异步：`convertColorWhiteColorAsync(ColorWhiteColorRequest)`，沿用现有 FC 调用机制，发送 `X-Fc-Invocation-Type: Async`；最终结果发送到 `callbackConfig.callbackUrl`。HTTP 202 接受响应可能无响应体，此时方法返回 `null`。

请求示例（临时凭证需在调用时动态获取）：

```json
{
  "imageUrl": "https://example.com/input.tif",
  "uploadConfig": {
    "ossConfig": {
      "stsToken": {
        "accessKeyId": "<temporary-access-key-id>",
        "accessKeySecret": "<temporary-access-key-secret>",
        "expiration": "<expiration>",
        "securityToken": "<temporary-security-token>"
      },
      "bucket": "<bucket>",
      "region": "oss-cn-hangzhou"
    },
    "uploadPath": "test/cwc/"
  },
  "callbackConfig": {
    "callbackUrl": "https://example.com/callback",
    "callbackCustomValue": { "id": "232" }
  }
}
```

同步调用的回调配置可省略；异步调用必须提供回调地址。调用前校验请求、图像 URL、上传配置、OSS 配置和上传路径非空。

结果和回调模型均使用服务文档中的字段名：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "downloadUrl": "https://example.com/test/cwc/cwc.tif",
    "callbackCustomValue": { "id": "232" }
  }
}
```

`callbackCustomValue` 复用现有模型，支持 `id`、`orderItemId`、`preprocessRequestId` 和 `presetType`。
订单回调接口：`POST /api/manufacturerSide/order/callback/convert_color_white_color`。
可通过 `external.callbackApi.convert_color_white_color` 配置完整回调地址；未配置时，沿用抠图回调的域名，将 `/callback/generate_mask_files` 替换为上述新路径。

`addOrderWithItems` 入库后沿用后台队列。订单项工艺节点的 `nodeName` 等于“弱溶剂彩白彩正喷”“弱溶剂白彩正喷”“弱溶剂彩白正喷”“高清户外彩白彩写真”中的任一种，或包含“写真板材直喷(水性)”时，先提交彩白彩异步转换，本轮不继续灰度图转换或抠图。上传配置沿用其他算法的 STS 获取方式，上传对象路径为 `orderItem/cwc/{manufacturerId}/{orderItemId}/{_id}.tif`，其中 `_id` 来自订单项数据库 ID（`orderItem.getId()`），不是随机生成的 UUID，`callbackCustomValue.id` 为 `orderItemId`，同时透传 `preprocessRequestId` 以过滤旧回调。

成功回调根据 `data.callbackCustomValue.id` 查找订单项，将 `data.downloadUrl` 同时更新到 `productionImgFile.rawFile` 和 `productionImgFile.filePreview.raw`，并持久化 `colorWhiteColorDownloadUrl`。更新成功后续处理任务入队，继续原有灰度图转 SVG、抠图等逻辑；生产图片已等于转换结果时跳过再次转换。

失败、缺少下载地址的回调不更新图片；已退回、已取消或预处理请求已过期的回调忽略。Redis 锁和完成标记避免并发及重复回调反复提交续处理任务。队列满时回调返回失败，可重试。

调用记录类型为 `convertColorWhiteColor` / `convertColorWhiteColorAsync`，`sourceId` 来自 `callbackCustomValue.id`。HTTP 成功与业务成功分开判断：调用方应检查返回的 `code` 是否为 `200`。

异步机制沿用已有算法约定，仍需使用有效临时授权及可访问的回调地址完成实际联调。

## 回调 Content-Type 兼容（2026-10-18）

订单回调接口同时支持：

- `application/json`：直接发送完整 JSON 对象，推荐算法侧使用 `requests.post(callback_url, json=callback_data)`。
- `application/x-www-form-urlencoded;charset=UTF-8`：发送 `code`、`message` 和 `data` 三个表单字段，其中 `data` 是包含 `downloadUrl`、`callbackCustomValue` 的 JSON 字符串。兼容 Python 表单提交中使用单引号的嵌套对象文本。
- 原始 JSON 报文误标为表单 Content-Type 时也可解析。

表单值按 UTF-8 解码一次，保留下载地址中原有的百分号编码；重复字段、空报文或缺少 `data` 的表单返回业务失败。解析后沿用原有成功码、订单项 ID、下载地址、预处理请求版本和重复回调校验。

完整回调 URL 应为 `http://121.40.134.45:8081/api/manufacturerSide/order/callback/convert_color_white_color`（该部署使用 HTTP 时）。请在实际配置中核对完整路径，算法侧应完整透传 `callbackCustomValue`，包括 `preprocessRequestId`。

此前 `Content-Type 'application/x-www-form-urlencoded;charset=UTF-8' is not supported` 表示请求在进入业务方法前被拒绝，图片未通过该次回调更新。部署兼容修复后可重新发送原始有效回调。

## 上传对象路径更新（2026-10-19）

彩白彩转换的 `uploadConfig.uploadPath` 现在传递完整 TIFF 对象路径（包含文件名），例如 `orderItem/cwc/factory-1/item-1/69f956c00ff1ad90a9611464.tif`。工厂 ID、订单项业务 ID 和数据库 `_id` 均须存在；缺失时提交失败，不回退到公共目录。此修改仅影响彩白彩转换，其他算法的上传路径保持原逻辑。算法服务需按完整对象路径保存结果，不能再追加 `cwc.tif`。
