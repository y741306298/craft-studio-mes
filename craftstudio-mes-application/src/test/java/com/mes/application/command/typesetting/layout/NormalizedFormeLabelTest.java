package com.mes.application.command.typesetting.layout;

import com.mes.application.command.api.req.FormeGenerationRequest.PltObjectName;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Margin;
import com.mes.application.command.graphics.ImgUtilClient;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.repository.TypesettingResultRepository;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.mes.infra.base.BasePO;
import com.mes.infra.dal.manufacurer.typesettingResult.po.TypesettingResultPo;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.repository.PrintingPlateRepository;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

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
    void singleBoardRendersSeparateSidesWithSameLabelAndQr() {
        var images = mock(ImgUtilClient.class);
        when(images.render(anyString(), anyString(), anyMap())).thenReturn(
                new RemoteImage("raw", "raw.png", 800, 15), new RemoteImage("tag", "tag.png", 15, 800),
                new RemoteImage("blue", "blue.png", 800, 15), new RemoteImage("back", "back.png", 15, 800));
        var ctx = context(false);
        var info = (TypesettingResultInfo) ctx.getTypesettingInfo();
        FormeLayoutBuildResult front, back;
        RemoteGraphics.enter(images, "job");
        try {
            front = service.build(ctx);
            back = service.buildMirror(context(true), null, info.getNormalizedLabels());
        } finally {
            RemoteGraphics.exit();
        }
        var name = ((PltObjectName) front.getOutputs().getPlt().getObjectName()).getNormal();
        assertEquals("101.plt", name);
        for (String side : List.of("FRONT", "BACK")) {
            verify(images).render(eq("job"), eq("CIRCLE_TAG"), argThat(params ->
                    side.equals(params.get("normalizedSide"))
                            && BigDecimal.valueOf(15).equals(params.get("stripHeight"))
                            && params.get("elementA").toString().startsWith(side.equals("BACK") ? "反面  35" : "35")
                            && params.get("elementA").toString().endsWith(" " + name)
                            && ("qr:" + name).equals(params.get("qrDataUri"))));
        }
        assertEquals(0, front.getMarks().getFirst().getPosition().getX());
        assertEquals("tag.png", front.getMarks().getFirst().getImg());
        assertEquals("back.png", back.getMarks().getFirst().getImg());
        assertEquals(1233, back.getMarks().getFirst().getPosition().getX());
        assertEquals(1, front.getAnchorPoints().size());
        assertEquals(0, front.getAnchorPoints().getFirst().getPosition().getX());
        assertEquals(0, front.getAnchorPoints().getFirst().getPosition().getY());
        assertEquals(1248, back.getAnchorPoints().getFirst().getPosition().getX());
    }

    @Test
    void partialMirrorMatchesSourceAndDoesNotMoveQrToAnotherSection() {
        var top = new GangedFormeSection("a", "g1", BigDecimal.ZERO, BigDecimal.valueOf(400), "first", 1, "1/1");
        var lower = new GangedFormeSection("b", "g2", BigDecimal.valueOf(400), BigDecimal.valueOf(400), "second", 2, "1/1");
        var section = new GangedFormeSection("b", "back", BigDecimal.valueOf(400), BigDecimal.valueOf(399.8), "second", 2, "1/1");
        var ctx = context(false);
        var info = (TypesettingResultInfo) ctx.getTypesettingInfo();
        var images = mock(ImgUtilClient.class);
        when(images.render(anyString(), anyString(), anyMap())).thenReturn(new RemoteImage("id", "tag.png", 15, 400));
        RemoteGraphics.enter(images, "job");
        FormeLayoutBuildResult back;
        try {
            service.buildGanged(ctx, List.of(top, lower), List.of());
            back = service.buildMirror(context(true), List.of(section), info.getNormalizedLabels());
            assertThrows(IllegalStateException.class, () -> service.buildMirror(context(true), List.of(section), Map.of()));
        } finally {
            RemoteGraphics.exit();
        }
        verify(images).render(eq("job"), eq("CIRCLE_TAG"), argThat(params ->
                "qr:101.plt".equals(params.get("qrDataUri")) && params.get("elementA").toString().contains("first")));
        verify(images).render(eq("job"), eq("CIRCLE_TAG"), argThat(params ->
                "BACK".equals(params.get("normalizedSide")) && !params.containsKey("qrDataUri")
                        && params.get("elementA").toString().startsWith("反面  2  second")
                        && section.heightMm().equals(params.get("stripWidth"))));
        assertEquals(1, back.getAnchorPoints().size());
        assertEquals(1248, back.getAnchorPoints().getFirst().getPosition().getX());
        assertEquals(1, back.getMarks().size());
        var mark = back.getMarks().getFirst();
        assertEquals(400, mark.getPosition().getY());
        assertEquals(section.heightMm(), mark.getSize().getHeight());
    }

    @Test
    void repeatedSourceKeepsOnlyFirstQrAfterReloadingFrontForMirrorRetry() {
        var ctx = context(false);
        var front = (TypesettingResultInfo) ctx.getTypesettingInfo();
        var back = context(true);
        var ids = List.of("a", "a-Mirror");
        front.setQuantityGroupPlateIds(ids);
        ((TypesettingResultInfo) back.getTypesettingInfo()).setQuantityGroupPlateIds(ids);
        var sections = List.of(
                new GangedFormeSection("a", "g", BigDecimal.ZERO, BigDecimal.valueOf(400), "order", 1, "1/1"),
                new GangedFormeSection("a", "g", BigDecimal.valueOf(400), BigDecimal.valueOf(400), "order", 1, "1/1"));
        var repository = mock(TypesettingResultRepository.class);
        when(repository.add(any())).thenAnswer(call ->
                BasePO.fromDO(call.<TypesettingResult>getArgument(0), TypesettingResultPo.class).toDO());
        var images = mock(ImgUtilClient.class);
        when(images.render(anyString(), anyString(), anyMap())).thenReturn(new RemoteImage("id", "tag.png", 15, 400));
        RemoteGraphics.enter(images, "job");
        try {
            service.buildGanged(ctx, sections, List.of());
            var reloaded = new TypesettingResultService(repository, null).add(front);
            assertEquals(2, reloaded.getNormalizedLabels().size());
            service.buildMirror(back, sections, reloaded.getNormalizedLabels());
        } finally {
            RemoteGraphics.exit();
        }
        verify(images).render(eq("job"), eq("CIRCLE_TAG"), argThat(params ->
                "BACK".equals(params.get("normalizedSide")) && "qr:101.plt".equals(params.get("qrDataUri"))));
        verify(images).render(eq("job"), eq("CIRCLE_TAG"), argThat(params ->
                "BACK".equals(params.get("normalizedSide")) && !params.containsKey("qrDataUri")));
    }

    @ParameterizedTest
    @CsvSource({"1000,1020", "1020,1020", "1020.01,1220", "1200,1220"})
    void mirrorAnchorUsesCanvasWidthWhilePlateRecordUsesStockWidth(BigDecimal width, BigDecimal stock) {
        var images = mock(ImgUtilClient.class);
        when(images.render(anyString(), anyString(), anyMap())).thenReturn(new RemoteImage("id", "tag.png", 15, 800));
        var ctx = context(true);
        ctx.setNestedWidth(width);
        var margin = new NormalizedFormeProperties().marginFor(width, true);
        ctx.setNormalizedMargin(margin);
        assertEquals(0, BigDecimal.valueOf(1248).compareTo(margin.left().add(width).add(margin.right())));
        RemoteGraphics.enter(images, "job");
        try {
            var layout = service.build(ctx);
            assertEquals(1, layout.getAnchorPoints().size());
            var point = layout.getAnchorPoints().getFirst();
            assertEquals(0, point.getPosition().getY());
            assertEquals(1248, point.getPosition().getX());
            assertEquals(BigDecimal.ONE, point.getSize().getWidth());
            assertEquals(1233, layout.getMarks().getFirst().getPosition().getX());
        } finally {
            RemoteGraphics.exit();
        }
        var results = mock(TypesettingResultRepository.class);
        var plates = mock(PrintingPlateRepository.class);
        var info = (TypesettingResultInfo) ctx.getTypesettingInfo();
        info.setElement(new TypesettingElement());
        info.getElement().setWidth(width);
        when(results.completeConfirmation(info.getId(), "job")).thenReturn(true);
        new TypesettingResultService(results, plates).saveNormalizedPlate(info, PrintingPlateStatus.PENDING_GROUPING, "job");
        verify(plates).add(argThat(plate -> stock.equals(plate.getElement().getWidth())));
        assertEquals(width, info.getElement().getWidth());
    }
}
