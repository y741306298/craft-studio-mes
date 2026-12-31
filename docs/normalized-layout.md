# 规范化排版与残版拼版

## 自动触发条件

整单必须属于同一工厂，且每个订单项都要有名称等于“平板户内写真”或包含“写真板材直喷”的工艺节点。新增订单、新增单项和转入订单都会登记零件生成任务。

工艺节点名称包含“写真板材直喷(水性)”时，订单项先等待[彩白彩转换](color-white-color-api.md)回调，再使用转换后的生产图继续预处理和零件生成。其他“写真板材直喷”工艺仍按原规则参与自动排版。

整单重新处理、单项重新处理和仅重试待处理或失败项时，系统在预处理入队前为本次实际重处理的订单项登记新的零件生成任务。即使只重处理一个订单项，零件生成后也会按整单检查自动排版条件。

同步预处理和异步蒙版回调都在零件入库后更新生成任务。最后一个订单项完成时，系统重新读取整单，核对订单有效、所有订单项均为生产中、所有有效订单项的零件已经生成且每项都有待排版数量，然后按订单提交一次 `RESULT_TO_LAYOUT` 工作流。旧任务没有自动排版标记，不会因升级而自动重排。

上线前在 MES 库执行 [Compass 初始化脚本](../scripts/migrations/seed-water-based-layout-sizes.js)。脚本在 `layoutSpec` 中为水性材料 `6b31fcb7da685b6557d17f8a` 创建六种规格，绑定当前所有有效工厂。重跑只补缺失的固定 ID，后续新增工厂请通过[规格管理](layout-spec-api.md)绑定。旧的材料规格数组不再参与排版。

规范化排版、预览和自动提交均按当前工厂启用的 `normalized_layout` 规格排序选取，要求 `materialIds` 覆盖所有待排材料。缺少材料或没有共同规格时停止提交。其他材料上线前也需配置对应规格。装箱支持的板宽为 1200、1000 mm，板高为 2400、1800、1600 mm。

按订单提交仍使用原 `autoLayout` 的规格、材料、工艺校验及算法回调。整单入队时按工厂、订单和排序后的零件 ID 去重。入队后可在 `productionPieceGenerationTask.autoLayoutId` 查看排版批次号。

## 单双面混排

规范化排版允许单面和双面零件共用一张版，保留材料、覆膜、覆板、尺寸等校验。每个双面零件需要有效的 `mirrorConfigs[0].img`，算法请求只给有反面图片的零件设置 `mirrorConfig`。排版回调按每张版的实际来源核对反面文件，可识别 `nestedMirrorSvg` 和 `mirrorNestedSvg`。需要反面却缺少文件时，系统会记录失败，避免漏印。

满版和拼好的残版在同一个规范化制版工作流中分别提交正面、反面。反面印版主键和排版批次号均在正面对应值后加 `-Mirror`。两面独立生成文件、接收回调，重试只提交仍为待制版的一面。两面共用箱内序号，工件数量只由正面划转。

`autoLayout` 满版和 `gangUpRemainderBoards` 拼版在调用生成印版算法时，正反面的 `forme.printMode.rotation` 均默认为数字 `270`（度）。可通过 `typesetting.normalized-forme.print-mode.rotation` 覆盖。打印外扩 `forme.printMode.expand` 和加工旋转 `forme.machiningMode.rotation` 仍使用各自的配置。

两种流程通过 `forme.margin` 定位原排版结果。正面在原图左侧、反面在原图右侧各留 15 mm 放置标签。原图宽度加标签不足 1248 mm 时，正面向右补足，反面向左补足。超宽不缩小。上下边距为 0。PLT 的 `forme.machiningMode.expand` 和 `translation` 均为零。

正反面均发送 `forme.machiningMode.shrink`，外轮廓偏移距离 `outContourDistance` 和内轮廓偏移距离 `innerContourDistance` 均默认为数字 `2`。

每面均设置 `forme.machiningMode.microJoint = false`，按板材宽度生成一组 [SP3 边框切割线](forme-generation-request-format.md#原排版结果边框切割线)。每边正中留出 3 mm。满版和超时直接制版各切一个外框，共 8 段。正常拼版为每张残版切外框，相邻残版共用一条带断口的横边，左右两边按各自的高度居中留桥。正反面共用完整的分段边界，正面从左缘起切，反面从右缘镜像切割，两面均保留标签。物流类型只影响 SP12。

标签条宽 15 mm，二维码为 10 × 10 mm，两侧各留约 2.5 mm。文字字号仍为 4 mm，按实际字形高度居中，换行时按两行的整体高度居中。正面正文为黑色，反面正文为蓝色且每段以“反面”开头，二维码仍为黑色，“重做”仍为红色。

正面保存各段标签的文字、PLT 文件名和重做标识。反面按来源取同一份内容独立绘制，单独重试时也沿用正面的箱序和二维码。拼版只有最上方一段带二维码和文件名，该段为单面时反面保留空位。

标签 Mark 使用扩边后印版的绝对坐标。标签左上角的 X 坐标在正面为 `left - 15`，反面为 `left + 原图宽度`。两面的 Y 坐标均为 `top + 分段偏移`。满版偏移为 0，拼版用各段的 `topMm`。边距保留小数，Mark 坐标在相加后四舍五入到整数毫米。

满版、残版拼版及超时直接制版按来源订单生成 [SP12 开背线](forme-generation-request-format.md#开背线)。当 `orderInfo.logisticsCarrierInfo.presetType` 为 `CUSTOM` 或 `DOOR_2_DOOR` 时，只省略该订单的 SP12。其他来源的竖线按 1020 或 1220 mm 板宽计算，横线仍覆盖原图宽度。每个端点的 X 为 `left + 线端点相对原图左缘的偏移`，保留小数，随后由算法执行镜像。

例如原图宽 1000 mm、无其他外扩时，两面高度和 Y 坐标保持不变。

| 面 | 左边距 | 右边距 | 标签 X | 原图 X | PLT expand.x | PLT translation.x |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 正面 | 15 | 233 | 0 | 15 | 0 | 0 |
| 反面 | 233 | 15 | 1233 | 233 | 0 | 0 |

正反面各有一个 1 × 1 mm 圆形定位点。正面坐标为 (0, 0)，反面为 (扩边后画布宽度, 0)。画布宽 1248 mm 时，两种板材的反面定位点均为 (1248, 0)。

原排版宽度不超过 1020 mm 时取 1020 mm，否则取 1220 mm。

印版记录的宽度保存板材宽度，高度仍含上下留白。原图为 1000 × 1600 mm 时，正反面印版记录均为 1020 × 1600 mm，实际制版画布均为 1248 × 1600 mm，SP3 边框均为 1020 × 1600 mm，正面 X 范围为 0 到 1020 mm，反面为 228 到 1248 mm。

拼版以正面选板一次。反面取来源的 `element.nestedMirrorSvg`，也兼容同厂同订单、同版序的独立 `-Mirror` 批次残版。只要一张有反面，就按原顺序拼反面，单面位置用原宽高的透明矩形占位。占位段不生成标签和开背线。正反画布尺寸或分段起点不一致时，整组不提交制版，原因记录在清单的 `failedGroups` 中。

## 残版每分钟拼版，订单每十分钟补扫

残版拼版每分钟第 0 秒触发。订单补扫按北京时间每小时的 00、10、20、30、40、50 分触发。订单补扫和残版拼版各用一个独立工作线程。订单补扫查找零件已生成、排版尚未成功入队的任务。残版拼版按工厂查询截至本轮开始时的全部待拼残版。之前没有匹配的板可以与新板拼版。符合整单条件的历史待拼残版也会参与。已入队或已生成拼版结果的来源板不再重复选择。

同一任务上一轮仍在执行时，本实例跳过该任务，另一任务照常触发。同一环境的多个实例通过 Redis 时段锁防止重复执行。订单补扫使用 `mes:normalized-layout:<namespace>:orders:<slot>`，残版拼版使用 `mes:normalized-layout:<namespace>:batch:<slot>`。两种键均保留 20 分钟，`slot` 为 Unix 时间戳毫秒数按任务周期相除后向下取整（订单 600000 毫秒，残版 60000 毫秒）。

默认命名空间由排序后的 Spring 活动配置名和 MongoDB 目标标识组成。未激活配置时使用 Spring 默认配置名。目标标识根据 MongoDB 服务器地址列表和实际库名生成，地址顺序、账号和密码不影响结果。若自定义 MongoDB 配置未提供 `MongoConnectionDetails`，目标标识仅使用库名。

可以通过 `mes.normalized-layout.lock-namespace` 显式覆盖默认命名空间。同一业务库的多个实例若使用不同的连接别名或不同的 Spring 配置，需指定相同的值。共用 Redis 的独立环境应使用不同的值，例如本地用 `mes-local`，测试环境用 `mes-test`。可对照日志中的 `key` 确认。

首次升级或切换命名空间时，同一业务库的所有实例应统一切换，避免新旧实例在同一时段使用不同的锁重复提交任务。旧键会自行过期。

满版在排版回调后提交制版。残版按订单创建时间从早到晚依次尝试拼版，整单只排出一张残版（`1/1`）时也可以发起拼版。正常拼版每组至少两张，材料类型、材料 ID 和宽度必须相同，总高度不能超过可用板高。同一张残版每轮最多参与一个组合。

单板按整单原始排版结果判断，与订单项数、零件数和预处理的单件扩边标志 `singleBoard` 无关。单板残版独立装箱，排版回调会比较横竖四折后的尺寸，选本厂能容纳它的最小 20 mm 高包装箱，同箱优先竖折。拼版和直接制版时，对需要 SP12 的来源按保存的折法绘制开背线。历史待拼单板缺少箱规时在创建拼版结果或重试制版时补选箱。如已有箱规但折法缺失或沿用旧的不开背、二折方案，按原箱规恢复四折方向。详见[单板残版与其他纯残版](forme-generation-request-format.md#单板残版与其他纯残版)。

每轮先完成正常匹配。即使旧板已等满 2 分钟，只要本轮能与新板组合，仍优先拼版。自动批处理只把本轮未匹配且等待满 2 分钟的残版逐张按原尺寸直接制版。计时从进入待拼状态的 `pendingGangingSince` 开始，历史记录缺少该字段时用排版结果的 `createTime`。以批次开始时间为准，满 2 分钟即可直接制版。手动补提和测试预览不触发超时直接制版。

仅匹配成功的多张残版调用 Compbus 拼版。来源的所有 `<g id>` 原样保留，允许不同来源有同名分组。顶层组的 `data-ganging-section` 是从 0 开始的来源序号，同一来源的多个组共享一段。标签按来源残版 ID 保存，SP12 线随制版请求的 `forme.machiningManifest.globalMachining.items` 下发。

直接制版使用原始正反面 SVG、宽高和加工坐标，不补白、不调用 Compbus，也不上传新的拼版文件。单张来源从顶部 0 mm 开始，沿用来源占用、包裹、标签、SP12 开背线和打印分组逻辑。超过 2400 mm 的来源仍不自动提交。

例如同宽同材料的三张残版依次高 1900、700、900 mm，第一张与其余任一张相拼都会超过 2400 mm。后两张在本轮拼成 1600 mm。第一张若已等满 2 分钟，本轮以原高 1900 mm 直接制版，否则留待下一轮。

制版成功回调保存印版后，系统继续[自动分组并创建打印和切割任务](printing-plate-api.md)。一个订单同时有满版和残版时，满版生成印版后可能仍在等待残版。

## 手动补提

以下接口使用制造商端鉴权，参数通过查询字符串传入。调用会提交正式生产任务。原测试接口和回调地址保持可用。

| POST 路径 | 必填参数 | 成功响应中的 data |
| --- | --- | --- |
| `/api/manufacturerSide/normalizedLayout/autoLayout` | `orderId` | `layoutId`、`manufacturerMetaId`、`graphicsTaskId` |
| `/api/manufacturerSide/normalizedLayout/gangUpRemainderBoards` | `manufacturerMetaId`、`startTime`、`endTime` | `manifestUrl`、`svgUrls`、`formeTasks` |
| [`/api/manufacturerSide/normalizedLayout/gangUpByQuantity`](quantity-ganging-api.md) | `typesettingResultId`、`totalQuantity`、`targetWidth`、`targetHeight` | 每版容量、印刷份数、对应印版主键、`graphicsTaskId` |

`gangUpByQuantity` 按传入的目标宽高纵向拼版，份数向上取整，不另制尾版。原 `gangUpRemainderBoards` 的时间按北京时间解析，格式为 `yyyy-MM-dd HH:mm:ss`，包含起止时刻。双面拼版的 `svgUrls` 依次列出正面和反面，`formeTasks` 每个组合对应一个工作流。没有可拼组合时，返回空任务列表且不上传清单。正式拼版产物保存在 OSS 的 `normalized-layout/remainder-ganging/` 下。

## 部署和排查

- 搜索 `规范化排版批处理触发` 查看时段号、实际截止时间和两项任务上次结束时的耗时。按 `slot` 或 Redis 键查询拿锁结果和跳过原因。首次执行前没有历史耗时。日志中的 `cutoff` 和 `since` 使用 UTC，可直接与 MongoDB 时间对照。
- `mes.normalized-layout.batch-timeout-ms` 默认值为 `600000`。单次任务超过该时长时，独立监控线程记录一次告警和工作线程堆栈。告警不会中断任务、解除占用或重新提交制版。此设置不影响残版等待 2 分钟的直接制版规则。
- 按来源残版 ID 搜索 `残版选板`，核对等待整分钟数、原始宽高、匹配结果和原因。超时未匹配时记录 `decision=直接制版`。选板后搜索 `残版制版任务已入队` 获取新结果 ID 和工作流 ID。已被占用的历史来源在数据库查询阶段排除，不会每轮重复打印。
- 通过 `mes.compbus.python` 指定已安装 `craftstudio-compbus` 的 Python 解释器。未配置时，定时任务会记录警告并跳过拼版，手动拼版返回 HTTP 503。
- 核对 Redis、MongoDB、OSS、图形服务、算法回调、[包装箱规格](forme-generation-request-format.md)和设备配置。工艺符合条件仍可能因材料、刀线、尺寸、箱规或回调失败而停留在中间步骤。
- 在 `GET /api/manufacturerSide/graphics/workflows` 传入 `manufacturerMetaId` 及 `businessId=订单号`，可查按订单提交的排版工作流。任务已受理或算法已接收请求时，印版可能尚未生成。
- 补扫只处理尚未入队的排版和仍可匹配的残版。已入队的工作流失败或进入 `RECOVERY_REQUIRED` 时，先核对实际生产状态，再通过[工作流查询与重试接口](imgutil-async-api.md)处理。
