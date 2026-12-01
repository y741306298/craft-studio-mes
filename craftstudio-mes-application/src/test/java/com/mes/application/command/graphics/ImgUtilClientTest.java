package com.mes.application.command.graphics;

import com.mes.application.command.api.AlgorithmCoreApiService;
import com.mes.infra.dal.graphics.GraphicsCallbackInbox;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ImgUtilClientTest {
    private static final byte[] SVG = "<svg/>".getBytes(StandardCharsets.UTF_8);
    private static final String CONFIGURED_BASE = "https://configured-bucket.oss-cn-hangzhou.aliyuncs.com";
    private static final String OBJECT = "imgutil/task/result.svg";

    @Test
    void saveSvgUsesTheUploadUrlEvenWhenTheConfiguredBucketDiffers() {
        String uploadedUrl = "https://actual-bucket.oss-cn-hangzhou.aliyuncs.com/" + OBJECT;
        GraphicsCallbackInbox inbox = mock(GraphicsCallbackInbox.class);
        when(inbox.completed(anyString())).thenReturn(null, null, successCallback("""
                {"objectName":"%s","ossUrl":"%s"}
                """.formatted(OBJECT, uploadedUrl)));
        GraphicsCallbackNotifier notifier = mock(GraphicsCallbackNotifier.class);
        when(notifier.listen(anyString())).thenReturn(CompletableFuture.completedFuture(null));
        AlgorithmCoreApiService algorithms = mock(AlgorithmCoreApiService.class);
        ImgUtilClient client = new ImgUtilClient(algorithms, inbox, notifier,
                "https://mes.example/callback", CONFIGURED_BASE, 1_000);

        assertEquals(uploadedUrl, client.saveSvg("workflow", SVG));
        verify(algorithms).generateGraphicsAsync(any());
    }

    @Test
    void saveSvgResolvesOlderCallbacksUsingTheConfiguredBase() {
        GraphicsCallbackInbox inbox = mock(GraphicsCallbackInbox.class);
        when(inbox.completed(anyString())).thenReturn(successCallback("""
                {"objectName":"%s"}
                """.formatted(OBJECT)));
        ImgUtilClient client = new ImgUtilClient(mock(AlgorithmCoreApiService.class),
                inbox, mock(GraphicsCallbackNotifier.class), "https://mes.example/callback", CONFIGURED_BASE, 1_000);

        assertEquals(CONFIGURED_BASE + "/" + OBJECT, client.saveSvg("workflow", SVG));
    }

    private String successCallback(String artifact) {
        return """
                {"status":"success","result":{"taskId":"task","artifact":%s}}
                """.formatted(artifact);
    }
}
