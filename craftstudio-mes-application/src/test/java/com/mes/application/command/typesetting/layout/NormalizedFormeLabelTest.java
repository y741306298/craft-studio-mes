package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest.PltObjectName;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Margin;
import com.mes.application.command.graphics.ImgUtilClient;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import org.junit.jupiter.api.Test;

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
    void singleRemainderAppendsMirrorTextAfterFrontPltAndKeepsQr() {
        var images = mock(ImgUtilClient.class);
        when(images.render(anyString(), anyString(), anyMap()))
                .thenReturn(new RemoteImage("raw", "raw.png", 800, 15), new RemoteImage("tag", "tag.png", 15, 800),
                        new RemoteImage("backRaw", "backRaw.png", 800, 15), new RemoteImage("back", "back.png", 15, 800));
        FormeLayoutBuildResult front;
        var ctx = context(false);
        var element = new TypesettingElement();
        element.setNestedMirrorSvg("back.svg");
        ctx.getTypesettingInfo().setElement(element);
        RemoteGraphics.enter(images, "job");
        try {
            front = service.build(ctx);
        } finally {
            RemoteGraphics.exit();
        }
        var name = ((PltObjectName) front.getOutputs().getPlt().getObjectName()).getNormal();
        assertEquals("101.plt", name);
        verify(images).render(eq("job"), eq("CIRCLE_TAG"), argThat(params ->
                params.get("elementA").toString().endsWith(" " + name)
                        && ("qr:" + name).equals(params.get("qrDataUri"))));
        verify(images).render(eq("job"), eq("CIRCLE_TAG"), argThat(params ->
                ("35  order  1/1  " + name + "  反面").equals(params.get("elementA"))
                        && ("qr:" + name).equals(params.get("qrDataUri"))));
        var mark = front.getMarks().getFirst();
        assertEquals(0, mark.getPosition().getX());
        assertEquals("tag.png", mark.getImg());
        var back = service.buildMirror(context(true), null, ctx.getTypesettingInfo().getMarks());
        assertEquals("back.png", back.getMarks().getFirst().getImg());
        assertEquals(1233, back.getMarks().getFirst().getPosition().getX());
        assertTrue(back.getAnchorPoints().isEmpty());
    }

    @Test
    void partialMirrorUsesSourceIdAndMirrorGeometryWithoutRendering() {
        var section = new GangedFormeSection("b", "group", BigDecimal.TEN, BigDecimal.valueOf(400), "o", 1, "1/1");
        var top = new GangedFormeSection("a", "first", BigDecimal.ZERO, BigDecimal.TEN, "other", 2, "1/1");
        var ctx = context(false);
        var info = (TypesettingResultInfo) ctx.getTypesettingInfo();
        info.setMirrorSections(List.of(section));
        var images = mock(ImgUtilClient.class);
        when(images.render(anyString(), anyString(), anyMap())).thenReturn(new RemoteImage("b", "b.png", 15, 400));
        RemoteGraphics.enter(images, "job");
        try {
            service.buildGanged(ctx, List.of(top, section), List.of());
        } finally {
            RemoteGraphics.exit();
        }
        verify(images).render(eq("job"), eq("CIRCLE_TAG"), argThat(params ->
                "1  o  1/1  反面".equals(params.get("elementA")) && params.get("qrDataUri") == null));
        var marks = info.getMarks();
        assertFalse(marks.containsKey("mirror:ganging:a"));
        var back = service.buildMirror(context(true), List.of(section), marks);
        assertEquals(1, back.getMarks().size());
        var mark = back.getMarks().getFirst();
        assertEquals("b.png", mark.getImg());
        assertEquals(10, mark.getPosition().getY());
        assertEquals(BigDecimal.valueOf(400), mark.getSize().getHeight());
        assertThrows(IllegalStateException.class, () -> service.buildMirror(context(true), List.of(section), Map.of()));
    }
}
