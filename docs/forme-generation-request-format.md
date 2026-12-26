# 印版生成加工清单

confirmLayout、confirmPrint、镜像印版和 confirmed 补偿重试共用请求构建入口。
原 partSliceConfigs 和 machiningConfigs 已由 forme.machiningManifest.items 替代，
不再发送旧字段或 path 层级。

```json
{
  "forme": {
    "machiningManifest": {
      "items": [
        {
          "compId": "6ae05980a36fe728113c40fd",
          "compType": "PART",
          "machiningType": "CUTTING",
          "knife": "SP7",
          "param": {
            "type": "GRID",
            "xs": [100, 200, 300, 400],
            "ys": [60, 120, 180, 240]
          }
        }
      ]
    }
  }
}
```

- compId：符合条件的生产零件自身 ID。
- compType：通过 MachiningCompType.PART 枚举生成 PART；FORME 为预留类型。
- machiningType：小块裁切生成 CUTTING。
- knife：默认 SP7。
- param.type：默认 GRID，覆盖工艺参数中的同名字段。
- param.xs/ys：沿用原“小块裁切”的参数和 cm → mm 转换，不修改数据库原参数。

只读取 PART 来源零件的“小块裁切”工艺节点，每个零件仅取首个有效参数，
无符合条件的配置时发送 machiningManifest: {"items": []}。

forme 的刀型、SVG、边距、标记、定位点，以及 outputs、uploadConfig、callbackConfig
继续使用原有业务规则和运行时配置，示例凭据不写入代码。

## 原排版结果边框切割线

`autoLayout` 和 `gangUpRemainderBoards` 制版时，每面在 `forme.machiningManifest.globalMachining.items` 中追加一个 SP3 切割项。满版和超时直接制版使用原排版尺寸，拼版使用合拼后的整张排版尺寸，只切一个外框。即使订单跳过 SP12，也保留 SP3。

左上角为当前面的 `(margin.left, margin.top)`，右下角为 `(margin.left + element.width, margin.top + element.height)`。四条线从左上角起顺时针闭合，坐标以 mm 为单位，保留小数。标签和补白都在框外。竖折选用的板材宽度不参与边框计算。

例如原排版为 1200 × 800 mm，当前正面左扩 15 mm，反面左扩 33 mm。反面边框的 X 范围为 33 到 1233 mm，正面的切割项如下。

```json
{
  "knife": "SP3",
  "machiningType": "CUTTING",
  "params": [{
    "type": "LINES",
    "lines": [
      {"start": {"x": 15, "y": 0}, "end": {"x": 1215, "y": 0}},
      {"start": {"x": 1215, "y": 0}, "end": {"x": 1215, "y": 800}},
      {"start": {"x": 1215, "y": 800}, "end": {"x": 15, "y": 800}},
      {"start": {"x": 15, "y": 800}, "end": {"x": 15, "y": 0}}
    ]
  }]
}
```

## 自动排版装箱和残版拼版的开背线

`autoLayout` 回调先按 SVG 高度区分满版和残版。1600、1800、2400 mm 都是满版。
每个来源板把折叠方案保存到 `typesettingResult.backFold`，取值为 `NONE`、`TWO`、`THREE`、`FOUR`（横向四折）或 `FOUR_VERTICAL`（竖向四折）。

### 含满版的订单

按排版回调的实际来源板计数。所有满版规格及折法一致，宽度固定为 1000 或 1200 mm。
同一订单箱长、箱宽相同，箱高最多两种。板厚固定 5 mm，无包装余量。每箱至少 4 层，长、宽、高合计不超过 2000 mm。

| 折法 | 装箱长度（原板高度 h，mm） | 单张占用层数 | 厚度（mm） |
| --- | --- | --- | --- |
| 不折 | ⌈h⌉ | 1 | 5 |
| 二折 | ⌈h/2⌉ | 2 | 10 |
| 三折 | ⌈(h−5)/3⌉ | 3 | 15 |
| 四折 | ⌈(h−10)/4⌉ | 4 | 20 |

1. 仅一张满版且无残版时四折。其余情况按二折、三折、四折的顺序，选能留足 20 mm 箱高的第一种。箱长按满版折后长度向上取到 5 mm 的整数倍，计算可用箱高时使用标准箱长。
2. 每张残版按自身原高确定起始折法。高度不超过 800 mm 不折，超过 800 至 1600 mm 二折，超过 1600 至 1800 mm 三折。若向上取整后的长度超过箱长，逐级增加折数，最多四折。仅一张二折满版和一张不折残版时，残版改二折，达到四层。
3. 残版宽度不得超过满版宽度。超宽、四折后仍超长、满版混规或多张结果中残版超过原规则上限 1800 mm 时，回调报错。
4. 每张板作为整体装箱。按总层数和每箱可用层数计算箱数下限，从少到多尝试箱数，优先装满前箱。尾箱不足时从前箱调拨，必要时重分配多箱以保证只有一到两种箱高。例如 21 张 1000 × 1800 二折满版分成 9、9、3 张，对应 90、90、30 mm。
5. 例如 10 张 1200 × 2400 满版和一张 1200 × 700 残版。满版四折后长 598 mm，箱长 600 mm，残版需从不折改为二折，长 350 mm。第一箱装 9 张满版和残版，尺寸 600 × 1200 × 190 mm。第二箱装 1 张满版，尺寸 600 × 1200 × 20 mm。

自动排版在领取包裹号前按本厂 ID 和实际箱规查询 [包装箱配置](packaging-box-api.md)。每种箱高查询一次，若缺失或有多个匹配则报错。同箱满版和残版的 `boardParcel.packagingBoxId` 保存匹配到的 `packaging_box._id` 字符串。旧快照可以没有此字段。

每箱领取一个 `parcelNumber`。按排版批次查询结果时，同箱来源板共享 `boardParcel`，含箱序 `boxIndex`（从 1 起）、总箱数 `boxCount`、`lengthMm`、`widthMm`、`heightMm`、`fullCount`、`remainderCount`。按箱序去重即可得到装箱清单。拼版标签沿用各来源板的包裹号和箱规，合拼后不重新装箱。

`autoLayout` 和 `gangUpRemainderBoards` 的标签按 `包裹号  箱名 箱内序号/本箱张数  订单号  整单版号` 排列。例如 `15  标准规格146号 1/3  A  8/10` 表示订单 A 的第 8 张板装入 15 号包裹，是该箱 3 张板中的第 1 张。

箱名通过 `packagingBoxId` 读取当前 `boxName`。每箱从 1 开始编号，同规格的不同箱独立计数。满版按自动打印的印版 ID 升序编号，残版按 `sourceResultId` 升序接在满版之后。每张来源板计一次，本箱张数为 `fullCount + remainderCount`。一箱有 2 张满版和 1 张残版时，两张满版依次标 `1/3`、`2/3`，残版在拼版上标 `3/3`。单张箱标 `1/1`。缺少 `packagingBoxId` 时保留原有包裹号、订单号和整单版号。

### 单板残版与其他纯残版

整单排版结果只有一张且为残版（来源版序 `1/1`）时，无论有几个零件，这张板都按四折方案单独装箱。板厚 5 mm，四折后占四层，箱高固定为 20 mm。排版回调在领号前同时计算两种折法。原图宽为 w、高为 h，单位均为 mm。竖折按板材宽度 W 计算，w ≤ 1020 时 W = 1020，w > 1020 时 W = 1220。原图尺寸保持不变。

| 折法 | 折后占地尺寸 | SP12 开背线 |
| --- | --- | --- |
| 横折 `FOUR` | w × ⌈(h−10)/4⌉ | 横线，按原高定位 |
| 竖折 `FOUR_VERTICAL` | ⌈(W−10)/4⌉ × h | 竖线，按板材宽度定位 |

只检查本厂在用、长宽为正整数毫米、三边之和不超过 2000 mm 的 20 mm 高包装箱。折后的板可以在箱底旋转 90° 放置。按箱底面积从小到大选择能装下的箱规，面积相同按箱长、箱宽升序。同一个箱子两种折法都能装下时优先竖折。无可用箱规或选中的规格重复时，报错并停止领号。

例如 1200 × 800 mm 的残版按 1220 mm 宽的板材竖折，折后占 303 × 800 mm，可装入 400 × 1000 × 20 mm 标准箱。1000 × 1200 mm 的残版横折后占 1000 × 298 mm，也选该规格。每张单板残版独立领号，标签箱内序号为 `1/1`。历史待拼单板残版尚无装箱快照时，在创建拼版结果前补选箱并保存折法，已有包裹号继续使用。

多张纯残版仍在拼版时领号，沿用上述残版起始折法。即使多版订单的尾版超时后直接制版，也沿用该来源的折法，不按新制版记录的 `1/1` 重算。上线前缺少折法的满版按原批次旧规则恢复。

### 开背线

`autoLayout` 和 `gangUpRemainderBoards` 在制版时按来源订单读取 `orderInfo.logisticsCarrierInfo.presetType`。`CUSTOM` 和 `DOOR_2_DOOR` 的正反面均跳过 SP12，满版、拼版及超时直接制版均适用。混单拼版保留其他来源的开背线和分段位置。物流信息缺失时沿用原折法。选箱、领号、标签、零件切片、SP10 反面开槽和其他全局加工配置照常处理。

制版读取原板的 `element.height` 作为 h，厚度 d 固定为 5 mm。开背线不按装箱长度取整。
二折取 h/2。三折令 a = (h−d)/3，除以 3 时保留六位小数，取 a、a+d、h−a。
四折令 a = (s−2d)/4，取 a、2a、2a+2d、3a+2d。横折时 s 为原高，竖折时 s 为板材宽度 W。1020 mm 板的四条竖线距原图左缘分别为 252.5、505、515、767.5 mm，1220 mm 板分别为 302.5、605、615、917.5 mm。

开背线的 X 坐标以原图在当前面印版上的左缘 `forme.margin.left` 为起点，镜像由算法处理。横线从 `left` 到 `left + 原板宽度`，竖线的 X 为 `left + 竖折位置`。正面左边距包含标签宽度，反面左边距包含补宽量，见[印版边距与 PLT 外扩参数](normalized-layout.md#单双面混排)。

`gangUpRemainderBoards` 纵向拼版后按 `sourceResultId` 找回来源残版。横线的 Y 加上对应的 `topMm`。竖线的 Y 从 `topMm` 到 `topMm + 原板高度`，保留来源画布留白。

例如一张 1200 × 1000 mm 的二折残版位于 Y=800.003 mm，开背线位于 Y=1300.003 mm。按当前配置扩到 1248 mm 后，正面左扩 15 mm、右扩 33 mm，横线从 X=15 到 1215 mm。反面左扩 33 mm、右扩 15 mm，横线从 X=33 到 1233 mm，右侧标签从 X=1233 mm 开始。下方示例为正面的开背项。

二折、三折、横向四折和竖向四折都使用 `machiningType=CUTTING`、`knife=SP12`。
折叠开背加工项追加到 `forme.machiningManifest.globalMachining.items`，保留原有全局配置。所有来源均无需开背线时省略此项。

```json
{
  "machiningType": "CUTTING",
  "knife": "SP12",
  "params": [{
    "type": "LINES",
    "lines": [{
      "start": {"x": 15, "y": 1300.003},
      "end": {"x": 1215, "y": 1300.003}
    }]
  }]
}
```

### 零件反面开槽和开背工艺

`autoLayout` 满版直接读取本面排版单元，`gangUpRemainderBoards` 拼版先展开本面的来源残版。两者均按零件 ID 去重后批量查询，镜像面排除明确无需镜像的零件。小块裁切、反面开槽和开背共用这批零件。

只读取零件自身工艺节点的 `paramConfigs[].param`。同一零件按工艺分别合并多组 `LINES`，按原顺序去重，每种工艺在 `forme.machiningManifest.items` 中生成一个组件项，`compId` 取零件的 `_id`。

| 工艺节点 | compType | knife | machiningType |
| --- | --- | --- | --- |
| 反面开槽 | SLOT | SP10 | SLOT |
| 开背 | SLOT | SP12 | CUTTING |

不同零件或不同工艺即使线段相同也分别发送。无对应工艺时跳过，不使用整板工艺快照补充。两种工艺都可与同一零件的 `SP7` 小块裁切并存，也可用于不折叠的印版。零件“开背”与整板的 `SP12` 折叠线独立下发。

端点使用零件局部坐标，从 cm 转为 mm。拼版时不加分段的 `topMm`，由算法根据 `compId` 定位。若 `LINES` 缺少线段或端点坐标无效，制版会报错并指明零件 ID。

例如零件上的槽线从 (2.2, 1.2) cm 延伸到 (22, 1.2) cm，组件项如下。

```json
{
  "compId": "6ae05980a36fe728113c40fd",
  "compType": "SLOT",
  "machiningType": "SLOT",
  "knife": "SP10",
  "param": {
    "type": "LINES",
    "lines": [
      {"start": {"x": 22, "y": 12}, "end": {"x": 220, "y": 12}}
    ]
  }
}
```
