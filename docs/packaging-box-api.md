# 包装箱管理接口

基础路径为 `/api/configSide/packagingBox`。接口沿用配置侧登录校验，请携带 `Authorization: Bearer <token>`。POST 请求使用 `Content-Type: application/json`。

| 操作 | 方法与相对路径 | 请求 | 成功响应 `data` |
| --- | --- | --- | --- |
| 新增 | `POST /add` | 包装箱字段 | 新增的包装箱对象 |
| 详情 | `GET /{id}` | 路径参数 `id` | 包装箱对象 |
| 编辑 | `POST /edit` | `id` 和包装箱字段 | `"success"` |
| 删除 | `DELETE /delete/{id}` | 路径参数 `id` | `"success"` |
| 分页列表 | `POST /list` | 分页参数和可选筛选条件 | 分页对象 |
| 纸板长度枚举 | `GET /cardboardHeights` | 无 | 纸板长度数字数组 |
| 纸板宽度枚举 | `GET /cardboardWidths` | 无 | 纸板宽度数字数组 |

## 新增与编辑

新增时服务端生成 `id`。编辑时在请求体中传入 `id` 和要保存的整套字段。编辑保留原创建时间并刷新更新时间，省略可选字段或传入 `null` 会清空该字段。删除采用软删除，已删除记录会从详情和列表中排除。

| 字段 | JSON 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `id` | 字符串 | 编辑时必填 | 包装箱 ID |
| `boxName` | 字符串 | 是 | 箱名，去除首尾空白后须有内容 |
| `code` | 字符串 | 是 | 编码，去除首尾空白后须有内容，在整个包装箱集合中区分大小写且唯一 |
| `manufacturerId` | 字符串 | 是 | 制造商 ID，去除首尾空白后须有内容 |
| `cardboardDepth` | 数字 | 否 | 纸板厚度 |
| `cardboardHeight` | 数字 | 否 | 纸板长度 |
| `cardboardWidth` | 数字 | 否 | 纸板宽度 |
| `boxLength` | 数字 | 否 | 箱长 |
| `boxWidth` | 数字 | 否 | 箱宽 |
| `height` | 数字 | 否 | 箱高 |
| `cuttingKnife` | 字符串 | 否 | 切割刀 |
| `rollingCutter` | 字符串 | 否 | 滚压刀 |
| `grindingKnife` | 字符串 | 否 | 磨刻刀 |

尺寸支持小数，提供时必须大于 0。请在调用端统一尺寸单位，接口按原数值保存。

新增请求示例

```json
{
  "boxName": "小号包装箱",
  "code": "BOX-001",
  "manufacturerId": "MFR-001",
  "cardboardDepth": 2.5,
  "cardboardHeight": 560,
  "cardboardWidth": 420,
  "boxLength": 240,
  "boxWidth": 160,
  "height": 120,
  "cuttingKnife": "CK-01",
  "rollingCutter": "RC-01",
  "grindingKnife": "GK-01"
}
```

包装箱对象包含表中的所有字段，以及 `createTime` 和 `updateTime`。时间使用北京时间，格式为 `yyyy-MM-dd HH:mm:ss`。

不同制造商也不能使用同一编码，软删除后原编码仍被保留。编辑时可以保留本记录的编码。

服务启动时为 `packaging_box.code` 创建唯一索引。已有重复编码时须先处理冲突才能创建索引。已有记录的 `manufacturerId` 若为空，仍可查询，编辑保存时须提供制造商 ID。

## 自动装箱使用的标准箱规

上线前在 Compass 的 mongosh 中切换到目标 MES 数据库，执行 [标准箱规脚本](../scripts/migrations/seed-standard-packaging-boxes.js)。
默认制造商为 `69f956c00ff1ad90a9611464`，切割刀、滚压刀、磨刻刀依次为 `SP3`、`SP9`、`SP7`。脚本写入 `packaging_box`，尺寸使用 mm，按 PO 定义存储为字符串。纸板原料尺寸未指定，留空。

| 编码（字符串） | 箱长 × 箱宽（mm） | 箱高（mm，步长 5） |
| --- | --- | --- |
| 1 | 400 × 1000 | 20 |
| 2 | 450 × 1000 | 20 |
| 3 | 600 × 1000 | 20 |
| 4–40 | 800 × 1000 | 20–200 |
| 41–57 | 900 × 1000 | 20–100 |
| 58 | 400 × 1200 | 20 |
| 59 | 450 × 1200 | 20 |
| 60–109 | 535 × 1200 | 20–265 |
| 110–146 | 600 × 1200 | 20–200 |

编码按上表顺序递增，箱名为“标准规格1号”至“标准规格146号”。脚本预查全局编码及本厂在用尺寸冲突，发现冲突时停止，不覆盖或恢复已有数据。重复执行会跳过相同配置并保留已有 ID。

含满版的订单按制造商 `manufacturerId` 和 `boxLength`、`boxWidth`、`height` 三个尺寸精确匹配未删除记录。[单板残版](forme-generation-request-format.md#单板残版与其他纯残版)在本厂未删除的 20 mm 高箱规中，选能容纳四折后板材且箱底面积最小的箱子，同箱优先竖折。匹配依据不含编码，结果的 `boardParcel.packagingBoxId` 为该记录的 ID。其他制造商需使用未占用的编码配置其自身箱规。

## 分页列表

| 字段 | JSON 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `current` | 整数 | 是 | 页码，从 1 开始 |
| `size` | 整数 | 是 | 每页条数，范围为 1–100 |
| `boxName` | 字符串 | 否 | 按箱名做忽略大小写的包含匹配 |
| `code` | 字符串 | 否 | 按编码做区分大小写的精确匹配 |
| `manufacturerId` | 字符串 | 否 | 按制造商 ID 做区分大小写的精确匹配 |
| `cardboardHeight` | 数字 | 否 | 按纸板长度做精确数值匹配 |
| `cardboardWidth` | 数字 | 否 | 按纸板宽度做精确数值匹配 |

文本筛选值会去除首尾空白，空值跳过。尺寸须大于 0，`560` 和 `560.0` 视为同一数值。传入多个条件时须同时满足。结果按 `updateTime` 倒序，同一更新时间按 ID 倒序。`data.items` 为当前页的包装箱对象数组，`data.current` 和 `data.size` 为请求的页码和页大小，`data.total` 为筛选后的总记录数。超出最后一页时，`items` 为空数组。

```json
{
  "current": 1,
  "size": 20,
  "boxName": "小号",
  "code": "BOX-001",
  "manufacturerId": "MFR-001",
  "cardboardHeight": 560,
  "cardboardWidth": 420
}
```

## 纸板尺寸枚举

新增或编辑包装箱时，保存成功的非空纸板长度、宽度分别加入对应枚举。已有包装箱的纸板尺寸也会纳入枚举。编辑尺寸或软删除包装箱后，已录入的尺寸仍可复用。分页筛选按未删除包装箱当前保存的尺寸匹配。

两个 GET 接口分别在 `data` 中返回对应维度的全部数值，按升序排列并按数值去重。例如纸板长度可返回 `[320, 560, 620.5]`。暂无数据时返回 `[]`。

## 响应状态

统一响应包含 `code`、`message`、`data` 和 `timestamp`。成功时 HTTP 状态与 `code` 均为 `200`。参数错误、编码重复、详情不存在、编辑或删除的记录不存在时均为 `400`，具体原因在 `message` 中。登录校验失败时为 `401`。
