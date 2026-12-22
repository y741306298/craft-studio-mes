import sys
import xml.etree.ElementTree as ET
from decimal import Decimal
from uuid import uuid4
from pathlib import Path

from compbus.component.bus import ComponentBus, GangingStepDirection
from compbus.component.component import ComponentGroup
from compbus.geometry.size2d import Size2D
from compbus.geometry.vector import Vector2
from compbus.parser.svg.bus_svg_parser import BusSvgParser
from compbus.parser.svg.svg_bus_parser import SvgBusParser
from compbus.parser.svg.svg_component_parser import SvgComponentParseException, SvgComponentParser


def prepare_canvas(source):
    # 组件解析会归位并去掉留白，拼版尺寸应取原 SVG 画布，不取组件包围盒。
    with open(source, "rb") as stream:
        _, root = next(ET.iterparse(stream, events=("start",)))
    dimensions = [root.attrib[key].strip().lower() for key in ("width", "height")]
    width, height = (Decimal(value.removesuffix("mm")) for value in dimensions)
    if not all(value.is_finite() and value > 0 for value in (width, height)):
        raise ValueError("Expected positive SVG dimensions")
    # dev1 只接受数值宽高。仅对下载到本次请求临时目录的 SVG 去掉单位。
    if any(value.endswith("mm") for value in dimensions):
        tree = ET.parse(source)
        tree.getroot().set("width", str(width))
        tree.getroot().set("height", str(height))
        tree.write(source, encoding="utf-8")
    return Size2D(width, height)


def parse_component(parser, source):
    component_id = "comp-" + uuid4().hex
    try:
        comp = parser.parse_component_from_svg_file(component_id, source)
    except SvgComponentParseException:
        # dev1 的单组件分支只支持 Part；单个嵌套组按多组件时相同的包围盒规则归位。
        components = SvgBusParser().parse_from_svg_file(source).components
        if len(components) != 1 or not isinstance(components[0], ComponentGroup):
            raise
        comp = components[0]
        comp.id = component_id
        origin = comp.aabb().min
        comp.translate(Vector2(-origin.x, -origin.y))
    comp.custom_attribs["id"] = component_id
    return comp


def unique_component_ids(components, used):
    for component in components:
        if not component.id or component.id in used:
            component.id = "comp-" + uuid4().hex
            component.custom_attribs["id"] = component.id
        used.add(component.id)
        unique_component_ids(getattr(component, "components", ()), used)


def gang_svgs(output, direction_name, max_height, *sources):
    directions = GangingStepDirection.__members__
    direction = directions.get(direction_name)
    if direction is None:
        print(", ".join(directions))
        sys.exit(2)

    # 与 Java 选板的 BigDecimal 保持一致，避免恰好满版时因浮点累加误判超高。
    bus = ComponentBus("", Decimal(0), Decimal(0), [])
    parser = SvgComponentParser()
    blanks = []
    for index, source in enumerate(sources):
        added = prepare_canvas(source)
        # 本地空白矩形仅占用画布，不将轮廓交给组件解析器生成刀线。
        if max_height and Path(source).name.startswith("blank-"):
            blanks.append((index, bus.size().height, added))
            bus.expand_size(max(0, added.width - bus.size().width), added.height)
            continue
        comp = parse_component(parser, source)

        size = bus.size()
        if direction == GangingStepDirection.VERTICAL:
            offset = Vector2(0, float(size.height))
            extra_width, extra_height = max(0, added.width - size.width), added.height
        else:
            offset = Vector2(float(size.width), 0)
            extra_width, extra_height = added.width, max(0, added.height - size.height)
        comp.translate(offset)
        if max_height:
            # 留白仍计入画布，但标签应贴齐各来源分组的实际图形边界。
            bounds = comp.aabb()
            precision = Decimal("0.000001")
            top = Decimal(str(bounds.min.y)).quantize(precision)
            bottom = Decimal(str(bounds.max.y)).quantize(precision)
            comp.custom_attribs["data-ganging-top-mm"] = str(top)
            comp.custom_attribs["data-ganging-height-mm"] = str(bottom - top)
        bus.add_component(comp)
        bus.expand_size(extra_width, extra_height)

    if max_height and bus.size().height > Decimal(max_height):
        sys.exit(3)

    # 超时残版只有一个来源。画布底部补白，不新增分组、标签或刀线。
    if max_height and len(sources) == 1 and direction == GangingStepDirection.VERTICAL:
        padding = Decimal(max_height) - bus.size().height
        if padding > 0:
            bus.expand_size(0, padding)

    unique_component_ids(bus.components, set())
    BusSvgParser().parse_to_svg_file(bus, output)
    tree = ET.parse(output)
    root = tree.getroot()
    if blanks:
        namespace = root.tag.removesuffix("svg")
        for index, top, size in blanks:
            group = ET.Element(namespace + "g", {
                "id": "blank-" + uuid4().hex, "data-ganging-top-mm": str(top),
                "data-ganging-height-mm": str(size.height),
            })
            ET.SubElement(group, namespace + "rect", {
                "x": "0", "y": str(top), "width": str(size.width), "height": str(size.height),
                "fill": "none", "stroke": "none",
            })
            root.insert(index, group)
        if namespace:
            ET.register_namespace("", namespace[1:-1])
        tree.write(output, encoding="utf-8")
    if root.tag not in ("svg", "{http://www.w3.org/2000/svg}svg"):
        raise ValueError("Expected an SVG document")


if __name__ == "__main__":
    gang_svgs(*sys.argv[1:])
