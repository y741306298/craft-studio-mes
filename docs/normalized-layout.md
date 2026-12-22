# 规范化排版与残版拼版

## 自动触发条件

新增订单时，系统在工艺流转换后检查每个订单项。整单必须属于同一工厂，每项的工艺节点中都要有名称完全等于“平板户内写真”的节点。空订单、缺少工艺流或存在未包含该节点的订单项时不会触发。新增单项和转入订单也会登记零件生成任务。

同步预处理和异步蒙版回调都在零件入库后更新生成任务。最后一个订单项完成时，系统重新读取整单，核对订单有效、所有订单项均为生产中、所有有效订单项的零件已经生成且每项都有待排版数量，然后按订单提交一次 `RESULT_TO_LAYOUT` 工作流。旧任务没有自动排版标记，不会因升级而自动重排。

按订单提交仍使用原 `autoLayout` 的规格、材料、工艺校验及算法回调。整单入队时按工厂、订单和排序后的零件 ID 去重。入队后可在 `productionPieceGenerationTask.autoLayoutId` 查看排版批次号。

## 单双面混排

规范化排版允许单面和双面零件共用一张版，保留材料、覆膜、覆板、尺寸等校验。每个双面零件需要有效的 `mirrorConfigs[0].img`，算法请求只给有反面图片的零件设置 `mirrorConfig`。排版回调按每张版的实际来源核对反面文件，可识别 `nestedMirrorSvg` 和 `mirrorNestedSvg`。需要反面却缺少文件时，系统会记录失败，避免漏印。

满版和拼好的残版在同一个规范化制版工作流中分别提交正面、反面。反面印版主键和排版批次号均在正面对应值后加 `-Mirror`。两面独立生成文件、接收回调，重试只提交仍为待制版的一面。两面共用箱内序号，工件数量只由正面划转。

`autoLayout` 满版和 `gangUpRemainderBoards` 拼版在调用生成印版算法时，正反面的 `forme.printMode.rotation` 均默认为数字 `270`（度）。可通过 `typesetting.normalized-forme.print-mode.rotation` 覆盖。打印外扩 `forme.printMode.expand` 和加工旋转 `forme.machiningMode.rotation` 仍使用各自的配置。

拼版以正面选板一次。反面取来源的 `element.nestedMirrorSvg`，也兼容同厂同订单、同版序的独立 `-Mirror` 批次残版。只要一张有反面，就按原顺序拼反面，单面位置用原宽高的透明矩形占位。占位段不生成标签和开背线。正反画布尺寸或分段起点不一致时，整组不提交制版，原因记录在清单的 `failedGroups` 中。

## 每十分钟处理一次

北京时间每小时的 00、10、20、30、40、50 分触发。先补扫零件已生成、排版尚未成功入队的任务，再按工厂查询截至本轮开始时的全部待拼残版。之前没有匹配的板可以与新板拼版。符合整单条件的历史待拼残版也会参与。已入队或已生成拼版结果的来源板不再重复选择。

满版在排版回调后提交制版。残版按订单创建时间从早到晚依次尝试拼版，单板残版（`singleBoard=true`）也可以发起拼版。正常拼版每组至少两张，材料类型、材料 ID 和宽度必须相同，总高度不能超过可用板高。同一张残版每轮最多参与一个组合。

单板残版独立装箱，排版回调会比较横竖四折后的尺寸，选本厂能容纳它的最小 20 mm 高包装箱，同箱优先竖折。拼版制版时按各来源保存的折法绘制 SP12 开背线。历史待拼单板缺少箱规时在创建拼版结果前补选箱。详见[单板残版与其他纯残版](forme-generation-request-format.md#单板残版与其他纯残版)。

每轮先完成正常匹配。即使旧板已等了超过 30 分钟，只要本轮能与新板组合，仍优先拼版。自动批处理只把本轮未匹配且等待超过 30 分钟的残版逐张扩成满版。计时从进入待拼状态的 `pendingGangingSince` 开始，历史记录缺少该字段时用排版结果的 `createTime`。以批次开始时间为准，刚好 30 分钟时继续等待。手动补提和测试预览不触发超时扩版。

扩版保持原宽，在 SVG 画布底部补白，选不小于原高的最小标准高度（1600、1800、2400 mm）。超过 2400 mm 的来源不裁切、不提交。双面同步扩版并校验画布和分段位置。新满版只关联一张真实来源，保留原板的包裹、标签和加工坐标，空白区不加标签、开背线或工件。来源占用、制版和打印分组沿用拼版流程。

例如同宽同材料的三张残版依次高 1900、700、900 mm，第一张与其余任一张相拼都会超过 2400 mm。后两张在本轮拼成 1600 mm。第一张若已等超过 30 分钟，本轮单独扩到 2400 mm，否则留待下一轮。

制版成功回调保存印版后，系统继续[自动分组并创建打印和切割任务](printing-plate-api.md)。一个订单同时有满版和残版时，满版生成印版后可能仍在等待残版。

## 手动补提

以下接口使用制造商端鉴权，参数通过查询字符串传入。调用会提交正式生产任务。原测试接口和回调地址保持可用。

| POST 路径 | 必填参数 | 成功响应中的 data |
| --- | --- | --- |
| `/api/manufacturerSide/normalizedLayout/autoLayout` | `orderId` | `layoutId`、`manufacturerMetaId`、`graphicsTaskId` |
| `/api/manufacturerSide/normalizedLayout/gangUpRemainderBoards` | `manufacturerMetaId`、`startTime`、`endTime` | `manifestUrl`、`svgUrls`、`formeTasks` |

时间按北京时间解析，格式为 `yyyy-MM-dd HH:mm:ss`，包含起止时刻。双面拼版的 `svgUrls` 依次列出正面和反面，`formeTasks` 每个组合对应一个工作流。没有可拼组合时，返回空任务列表且不上传清单。正式拼版产物保存在 OSS 的 `normalized-layout/remainder-ganging/` 下。

## 部署和排查

- 通过 `mes.compbus.python` 指定已安装 `craftstudio-compbus` 的 Python 解释器。未配置时，定时任务会记录警告并跳过拼版，手动拼版返回 HTTP 503。
- 核对 Redis、MongoDB、OSS、图形服务、算法回调、[包装箱规格](forme-generation-request-format.md)和设备配置。工艺符合条件仍可能因材料、刀线、尺寸、箱规或回调失败而停留在中间步骤。
- 在 `GET /api/manufacturerSide/graphics/workflows` 传入 `manufacturerMetaId` 及 `businessId=订单号`，可查按订单提交的排版工作流。任务已受理或算法已接收请求时，印版可能尚未生成。
- 补扫只处理尚未入队的排版和仍可匹配的残版。已入队的工作流失败或进入 `RECOVERY_REQUIRED` 时，先核对实际生产状态，再通过[工作流查询与重试接口](imgutil-async-api.md)处理。
