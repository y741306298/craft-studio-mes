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

## 自动排版装箱和残版拼版的开背线

`autoLayout` 回调先按 SVG 高度区分满版和残版。1600、1800、2400 mm 都是满版。
每个来源板把折叠方案保存到 `typesettingResult.backFold`，取值为 `NONE`、`TWO`、`THREE` 或 `FOUR`。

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

只有残版的批次仍在拼版时领号，未生成满版装箱信息。仅一张残版时，高度超过 1600 mm 才二折，其余不开背。多张纯残版沿用上述残版起始折法。上线前缺少折法的满版按原批次旧规则恢复。

### 开背线

制版读取原板的 `element.height` 作为 h，厚度 d 固定为 5 mm。开背线不按装箱长度取整。
二折取 h/2。三折令 a = (h−d)/3，除以 3 时保留六位小数，取 a、a+d、h−a。
四折令 a = (h−2d)/4，取 a、2a、2a+2d、3a+2d。

开背线使用原排版 SVG 的坐标，从 x=0 到原板宽，不计左侧 20 mm 标签条。
`gangUpRemainderBoards` 纵向拼版后按 `sourceResultId` 找回来源残版，将各自的开背位置加上对应的 `topMm`。
例如一张 1200 × 1000 mm 的二折残版位于 y=800.003 mm，开背线位于 y=1300.003 mm。
以下折叠开背加工项追加到 `forme.machiningManifest.globalMachining.items`，所有来源均不折时省略此项。

```json
{
  "machiningType": "SLOT",
  "knife": "SP12",
  "params": [{
    "type": "LINES",
    "lines": [{
      "start": {"x": 0, "y": 1300.003},
      "end": {"x": 1200, "y": 1300.003}
    }]
  }]
}
```

### 反面开槽工艺

`autoLayout` 满版与 `gangUpRemainderBoards` 拼版生成印版时，按本面实际来源零件查找名称为“反面开槽”的工艺节点，未找到有效参数时再查来源板的工艺快照。读取 `paramConfigs[].param` 中的 `LINES`，把同一来源板内相同的参数合并，作为独立的 `SP21` 加工项追加到 `forme.machiningManifest.globalMachining.items`。原有配置和 `SP12` 折叠开背项均保留。即使不折叠也可以开槽。

端点坐标按来源板坐标处理，单位从 cm 转为 mm。纵向拼版时，起点和终点的 y 均加上该段 `topMm`，x 保持换算后的值。这里不再做单个零件的平移或旋转。若 `LINES` 缺少线段或端点坐标无效，制版会报错，避免发出错误的刀线。

例如原板两条槽线位于 x = 25 cm 和 12.5 cm，均从 y = 0 延伸到 49.99 cm。未加拼版偏移时，新增项为

```json
{
  "machiningType": "SLOT",
  "knife": "SP21",
  "params": [{
    "type": "LINES",
    "lines": [
      {"start": {"x": 250, "y": 0}, "end": {"x": 250, "y": 499.9}},
      {"start": {"x": 125, "y": 0}, "end": {"x": 125, "y": 499.9}}
    ]
  }]
}
```
