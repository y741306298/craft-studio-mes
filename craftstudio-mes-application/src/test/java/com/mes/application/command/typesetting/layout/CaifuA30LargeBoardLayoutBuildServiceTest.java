package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.application.command.graphics.ImgUtilClient;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.application.command.graphics.SvgResourceReader;
import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class CaifuA30LargeBoardLayoutBuildServiceTest {
    private final ImgUtilClient imgUtil = mock(ImgUtilClient.class);
    private final CaifuA30LargeBoardLayoutBuildService builder =
            new CaifuA30LargeBoardLayoutBuildService(new OssTagUploadService(null));

    private FormeLayoutBuildResult build(FormeBuildContext context) {
        when(imgUtil.render(eq("a30"), eq("BLACK"), anyMap())).thenAnswer(call -> {
            Map<String, Integer> params = call.getArgument(2);
            int width = params.get("width");
            int height = params.get("height");
            return new RemoteImage("task", width + "x" + height + ".png", width, height);
        });
        RemoteGraphics.enter(imgUtil, "a30");
        try {
            return builder.build(context);
        } finally {
            RemoteGraphics.exit();
        }
    }

    @Test
    void expandsFourSidesAndPlacesBlackStripFlushRight() {
        FormeBuildContext context = context(300, "<svg><g id='p' data-cell-y='0' data-cell-height='300'/></svg>");
        FormeLayoutBuildResult result = build(context);
        assertEquals(10, builder.supportMode().getNestingSpacingMm());
        assertEquals(9, result.getMargin().getLeft());
        assertEquals(5, result.getMargin().getTop());
        assertEquals(4, result.getMargin().getRight());
        assertEquals(5, result.getMargin().getBottom());
        verify(imgUtil).render("a30", "BLACK", Map.of("width", 3, "height", 310));
        verify(imgUtil).render("a30", "BLACK", Map.of("width", 8, "height", 3));
        verifyNoMoreInteractions(imgUtil);
        assertEquals("8x3.png", context.getTypesettingInfo().getMarks().get("elementB"));
        assertEquals(1, result.getMarks().size());
        FormeGenerationRequest.Mark a = result.getMarks().getFirst();
        assertEquals("3x310.png", a.getImg());
        assertEquals(context.getTypesettingInfo().getMarks().get("elementA"), a.getImg());
        assertEquals(3, a.getSize().getWidth().intValueExact());
        assertEquals(310, a.getSize().getHeight().intValueExact());
        assertEquals(1010, a.getPosition().getX());
        assertEquals(0, a.getPosition().getY());
        assertTrue(result.getAnchorPoints().isEmpty());
        assertNotNull(result.getOutputs().getJson());
        assertNotNull(result.getOutputs().getFormeSvg());
        assertNull(result.getOutputs().getPlt());
    }

    @Test
    void usesEveryPlacementAndLowestEdgeEvenWithBlankSpaceBelow() {
        FormeBuildContext context = context(1500, """
                <svg xmlns="http://www.w3.org/2000/svg" id="root" height="1500mm">
                  <defs><svg id="template" y="900" height="500"/></defs>
                  <g id="forme-base" data-cell-y="0" data-cell-height="1500"/>
                  <g id="plate" data-cell-y="0" data-cell-height="850">
                    <g id="internal" data-cell-y="700" data-cell-height="100"/>
                  </g>
                  <g id="plate" data-cell-y="860" data-cell-height="200" transform="translate(0 860)"/>
                  <svg id="other" y="1070mm" height="100mm"/>
                  <svg y="1200" height="250"/>
                </svg>""");
        context.getTypesettingInfo().getElement().setGridLines(
                new TypesettingElement.GridLines(List.of(500d), List.of(600d)));
        // 原图中线 425、960、1120，最下边 1170。每个参考值加 5 再减 430。
        assertEquals(List.of(0, 535, 695, 745), markBYs(context));
    }

    @Test
    void separatesPlacementsWithinALayerAndDoesNotUseTheLastNodeAsTheBottom() {
        FormeBuildContext context = context(1200, """
                <svg>
                  <g id="layer" transform="translate(0 400)">
                    <svg id="second" y="210" height="300"/>
                    <svg id="first" y="0" height="200"/>
                  </g>
                </svg>""");
        assertEquals(List.of(75, 335, 485), markBYs(context));
    }

    @Test
    void normalizesViewBoxAndAppliesTransformsOnlyOnce() {
        FormeBuildContext context = context(1000, """
                <svg viewBox="0 50 2000 2000">
                  <g transform="translate(0, 850)">
                    <g id="p" transform="matrix(1 0 0 1 0 100)"><rect width="100" height="200"/></g>
                    <g id="q" transform="translate(0 400)"><path d="M0 0h80v400h-80Z"/></g>
                  </g>
                </svg>""");
        // 换算为 mm 后，两个子图的纵向区间为 [450,550] 和 [600,800]。
        assertEquals(List.of(75, 275, 375), markBYs(context));
    }

    @Test
    void checksFullMarkBeforeAndAfterRoundingAndDeduplicatesPositions() {
        FormeBuildContext context = context(500, """
                <svg>
                  <g id="above" data-cell-y="419.9" data-cell-height="10"/>
                  <g id="one" data-cell-y="430.6" data-cell-height="10"/>
                  <g id="two" data-cell-y="431" data-cell-height="10"/>
                  <g id="touch" data-cell-y="927" data-cell-height="10"/>
                  <g id="below" data-cell-y="927.1" data-cell-height="10"/>
                </svg>""");
        assertEquals(List.of(11, 507), markBYs(context));
    }

    @Test
    void rejectsUnreadableSvgBeforeUploadingMarks() {
        assertThrows(IllegalArgumentException.class, () -> builder.build(context(1000, null)));
        assertThrows(IllegalArgumentException.class, () -> context(1000, "<svg><g></svg>"));
        verifyNoInteractions(imgUtil);
    }

    private FormeBuildContext context(int height, String svg) {
        TypesettingInfo info = new TypesettingInfo();
        info.setElement(new TypesettingElement());
        FormeBuildContext context = new FormeBuildContext();
        context.setBusinessId("a30");
        context.setNestedWidth(BigDecimal.valueOf(1000));
        context.setNestedHeight(BigDecimal.valueOf(height));
        if (svg != null) {
            try (var input = new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8))) {
                context.setNestedSvgPlacements(SvgResourceReader.scanXml(input, xml -> {
                    xml.nextTag();
                    return NestedSvgPlacement.read(xml, height);
                }));
            } catch (IOException e) {
                throw new IllegalArgumentException(e);
            }
        }
        context.setTypesettingInfo(info);
        return context;
    }

    private List<Integer> markBYs(FormeBuildContext context) {
        var result = build(context);
        String b = context.getTypesettingInfo().getMarks().get("elementB");
        return result.getMarks().stream().skip(1).map(mark -> {
            assertEquals(b, mark.getImg());
            assertEquals(0, mark.getPosition().getX());
            assertEquals(8, mark.getSize().getWidth().intValueExact());
            assertEquals(3, mark.getSize().getHeight().intValueExact());
            return mark.getPosition().getY();
        }).toList();
    }
}
