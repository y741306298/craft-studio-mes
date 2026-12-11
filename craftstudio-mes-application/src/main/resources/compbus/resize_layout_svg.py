import re
import sys
from pathlib import Path
from xml.dom.minidom import parse

from compbus.component.bus import ComponentBus
from compbus.geometry.size2d import Size2D


def set_length(svg, attribute, length):
    original = svg.getAttribute(attribute).strip()
    unit = re.search(r"(mm|px)$", original, re.IGNORECASE)
    svg.setAttribute(attribute, f"{length:.15g}" + (unit.group(1) if unit else ""))


def expand_view_box(svg, width, height, size):
    view_box = svg.getAttribute("viewBox").strip()
    if not view_box:
        return
    x, y, box_width, box_height = re.split(r"[\s,]+", view_box)
    box_width, box_height = float(box_width), float(box_height)
    scale_x, scale_y = width / box_width, height / box_height
    aspect = svg.getAttribute("preserveAspectRatio").split()
    if "none" not in aspect:
        scale_x = scale_y = max(scale_x, scale_y) if "slice" in aspect else min(scale_x, scale_y)
    box_width += (size.width - width) / scale_x
    box_height += (size.height - height) / scale_y
    svg.setAttribute("viewBox", f"{x} {y} {box_width:.15g} {box_height:.15g}")


def resize(source, destination, width, height, expanded_width, expanded_height):
    bus = ComponentBus("", width, height, [])
    bus.set_size(Size2D(expanded_width, expanded_height))
    size = bus.size()

    # 通过 compbus 调整画布尺寸，保留原 SVG 里的图形、图片引用和组件 ID。
    with parse(source) as document:
        svg = document.documentElement
        expand_view_box(svg, width, height, size)
        set_length(svg, "width", size.width)
        set_length(svg, "height", size.height)
        Path(destination).write_bytes(document.toxml(encoding="utf-8"))


if __name__ == "__main__":
    source, destination, *sizes = sys.argv[1:]
    resize(source, destination, *map(float, sizes))
