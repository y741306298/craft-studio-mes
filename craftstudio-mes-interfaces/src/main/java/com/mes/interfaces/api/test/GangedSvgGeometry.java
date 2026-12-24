package com.mes.interfaces.api.test;

import com.mes.application.command.graphics.SvgResourceReader;
import com.mes.application.dto.req.typesetting.GangedFormeInput.Section;
import org.apache.commons.lang3.StringUtils;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Read the top-level groups emitted in the same order as the source SVGs. */
record GangedSvgGeometry(BigDecimal widthMm, BigDecimal heightMm, List<Section> sections) {
    private static final BigDecimal TOLERANCE_MM = new BigDecimal("0.000001");

    static GangedSvgGeometry read(byte[] svg, List<String> sourceIds) throws IOException {
        return SvgResourceReader.scanXml(new ByteArrayInputStream(svg), xml -> read(xml, sourceIds));
    }

    private static GangedSvgGeometry read(XMLStreamReader xml, List<String> sourceIds) throws XMLStreamException {
        if (xml.nextTag() != XMLStreamConstants.START_ELEMENT || !"svg".equals(xml.getLocalName())) {
            throw new IllegalArgumentException("拼版输出缺少 SVG 根节点");
        }
        BigDecimal width = number(xml, "width");
        BigDecimal height = number(xml, "height");
        if (width.signum() <= 0 || height.signum() <= 0) {
            throw new IllegalArgumentException("拼版 SVG 必须有有效的宽高");
        }
        List<Section> sections = new ArrayList<>();
        int depth = 1;
        while (depth > 0 && xml.hasNext()) {
            int event = xml.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            } else if (event == XMLStreamConstants.START_ELEMENT && ++depth == 2) {
                String groupId = xml.getAttributeValue(null, "id");
                String index = xml.getAttributeValue(null, "data-ganging-section");
                // 兼容旧的一板一组。新版按连续来源序号合并顶层组，组 ID 只用于记录原图信息。
                int sourceIndex = index == null ? sections.size() : Integer.parseInt(index);
                if (!"g".equals(xml.getLocalName()) || StringUtils.isBlank(groupId)
                        || sourceIndex < 0 || sourceIndex >= sourceIds.size()
                        || sourceIndex < sections.size() - 1 || sourceIndex > sections.size()) {
                    throw new IllegalArgumentException("拼版 SVG 的顶层分组与来源残版无法一一对应");
                }
                BigDecimal top = number(xml, "data-ganging-top-mm");
                BigDecimal groupHeight = number(xml, "data-ganging-height-mm");
                if (top.signum() < 0 || groupHeight.signum() <= 0
                        || top.add(groupHeight).compareTo(height.add(TOLERANCE_MM)) > 0) {
                    throw new IllegalArgumentException("拼版 SVG 分组的实际边界无效：" + groupId);
                }
                if (sourceIndex == sections.size()) {
                    sections.add(new Section(sourceIds.get(sourceIndex), groupId, top, groupHeight));
                } else if (top.compareTo(sections.getLast().getTopMm()) != 0
                        || groupHeight.compareTo(sections.getLast().getHeightMm()) != 0) {
                    throw new IllegalArgumentException("同一来源的拼版分段边界不一致：" + groupId);
                }
            }
        }
        if (sections.size() != sourceIds.size()) {
            throw new IllegalArgumentException("拼版 SVG 的顶层分组数量与来源残版不一致");
        }
        return new GangedSvgGeometry(width, height, List.copyOf(sections));
    }

    void requireAligned(GangedSvgGeometry mirror) {
        if (widthMm.compareTo(mirror.widthMm) != 0 || heightMm.compareTo(mirror.heightMm) != 0
                || sections.size() != mirror.sections.size()) {
            throw new IllegalArgumentException("正反拼版画布或分段数量不一致");
        }
        for (int i = 0; i < sections.size(); i++) {
            Section front = sections.get(i);
            Section back = mirror.sections.get(i);
            // 分组高度是实际图形边界，可因留白而不同，分段起点必须一致。
            if (!front.getSourceResultId().equals(back.getSourceResultId())
                    || front.getTopMm().subtract(back.getTopMm()).abs().compareTo(TOLERANCE_MM) > 0) {
                throw new IllegalArgumentException("正反拼版位置不一致：" + front.getSourceResultId());
            }
        }
    }

    private static BigDecimal number(XMLStreamReader xml, String attribute) {
        String value = xml.getAttributeValue(null, attribute);
        if (value == null) {
            throw new IllegalArgumentException("拼版 SVG 缺少尺寸属性：" + attribute);
        }
        return new BigDecimal(value);
    }
}
