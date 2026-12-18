package com.mes.application.command.typesetting.layout;

import com.alibaba.fastjson2.JSON;
import com.mes.application.command.graphics.ImgUtilClient;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.application.command.graphics.RemotePng;
import com.mes.application.command.typesetting.enums.TypesettingSourceType;
import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QrLayoutRedoResolverTest {
    private final ProductionPieceService pieces = mock(ProductionPieceService.class);
    private final TypesettingService plates = mock(TypesettingService.class);
    private final QrLayoutRedoResolver resolver = new QrLayoutRedoResolver(pieces, plates);

    private final Map<String, Map<String, Object>> images = new LinkedHashMap<>();
    private final OssTagUploadService upload = mock(OssTagUploadService.class);

    @BeforeEach
    void captureRequests() {
        ImgUtilClient client = mock(ImgUtilClient.class);
        when(client.render(anyString(), anyString(), anyMap())).thenAnswer(call -> {
            String key = call.getArgument(1) + "-" + images.size();
            images.put(key, call.getArgument(2));
            return new RemoteImage(key, key, 200, 100);
        });
        when(upload.uploadTagPng(anyString(), any(RemotePng.class), anyString()))
                .thenAnswer(call -> call.getArgument(1, RemotePng.class).url());
        RemoteGraphics.enter(client, "test");
    }

    @AfterEach
    void closeWorkflow() {
        RemoteGraphics.exit();
    }

    @Test
    void snapshotWinsEvenWhenOriginalPieceIsGone() {
        TypesettingInfo info = plate("root", nested("child"), part("p", true));
        assertTrue(resolver.hasRedoProductionPiece(info));
        verifyNoInteractions(pieces, plates);
    }

    @Test
    void layoutsWithoutTextStripsKeepTheirCuttingMarksOnly() {
        var builder = new CaifuOpenBackA30ProNoFilmLayoutBuildService(upload, plates);
        TypesettingInfo root = plate("root", part("p", true));
        builder.build(context(root));
        assertTrue(root.getMarks().containsKey("elementB"));
        assertFalse(root.getMarks().containsKey("elementF"));
        assertFalse(root.getMarks().containsKey("elementFRotated"));
    }

    @Test
    void checksDatabaseForDistinctPiecesAcrossLevels() {
        TypesettingInfo root = plate("root", part("p1", false), nested("child"));
        when(plates.findById("child")).thenReturn(plate("child", part("p1", null), part("p2", null)));
        ProductionPiece redo = new ProductionPiece();
        redo.setIsRedo(true);
        when(pieces.findByIds(Set.of("p1", "p2"))).thenReturn(Map.of("p2", redo));

        assertTrue(resolver.hasRedoProductionPiece(root));
        verify(pieces).findByIds(Set.of("p1", "p2"));
        verifyNoMoreInteractions(pieces);
    }

    @Test
    void followsNestedPlatesByRecordIdOrLayoutNumber() {
        when(plates.findById("child")).thenReturn(plate("child", nested("LAYOUT123")));
        when(plates.findTypesettingByTypesettingIdAndTemplateCode("LAYOUT123", null))
                .thenReturn(plate("grandchild", part("p", false)));
        ProductionPiece redo = new ProductionPiece();
        redo.setIsRedo(true);
        when(pieces.findById("p")).thenReturn(redo);

        assertTrue(resolver.hasRedoProductionPiece(plate("root", nested("child"))));
    }

    @Test
    void missingCellsDuplicatesAndCyclesDoNotCauseFalsePositives() {
        TypesettingInfo root = plate("root", null, nested("child"), nested("child"), nested("missing"),
                part(" ", true), part("normal", false));
        when(plates.findById("child")).thenReturn(plate("child", nested("root")));
        when(pieces.findById("normal")).thenReturn(new ProductionPiece());

        assertFalse(resolver.hasRedoProductionPiece(root));
        verify(plates).findById("child");
        verify(plates, never()).findById("root");
        verify(pieces).findById("normal");
    }

    @Test
    void springWiresBothStripsInEveryTextLabelMode() {
        try (var spring = new AnnotationConfigApplicationContext()) {
            spring.registerBean(OssTagUploadService.class, () -> upload);
            spring.registerBean(QrLayoutOrderIdResolver.class, () -> mock(QrLayoutOrderIdResolver.class));
            spring.registerBean(ProductionPieceService.class, () -> pieces);
            spring.registerBean(TypesettingService.class, () -> plates);
            spring.register(QrLayoutRedoResolver.class,
                    CircleQrLayoutBuildService.class, CrossQrLayoutBuildService.class,
                    RectCircleQrLayoutBuildService.class, RectCrossQrLayoutBuildService.class,
                    GridCircleQrLayoutBuildService.class, GridCrossQrLayoutBuildService.class,
                    ShapedCircleQr5mmLayoutBuildService.class, ShapedCrossQr5mmLayoutBuildService.class,
                    DoubleSideMountingLayoutBuildService.class,
                    CaifuOpenBackA30HFilmLayoutBuildService.class, CaifuOpenBackA30HNoFilmLayoutBuildService.class);
            spring.refresh();

            var builders = spring.getBeansOfType(TypesettingLayoutModeBuildService.class).values();
            assertEquals(11, builders.size());
            for (boolean redo : List.of(true, false)) {
                when(plates.findById("child")).thenReturn(plate("child", part("p", redo)));
                for (var builder : builders) {
                    images.clear();
                    TypesettingInfo root = plate("root", nested("child"));
                    builder.build(context(root));
                    for (String key : List.of("elementF", "elementFRotated")) {
                        var params = images.get(root.getMarks().get(key));
                        String message = builder.supportMode() + " " + key;
                        assertNotNull(params, message);
                        assertEquals(redo, params.get("hasRedoProductionPiece"), message);
                        assertEquals(key.equals("elementFRotated"), params.get("rotate180"), message);
                    }
                }
            }
        }
    }

    @Test
    void sendsPlainTextAndSeparateMaterialAndAccessoryRanges() {
        var info = JSON.parseObject("""
                {
                  "typesettingId": "LAYOUT-test",
                  "materialConfig": {"materialSnapshot": {"name": "户内PP背胶120G"}},
                  "procedureFlow": {"nodes": [
                    {"nodeName": "预处理"},
                    {"nodeName": "覆膜", "paramConfigs": [{"param": {"accessorySnapshot": {"name": "哑膜"}}}]},
                    {"nodeName": "覆板", "paramConfigs": [{"param": {"accessorySnapshot": {"name": "KT板"}}}]}
                  ]}
                }
                """, TypesettingInfo.class);
        var builder = new RectCrossQrLayoutBuildService(upload, mock(QrLayoutOrderIdResolver.class), resolver);
        builder.build(context(info));
        for (String key : List.of("elementF", "elementFRotated")) {
            var params = images.get(info.getMarks().get(key));
            assertEquals(List.of("户内PP背胶120G：哑膜", "覆板：KT板"), params.get("elementAExtInfos"));
            assertEquals(List.of(List.of(0, 0, 10), List.of(0, 11, 13), List.of(1, 3, 6)),
                    params.get("elementAExtRedRanges"));
        }
        assertEquals(List.of("覆膜：哑膜", "覆板：KT板"), TagExtras.forDoubleSide(info).texts());
    }

    @Test
    void normalizedLabelsCheckEachGangedSourceIndependently() {
        var builder = new NormalizedFormeLayoutBuildService(null, null, resolver);
        var redo = new TypesettingResultInfo();
        redo.setId("redo");
        redo.setTemplateCode("1/1");
        redo.setTypesettingCells(List.of(part("piece-1", true)));
        builder.build(context(redo));
        assertEquals(true, images.get("CIRCLE_TAG-0").get("hasRedoProductionPiece"));

        images.clear();
        var regular = new TypesettingResultInfo();
        regular.setId("normal");
        regular.setTypesettingCells(List.of(part("piece-2", false)));
        var height = BigDecimal.valueOf(200);
        builder.buildGanged(context(redo), List.of(
                new GangedFormeSection("normal", "top", BigDecimal.ZERO, height, "A", 1, "1/1"),
                new GangedFormeSection("redo", "bottom", height, height, "B", 2, "1/1")
        ), List.of(redo, regular));
        assertEquals(List.of(false, true), images.entrySet().stream()
                .filter(e -> e.getKey().startsWith("CIRCLE_TAG-"))
                .map(e -> e.getValue().get("hasRedoProductionPiece")).toList());
    }

    private static FormeBuildContext context(TypesettingInfo info) {
        FormeBuildContext context = new FormeBuildContext();
        context.setTypesettingInfo(info);
        context.setBusinessId("test");
        context.setNestedWidth(BigDecimal.valueOf(220));
        context.setNestedHeight(BigDecimal.valueOf(400));
        context.setMarginHeight(BigDecimal.valueOf(30));
        context.setElementAResolver(TypesettingInfo::getTypesettingId);
        context.setPlateNameSupplier(() -> "1.plt");
        context.setPlateNameBBSupplier(() -> "2.plt");
        context.setQrDataUriGenerator(ignored -> null);
        return context;
    }

    private static TypesettingInfo plate(String id, TypesettingSourceCell... cells) {
        TypesettingInfo info = new TypesettingInfo();
        info.setId(id);
        info.setTypesettingId("LAYOUT-" + id);
        info.setTypesettingCells(Arrays.asList(cells));
        return info;
    }

    private static TypesettingSourceCell nested(String id) {
        TypesettingSourceCell cell = new TypesettingSourceCell();
        cell.setSourceType(TypesettingSourceType.TYPESETTING.getCode());
        cell.setSourceId(id);
        return cell;
    }

    private static TypesettingSourceCell part(String id, Boolean redo) {
        TypesettingSourceCell cell = new TypesettingSourceCell();
        cell.setSourceType(TypesettingSourceType.PART.getCode());
        cell.setSourceId(id);
        cell.setIsRedo(redo);
        return cell;
    }
}
