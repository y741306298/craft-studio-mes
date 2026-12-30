# 排版规格与工厂关联接口文档

配置端维护规格库，并为每个工厂设置可用规格、启用状态和展示顺序。工厂端查询覆板零件的排版规格时，使用本工厂已启用的 `fuban` 规格。

## 通用约定

- `/api/configSide/` 使用配置端登录令牌，`/api/manufacturerSide/` 使用工厂端登录令牌。请求头为 `Authorization: Bearer <token>`。
- `POST` 请求体为 JSON，使用 `Content-Type: application/json`。`GET` 和 `DELETE` 的参数通过 URL 传递。
- 响应包含业务状态码 `code`、消息 `message`、结果 `data` 和毫秒级 Unix 时间戳 `timestamp`。成功时 `code` 为 `200`，`message` 为 `success`。下文的响应示例展示 `data` 字段的值。
- 规格宽度和高度使用毫米。规格的 `createTime` 和 `updateTime` 格式为 `yyyy-MM-dd HH:mm:ss`，时区为 UTC+8。

## 规格库

基础路径为 `/api/configSide/layoutSpec`。

| 操作 | 方法与路径 | 参数 | 成功时的 `data` |
| --- | --- | --- | --- |
| 查询用途枚举 | `GET /useTypes` | 无 | 用途对象数组 |
| 分页查询 | `GET /list` | 查询参数 `useType`、`current`、`size`，均可省略 | 分页对象 |
| 查详情 | `GET /{id}` | 路径参数 `id` | 规格对象 |
| 新增 | `POST /add` | 新增规格 JSON | 新建的规格对象 |
| 编辑 | `POST /edit` | 编辑规格 JSON | `"success"` |
| 删除 | `DELETE /delete/{id}` | 路径参数 `id` | `"success"` |

### 查询用途枚举

`GET /api/configSide/layoutSpec/useTypes` 返回后端支持的全部用途。表单展示 `chineseName`，新增、编辑或筛选时将对应的 `code` 作为 `useType` 提交。

```json
[
  {"code": "fuban", "chineseName": "覆板"},
  {"code": "standard_print", "chineseName": "规范打印"},
  {"code": "normalized_layout", "chineseName": "规范化排版"}
]
```

### 分页和详情

例如 `GET /api/configSide/layoutSpec/list?useType=fuban&current=1&size=20`。

| 查询参数 | 类型 | 规则 |
| --- | --- | --- |
| `useType` | string | 按用途编码精确匹配。省略或传空白时查询所有用途 |
| `current` | integer | 从 1 开始，默认 1 |
| `size` | integer | 取值 1 至 100，默认 20 |

列表按更新时间倒序，时间相同时按规格 ID 倒序。分页结果包含 `items`、`current`、`size` 和 `total`，其中 `items` 是规格对象数组。无匹配记录时 `items` 为 `[]`。

历史规格若存有其他用途编码，管理接口返回 `useType: null`。可通过编辑规格为其指定有效用途。

详情、新增和分页列表共用以下规格对象。

```json
{
  "id": "layout-spec-fuban-900x2440",
  "name": "900*2440",
  "width": 900,
  "height": 2440,
  "useType": "fuban",
  "createTime": "2026-11-29 10:00:00",
  "updateTime": "2026-11-29 10:00:00"
}
```

### 新增、编辑和删除

| 请求字段 | 类型 | 规则 |
| --- | --- | --- |
| `id` | string | 编辑时必填。新增时由服务端生成 |
| `name` | string | 选填。省略或传空白时生成 `宽*高` |
| `width` | integer | 必填，正整数 |
| `height` | integer | 必填，正整数 |
| `useType` | string | 必填。覆板传 `fuban`，规范打印传 `standard_print`，规范化排版传 `normalized_layout` |
| `materialIds` | string[] | 规范化排版新增和编辑时必填，指定适用的材料 ID 列表。其他用途可省略 |

新增请求 `POST /api/configSide/layoutSpec/add` 的请求体示例。

```json
{
  "width": 1000,
  "height": 2400,
  "useType": "fuban"
}
```

编辑时在请求体中加入规格 `id`，并提交 `width`、`height` 和 `useType`。编辑规格会更新所有已关联工厂查到的规格信息。若将 `useType` 改为 `standard_print`，该规格会从覆板选项中移除。

删除后，规格从规格库以及所有工厂的关联查询和排版选项中移除。对同一 ID 重复删除仍返回成功。

## 工厂规格关联

基础路径为 `/api/configSide/manufacturerLayoutSpec`。一条关联由工厂业务 ID `manufacturerMetaId` 和规格 ID `layoutSpecId` 共同确定。

| 操作 | 方法与路径 | 参数 | 成功时的 `data` |
| --- | --- | --- | --- |
| 查询关联 | `GET /list` | 查询参数 `manufacturerMetaId`，可选 `useType` 和 `enabled` | 关联对象数组 |
| 关联规格 | `POST /bind` | 关联 JSON | `"success"` |
| 编辑关联 | `POST /edit` | 关联 JSON | `"success"` |
| 解除关联 | `DELETE /unbind` | 查询参数 `manufacturerMetaId`、`layoutSpecId` | `"success"` |

### 查询关联

例如 `GET /api/configSide/manufacturerLayoutSpec/list?manufacturerMetaId=MM001&useType=fuban&enabled=true`。

`manufacturerMetaId` 必填。`useType` 按用途编码精确匹配，省略或传空白时查询所有用途。`enabled` 传 `true` 查询启用关联，传 `false` 查询停用关联，省略时返回两种状态。结果全量返回，按 `sortOrder` 升序排列，同序号时按规格 ID 升序排列。无匹配记录时返回 `[]`。

```json
[
  {
    "layoutSpec": {
      "id": "layout-spec-fuban-900x2440",
      "name": "900*2440",
      "width": 900,
      "height": 2440,
      "useType": "fuban",
      "createTime": "2026-11-29 10:00:00",
      "updateTime": "2026-11-29 10:00:00"
    },
    "binding": {
      "manufacturerMetaId": "MM001",
      "enabled": true,
      "sortOrder": 1
    }
  }
]
```

### 关联、编辑和解绑

| 请求字段 | 类型 | 规则 |
| --- | --- | --- |
| `manufacturerMetaId` | string | 必填。创建关联时校验工厂存在 |
| `layoutSpecId` | string | 必填，取自规格对象的 `id` |
| `enabled` | boolean | 关联时默认 `true`。编辑时省略则保留原值 |
| `sortOrder` | integer | 关联时默认 0，数值越小越靠前。编辑时省略则保留原值 |

关联请求 `POST /api/configSide/manufacturerLayoutSpec/bind` 的请求体示例。

```json
{
  "manufacturerMetaId": "MM001",
  "layoutSpecId": "layout-spec-fuban-900x2440",
  "enabled": true,
  "sortOrder": 1
}
```

一个工厂只能关联同一规格一次。编辑时至少提交 `enabled` 或 `sortOrder` 中的一项。例如，只停用规格时提交两个 ID 和 `"enabled": false`。停用后仍可在配置端查到该关联。

解绑示例为 `DELETE /api/configSide/manufacturerLayoutSpec/unbind?manufacturerMetaId=MM001&layoutSpecId=layout-spec-fuban-900x2440`。解绑只移除该工厂与该规格之间的关联。重复解绑仍返回成功。

## 工厂端查询排版规格

`POST /api/manufacturerSide/typesetting/layoutSpecs` 保留原请求和响应结构。使用工厂登录令牌时，请求的 `manufacturerMetaId` 必须与令牌所属工厂一致。

请求应包含 `manufacturerMetaId` 和非空的 `typesettingCells`。直接使用待排版列表返回的对象，保留 `sourceId`、`sourceType`、`materialConfig` 和 `procedureFlow`。同批对象必须使用同一材料。如果任一对象含名称为 `覆板` 的工序，其他对象也必须含有该工序。

```json
{
  "manufacturerMetaId": "MM001",
  "typesettingCells": [
    {
      "sourceId": "PP001",
      "sourceType": "PRODUCTION_PIECE",
      "materialConfig": {
        "materialId": "MAT001"
      },
      "procedureFlow": {
        "nodes": [
          {"nodeName": "覆板"}
        ]
      }
    }
  ]
}
```

- 全部对象为生产零件且包含覆板工序时，返回该工厂已启用的 `fuban` 规格，按关联顺序排列。无可用规格时返回 `[]`。
- 非覆板排版或包含已有印版（`sourceType=TYPESETTING`）时，沿用材料展开尺寸。查不到有效展开尺寸时使用默认的 `1200*50000`。
- 首次排版命中双面工艺规则时，例如双面对裱，规格高度最多为 2400 毫米，并按调整后的宽高去重。包含已有印版时沿用展开高度。

响应 `data` 示例。

```json
[
  {"name": "900*2440", "width": 900, "height": 2440}
]
```

## 常见错误

| HTTP 状态 | `code` | 场景 |
| --- | --- | --- |
| 400 | 400 | 业务参数校验失败，例如新增或编辑时用途为空、提交了无效用途编码、尺寸非正数、分页越界、重复关联、关联对象不存在，或工厂登录令牌与排版请求的工厂 ID 不符 |
| 401 | 401 | 请求缺少有效的登录令牌 |
| 200 | 404 | 查询规格详情时，指定规格不存在或已删除 |

## 默认规格迁移

部署前，用 `mongosh` 连接目标 MES 数据库并执行 `scripts/migrations/seed-cover-board-layout-specs.js`。

```sh
mongosh "$MES_MONGODB_URI" --file scripts/migrations/seed-cover-board-layout-specs.js
```

连接串应指定 MES 数据库。脚本将原有 12 项规格导入为 `fuban`，并绑定到迁移时已存在的工厂。普通工厂保留原有 12 项，工厂 `6a26a93758a9abfcdc66d93c` 保留原有 9 项，顺序沿用旧配置。脚本可重复执行，已编辑、解绑或删除的记录保持现有状态。迁移后新增的工厂通过关联接口配置可用规格。
