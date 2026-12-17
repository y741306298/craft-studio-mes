package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.application.command.graphics.SvgResourceReader;
import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.awt.geom.Rectangle2D;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

@Service
public class LiuduLayoutBuildService extends CaifuLayoutBuildService {
    private static final int EXPAND_TOP_MM = 20;
    private static final int EXPAND_RIGHT_MM = 11;

    // 左侧从外到内依次为 C、3 mm 间隙、A、B，B 紧贴原版左边。
    private static final int BLOCK_SIZE_MM = 10;
    private static final int ELEMENT_A_WIDTH_MM = 3;
    private static final int ELEMENT_A_X_MM = BLOCK_SIZE_MM + 3;
    private static final int LEFT_B_X_MM = ELEMENT_A_X_MM + ELEMENT_A_WIDTH_MM;
    private static final int EXPAND_LEFT_MM = LEFT_B_X_MM + BLOCK_SIZE_MM;

    private static final int ELEMENT_B_FIRST_OFFSET_Y_MM = 70;
    private static final int ELEMENT_B_SECOND_OFFSET_Y_MM = 90;
    private static final int ELEMENT_C_OFFSET_UP_MM = 520;
    private static final int ELEMENT_C_BOTTOM_OFFSET_UP_MM = 510;
    private static final int ELEMENT_D_WIDTH_MM = 1;
    private static final int TOP_REFERENCE_Y_MM = 10;

    public LiuduLayoutBuildService(OssTagUploadService ossTagUploadService) {
        super(ossTagUploadService);
    }

    /** XY切割-六渡大板模式构建器。 */
    @Override
    public TypesettingLayoutMode supportMode() {
        return TypesettingLayoutMode.XY_CUTTING_AUX_LINE_LIUDU_LARGE_BOARD;
    }

    @Override
    public FormeLayoutBuildResult build(FormeBuildContext context) {
        BigDecimal expandedHeight = context.getNestedHeight().add(BigDecimal.valueOf(EXPAND_TOP_MM));
        int pngHeight = expandedHeight.setScale(0, RoundingMode.CEILING).intValueExact();
        double bottomY = expandedHeight.doubleValue();
        // 印版接口使用左上角原点和整数坐标，右侧标记向下取整以留在版面内。
        int svgRightX = EXPAND_LEFT_MM + context.getNestedWidth().setScale(0, RoundingMode.FLOOR).intValueExact();
        int rightDX = svgRightX + EXPAND_RIGHT_MM - ELEMENT_D_WIDTH_MM;

        FormeLayoutBuildResult result = new FormeLayoutBuildResult();
        FormeGenerationRequest.Margin margin = new FormeGenerationRequest.Margin();
        margin.setLeft(EXPAND_LEFT_MM);
        margin.setTop(EXPAND_TOP_MM);
        margin.setRight(EXPAND_RIGHT_MM);
        margin.setBottom(0);
        result.setMargin(margin);

        TypesettingInfo typesettingInfo = context.getTypesettingInfo();
        Set<Double> referenceYs = collectReferenceYs(typesettingInfo);
        String businessId = context.getBusinessId();
        String subDir = buildTagUploadSubDir(context);
        String elementA = ossTagUploadService.uploadTagPng(businessId, createBlackPng(ELEMENT_A_WIDTH_MM, pngHeight), subDir);
        String blackBlock = ossTagUploadService.uploadTagPng(businessId, createBlackPng(BLOCK_SIZE_MM, BLOCK_SIZE_MM), subDir);
        String elementD = ossTagUploadService.uploadTagPng(businessId, createBlackPng(ELEMENT_D_WIDTH_MM, pngHeight), subDir);

        Set<Integer> elementBYs = new LinkedHashSet<>();
        Set<Integer> elementCYs = new LinkedHashSet<>();
        for (double y : referenceYs) {
            addBlockY(elementCYs, y - ELEMENT_C_OFFSET_UP_MM, bottomY);
            addBlockY(elementBYs, y + ELEMENT_B_FIRST_OFFSET_Y_MM, bottomY);
            addBlockY(elementBYs, y + ELEMENT_B_SECOND_OFFSET_Y_MM, bottomY);
        }
        // 印版底边没有行间的 10 mm 半间距，最下面的 C 比行间 C 少上移 10 mm。
        addBlockY(elementCYs, bottomY - ELEMENT_C_BOTTOM_OFFSET_UP_MM, bottomY);

        List<FormeGenerationRequest.Mark> marks = new ArrayList<>();
        for (int y : elementCYs) {
            marks.add(createMark(blackBlock, BLOCK_SIZE_MM, BLOCK_SIZE_MM, 0, y));
        }
        marks.add(createFullHeightMark(elementA, ELEMENT_A_WIDTH_MM, expandedHeight, ELEMENT_A_X_MM));
        for (int y : elementBYs) {
            marks.add(createMark(blackBlock, BLOCK_SIZE_MM, BLOCK_SIZE_MM, LEFT_B_X_MM, y));
            marks.add(createMark(blackBlock, BLOCK_SIZE_MM, BLOCK_SIZE_MM, svgRightX, y));
        }
        marks.add(createFullHeightMark(elementD, ELEMENT_D_WIDTH_MM, expandedHeight, rightDX));

        if (typesettingInfo != null) {
            LinkedHashMap<String, String> markFiles = new LinkedHashMap<>();
            if (typesettingInfo.getMarks() != null) {
                markFiles.putAll(typesettingInfo.getMarks());
            }
            markFiles.put("elementA", elementA);
            markFiles.put("elementB", blackBlock);
            markFiles.put("elementC", blackBlock);
            markFiles.put("elementD", elementD);
            typesettingInfo.setMarks(markFiles);
        }

        result.setMarks(marks);
        result.setAnchorPoints(Collections.emptyList());
        result.setOutputs(buildDefaultOutputs(supportMode(), context));
        result.setUploadPath("forme/" + businessId + "/");
        return result;
    }

    private Set<Double> collectReferenceYs(TypesettingInfo info) {
        TypesettingElement element = info == null ? null : info.getElement();
        if (element == null || StringUtils.isBlank(element.getNestedSvg())) {
            return Set.of((double) TOP_REFERENCE_Y_MM);
        }
        return SvgResourceReader.scanXml(URI.create(element.getNestedSvg()), this::readReferenceYs);
    }

    private record CellSpan(double top, double bottom) {}

    /** 六渡没有 A30H 的独立分隔条，按相邻排版行之间的空白取中线。 */
    Set<Double> readReferenceYs(XMLStreamReader xml) throws XMLStreamException {
        List<CellSpan> cells = new ArrayList<>();
        int depth = 0;
        while (xml.hasNext()) {
            int event = xml.next();
            if (event == XMLStreamConstants.END_ELEMENT) {
                depth--;
            } else if (event == XMLStreamConstants.START_ELEMENT) {
                depth++;
                if (depth != 2 || !StringUtils.equalsAnyIgnoreCase(xml.getLocalName(), "g", "svg")) {
                    continue;
                }
                String id = xml.getAttributeValue(null, "id");
                if (StringUtils.isBlank(id) || "forme-base".equals(id)) {
                    continue;
                }
                CellSpan cell = cellSpan(xml);
                if (cell == null) {
                    // 读取轮廓后，解析器已停在当前节点的结束标签。
                    BoundingBox bounds = readElementBounds(xml);
                    depth--;
                    if (bounds.isEmpty()) {
                        continue;
                    }
                    cell = new CellSpan(bounds.getMinY().doubleValue(), bounds.getMaxY().doubleValue());
                }
                if (cell.bottom() > cell.top()) {
                    cells.add(cell);
                }
            }
        }

        // SVG 节点顺序不一定是排版顺序。同一行可能有多个 cell，合并重叠区间后再找空白。
        cells.sort(Comparator.comparingDouble(CellSpan::top));
        Set<Double> ys = new TreeSet<>();
        ys.add((double) TOP_REFERENCE_Y_MM);
        double rowBottom = Double.NEGATIVE_INFINITY;
        for (CellSpan cell : cells) {
            if (Double.isFinite(rowBottom) && cell.top() > rowBottom) {
                ys.add(EXPAND_TOP_MM + (rowBottom + cell.top()) / 2);
            }
            rowBottom = Math.max(rowBottom, cell.bottom());
        }
        return ys;
    }

    private CellSpan cellSpan(XMLStreamReader xml) {
        double top = svgNumber(xml, "data-cell-y", Double.NaN);
        double height = svgNumber(xml, "data-cell-height", Double.NaN);
        if ("svg".equalsIgnoreCase(xml.getLocalName()) && !Double.isFinite(top) && !Double.isFinite(height)) {
            // 子 SVG 的可视区域先变换到原版坐标系，内部图形不参与计算。
            double h = svgNumber(xml, "height", Double.NaN);
            if (h > 0) {
                Rectangle2D viewport = new Rectangle2D.Double(svgNumber(xml, "x", 0), svgNumber(xml, "y", 0),
                        svgNumber(xml, "width", 0), h);
                Rectangle2D bounds = svgTransform(xml).createTransformedShape(viewport).getBounds2D();
                return new CellSpan(bounds.getMinY(), bounds.getMaxY());
            }
            return null;
        }
        // data-cell-y 已经是原版坐标，不再叠加 transform。
        if (!Double.isFinite(top) && StringUtils.isNotBlank(xml.getAttributeValue(null, "transform"))) {
            top = svgTransform(xml).getTranslateY();
        }
        if (!Double.isFinite(top)) {
            top = svgNumber(xml, "y", Double.NaN);
        }
        if (!Double.isFinite(height)) {
            height = svgNumber(xml, "height", Double.NaN);
        }
        return height > 0 && Double.isFinite(top) ? new CellSpan(top, top + height) : null;
    }

    private void addBlockY(Set<Integer> positions, double y, double bottomY) {
        long roundedY = Math.round(y);
        if (y >= 0 && y + BLOCK_SIZE_MM <= bottomY && roundedY + BLOCK_SIZE_MM <= bottomY) {
            positions.add((int) roundedY);
        }
    }

    private FormeGenerationRequest.Mark createFullHeightMark(String img, int width, BigDecimal height, int x) {
        FormeGenerationRequest.Mark mark = new FormeGenerationRequest.Mark();
        mark.setImg(img);
        mark.setSize(createSize(BigDecimal.valueOf(width), height));
        mark.setPosition(createPosition(x, 0));
        return mark;
    }
}
