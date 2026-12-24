import sys
import xml.etree.ElementTree as ET
from collections import Counter
from decimal import Decimal
from pathlib import Path

from compbus.component.bus import ComponentBus, GangingStepDirection
from compbus.geometry.size2d import Size2D
from compbus.geometry.vector import Vector2
from compbus.parser.svg.bus_svg_parser import BusSvgParser
from compbus.parser.svg.svg_bus_parser import SvgBusParser


def prepare_canvas(source):
    # 拼版尺寸取原 SVG 画布，不取组件包围盒。
    tree = ET.parse(source)
    root = tree.getroot()
    dimensions = [root.attrib[key].strip().lower() for key in ("width", "height")]
    width, height = (Decimal(value.removesuffix("mm")) for value in dimensions)
    if not all(value.is_finite() and value > 0 for value in (width, height)):
        raise ValueError("Expected positive SVG dimensions")
    # dev1 只接受数值宽高。仅对下载到本次请求临时目录的 SVG 去掉单位。
    if any(value.endswith("mm") for value in dimensions):
        root.set("width", str(width))
        root.set("height", str(height))
        tree.write(source, encoding="utf-8")
    return Size2D(width, height), group_ids(root)


def group_ids(root):
    return Counter(node.get("id") for node in root.iter()
                   if node.tag.rsplit("}", 1)[-1] == "g" and node.get("id"))


def gang_svgs(output, direction_name, max_height, *sources):
    directions = GangingStepDirection.__members__
    direction = directions.get(direction_name)
    if direction is None:
        print(", ".join(directions))
        sys.exit(2)

    # 与 Java 选板的 BigDecimal 保持一致，避免恰好满版时因浮点累加误判超高。
    bus = ComponentBus("", Decimal(0), Decimal(0), [])
    parser = SvgBusParser()
    source_ids = Counter()
    expanding = bool(max_height) and len(sources) == 1 and direction == GangingStepDirection.VERTICAL
    blanks = []
    output_index = 0
    for index, source in enumerate(sources):
        added, ids = prepare_canvas(source)
        source_ids.update(ids)
        # 本地空白矩形仅占用画布，不将轮廓交给组件解析器生成刀线。
        if max_height and Path(source).name.startswith("blank-"):
            blanks.append((output_index, index, bus.size().height, added))
            output_index += 1
            bus.expand_size(max(0, added.width - bus.size().width), added.height)
            continue
        # 整张来源作为 bus 读取，保留全部原始分组及嵌套 ID，不把它转换为一个新零件。
        components = parser.parse_from_svg_file(source).components
        if not components:
            raise ValueError("Empty SVG board")
        bounds = [comp.aabb() for comp in components]
        left = min(box.min.x for box in bounds)
        top = min(box.min.y for box in bounds)
        height = max(box.max.y for box in bounds) - top
        size = bus.size()
        if direction == GangingStepDirection.VERTICAL:
            x, y = 0, size.height
            extra_width, extra_height = max(0, added.width - size.width), added.height
        else:
            x, y = size.width, 0
            extra_width, extra_height = added.width, max(0, added.height - size.height)
        # 同一来源可有多个顶层组，不同来源的组件 ID 也可相同。
        metadata = {"data-ganging-section": str(index)}
        if max_height:
            metadata["data-ganging-top-mm"] = str(y)
            metadata["data-ganging-height-mm"] = str(Decimal(str(height)).quantize(Decimal("0.000001")))
        for comp in components:
            # 拼版时整段一起归位；扩版只增加底部留白，不移动原图。
            if not expanding:
                comp.translate(Vector2(float(x) - float(left), float(y) - float(top)))
            comp.custom_attribs.update(metadata)
            bus.add_component(comp)
        output_index += len(components)
        bus.expand_size(extra_width, extra_height)

    if max_height and bus.size().height > Decimal(max_height):
        sys.exit(3)

    # 超时残版只有一个来源。画布底部补白，不新增分组、标签或刀线。
    if expanding:
        padding = Decimal(max_height) - bus.size().height
        if padding > 0:
            bus.expand_size(0, padding)

    BusSvgParser().parse_to_svg_file(bus, output)
    tree = ET.parse(output)
    root = tree.getroot()
    if source_ids - group_ids(root):
        raise ValueError("Compbus dropped or renamed source SVG group IDs")
    if blanks:
        namespace = root.tag.removesuffix("svg")
        for position, index, top, size in blanks:
            group = ET.Element(namespace + "g", {
                "id": f"blank-{index}", "data-ganging-section": str(index), "data-ganging-top-mm": str(top),
                "data-ganging-height-mm": str(size.height),
            })
            ET.SubElement(group, namespace + "rect", {
                "x": "0", "y": str(top), "width": str(size.width), "height": str(size.height),
                "fill": "none", "stroke": "none",
            })
            root.insert(position, group)
        if namespace:
            ET.register_namespace("", namespace[1:-1])
        tree.write(output, encoding="utf-8")
    if root.tag not in ("svg", "{http://www.w3.org/2000/svg}svg"):
        raise ValueError("Expected an SVG document")


if __name__ == "__main__":
    gang_svgs(*sys.argv[1:])
