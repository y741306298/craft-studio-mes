package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.application.command.api.req.NestingRequest;
import com.mes.application.command.graphics.ImgUtilClient;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class LiuduLargeBoardLayoutTest {
    private static final String WORKFLOW_ID = "liudu-test";
    private final ImgUtilClient imgUtil = mock(ImgUtilClient.class);
    private final LiuduLayoutBuildService builder = new LiuduLayoutBuildService(new OssTagUploadService(null));

    @Test
    void buildsFullHeightLinesAndPairedBlocksFromGridAndEdgeCoordinates() {
        FormeBuildContext context = context("1000", Arrays.asList(
                509.75D, 510D, 600D, 620D, 920D, 925D, 940D, null, Double.NaN));

        FormeLayoutBuildResult result = build(context);

        assertEquals(20, result.getMargin().getTop());
        assertEquals(26, result.getMargin().getLeft());
        assertEquals(11, result.getMargin().getRight());
        assertEquals(0, result.getMargin().getBottom());
        assertEquals(List.of(0, 90, 110, 410, 415, 430, 510), markYs(result, "asset-10x10", 0));
        for (FormeGenerationRequest.Mark mark : result.getMarks()) {
            if (mark.getPosition().getX() == 0) {
                assertEquals(BigDecimal.TEN, mark.getSize().getWidth());
                assertEquals(BigDecimal.TEN, mark.getSize().getHeight());
            }
        }
        List<Integer> bYs = List.of(80, 100, 580, 600, 670, 690, 710, 990, 995, 1010);
        assertEquals(bYs, markYs(result, "asset-10x10", 16));
        assertEquals(bYs, markYs(result, "asset-10x10", 806));
        assertEquals(List.of(0), markYs(result, "asset-3x1020", 13));
        assertEquals(List.of(0), markYs(result, "asset-1x1020", 816));
        assertEquals(29, result.getMarks().size());
        assertTrue(result.getAnchorPoints().isEmpty());
        assertNotNull(result.getOutputs().getJson());
        assertNotNull(result.getOutputs().getFormeSvg());
        assertNull(result.getOutputs().getPlt());
        assertEquals(Map.of("source", "source.png", "elementA", "asset-3x1020", "elementB", "asset-10x10",
                "elementC", "asset-10x10", "elementD", "asset-1x1020"), context.getTypesettingInfo().getMarks());

        assertBlackPngRequested(3, 1020);
        assertBlackPngRequested(10, 10);
        assertBlackPngRequested(1, 1020);
        verifyNoMoreInteractions(imgUtil);
    }

    @Test
    void skipsBlocksThatWouldCrossAnEdgeAndKeepsFractionalBoardHeightWithoutGridLines() {
        FormeLayoutBuildResult result = build(context("65.75", null));

        assertEquals(2, result.getMarks().size());
        for (FormeGenerationRequest.Mark mark : result.getMarks()) {
            assertEquals(new BigDecimal("85.75"), mark.getSize().getHeight());
        }
        assertBlackPngRequested(3, 86);
        assertBlackPngRequested(1, 86);
    }

    @Test
    void appliesVerticalMarginInTheNestingStyleHookForBothElementSources() {
        LiuduLargeBoardNestingRuleService rule = new LiuduLargeBoardNestingRuleService();
        assertEquals(builder.supportMode(), rule.supportMode());

        NestingRequest.Element piece = new NestingRequest.Element();
        rule.applyElementStyle(piece, false, false, false);
        assertEquals(20, piece.getVMargin());

        NestingRequest.Element plate = new NestingRequest.Element();
        plate.setForme(true);
        rule.applyElementStyle(plate, true, true, true);
        assertEquals(20, plate.getVMargin());
    }

    private FormeBuildContext context(String originalHeight, List<Double> gridYs) {
        TypesettingElement element = new TypesettingElement();
        if (gridYs != null) {
            element.setGridLines(new TypesettingElement.GridLines(List.of(50D), gridYs));
        }
        TypesettingInfo info = new TypesettingInfo();
        info.setManufacturerMetaId("factory");
        info.setTypesettingId("job");
        info.setElement(element);
        info.setMarks(Map.of("source", "source.png"));

        FormeBuildContext context = new FormeBuildContext();
        context.setBusinessId(WORKFLOW_ID);
        context.setTypesettingInfo(info);
        context.setNestedWidth(BigDecimal.valueOf(780));
        context.setNestedHeight(new BigDecimal(originalHeight));
        return context;
    }

    private FormeLayoutBuildResult build(FormeBuildContext context) {
        when(imgUtil.render(eq(WORKFLOW_ID), eq("BLACK"), anyMap())).thenAnswer(invocation -> {
            Map<String, Integer> parameters = invocation.getArgument(2);
            int width = parameters.get("width");
            int height = parameters.get("height");
            String asset = "asset-" + width + "x" + height;
            return new RemoteImage(asset, asset, width, height);
        });
        RemoteGraphics.enter(imgUtil, WORKFLOW_ID);
        try {
            return builder.build(context);
        } finally {
            RemoteGraphics.exit();
        }
    }

    private List<Integer> markYs(FormeLayoutBuildResult result, String asset, int x) {
        return result.getMarks().stream()
                .filter(mark -> asset.equals(mark.getImg()) && mark.getPosition().getX() == x)
                .map(mark -> mark.getPosition().getY())
                .sorted()
                .toList();
    }

    private void assertBlackPngRequested(int width, int height) {
        verify(imgUtil).render(WORKFLOW_ID, "BLACK", Map.of("width", width, "height", height));
    }
}
