package com.mes.application.command.typesetting.layout;

import org.apache.batik.parser.AWTPathProducer;
import org.apache.batik.parser.AWTTransformProducer;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 排版算法在原始 nestedSvg 中放置的一份子图，纵坐标从原图顶部起算，单位 mm。 */
public record NestedSvgPlacement(double top, double bottom) {
    private static final Set<String> PLACEMENT_TAGS = Set.of("g", "svg", "image");

    double centerY() {
        return (top + bottom) / 2;
    }

    /** 复用读取印版尺寸时已定位到 svg 根节点的流，只保留子图边界。 */
    public static List<NestedSvgPlacement> read(XMLStreamReader xml, double heightMm) throws XMLStreamException {
        if (!xml.isStartElement() || !"svg".equals(xml.getLocalName())) {
            throw new XMLStreamException("nestedSvg 缺少 svg 根节点");
        }
        AffineTransform toMm = new AffineTransform();
        String viewBox = xml.getAttributeValue(null, "viewBox");
        if (viewBox != null) {
            String[] parts = viewBox.trim().split("[,\\s]+");
            if (parts.length == 4 && Double.parseDouble(parts[3]) > 0) {
                toMm.scale(1, heightMm / Double.parseDouble(parts[3]));
                toMm.translate(0, -Double.parseDouble(parts[1]));
            }
        }
        List<NestedSvgPlacement> placements = new ArrayList<>();
        readChildren(xml, toMm, placements, true);
        return placements;
    }

    private static Rectangle2D readChildren(XMLStreamReader xml, AffineTransform parent,
                                             List<NestedSvgPlacement> placements, boolean findIds) throws XMLStreamException {
        Rectangle2D bounds = null;
        while (xml.hasNext()) {
            int event = xml.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                break;
            }
            if (event != XMLStreamConstants.START_ELEMENT) {
                continue;
            }
            String tag = xml.getLocalName();
            String id = xml.getAttributeValue(null, "id");
            if ("forme-base".equals(id) || !(PLACEMENT_TAGS.contains(tag) || "rect".equals(tag) || "path".equals(tag))) {
                skipElement(xml);
                continue;
            }
            boolean placed = findIds && PLACEMENT_TAGS.contains(tag) && id != null && !id.isBlank();
            int before = placements.size();
            // 带 ID 的普通图层可能包含多个独立子图，印版内部的零件 ID 则不应重复计算。
            boolean wrapper = "g".equals(tag) && xml.getAttributeValue(null, "data-forme") == null
                    && xml.getAttributeValue(null, "data-source-name") == null;
            Rectangle2D box = readBounds(xml, parent, placements, findIds && (!placed || wrapper));
            if (box != null) {
                if (placed && placements.size() == before && box.getHeight() > 0) {
                    placements.add(new NestedSvgPlacement(box.getMinY(), box.getMaxY()));
                }
                bounds = bounds == null ? box : bounds.createUnion(box);
            }
        }
        return bounds;
    }

    private static Rectangle2D readBounds(XMLStreamReader xml, AffineTransform parent,
                                         List<NestedSvgPlacement> placements, boolean findIds) throws XMLStreamException {
        double height = length(xml, "data-cell-height", length(xml, "height", 0));
        double top = length(xml, "data-cell-y", Double.NaN);
        if (Double.isFinite(top) && height > 0) {
            // data-cell-y 已是排版后的坐标，不能再叠加本节点的 transform。
            skipElement(xml);
            return parent.createTransformedShape(new Rectangle2D.Double(0, top, 0, height)).getBounds2D();
        }
        AffineTransform local = new AffineTransform(parent);
        String transform = xml.getAttributeValue(null, "transform");
        if (transform != null && !transform.isBlank()) {
            local.concatenate(AWTTransformProducer.createAffineTransform(transform));
        }
        if (height > 0) {
            Rectangle2D rect = new Rectangle2D.Double(length(xml, "x", 0), length(xml, "y", 0),
                    length(xml, "width", 0), height);
            skipElement(xml);
            return local.createTransformedShape(rect).getBounds2D();
        }
        String d = xml.getAttributeValue(null, "d");
        if ("path".equals(xml.getLocalName()) && d != null) {
            skipElement(xml);
            try {
                var path = AWTPathProducer.createShape(new StringReader(d), Path2D.WIND_NON_ZERO);
                return local.createTransformedShape(path).getBounds2D();
            } catch (IOException e) {
                throw new XMLStreamException("读取子图路径失败", e);
            }
        }
        return readChildren(xml, local, placements, findIds);
    }

    private static void skipElement(XMLStreamReader xml) throws XMLStreamException {
        int depth = 1;
        while (depth > 0 && xml.hasNext()) {
            int event = xml.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            }
        }
    }

    private static double length(XMLStreamReader xml, String name, double fallback) {
        String value = xml.getAttributeValue(null, name);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            double number = Double.parseDouble(value.trim().replaceFirst("(?i)(mm|px)$", ""));
            return Double.isFinite(number) ? number : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
