package com.mes.application.command.typesetting;

import com.mes.application.command.api.resp.NestingResponse;
import com.mes.application.command.graphics.GraphicsWorkflowService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingStatus;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingSequenceUsageType;
import com.mes.domain.manufacturer.typesetting.service.TypesettingSequencePoolService;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.mes.domain.shared.graphics.GraphicsWorkflow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NormalizedBoardClassificationTest {
    private static final String BATCH = "LAYOUT-RESULT-normalized";

    @Mock private TypesettingService typesettings;
    @Mock private TypesettingSequencePoolService sequences;
    @Mock private GraphicsWorkflowService workflows;
    @Mock private RedisTemplate<String, Object> redis;
    @Mock private ValueOperations<String, Object> values;
    @TempDir private Path svgDirectory;
    @InjectMocks private AppTypesettingService service;

    private TypesettingResultInfo result;

    @BeforeEach
    void setUp() {
        result = new TypesettingResultInfo();
        result.setTypesettingId(BATCH);
        result.setId("first-template");
        result.setStatus(TypesettingStatus.IN_PROGRESS.getCode());
        result.setLayoutMode(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode());
        when(typesettings.findByExactTypesettingIdFromPrimary(BATCH)).thenReturn(List.of(result));
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), any(), anyLong(), eq(TimeUnit.MINUTES))).thenReturn(true);
    }

    @Test
    void classifiesEachTemplateBySvgHeightBeforeCallbackMetadata() throws IOException {
        Path svg = Files.writeString(svgDirectory.resolve("full.svg"), "<svg width='1250' height='2400.00mm'/>");

        service.handleNormalizedNestingCallback(callback(board(svg.toString(), 1500), board(null, 1800), board(null, 1600), board(null, 1599)));

        ArgumentCaptor<TypesettingInfo> remaining = ArgumentCaptor.forClass(TypesettingInfo.class);
        verify(typesettings).updateTypesetting(result);
        verify(typesettings, times(3)).addTypesetting(remaining.capture());
        assertThat(result.getBoardType()).isEqualTo("满版");
        assertThat(result.getElement().getHeight()).isEqualByComparingTo("2400");
        assertThat(remaining.getAllValues())
                .extracting(board -> ((TypesettingResultInfo) board).getBoardType())
                .containsExactly("满版", "满版", "残版");
    }

    @Test
    void oneManualTemplateAtFullHeightIsFullBoard() {
        service.handleNormalizedNestingCallback(callback(board(null, 2400)));

        verify(typesettings).updateTypesetting(result);
        assertThat(result.getBoardType()).isEqualTo("满版");
        assertThat(result.getSingleBoard()).isNull();
        assertThat(result.getBackFold()).isNull();
        verifyNoInteractions(sequences, workflows);
        assertThat(result.getStatus()).isEqualTo(TypesettingStatus.CONFIRMING.getCode());
    }

    @ParameterizedTest
    @CsvSource({"1599, PENDING_GANGING", "1800, PENDING_FORME"})
    void autoLayoutPersistsAllBoardsBeforeEnqueueingOnlyFullBoards(int secondHeight, TypesettingResultStatus secondStatus) {
        result.setOrderId("ORDER-1");
        result.setManufacturerMetaId("factory");
        when(sequences.nextSequence("factory", TypesettingSequenceUsageType.NORMALIZED_PARCEL_NUMBER)).thenReturn(17);
        when(typesettings.addTypesetting(any())).thenAnswer(call -> {
            TypesettingInfo board = call.getArgument(0);
            board.setId("second-template");
            return board;
        });
        when(workflows.submit(eq(GraphicsWorkflowService.NORMALIZED_FORME), any(), anyString()))
                .thenReturn(new GraphicsWorkflow("workflow", "factory", GraphicsWorkflowService.NORMALIZED_FORME,
                        result.getId(), "QUEUED", null, null, null, null, null, null));

        service.handleNormalizedNestingCallback(callback(board(null, 1600), board(null, secondHeight)));

        ArgumentCaptor<TypesettingInfo> secondBoard = ArgumentCaptor.forClass(TypesettingInfo.class);
        InOrder operations = inOrder(typesettings, workflows);
        operations.verify(typesettings).addTypesetting(secondBoard.capture());
        operations.verify(typesettings).updateTypesetting(result);
        operations.verify(workflows).submit(GraphicsWorkflowService.NORMALIZED_FORME,
                Map.of("id", "first-template"), "normalized-forme:first-template");
        if (secondStatus == TypesettingResultStatus.PENDING_FORME) {
            operations.verify(workflows).submit(GraphicsWorkflowService.NORMALIZED_FORME,
                    Map.of("id", "second-template"), "normalized-forme:second-template");
        }
        operations.verifyNoMoreInteractions();
        assertThat(result.getStatus()).isEqualTo(TypesettingResultStatus.PENDING_FORME.getCode());
        assertThat(secondBoard.getValue().getStatus()).isEqualTo(secondStatus.getCode());
        assertThat(((TypesettingResultInfo) secondBoard.getValue()).getOrderId()).isEqualTo("ORDER-1");
        assertThat(((TypesettingResultInfo) secondBoard.getValue()).getParcelNumber()).isEqualTo(17);
        assertThat(result.getParcelNumber()).isEqualTo(17);
        assertThat(result.getBackFold()).isEqualTo(secondHeight == 1599 ? BackFold.THREE : BackFold.TWO);
        assertThat(((TypesettingResultInfo) secondBoard.getValue()).getBackFold()).isEqualTo(BackFold.TWO);
    }

    @ParameterizedTest
    @CsvSource({"1600, 满版, PENDING_FORME, TWO", "1599, 残版, PENDING_GANGING, NONE",
            "1601, 残版, PENDING_GANGING, TWO", "1800, 满版, PENDING_FORME, TWO"})
    void autoLayoutClassifiesSingleBoardFromSvg(int height, String boardType, TypesettingResultStatus status,
                                                BackFold expectedFold) throws IOException {
        result.setOrderId("ORDER-1");
        result.setManufacturerMetaId("factory");
        result.setSingleBoard(true);
        Path svg = Files.writeString(svgDirectory.resolve("single.svg"),
                "<svg width='1200' height='%smm'/>".formatted(height));
        if (status == TypesettingResultStatus.PENDING_FORME) {
            when(sequences.nextSequence("factory", TypesettingSequenceUsageType.NORMALIZED_PARCEL_NUMBER)).thenReturn(17);
            when(workflows.submit(eq(GraphicsWorkflowService.NORMALIZED_FORME), any(), anyString()))
                    .thenReturn(new GraphicsWorkflow("workflow", "factory", GraphicsWorkflowService.NORMALIZED_FORME,
                            result.getId(), "QUEUED", null, null, null, null, null, null));
        }

        service.handleNormalizedNestingCallback(callback(board(svg.toString(), 1800)));

        verify(typesettings).updateTypesetting(result);
        assertThat(result.getBoardType()).isEqualTo(boardType);
        assertThat(result.getSingleBoard()).isTrue();
        assertThat(result.getBackFold()).isEqualTo(expectedFold);
        assertThat(result.getTemplateCode()).isEqualTo("1/1");
        assertThat(result.getStatus()).isEqualTo(status.getCode());
        if (status == TypesettingResultStatus.PENDING_FORME) {
            verify(workflows).submit(GraphicsWorkflowService.NORMALIZED_FORME,
                    Map.of("id", "first-template"), "normalized-forme:first-template");
        } else {
            verifyNoInteractions(sequences, workflows);
        }
    }

    private NestingResponse callback(NestingResponse.Result... boards) {
        NestingResponse response = new NestingResponse();
        response.setId(BATCH);
        response.setStatus("success");
        response.setResults(List.of(boards));
        return response;
    }

    private NestingResponse.Result board(String nestedSvg, int height) {
        NestingResponse.Result board = new NestingResponse.Result();
        board.setNestedSvg(nestedSvg);
        board.setHeight(BigDecimal.valueOf(height));
        return board;
    }
}
