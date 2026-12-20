package com.mes.application.command.typesetting;

import com.mes.application.command.api.AlgorithmCoreApiService;
import com.mes.application.command.api.AlgorithmCoreApiService.LayoutSubmissionRejected;
import com.mes.application.command.api.req.NestingRequest;
import com.mes.application.command.api.vo.CallbackConfig;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class LayoutSubmissionTest {
    @Test void distinguishesRejectionFromUnknownOutcomeAndEmptyAcceptance() {
        var algorithms = new AlgorithmCoreApiService();
        var http = new RestTemplate();
        var server = MockRestServiceServer.bindTo(http).build();
        String url = "https://nest.test/tasks";
        setField(algorithms, "graphicsRestTemplate", http);
        setField(algorithms, "nestFilesUrl", url);
        var request = new NestingRequest();
        assertThrows(LayoutSubmissionRejected.class, () -> algorithms.generateNestedFilesAsync(request));
        var manifest = new NestingRequest.NestManifest();
        manifest.setContainers(List.of(new NestingRequest.Container()));
        manifest.setElements(List.of(new NestingRequest.Element()));
        request.setNestManifest(manifest);
        var callback = new CallbackConfig();
        callback.setCallbackUrl("https://mes.test/callback");
        request.setCallbackConfig(callback);
        server.expect(requestTo(url)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo(url)).andRespond(withSuccess("""
                {"status":"error","error":"invalid manifest"}
                """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(url)).andRespond(withServerError());
        server.expect(requestTo(url)).andRespond(withStatus(HttpStatus.ACCEPTED));
        assertThrows(LayoutSubmissionRejected.class, () -> algorithms.generateTestNestedFilesAsync(request));
        assertThrows(LayoutSubmissionRejected.class, () -> algorithms.generateTestNestedFilesAsync(request));
        var unknown = assertThrows(RuntimeException.class, () -> algorithms.generateTestNestedFilesAsync(request));
        assertFalse(unknown instanceof LayoutSubmissionRejected);
        assertDoesNotThrow(() -> algorithms.generateTestNestedFilesAsync(request));
        server.verify();
    }
}
