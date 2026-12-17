package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import org.apache.batik.parser.AWTPathProducer;
import org.apache.batik.parser.AWTTransformProducer;
import org.apache.batik.parser.PathParser;
import org.apache.commons.lang3.StringUtils;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 模式构建抽象基类。
 *
 * <p>封装各模式共享的低层拼装能力，避免重复代码：
 * createSize / createPosition / default outputs。
 */
public abstract class AbstractLayoutModeBuildService implements TypesettingLayoutModeBuildService {
    private static final String LARGE_ANCHOR_MANUFACTURER_META_ID = "69f95b080ff1ad90a9611468";
    private static final int LARGE_ANCHOR_SIZE_MM = 6;

    /** 2D 边界框。 */
    protected static class BoundingBox {
        private double minX = Double.POSITIVE_INFINITY;
        private double minY = Double.POSITIVE_INFINITY;
        private double maxX = Double.NEGATIVE_INFINITY;
        private double maxY = Double.NEGATIVE_INFINITY;

        private void include(double x, double y) {
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
        }

        private void include(double x, double y, AffineTransform transform) {
            Point2D transformed = transform.transform(new Point2D.Double(x, y), null);
            include(transformed.getX(), transformed.getY());
        }

        private void includeRect(double x, double y, double width, double height, AffineTransform transform) {
            include(x, y, transform);
            include(x + width, y, transform);
            include(x, y + height, transform);
            include(x + width, y + height, transform);
        }

        private boolean isEmpty() {
            return Double.isInfinite(minX) || Double.isInfinite(minY) || Double.isInfinite(maxX) || Double.isInfinite(maxY);
        }

        protected double centerY() {
            return maxY > minY ? (minY + maxY) / 2 : Double.NaN;
        }

        protected BigDecimal getMinX() {
            return BigDecimal.valueOf(minX);
        }

        protected BigDecimal getMinY() {
            return BigDecimal.valueOf(minY);
        }

        protected BigDecimal getMaxX() {
            return BigDecimal.valueOf(maxX);
        }

        protected BigDecimal getMaxY() {
            return BigDecimal.valueOf(maxY);
        }
    }

    /** 构建尺寸对象。 */
    protected FormeGenerationRequest.Size createSize(BigDecimal width, BigDecimal height) {
        FormeGenerationRequest.Size size = new FormeGenerationRequest.Size();
        size.setWidth(width);
        size.setHeight(height);
        return size;
    }

    /** 特定工厂统一使用 6mm × 6mm 定位点，其余工厂沿用排版模式的默认尺寸。 */
    protected int resolveAnchorSizeMm(FormeBuildContext context, int defaultSizeMm) {
        if (context != null
                && context.getTypesettingInfo() != null
                && LARGE_ANCHOR_MANUFACTURER_META_ID.equals(context.getTypesettingInfo().getManufacturerMetaId())) {
            return LARGE_ANCHOR_SIZE_MM;
        }
        return defaultSizeMm;
    }

    /** 构建坐标对象（坐标系原点：扩展矩形左上角）。 */
    protected FormeGenerationRequest.Position createPosition(int x, int y) {
        FormeGenerationRequest.Position position = new FormeGenerationRequest.Position();
        position.setX(x);
        position.setY(y);
        return position;
    }

    /**
     * 构建通用 outputs。
     *
     * <p>依据 mode 的 requireJson/requirePlt/requireSvg 决定输出项。
     */
    protected FormeGenerationRequest.Outputs buildDefaultOutputs(TypesettingLayoutMode mode, FormeBuildContext context) {
        return buildDefaultOutputs(mode, context, null, null);
    }

    /**
     * 构建通用 outputs（可显式指定 plt 名称，避免重复调用 Supplier 造成名称漂移）。
     */
    protected FormeGenerationRequest.Outputs buildDefaultOutputs(TypesettingLayoutMode mode,
                                                                 FormeBuildContext context,
                                                                 String pltNormalName,
                                                                 String pltReverseName) {
        String businessId = context.getBusinessId();
        String outputObjectBaseName = context.getTypesettingInfo() != null
                && StringUtils.isNotBlank(context.getTypesettingInfo().getId())
                ? context.getTypesettingInfo().getId()
                : businessId;
        FormeGenerationRequest.Outputs outputs = new FormeGenerationRequest.Outputs();
        if (mode.isRequireJsonFile()) {
            FormeGenerationRequest.OutputConfig json = new FormeGenerationRequest.OutputConfig();
            json.setObjectName(outputObjectBaseName + ".json");
            FormeGenerationRequest.EnvConfig env = new FormeGenerationRequest.EnvConfig();
            env.setBasePath("..\\images\\");
            FormeGenerationRequest.DtpConfig dtp = new FormeGenerationRequest.DtpConfig();
            dtp.setNewpage("false");
            dtp.setShowmode("4");
            dtp.setAutoSaveFile("");
            dtp.setTpfSavePath("..\\images\\" + outputObjectBaseName + ".tpf");
            env.setDtp(dtp);
            json.setEnv(env);
            outputs.setJson(json);
        }
        if (mode.isRequirePltFile()) {
            FormeGenerationRequest.OutputConfig plt = new FormeGenerationRequest.OutputConfig();
            plt.setDirection("h");
            FormeGenerationRequest.PltObjectName pltObjectName = new FormeGenerationRequest.PltObjectName();
            String normal = pltNormalName;
            String reverse = pltReverseName;
            if (StringUtils.isBlank(normal) && context.getPlateNameSupplier() != null) {
                normal = context.getPlateNameSupplier().get();
            }
            if (StringUtils.isBlank(reverse) && context.getPlateNameBBSupplier() != null) {
                reverse = context.getPlateNameBBSupplier().get();
            }
            if (StringUtils.isBlank(normal) && context.getPlateNameSupplier() != null) {
                normal = context.getPlateNameSupplier().get();
            }
            if (StringUtils.isBlank(reverse) && context.getPlateNameSupplier() != null) {
                reverse = context.getPlateNameSupplier().get();
            }
            pltObjectName.setNormal(StringUtils.isNotBlank(normal) ? normal : businessId + "-1.plt");
            pltObjectName.setReverse(StringUtils.isNotBlank(reverse) ? reverse : businessId + "-2.plt");
            plt.setObjectName(pltObjectName);
            outputs.setPlt(plt);
        }
        if (mode.isRequireSvgFile()) {
            FormeGenerationRequest.OutputConfig svg = new FormeGenerationRequest.OutputConfig();
            svg.setObjectName(outputObjectBaseName + ".svg");
            outputs.setFormeSvg(svg);
        }
        return outputs;
    }

    /** 从首个 data-forme=true 节点解析边界。 */
    protected BoundingBox parseFormeBoundingBox(XMLStreamReader xml) throws XMLStreamException {
        while (xml.hasNext()) {
            if (xml.next() == XMLStreamConstants.START_ELEMENT
                    && "true".equalsIgnoreCase(xml.getAttributeValue(null, "data-forme"))) {
                BoundingBox box = readElementBounds(xml);
                if (box.isEmpty()) {
                    throw new IllegalArgumentException("无法从印版节点解析有效几何边界");
                }
                return box;
            }
        }
        throw new IllegalArgumentException("SVG 中未找到 data-forme=true 的印版节点");
    }

    /** 从当前起始标签读取整个节点的几何边界，结束时停留在对应的结束标签。 */
    protected BoundingBox readElementBounds(XMLStreamReader xml) throws XMLStreamException {
        BoundingBox box = new BoundingBox();
        Deque<AffineTransform> transforms = new ArrayDeque<>();
        do {
            if (xml.isStartElement()) {
                AffineTransform current = transforms.isEmpty() ? new AffineTransform() : new AffineTransform(transforms.peek());
                current.concatenate(svgTransform(xml));
                transforms.push(current);
                includeGeometry(xml, current, box);
            } else if (xml.isEndElement()) {
                transforms.pop();
                if (transforms.isEmpty()) {
                    return box;
                }
            }
            xml.next();
        } while (xml.hasNext());
        throw new XMLStreamException("SVG 节点未闭合");
    }

    private void includeGeometry(XMLStreamReader xml, AffineTransform transform, BoundingBox box) {
        String tag = xml.getLocalName();
        if (StringUtils.equalsAnyIgnoreCase(tag, "rect", "image", "svg")) {
            double x = svgNumber(xml, "x", 0);
            double y = svgNumber(xml, "y", 0);
            double width = svgNumber(xml, "width", 0);
            double height = svgNumber(xml, "height", 0);
            if (height > 0) {
                box.includeRect(x, y, width, height, transform);
            }
            if ("svg".equalsIgnoreCase(tag)) {
                transform.translate(x, y);
            }
        } else if ("path".equalsIgnoreCase(tag)) {
            String d = xml.getAttributeValue(null, "d");
            if (StringUtils.isBlank(d)) {
                return;
            }
            // 兼容相对路径及 H/V 等单参数指令。
            AWTPathProducer producer = new AWTPathProducer();
            PathParser parser = new PathParser();
            parser.setPathHandler(producer);
            parser.parse(d);
            Rectangle2D bounds = transform.createTransformedShape(producer.getShape()).getBounds2D();
            box.include(bounds.getMinX(), bounds.getMinY());
            box.include(bounds.getMaxX(), bounds.getMaxY());
        }
    }

    protected AffineTransform svgTransform(XMLStreamReader xml) {
        String transform = xml.getAttributeValue(null, "transform");
        return StringUtils.isBlank(transform) ? new AffineTransform() : AWTTransformProducer.createAffineTransform(transform);
    }

    protected double svgNumber(XMLStreamReader xml, String attribute, double fallback) {
        String value = xml.getAttributeValue(null, attribute);
        if (StringUtils.isBlank(value)) {
            return fallback;
        }
        try {
            double number = Double.parseDouble(StringUtils.removeEndIgnoreCase(value.trim(), "mm"));
            return Double.isFinite(number) ? number : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
