package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest;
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
    void expandsOnlyLeftAndRightAndPlacesBlackStripFlushRight() {
        FormeBuildContext context = context(300, null);
        FormeLayoutBuildResult result = build(context);
        assertEquals(10, builder.supportMode().getNestingSpacingMm());
        assertEquals(9, result.getMargin().getLeft());
        assertEquals(0, result.getMargin().getTop());
        assertEquals(4, result.getMargin().getRight());
        assertEquals(0, result.getMargin().getBottom());
        verify(imgUtil).render("a30", "BLACK", Map.of("width", 3, "height", 300));
        verify(imgUtil).render("a30", "BLACK", Map.of("width", 8, "height", 3));
        verifyNoMoreInteractions(imgUtil);
        assertEquals("8x3.png", context.getTypesettingInfo().getMarks().get("elementB"));
        assertEquals(1, result.getMarks().size());
        FormeGenerationRequest.Mark a = result.getMarks().getFirst();
        assertEquals("3x300.png", a.getImg());
        assertEquals(context.getTypesettingInfo().getMarks().get("elementA"), a.getImg());
        assertEquals(3, a.getSize().getWidth().intValueExact());
        assertEquals(300, a.getSize().getHeight().intValueExact());
        assertEquals(1010, a.getPosition().getX());
        assertEquals(0, a.getPosition().getY());
        assertTrue(result.getAnchorPoints().isEmpty());
        assertNotNull(result.getOutputs().getJson());
        assertNotNull(result.getOutputs().getFormeSvg());
        assertNull(result.getOutputs().getPlt());
    }

    @Test
    void usesGridYsAndAddsTheBoardBottom() {
        assertEquals(List.of(775, 1975), markBYs(context(2400, List.of(1200d))));
    }

    @Test
    void deduplicatesTouchingCellsAndExistingBottom() {
        assertEquals(List.of(775, 1975), markBYs(context(2400, List.of(2400d, 1200d, 1200d, 0d))));
    }

    @Test
    void usesOnlyBottomWhenGridIsMissingOrEmpty() {
        assertEquals(List.of(1975), markBYs(context(2400, null)));
        assertEquals(List.of(1975), markBYs(context(2400, List.of())));
    }

    @Test
    void skipsInvalidAndOutOfBoundsMarksAndRoundsOnce() {
        assertEquals(List.of(0, 11, 75), markBYs(context(500,
                Arrays.asList(null, Double.NaN, 424.9, 425d, 435.6, 436d))));
    }

    @Test
    void includesBottomMarkExactlyAtTop() {
        assertEquals(List.of(0), markBYs(context(425, null)));
    }

    private FormeBuildContext context(int height, List<Double> ys) {
        TypesettingInfo info = new TypesettingInfo();
        TypesettingElement element = new TypesettingElement();
        if (ys != null) {
            element.setGridLines(new TypesettingElement.GridLines(List.of(900d), ys));
        }
        info.setElement(element);
        FormeBuildContext context = new FormeBuildContext();
        context.setBusinessId("a30");
        context.setNestedWidth(BigDecimal.valueOf(1000));
        context.setNestedHeight(BigDecimal.valueOf(height));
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
