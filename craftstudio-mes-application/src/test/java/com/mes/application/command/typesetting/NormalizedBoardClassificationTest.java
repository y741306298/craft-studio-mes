package com.mes.application.command.typesetting;

import com.mes.application.command.api.resp.NestingResponse;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingStatus;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NormalizedBoardClassificationTest {
    private static final String BATCH = "LAYOUT-RESULT-normalized";

    @Mock private TypesettingService typesettings;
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
    void aSingleTemplateIsSingleEvenAtFullHeight() {
        service.handleNormalizedNestingCallback(callback(board("https://example.test/one.svg", 2400)));

        verify(typesettings).updateTypesetting(result);
        assertThat(result.getBoardType()).isEqualTo("单板");
        assertThat(result.getStatus()).isEqualTo(TypesettingStatus.CONFIRMING.getCode());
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
