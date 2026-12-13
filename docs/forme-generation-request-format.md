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

## 自动排版和残版拼版的开背线

`autoLayout` 回调先按 SVG 高度区分满版和残版。1600、1800、2400 mm 都是满版。
每个来源板把折叠方案保存到 `typesettingResult.backFold`，取值为 `NONE`、`TWO`、`THREE` 或 `FOUR`。
单张或多张全是满版时均二折。仅有一张排版结果且为残版时，高度超过 1600 mm 才二折，其余不开背。

多张排版结果含残版时，按下表处理。若同批有多张残版，满版参考最高的残版，各残版分别按自身高度处理。

| 残版高度 r（mm） | 满版 | 残版 |
| --- | --- | --- |
| r ≤ 600 | 四折 | 不折 |
| 600 < r ≤ 800 | 三折 | 不折 |
| 800 < r ≤ 1200 | 四折 | 二折 |
| 1200 < r ≤ 1600 | 三折 | 二折 |
| 1600 < r ≤ 1800 | 四折 | 三折 |

多张排版中出现超过 1800 mm 的残版时，回调会报错，避免提交未定义的折叠方案。

制版读取原板的 `element.height` 作为 h，三折和四折还需要 `materialConfig.materialSnapshot.depth × 10` 作为厚度 d，单位均为 mm。
二折取 h/2。三折取 (h−d)/3、(h−3)/3+d、h−(h−d)/3，除以 3 时保留六位小数。
四折令 a = (h−2d)/4，取 a、2a、2a+2d、3a+2d。

开背线使用原排版 SVG 的坐标，从 x=0 到原板宽，不计左侧 20 mm 标签条。
`gangUpRemainderBoards` 纵向拼版后按 `sourceResultId` 找回来源残版，将各自的开背位置加上对应的 `topMm`。
例如一张 1200 × 1000 mm 的二折残版位于 y=800.003 mm，开背线位于 y=1300.003 mm。
以下加工项追加到 `forme.machiningManifest.globalMachining.items`，所有来源均不折时不追加。

```json
{
  "machiningType": "SLOT",
  "knife": "SP11",
  "params": [{
    "type": "LINES",
    "lines": [{
      "start": {"x": 0, "y": 1300.003},
      "end": {"x": 1200, "y": 1300.003}
    }]
  }]
}
```
