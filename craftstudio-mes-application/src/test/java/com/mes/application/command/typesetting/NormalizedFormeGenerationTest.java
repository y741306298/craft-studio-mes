package com.mes.application.command.typesetting;

import com.mes.application.command.api.AlgorithmCoreApiService;
import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.application.command.api.resp.FormeGenerationResponse;
import com.mes.application.command.graphics.ImgUtilClient;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.application.command.typesetting.layout.NormalizedFormeLayoutBuildService;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingSequenceUsageType;
import com.mes.domain.manufacturer.typesetting.service.TypesettingSequencePoolService;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.piliofpala.craftstudio.shared.infra.cloud.platforms.alicloud.AliCloudAuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NormalizedFormeGenerationTest {
    @Mock private TypesettingService typesettings;
    @Mock private TypesettingResultService results;
    @Mock private TypesettingSequencePoolService sequences;
    @Mock private RedisTemplate<String, Object> redis;
    @Mock private ValueOperations<String, Object> values;
    @Mock private ImgUtilClient graphics;
    @Mock private AliCloudAuthService ossAuth;
    @Mock private AlgorithmCoreApiService algorithm;
    @InjectMocks private AppTypesettingService app;

    private TypesettingResultInfo board;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(app, "normalizedFormeLayoutBuildService", new NormalizedFormeLayoutBuildService());
        ReflectionTestUtils.setField(app, "generateFormeUrl",
                "https://mes.test/mes/api/manufacturerSide/typesetting/callback/generate_forme");
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), any(), anyLong(), eq(TimeUnit.MINUTES))).thenReturn(true);
        board = new TypesettingResultInfo();
        board.setId("board");
        board.setOrderId("ORDER-123");
        board.setParcelNumber(42);
        board.setTypesettingId("LAYOUT-RESULT-workflow");
        board.setManufacturerMetaId("factory");
        board.setLayoutMode(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode());
        board.setBoardType("满版");
        board.setTemplateCode("2/3");
        board.setElement(new TypesettingElement());
        board.getElement().setNestedSvg("https://oss.test/nested.svg");
        board.getElement().setWidth(BigDecimal.valueOf(1200));
        board.getElement().setHeight(BigDecimal.valueOf(1600));
        when(results.findResultInfoById("board")).thenReturn(board);
    }

    @Test
    void submitsSeparateFormeWithACounterclockwiseLeftStripAndMatchingQr() {
        board.setStatus(TypesettingResultStatus.PENDING_FORME.getCode());
        board.setMarks(Map.of("original", "original.png"));
        when(typesettings.reserveConfirmation(eq(board), eq(board.getStatus()), eq("confirm_in_progress"), eq("task")))
                .thenReturn(true);
        when(sequences.nextSequence("factory", TypesettingSequenceUsageType.PLT_FILE_NAME)).thenReturn(41, 42);
        when(graphics.render(eq("task"), eq("CIRCLE_TAG"), anyMap()))
                .thenReturn(new RemoteImage("horizontal", "https://oss.test/horizontal.png", 18897, 236));
        when(graphics.render("task", "TRANSFORM", Map.of("sourceTaskId", "horizontal", "angle", -90D, "cropWidth", 0)))
                .thenReturn(new RemoteImage("vertical", "https://oss.test/vertical.png", 236, 18897));

        RemoteGraphics.enter(graphics, "task");
        try {
            app.generateNormalizedForme("board");
        } finally {
            RemoteGraphics.exit();
        }

        verify(graphics).render(eq("task"), eq("CIRCLE_TAG"), argThat(parameters ->
                parameters.get("elementA").equals("42  17号箱  ORDER-123  2/3")
                        && parameters.get("qrDataUri").equals("qr-content:NDEucGx0")
                        && parameters.get("stripHeight").equals(BigDecimal.valueOf(20))
                        && parameters.get("stripWidth").equals(BigDecimal.valueOf(1600))));
        ArgumentCaptor<FormeGenerationRequest> submitted = ArgumentCaptor.forClass(FormeGenerationRequest.class);
        var operations = inOrder(typesettings, algorithm);
        operations.verify(typesettings).updateTypesetting(board);
        operations.verify(algorithm).generateFormeAsync(submitted.capture());
        FormeGenerationRequest request = submitted.getValue();
        assertThat(request.getForme().getSvgUrl()).isEqualTo("https://oss.test/nested.svg");
        assertThat(request.getForme().getMargin().getLeft()).isEqualTo(20);
        assertThat(request.getForme().getMargin().getRight()).isZero();
        assertThat(request.getForme().getMargin().getTop()).isZero();
        assertThat(request.getForme().getMargin().getBottom()).isZero();
        assertThat(request.getForme().getMarks()).singleElement().satisfies(mark -> {
            assertThat(mark.getImg()).isEqualTo("https://oss.test/vertical.png");
            assertThat(mark.getSize().getWidth()).isEqualByComparingTo("20");
            assertThat(mark.getSize().getHeight()).isEqualByComparingTo("1600");
            assertThat(mark.getPosition().getX()).isZero();
            assertThat(mark.getPosition().getY()).isZero();
        });
        assertThat(request.getOutputs().getPlt().getObjectName()).isEqualTo(new FormeGenerationRequest.PltObjectName("41.plt", "42.plt"));
        assertThat(request.getCallbackConfig().getCallbackCustomValue().getId()).isEqualTo("board#task");
        assertThat(request.getCallbackConfig().getCallbackUrl()).isEqualTo(
                "https://mes.test/mes/api/manufacturerSide/test/callback/normalized_forme");
        assertThat(board.getStatus()).isEqualTo(TypesettingResultStatus.CONFIRM_IN_PROGRESS.getCode());
        assertThat(board.getElement().getWidth()).isEqualByComparingTo("1200");
        assertThat(board.getMarks()).containsEntry("elementF", "https://oss.test/vertical.png")
                .containsEntry("original", "original.png");
    }

    @Test
    void anIncompleteFormeCallbackRestoresTheReservationWithoutSavingAPlate() {
        board.setStatus(TypesettingResultStatus.CONFIRM_IN_PROGRESS.getCode());
        board.setConfirmationWorkflowId("task");
        board.setConfirmationPreviousStatus(TypesettingResultStatus.PENDING_FORME.getCode());
        board.setRemark("FORME_OP:NORMALIZED");
        FormeGenerationResponse incomplete = new FormeGenerationResponse();
        incomplete.setId("board#task");
        incomplete.setStatus("success");

        app.handleNormalizedFormeCallback(incomplete);

        verify(typesettings).restoreConfirmation(eq(board), eq("task"), contains("未返回完整"));
        verify(results, never()).saveNormalizedPlate(any(), any(), any());
        verify(results, never()).hasPendingGanging(anyString(), anyString());
    }

    @ParameterizedTest
    @CsvSource({"2/3, true, WAITING", "2/3, false, PENDING_GROUPING", "1/1, false, PENDING_GROUPING"})
    void callbackWritesExpandedPlateWithStatusBasedOnTheOrder(String templateCode, boolean pendingGanging, PrintingPlateStatus expected) {
        board.setStatus(TypesettingResultStatus.CONFIRM_IN_PROGRESS.getCode());
        board.setConfirmationWorkflowId("task");
        board.setRemark("FORME_OP:NORMALIZED");
        board.setTemplateCode(templateCode);
        if (!"1/1".equals(templateCode)) {
            when(results.hasPendingGanging("factory", "ORDER-123")).thenReturn(pendingGanging);
        }
        FormeGenerationResponse response = new FormeGenerationResponse();
        response.setId("board#task");
        response.setStatus("success");
        FormeGenerationResponse.Result files = new FormeGenerationResponse.Result();
        files.setFormeSvg("https://oss.test/board.svg");
        files.setJson("https://oss.test/board.json");
        files.setPlt(new FormeGenerationResponse.PltObjectName("https://oss.test/41.plt", "https://oss.test/42.plt"));
        response.setResult(files);

        app.handleNormalizedFormeCallback(response);

        verify(results).saveNormalizedPlate(board, expected, "task");
        if ("1/1".equals(templateCode)) {
            verify(results, never()).hasPendingGanging(anyString(), anyString());
        }
        verifyNoInteractions(typesettings, algorithm, graphics);
        assertThat(board.getElement().getWidth()).isEqualByComparingTo("1220");
        assertThat(board.getElement().getHeight()).isEqualByComparingTo("1600");
        assertThat(board.getElement().getFormeSvg()).isEqualTo("https://oss.test/board.svg");
        assertThat(board.getElement().getPlt().getNormal()).isEqualTo("https://oss.test/41.plt");
    }
}
