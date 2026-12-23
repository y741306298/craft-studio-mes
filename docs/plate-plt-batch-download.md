# 按印版编码批量下载 PLT

| 端 | 方法 | 路径 | 鉴权 |
| --- | --- | --- | --- |
| 制造商端 | POST | `/api/manufacturerSide/deviceCfg/factory/task/plt/download/batch` | 无需登录令牌 |
| 配置端 | POST | `/api/configSide/deviceCfg/factory/task/plt/download/batch` | 配置端 Bearer 令牌 |

请求使用 `Content-Type: application/json`，请求体直接传印版编码（`typesettingCode`）数组。

```json
["plate-B", "plate-A", "plate-B"]
```

成功响应的 `data` 按编码首次出现的顺序返回。每张印版汇总所有 PLT 任务，忽略空白地址，对文件地址去重。字段 `imamges` 沿用设备端的拼写。

```json
[
  {"id": "plate-B", "plts": ["b.plt"], "imamges": [], "jsons": []},
  {"id": "plate-A", "plts": ["a.plt", "a-reverse.plt"], "imamges": [], "jsons": []}
]
```

- 编码首尾空格会被去除。缺少请求体、列表为空或包含 `null`、空白编码时返回 HTTP 400。
- 跳过没有有效 PLT 文件的印版。全部未匹配时返回空数组。
- 已领取和待领取的任务均可重复下载，下载不改变领取状态或设备列表。
