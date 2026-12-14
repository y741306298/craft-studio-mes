package com.mes.application.command.typesetting.layout;

import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.domain.delivery.packagingBox.entity.PackagingBox;
import com.mes.domain.delivery.packagingBox.service.PackagingBoxService;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.BoardParcel;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NormalizedFormeLabelTest {
    private final PackagingBoxService boxes = mock(PackagingBoxService.class);
    private final TypesettingResultService results = mock(TypesettingResultService.class);
    private final NormalizedFormeLayoutBuildService service = new NormalizedFormeLayoutBuildService(boxes, results);

    @Test
    void cannotPrintAnUnverifiedPositionWhenABoxMemberIsMissing() {
        var board = new TypesettingResultInfo();
        board.setId("last");
        board.setOrderId("A");
        board.setManufacturerMetaId("factory");
        board.setParcelNumber(15);
        board.setBoardParcel(new BoardParcel(1, 1, 600, 1200, 40, 2, 0, "first"));
        var context = new FormeBuildContext();
        context.setTypesettingInfo(board);
        context.setPlateNameSupplier(() -> "normal");
        context.setPlateNameBBSupplier(() -> "reverse");
        when(results.parcelBoardPositions("factory", List.of("A"), List.of(15))).thenReturn(Map.of());
        var error = assertThrows(IllegalStateException.class, () -> service.build(context));
        assertTrue(error.getMessage().contains("无法确定箱内印版序号"));
        verifyNoInteractions(boxes);
    }

    @Test
    void rendersCurrentBoxNameForEachSourceAndCachesOnlyWithinOnePlate() {
        var board = new TypesettingResultInfo();
        board.setManufacturerMetaId("factory");
        board.setOrderId("A");
        board.setId("full");
        board.setTemplateCode("8/10");
        board.setParcelNumber(15);
        board.setBoardParcel(new BoardParcel(3, 3, 600, 1200, 60, 2, 1, "first"));
        when(results.parcelBoardPositions("factory", List.of("A"), List.of(15))).thenReturn(Map.of("full", 1));
        when(results.parcelBoardPositions("factory", List.of("B"), List.of(1)))
                .thenReturn(Map.of("src1", 2, "src3", 3));
        var context = new FormeBuildContext();
        context.setTypesettingInfo(board);
        context.setNestedHeight(BigDecimal.TEN);
        context.setPlateNameSupplier(() -> "normal");
        context.setPlateNameBBSupplier(() -> "reverse");
        context.setQrDataUriGenerator(name -> "qr");
        when(boxes.findById("first")).thenReturn(box("标准规格146号"), box("新箱名"));
        when(boxes.findById("second")).thenReturn(box("小号"));
        var texts = new ArrayList<String>();
        var image = new RemoteImage("id", "url", 100, 20);
        try (var graphics = mockStatic(RemoteGraphics.class)) {
            graphics.when(() -> RemoteGraphics.params(any(Object[].class))).thenCallRealMethod();
            graphics.when(() -> RemoteGraphics.with(anyMap(), any(Object[].class))).thenCallRealMethod();
            graphics.when(() -> RemoteGraphics.png(eq("CIRCLE_TAG"), anyMap())).thenAnswer(call -> {
                Map<String, Object> params = call.getArgument(1);
                texts.add((String) params.get("elementA"));
                return image;
            });
            graphics.when(() -> RemoteGraphics.transform(image, -90, 0)).thenReturn(image);
            service.build(context);
            var shared = new BoardParcel(1, 2, 600, 1200, 60, 1, 2, "first");
            var singleTail = new BoardParcel(2, 2, 600, 1200, 30, 1, 1, "second");
            service.buildGanged(context, List.of(section(3, 1, shared), section(2, 2, singleTail),
                    section(1, 1, shared), section(4, 4, null), section(5, 5, singleTail.withPackagingBoxId(null))));
            assertEquals(List.of("15  标准规格146号 1/3  A  8/10", "1  新箱名 3/3  B  3/5", "2  小号 2/2  B  2/5",
                    "1  新箱名 2/3  B  1/5", "4  B  4/5", "5  B  5/5"), texts);
            verify(boxes, times(2)).findById("first");
            verify(boxes).findById("second");
            verify(results).parcelBoardPositions("factory", List.of("B"), List.of(1));
            board.setBoardParcel(new BoardParcel(1, 1, 400, 1000, 20, 1, 0, "first"));
            service.build(context);
            assertEquals("15  新箱名 1/1  A  8/10", texts.getLast());
            var foreign = box("其他工厂");
            foreign.setManufacturerId("other");
            when(boxes.findById("first")).thenReturn(foreign);
            assertThrows(IllegalArgumentException.class, () -> service.build(context));
        }
    }

    private PackagingBox box(String name) {
        var box = new PackagingBox();
        box.setManufacturerId("factory");
        box.setBoxName(name);
        return box;
    }

    private GangedFormeSection section(int n, int parcelNumber, BoardParcel parcel) {
        return new GangedFormeSection("src" + n, "g" + n, BigDecimal.valueOf(n * 10L), BigDecimal.TEN,
                "B", parcelNumber, n + "/5", parcel);
    }
}
