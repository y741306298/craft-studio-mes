package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest.PltObjectName;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Margin;
import com.mes.application.command.graphics.ImgUtilClient;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NormalizedFormeLabelTest {
    private final NormalizedFormeLayoutBuildService service =
            new NormalizedFormeLayoutBuildService(null, null, mock(QrLayoutRedoResolver.class));

    private FormeBuildContext context(boolean mirror) {
        var info = new TypesettingResultInfo();
        info.setId(mirror ? "a-Mirror" : "a");
        info.setBoardType(TypesettingResult.REMAINDER_BOARD);
        info.setTemplateCode("1/1");
        info.setOrderId("order");
        info.setParcelNumber(35);
        var ctx = new FormeBuildContext();
        ctx.setTypesettingInfo(info);
        ctx.setBusinessId(info.getId());
        ctx.setNestedWidth(BigDecimal.valueOf(1000));
        ctx.setNestedHeight(BigDecimal.valueOf(800));
        ctx.setNormalizedMargin(new Margin(BigDecimal.valueOf(mirror ? 233 : 15), BigDecimal.ZERO,
                BigDecimal.valueOf(mirror ? 15 : 233), BigDecimal.ZERO));
        ctx.setPlateNameSupplier(() -> mirror ? "103.plt" : "101.plt");
        ctx.setPlateNameBBSupplier(() -> mirror ? "104.plt" : "102.plt");
        ctx.setQrDataUriGenerator(name -> "qr:" + name);
        return ctx;
    }

    @Test
    void singleRemainderPrintsItsPltAndQrOnceAndReusesImageOnBack() {
        var images = mock(ImgUtilClient.class);
        when(images.render(anyString(), anyString(), anyMap()))
                .thenReturn(new RemoteImage("raw", "raw.png", 800, 15), new RemoteImage("tag", "tag.png", 15, 800));
        FormeLayoutBuildResult front;
        RemoteGraphics.enter(images, "job");
        try {
            var ctx = context(false);
            var element = new TypesettingElement();
            element.setNestedMirrorSvg("back.svg");
            ctx.getTypesettingInfo().setElement(element);
            front = service.build(ctx);
        } finally {
            RemoteGraphics.exit();
        }
        var name = ((PltObjectName) front.getOutputs().getPlt().getObjectName()).getNormal();
        assertEquals("101.plt", name);
        verify(images).render(eq("job"), eq("CIRCLE_TAG"), argThat(params ->
                params.get("elementA").toString().endsWith(" " + name)
                        && ("qr:" + name).equals(params.get("qrDataUri"))));
        var mark = front.getMarks().getFirst();
        assertEquals(0, mark.getPosition().getX());
        assertEquals("tag.png", mark.getImg());
        var back = service.buildMirror(context(true), null, Map.of("elementF", mark.getImg()));
        assertEquals(mark.getImg(), back.getMarks().getFirst().getImg());
        assertEquals(1233, back.getMarks().getFirst().getPosition().getX());
        assertEquals(1, front.getAnchorPoints().size());
        assertEquals(1, back.getAnchorPoints().size());
        var left = front.getAnchorPoints().getFirst();
        var right = back.getAnchorPoints().getFirst();
        assertEquals(0, left.getPosition().getX());
        assertEquals(1019, right.getPosition().getX());
        assertEquals(0, right.getPosition().getY());
        assertEquals(left.getSize(), right.getSize());
        assertEquals(left.getImg(), right.getImg());
        assertEquals(left.getSvg(), right.getSvg());
        assertEquals(left.getType(), right.getType());
    }

    @ParameterizedTest
    @CsvSource({"1000,1019", "1020,1019", "1020.01,1219", "1200,1219", "1220,1219"})
    void singleSideAnchorsUseStockWidthBeforePadding(BigDecimal width, int rightX) {
        var ctx = context(false);
        ((TypesettingResultInfo) ctx.getTypesettingInfo()).setBoardType(TypesettingResult.FULL_BOARD);
        ctx.setNestedWidth(width);
        ctx.setNormalizedMargin(new NormalizedFormeProperties().marginFor(width, false));
        var images = mock(ImgUtilClient.class);
        when(images.render(anyString(), anyString(), anyMap())).thenReturn(new RemoteImage("tag", "tag.png", 15, 800));
        RemoteGraphics.enter(images, "job");
        try {
            var anchors = service.build(ctx).getAnchorPoints();
            assertEquals(List.of(0, rightX), anchors.stream().map(a -> a.getPosition().getX()).toList());
            for (var point : anchors) {
                assertEquals(0, point.getPosition().getY());
                assertEquals("SP9", point.getType());
                assertEquals(BigDecimal.ONE, point.getSize().getWidth());
                assertEquals(BigDecimal.ONE, point.getSize().getHeight());
            }
        } finally {
            RemoteGraphics.exit();
        }
    }

    @Test
    void singleSideOmitsFlipWithoutChangingDuplexConfig() {
        var properties = new NormalizedFormeProperties();
        properties.getMachiningMode().getFlip().setAxis("y");
        var mapper = JsonMapper.builder().build();
        assertFalse(mapper.valueToTree(properties.buildMachiningMode(false)).has("flip"));
        assertEquals("y", properties.buildMachiningMode(true).getFlip().getAxis());
    }

    @ParameterizedTest
    @CsvSource({"true,1", "false,2"})
    void gangedFrontUsesOneSetOfAnchorsForTheWholeSheet(boolean duplex, int count) {
        var ctx = context(false);
        var element = new TypesettingElement();
        element.setNestedMirrorSvg(duplex ? "combined-back.svg" : " ");
        ctx.getTypesettingInfo().setElement(element);
        var sections = List.of(
                new GangedFormeSection("a", "a", BigDecimal.ZERO, BigDecimal.valueOf(400), "a", 1, "1/1"),
                new GangedFormeSection("b", "b", BigDecimal.valueOf(400), BigDecimal.valueOf(400), "b", 2, "1/1"));
        var images = mock(ImgUtilClient.class);
        when(images.render(anyString(), anyString(), anyMap())).thenReturn(new RemoteImage("tag", "tag.png", 15, 400));
        RemoteGraphics.enter(images, "job");
        try {
            var front = service.buildGanged(ctx, sections, List.of());
            assertEquals(count, front.getAnchorPoints().size());
            assertEquals(0, front.getAnchorPoints().getFirst().getPosition().getX());
            if (!duplex) assertEquals(1019, front.getAnchorPoints().getLast().getPosition().getX());
        } finally {
            RemoteGraphics.exit();
        }
    }

    @Test
    void partialMirrorUsesSourceIdAndMirrorGeometryWithoutRendering() {
        var section = new GangedFormeSection("b", "group", BigDecimal.TEN, BigDecimal.valueOf(400), "o", 1, "1/1");
        var marks = Map.of("ganging:a", "a.png", "ganging:b", "b.png");
        var back = service.buildMirror(context(true), List.of(section), marks);
        assertEquals(1, back.getMarks().size());
        assertEquals(1019, back.getAnchorPoints().getFirst().getPosition().getX());
        var mark = back.getMarks().getFirst();
        assertEquals("b.png", mark.getImg());
        assertEquals(10, mark.getPosition().getY());
        assertEquals(BigDecimal.valueOf(400), mark.getSize().getHeight());
        assertThrows(IllegalStateException.class, () -> service.buildMirror(context(true), List.of(section), Map.of()));
    }
}
