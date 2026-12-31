package com.mes.application.command.api;


import com.mes.domain.shared.utils.JsonLogUtil;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.application.command.api.req.ColorWhiteColorRequest;
import com.mes.application.command.api.req.GrayImgToSvgRequest;
import com.mes.application.command.api.req.ImageMaskRequest;
import com.mes.application.command.api.req.NestingRequest;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest;
import com.mes.application.command.api.req.SvgToPltRequest;
import com.mes.application.command.api.req.RectBloodRequest;
import com.mes.application.command.api.resp.RectBloodResponse;
import com.mes.application.command.api.resp.FormeGenerationResponse;
import com.mes.application.command.api.resp.ColorWhiteColorResponse;
import com.mes.application.command.api.resp.GrayImgToSvgResponse;
import com.mes.application.command.api.resp.ImageMaskResponse;
import com.mes.application.command.api.resp.NestingResponse;
import com.mes.application.command.api.vo.CallbackConfig;
import com.mes.application.command.graphics.SvgResourceReader;
import com.mes.domain.shared.algorithm.entity.AlgorithmCoreApiCallRecord;
import com.mes.domain.shared.algorithm.repository.AlgorithmCoreApiCallRecordRepository;
import com.mes.domain.shared.algorithm.enums.AlgorithmCoreApiCallType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.lang.reflect.Method;
import java.net.URI;

@Service
public class AlgorithmCoreApiService {

    private static final Logger log = LoggerFactory.getLogger(AlgorithmCoreApiService.class);

    @Autowired
    private RestTemplate restTemplate;

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("graphicsRestTemplate")
    private RestTemplate graphicsRestTemplate;

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("layoutRestTemplate")
    private RestTemplate layoutRestTemplate;

    @Autowired
    private AlgorithmCoreApiCallRecordRepository algorithmCoreApiCallRecordRepository;

    @Value("${external.api.nestFilesUrl}")
    private String nestFilesUrl;

    @Value("${external.api.generateFormeUrl}")
    private String generateFormeUrl;

    @Value("${external.api.generateNormalizedFormeUrl:}")
    private String generateNormalizedFormeUrl;

    @Value("${external.api.generateGridNestedFilesUrl}")
    private String generateGridNestedFilesUrl;

    @Value("${external.api.generateRectNestedFilesUrl}")
    private String generateRectNestedFilesUrl;

    @Value("${external.api.convertGrayImgToSvgUrl}")
    private String convertGrayImgToSvgUrl;

    @Value("${external.api.generateMaskFilesUrl}")
    private String generateMaskFilesUrl;

    @Value("${external.api.convertColorWhiteColorUrl:}")
    private String convertColorWhiteColorUrl;

    @Value("${external.api.generateVerticalNestedFilesUrl:}")
    private String generateVerticalNestedFilesUrl;

    @Value("${external.api.rectBloodUrl:}")
    private String rectBloodUrl;

    @Value("${external.api.generateGraphicsUrl:${graphics.imgutil.base-url:http://127.0.0.1:8092}/api/graphics/tasks}")
    private String generateGraphicsUrl;

    @Value("${graphics.imgutil.api-key:}")
    private String graphicsApiKey;

    /** 图形服务沿用算法服务的提交、回调透传及调用记录，202 只表示接收。 */
    public String generateGraphicsAsync(com.mes.application.command.api.req.GraphicsGenerationRequest request) {
        if (request == null || request.getRequestId() == null
                || !request.getRequestId().matches("[A-Za-z0-9][A-Za-z0-9_-]{0,79}") || request.getMes() == null) {
            throw new IllegalArgumentException("图形请求参数无效");
        }
        if (request.getCallbackConfig() == null || isBlank(request.getCallbackConfig().getCallbackUrl())) {
            throw new IllegalArgumentException("图形异步回调地址不能为空：external.callbackApi.generate_graphics");
        }
        if (isBlank(graphicsApiKey)) throw new IllegalArgumentException("图形服务 API Key 未配置");
        return callAlgorithmAsync(generateGraphicsUrl, "", request, request.getCallbackConfig().getCallbackUrl(),
                "generateGraphicsAsync", String.class, java.util.Map.of("X-Api-Key", graphicsApiKey));
    }

    /** 只下载成功回调所对应的 SVG 内容，不查询任务状态。 */
    public String readGraphicsSvgArtifact(String taskId) {
        if (taskId == null || !taskId.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,79}")) throw new IllegalArgumentException("图形任务编号无效");
        String url = generateGraphicsUrl.replaceAll("/+$", "") + "/" + taskId + "/artifact";
        return graphicsRestTemplate.execute(url, org.springframework.http.HttpMethod.GET,
                request -> request.getHeaders().set("X-Api-Key", graphicsApiKey),
                response -> SvgResourceReader.readText(response.getBody()));
    }

    /**
     * 矩形旗出血 - 同步模式，返回旗帜及可选的镜像文件地址。
     */
    public RectBloodResponse generateRectBlood(RectBloodRequest request) {
        validateRectBloodRequest(request);
        return callAlgorithmSync(rectBloodUrl, "", request,
                "generateRectBlood", RectBloodResponse.class);
    }

    /**
     * 矩形旗出血 - 异步模式，最终结果通过 callbackConfig 指定的地址返回。
     * HTTP 202 无响应体时返回 null。
     */
    public RectBloodResponse generateRectBloodAsync(RectBloodRequest request) {
        validateRectBloodRequest(request);
        if (request.getCallbackConfig() == null
                || isBlank(request.getCallbackConfig().getCallbackUrl())) {
            throw new RuntimeException("异步模式下回调地址不能为空");
        }
        return callAlgorithmAsync(rectBloodUrl, "", request,
                request.getCallbackConfig().getCallbackUrl(),
                "generateRectBloodAsync", RectBloodResponse.class);
    }

    private void validateRectBloodRequest(RectBloodRequest request) {
        if (request == null) {
            throw new RuntimeException("请求参数不能为空");
        }
        if (isBlank(request.getImageUrl())) {
            throw new RuntimeException("原始图片URL不能为空");
        }
        if (request.getBloodConfig() == null) {
            throw new RuntimeException("出血配置不能为空");
        }
        RectBloodRequest.BloodConfig bloodConfig = request.getBloodConfig();
        if (bloodConfig.getScrollWidth() == null || bloodConfig.getScrollWidth() < 0) {
            throw new RuntimeException("卷轴宽度不能为空且不能为负数");
        }
        if (bloodConfig.getSewWidth() == null || bloodConfig.getSewWidth() < 0) {
            throw new RuntimeException("缝边宽度不能为空且不能为负数");
        }
        if (!isBlank(bloodConfig.getScrollColorHex())
                && !bloodConfig.getScrollColorHex().matches("#[0-9a-fA-F]{6}")) {
            throw new RuntimeException("卷轴颜色必须为 #RRGGBB 格式");
        }
        if (request.getUploadConfig() == null) {
            throw new RuntimeException("上传配置不能为空");
        }
        if (request.getUploadConfig().getOssConfig() == null) {
            throw new RuntimeException("OSS上传配置不能为空");
        }
        if (isBlank(request.getUploadConfig().getUploadPath())) {
            throw new RuntimeException("旗帜上传路径不能为空");
        }
    }

    /**
     * 彩白彩图像转换 - 同步模式。
     *
     * @param request 图像及 OSS 上传配置
     * @return 转换后的图像下载地址及回调透传数据
     */
    public ColorWhiteColorResponse convertColorWhiteColor(ColorWhiteColorRequest request) {
        validateColorWhiteColorRequest(request);
        return callAlgorithmSync(convertColorWhiteColorUrl, "", request,
                "convertColorWhiteColor", ColorWhiteColorResponse.class);
    }

    /**
     * 彩白彩图像转换 - 异步模式，结果通过请求指定的回调地址返回。
     *
     * @param request 图像、OSS 上传配置及回调配置
     * @return 任务接受响应，HTTP 202 无响应体时为 null
     */
    public ColorWhiteColorResponse convertColorWhiteColorAsync(ColorWhiteColorRequest request) {
        validateColorWhiteColorRequest(request);
        if (request.getCallbackConfig() == null
                || isBlank(request.getCallbackConfig().getCallbackUrl())) {
            throw new RuntimeException("异步模式下回调地址不能为空");
        }
        return callAlgorithmAsync(convertColorWhiteColorUrl, "", request,
                request.getCallbackConfig().getCallbackUrl(),
                "convertColorWhiteColorAsync", ColorWhiteColorResponse.class);
    }

    private void validateColorWhiteColorRequest(ColorWhiteColorRequest request) {
        if (request == null) {
            throw new RuntimeException("请求参数不能为空");
        }
        if (isBlank(request.getImageUrl())) {
            throw new RuntimeException("原始图片URL不能为空");
        }
        if (request.getUploadConfig() == null) {
            throw new RuntimeException("上传配置不能为空");
        }
        if (request.getUploadConfig().getOssConfig() == null) {
            throw new RuntimeException("OSS上传配置不能为空");
        }
        if (isBlank(request.getUploadConfig().getUploadPath())) {
            throw new RuntimeException("图像上传路径不能为空");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * 同步调用算法服务
     * 请求发起方需一直等处理结束才释放连接
     *
     * @param baseUrl 算法服务基础URL
     * @param apiPath API路径
     * @param requestBody 请求体参数
     * @param responseType 响应类型
     * @return 算法处理结果
     */
    public <T> T callAlgorithmSync(String baseUrl, String apiPath, Object requestBody, Class<T> responseType) {
        return callAlgorithmSync(baseUrl, apiPath, requestBody, null, responseType);
    }

    public <T> T callAlgorithmSync(String baseUrl, String apiPath, Object requestBody, String type, Class<T> responseType) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            throw new RuntimeException("算法服务地址未配置");
        }

        try {
            String url = baseUrl + apiPath;

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            HttpEntity<Object> requestEntity = new HttpEntity<>(requestBody, headers);
            log.info("AlgorithmCoreApiService request start: mode=sync, url={}, apiPath={}, requestBody={}", url, apiPath, JsonLogUtil.toJSONString(requestBody));
            saveCallRecord("sync", url, apiPath, requestBody, type);

            ResponseEntity<T> response = restTemplate.postForEntity(url, requestEntity, responseType);

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return response.getBody();
            } else {
                throw new RuntimeException("算法服务调用失败：" + response.getStatusCode());
            }
        } catch (Exception e) {
            throw new RuntimeException("调用算法服务失败：" + e.getMessage());
        }
    }

    /**
     * 异步调用算法服务
     * 算法服务会立刻返回202，表示接收任务，最终处理结果在callback中传递
     *
     * @param baseUrl 算法服务基础URL
     * @param apiPath API路径
     * @param requestBody 请求体参数
     * @param callbackUrl 回调地址
     * @return 任务接受响应
     */
    public <T> T callAlgorithmAsync(String baseUrl, String apiPath, Object requestBody, String callbackUrl, Class<T> responseType) {
        return callAlgorithmAsync(baseUrl, apiPath, requestBody, callbackUrl, null, responseType);
    }

    public <T> T callAlgorithmAsync(String baseUrl, String apiPath, Object requestBody, String callbackUrl, String type, Class<T> responseType) {
        return callAlgorithmAsync(baseUrl, apiPath, requestBody, callbackUrl, type, responseType, java.util.Map.of());
    }

    public <T> T callAlgorithmAsync(String baseUrl, String apiPath, Object requestBody, String callbackUrl,
                                    String type, Class<T> responseType, java.util.Map<String,String> extraHeaders) {
        return callAlgorithmAsync(baseUrl, apiPath, requestBody, callbackUrl, type, responseType, extraHeaders, true);
    }

    public static class LayoutSubmissionRejected extends RuntimeException {
        public LayoutSubmissionRejected(String message, Throwable cause) { super(message, cause); }
    }

    private <T> T callAlgorithmAsync(String baseUrl, String apiPath, Object requestBody, String callbackUrl,
                                     String type, Class<T> responseType, java.util.Map<String, String> extraHeaders,
                                     boolean recordCall) {
        boolean nesting = requestBody instanceof NestingRequest;
        if (nesting && (isBlank(baseUrl) || isBlank(callbackUrl))) {
            throw new LayoutSubmissionRejected("排版算法服务或回调地址未配置", null);
        }
        if (baseUrl == null || baseUrl.isEmpty()) {
            throw new RuntimeException("算法服务地址未配置");
        }
        if (callbackUrl == null || callbackUrl.isEmpty()) {
            throw new RuntimeException("回调地址不能为空");
        }

        String layoutId = requestBody instanceof NestingRequest req && req.getCallbackConfig() != null
                && req.getCallbackConfig().getCallbackCustomValue() != null
                ? req.getCallbackConfig().getCallbackCustomValue().getId() : null;
        long start = System.nanoTime();
        long postStart = 0;
        boolean posting = false;
        try {
            String url = baseUrl + apiPath;

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            extraHeaders.forEach(headers::set);
            headers.set("X-Fc-Invocation-Type", "Async");

            HttpEntity<Object> requestEntity = new HttpEntity<>(requestBody, headers);
            if (!nesting) {
                log.info("AlgorithmCoreApiService request start: mode=async, url={}, apiPath={}, callbackUrl={}, requestBody={}", url, apiPath, callbackUrl, JsonLogUtil.toJSONString(requestBody));
            }
            if (recordCall) {
                saveCallRecord("async", url, apiPath, requestBody, type);
            }

            postStart = System.nanoTime();
            if (nesting) {
                log.info("toLayout step=algorithmPostStart layoutId={} type={} recordMs={}",
                        layoutId, type, (postStart - start) / 1_000_000);
            }
            posting = true;
            RestTemplate client = nesting ? layoutRestTemplate : graphicsRestTemplate;
            ResponseEntity<T> response = client.postForEntity(url, requestEntity, responseType);

            if (response.getStatusCode().is2xxSuccessful()) {
                // 异步 202 可无响应体，若算法明确返回拒绝则不能标记已提交。
                if (nesting && response.getBody() instanceof NestingResponse result
                        && ("error".equalsIgnoreCase(result.getStatus()) || "failed".equalsIgnoreCase(result.getStatus())
                        || "rejected".equalsIgnoreCase(result.getStatus()))) {
                    throw new LayoutSubmissionRejected("排版算法未受理：" +
                            (isBlank(result.getError()) ? result.getStatus() : result.getError()), null);
                }
                return response.getBody();
            } else {
                throw new RuntimeException("算法服务异步调用失败：" + response.getStatusCode());
            }
        } catch (LayoutSubmissionRejected rejection) {
            throw rejection;
        } catch (Exception e) {
            // 连接中断、响应超时及服务端 5xx 均不能证明下游没有接单。
            if (nesting && (!posting || e instanceof org.springframework.web.client.HttpClientErrorException rejection
                    && java.util.Set.of(400, 401, 403, 404, 405, 413, 415, 422, 429).contains(rejection.getStatusCode().value()))) {
                throw new LayoutSubmissionRejected("排版算法未受理：" + e.getMessage(), e);
            }
            throw new RuntimeException("调用算法服务失败：" + e.getMessage(), e);
        } finally {
            if (nesting) {
                log.info("toLayout step=algorithmPostEnd layoutId={} type={} posting={} elapsedMs={}",
                        layoutId, type, posting, (System.nanoTime() - (posting ? postStart : start)) / 1_000_000);
            }
        }
    }

    private void saveCallRecord(String mode, String url, String apiPath, Object requestBody, String type) {
        AlgorithmCoreApiCallRecord record = new AlgorithmCoreApiCallRecord();
        record.setMode(mode);
        record.setUrl(url);
        record.setApiPath(apiPath);
        record.setRequestBody(requestBody instanceof String body ? body : JSON.toJSONString(requestBody));
        Object callbackCustomValue = extractCallbackCustomValue(requestBody);
        record.setCallbackCustomValue(callbackCustomValue == null ? null : JSON.toJSON(callbackCustomValue));
        record.setType(type);
        record.setSourceId(resolveSourceId(type, callbackCustomValue));
        algorithmCoreApiCallRecordRepository.add(record);
    }

    private String resolveSourceId(String type, Object callbackCustomValue) {
        if (type == null || callbackCustomValue == null) {
            return null;
        }
        JSONObject customValueJson = (JSONObject) JSON.toJSON(callbackCustomValue);
        return AlgorithmCoreApiCallType.fromValue(type)
                .map(callType -> {
                    String sourceId = customValueJson.getString(callType.getSourceIdField());
                    return (callType == AlgorithmCoreApiCallType.GENERATE_FORME_ASYNC
                            || callType == AlgorithmCoreApiCallType.GENERATE_NORMALIZED_FORME_ASYNC) && sourceId != null
                            ? sourceId.split("#", 2)[0] : sourceId;
                })
                .orElse(null);
    }

    private Object extractCallbackCustomValue(Object requestBody) {
        if (requestBody == null) {
            return null;
        }
        if (requestBody instanceof String) {
            JSONObject requestJson = JSON.parseObject((String) requestBody);
            JSONObject callbackConfig = requestJson == null ? null : requestJson.getJSONObject("callbackConfig");
            return callbackConfig == null ? null : callbackConfig.get("callbackCustomValue");
        }
        try {
            Method getCallbackConfig = requestBody.getClass().getMethod("getCallbackConfig");
            Object callbackConfig = getCallbackConfig.invoke(requestBody);
            if (callbackConfig instanceof CallbackConfig) {
                return ((CallbackConfig) callbackConfig).getCallbackCustomValue();
            }
            if (callbackConfig != null) {
                Method getCallbackCustomValue = callbackConfig.getClass().getMethod("getCallbackCustomValue");
                return getCallbackCustomValue.invoke(callbackConfig);
            }
        } catch (ReflectiveOperationException e) {
            log.debug("AlgorithmCoreApiService request has no callbackCustomValue, type={}", requestBody.getClass().getName());
        }
        return null;
    }


    /**
     * 图片遮罩抠图 - 异步模式
     * 适用于耗时较长的场景，建议优先使用此模式
     * 算法服务会立即返回202，处理结果通过回调接口返回
     *
     * @param request 抠图请求参数，必须配置callbackConfig
     * @return 任务接受响应
     */
    public ImageMaskResponse generateMaskFilesAsync(ImageMaskRequest request) {
        if (request == null) {
            throw new RuntimeException("请求参数不能为空");
        }
        if (request.getRawImage() == null || request.getRawImage().getUrl() == null || request.getRawImage().getUrl().isEmpty()) {
            throw new RuntimeException("原始图片URL不能为空");
        }
        if (request.getMaskSvgUrl() == null || request.getMaskSvgUrl().isEmpty()) {
            throw new RuntimeException("蒙版SVG URL不能为空");
        }
        if (request.getCallbackConfig() == null || request.getCallbackConfig().getCallbackUrl() == null || request.getCallbackConfig().getCallbackUrl().isEmpty()) {
            throw new RuntimeException("异步模式下回调地址不能为空");
        }
        validateSliceBloodDirection(request);
        return callAlgorithmAsync(generateMaskFilesUrl,"", request,
                request.getCallbackConfig().getCallbackUrl(), "generateMaskFilesAsync", ImageMaskResponse.class);
    }

    /**
     * 灰度图转SVG - 异步模式。
     * 将灰度图转换为SVG，并通过回调接口返回上传后的 SVG 对象名。
     *
     * @param request 灰度图转SVG请求参数，必须配置 callbackConfig
     * @return 任务接受响应
     */
    public GrayImgToSvgResponse convertGrayImgToSvgAsync(GrayImgToSvgRequest request) {
        if (request == null) {
            throw new RuntimeException("请求参数不能为空");
        }
        if (request.getGrayImgUrl() == null || request.getGrayImgUrl().isEmpty()) {
            throw new RuntimeException("灰度图URL不能为空");
        }
        if (request.getUploadConfig() == null) {
            throw new RuntimeException("上传配置不能为空");
        }
        if (request.getUploadConfig().getOssConfig() == null) {
            throw new RuntimeException("OSS上传配置不能为空");
        }
        if (request.getUploadConfig().getUploadPath() == null || request.getUploadConfig().getUploadPath().isEmpty()) {
            throw new RuntimeException("SVG上传路径不能为空");
        }
        if (request.getCallbackConfig() == null || request.getCallbackConfig().getCallbackUrl() == null || request.getCallbackConfig().getCallbackUrl().isEmpty()) {
            throw new RuntimeException("异步模式下回调地址不能为空");
        }

        return callAlgorithmAsync(convertGrayImgToSvgUrl, "", request,
                request.getCallbackConfig().getCallbackUrl(), "convertGrayImgToSvgAsync", GrayImgToSvgResponse.class);
    }


    /**
     * 图片遮罩抠图 - 同步模式
     * 适用于耗时较长的场景，建议优先使用此模式
     * 算法服务会立即返回202，处理结果通过回调接口返回
     *
     * @param request 抠图请求参数，必须配置callbackConfig
     * @return 任务接受响应
     */
    public ImageMaskResponse generateMaskFilesSync(ImageMaskRequest request) {
        if (request == null) {
            throw new RuntimeException("请求参数不能为空");
        }
        if (request.getRawImage() == null || request.getRawImage().getUrl() == null || request.getRawImage().getUrl().isEmpty()) {
            throw new RuntimeException("原始图片URL不能为空");
        }
        if (request.getMaskSvgUrl() == null || request.getMaskSvgUrl().isEmpty()) {
            throw new RuntimeException("蒙版SVG URL不能为空");
        }
        if (request.getCallbackConfig() == null || request.getCallbackConfig().getCallbackUrl() == null || request.getCallbackConfig().getCallbackUrl().isEmpty()) {
            throw new RuntimeException("异步模式下回调地址不能为空");
        }
        validateSliceBloodDirection(request);
        return callAlgorithmSync(generateMaskFilesUrl, "", request, "generateMaskFilesSync", ImageMaskResponse.class);
    }


    
    private void validateSliceBloodDirection(ImageMaskRequest request) {
        ImageMaskRequest.Slice slice = request.getSlice();
        if (slice == null) {
            return;
        }
        validateCoordinateDirections(slice.getXs(), "xs");
        validateCoordinateDirections(slice.getYs(), "ys");
    }

    private void validateCoordinateDirections(java.util.List<ImageMaskRequest.Coordinate> coordinates, String axis) {
        if (coordinates == null || coordinates.isEmpty()) {
            return;
        }
        Integer expectedSign = null;
        for (ImageMaskRequest.Coordinate coordinate : coordinates) {
            if (coordinate == null || coordinate.getBlood() == null || coordinate.getBlood() == 0) {
                continue;
            }
            int sign = coordinate.getBlood() > 0 ? 1 : -1;
            if (expectedSign == null) {
                expectedSign = sign;
                continue;
            }
            if (expectedSign != sign) {
                throw new RuntimeException(axis + " 的 blood 出血方向必须保持一致（同为正或同为负）");
            }
        }
    }

/**
     * 排版算法 - 异步模式（推荐）
     * 将多个零件SVG进行智能排版，生成优化的排版方案
     * 适用于耗时较长的场景，建议优先使用此模式
     * 算法服务会立即返回202，处理结果通过回调接口返回
     *
     * @param request 排版请求参数，必须配置callbackConfig
     * @return 任务接受响应
     */
    public NestingResponse generateNestedFilesAsync(NestingRequest request) {
        return submitNestedFilesAsync(request, true);
    }

    public void generateTestNestedFilesAsync(NestingRequest request) {
        submitNestedFilesAsync(request, false);
    }

    private void validateNestingSubmission(NestingRequest request) {
        if (request == null) {
            throw new LayoutSubmissionRejected("请求参数不能为空", null);
        }
        if (request.getNestManifest() == null) {
            throw new LayoutSubmissionRejected("排版清单不能为空", null);
        }
        if (request.getNestManifest().getContainers() == null || request.getNestManifest().getContainers().isEmpty()) {
            throw new LayoutSubmissionRejected("排版容器列表不能为空", null);
        }
        if (request.getNestManifest().getElements() == null || request.getNestManifest().getElements().isEmpty()) {
            throw new LayoutSubmissionRejected("排版元素列表不能为空", null);
        }
        if (request.getCallbackConfig() == null || request.getCallbackConfig().getCallbackUrl() == null || request.getCallbackConfig().getCallbackUrl().isEmpty()) {
            throw new LayoutSubmissionRejected("异步模式下回调地址不能为空", null);
        }
    }

    private NestingResponse submitNestedFilesAsync(NestingRequest request, boolean recordCall) {
        validateNestingSubmission(request);
        return callAlgorithmAsync(nestFilesUrl, "", request,
                request.getCallbackConfig().getCallbackUrl(), "generateNestedFilesAsync", NestingResponse.class,
                java.util.Map.of(), recordCall);
    }

    /**
     * 排版算法 - 同步模式
     * 将多个零件SVG进行智能排版，生成优化的排版方案
     * 适用于耗时较短的场景或对实时性要求不高的场景
     * 请求发起方需一直等处理结束才释放连接
     *
     * @param request 排版请求参数
     * @return 排版结果
     */
    public NestingResponse generateNestedFilesSync(NestingRequest request) {
        if (request == null) {
            throw new RuntimeException("请求参数不能为空");
        }
        if (request.getNestManifest() == null) {
            throw new RuntimeException("排版清单不能为空");
        }
        if (request.getNestManifest().getContainers() == null || request.getNestManifest().getContainers().isEmpty()) {
            throw new RuntimeException("排版容器列表不能为空");
        }
        if (request.getNestManifest().getElements() == null || request.getNestManifest().getElements().isEmpty()) {
            throw new RuntimeException("排版元素列表不能为空");
        }

        return callAlgorithmSync(nestFilesUrl, "", request,
                "generateNestedFilesSync", NestingResponse.class);
    }


    /**
     * 网格排版算法 - 异步模式（推荐）
     * 将多个零件SVG进行智能网格排版，生成优化的排版方案和网格线信息
     * 适用于耗时较长的场景，建议优先使用此模式
     * 算法服务会立即返回202，处理结果通过回调接口返回
     *
     * @param request 排版请求参数，必须配置callbackConfig
     * @return 任务接受响应
     */
    public NestingResponse generateGridNestedFilesAsync(NestingRequest request) {
        validateNestingSubmission(request);
        return callAlgorithmAsync(generateGridNestedFilesUrl, "", request,
                request.getCallbackConfig().getCallbackUrl(), "generateGridNestedFilesAsync", NestingResponse.class);
    }

    /**
     * 矩形排版算法 - 异步模式（推荐）
     * 请求参数与异形排版一致，仅调用矩形排版服务地址。
     *
     * @param request 排版请求参数，必须配置callbackConfig
     * @return 任务接受响应
     */
    public NestingResponse generateRectNestedFilesAsync(NestingRequest request) {
        validateNestingSubmission(request);
        return callAlgorithmAsync(generateRectNestedFilesUrl, "", request,
                request.getCallbackConfig().getCallbackUrl(), "generateRectNestedFilesAsync", NestingResponse.class);
    }

    /**
     * 竖直排版算法 - 异步模式（推荐）
     * 按竖向规则进行排版，支持元素横向重力与横/竖向边距配置
     * 适用于耗时较长的场景，建议优先使用此模式
     * 算法服务会立即返回202，处理结果通过回调接口返回
     *
     * @param request 排版请求参数，必须配置callbackConfig
     * @return 任务接受响应
     */
    public NestingResponse generateVerticalNestedFilesAsync(NestingRequest request) {
        validateNestingSubmission(request);
        return callAlgorithmAsync(generateVerticalNestedFilesUrl, "", request,
                request.getCallbackConfig().getCallbackUrl(), "generateVerticalNestedFilesAsync", NestingResponse.class);
    }


    /**
     * 印版生成 - 异步模式（推荐）
     * 根据排版SVG生成印版文件，包括JSON、PLT和印版SVG格式
     * 支持添加标记信息（二维码、辅助线等）和定位点
     * 适用于耗时较长的场景，建议优先使用此模式
     * 算法服务会立即返回202，处理结果通过回调接口返回
     *
     * @param request 印版生成请求参数，必须配置callbackConfig
     * @return 任务接受响应
     */
    public FormeGenerationResponse generateFormeAsync(FormeGenerationRequest request) {
        if (request == null) {
            throw new RuntimeException("请求参数不能为空");
        }
        if (request.getForme() == null) {
            throw new RuntimeException("印版信息不能为空");
        }
        if (request.getForme().getSvgUrl() == null || request.getForme().getSvgUrl().isEmpty()) {
            throw new RuntimeException("印版SVG URL不能为空");
        }
        if (request.getOutputs() == null) {
            throw new RuntimeException("输出配置不能为空");
        }
        if (request.getCallbackConfig() == null || request.getCallbackConfig().getCallbackUrl() == null || request.getCallbackConfig().getCallbackUrl().isEmpty()) {
            throw new RuntimeException("异步模式下回调地址不能为空");
        }
        return callAlgorithmAsync(generateFormeUrl, "", request,
                request.getCallbackConfig().getCallbackUrl(), "generateFormeAsync", FormeGenerationResponse.class);
    }

    public FormeGenerationResponse generateFormeAsync(String requestJson, String callbackUrl) {
        if (requestJson == null || requestJson.isEmpty()) {
            throw new RuntimeException("请求参数不能为空");
        }
        if (callbackUrl == null || callbackUrl.isEmpty()) {
            throw new RuntimeException("异步模式下回调地址不能为空");
        }

        return callAlgorithmAsync(generateFormeUrl, "", requestJson,
                callbackUrl, "generateFormeAsync", FormeGenerationResponse.class);
    }

    /** 提交自动排版满版的独立制版请求，最终文件由规范化制版回调处理。 */
    public FormeGenerationResponse generateNormalizedFormeAsync(NormalizedFormeGenerationRequest request) {
        if (request == null || request.getForme() == null || isBlank(request.getForme().getSvgUrl())) {
            throw new IllegalArgumentException("规范化制版缺少印版 SVG");
        }
        if (request.getOutputs() == null) {
            throw new IllegalArgumentException("规范化制版缺少输出配置");
        }
        if (request.getCallbackConfig() == null || isBlank(request.getCallbackConfig().getCallbackUrl())) {
            throw new IllegalArgumentException("规范化制版缺少回调地址");
        }
        return callAlgorithmAsync(normalizedFormeEndpoint(), "", request, request.getCallbackConfig().getCallbackUrl(),
                AlgorithmCoreApiCallType.GENERATE_NORMALIZED_FORME_ASYNC.getValue(), FormeGenerationResponse.class);
    }

    private String normalizedFormeEndpoint() {
        String configuredUrl = isBlank(generateNormalizedFormeUrl) ? generateFormeUrl : generateNormalizedFormeUrl;
        if (isBlank(configuredUrl)) {
            throw new IllegalArgumentException("规范化制版算法服务地址未配置");
        }
        URI endpoint = URI.create(configuredUrl.trim());
        if (isBlank(endpoint.getRawPath()) || "/".equals(endpoint.getRawPath())) {
            return UriComponentsBuilder.fromUri(endpoint).replacePath("/generate_forme").build(true).toUriString();
        }
        return endpoint.toString();
    }

    /**
     * 印版生成 - 同步模式
     * 根据排版SVG生成印版文件，包括JSON、PLT和印版SVG格式
     * 支持添加标记信息（二维码、辅助线等）和定位点
     * 请求发起方需一直等处理结束才释放连接
     *
     * @param request 印版生成请求参数
     * @return 印版生成结果，包含JSON、PLT和formeSvg的URL
     */
    public FormeGenerationResponse generateForme(FormeGenerationRequest request) {
        if (request == null) {
            throw new RuntimeException("请求参数不能为空");
        }
        if (request.getForme() == null) {
            throw new RuntimeException("印版信息不能为空");
        }
        if (request.getForme().getSvgUrl() == null || request.getForme().getSvgUrl().isEmpty()) {
            throw new RuntimeException("印版SVG URL不能为空");
        }
        if (request.getOutputs() == null) {
            throw new RuntimeException("输出配置不能为空");
        }
        return callAlgorithmSync(generateFormeUrl, "", request,
                "generateForme", FormeGenerationResponse.class);
    }


    /**
     * SVG转PLT格式转换 - 同步模式（仅支持同步）
     * 将SVG矢量图形转换为PLT格式的切割路径文件
     * 直接返回PLT文件的字符串数据
     *
     * @param request 转换请求参数
     * @return PLT文件数据字符串，包含HPGL/2切割指令
     */
    public String convertSvgToPlt(SvgToPltRequest request) {
        if (request == null) {
            throw new RuntimeException("请求参数不能为空");
        }
        if (request.getSvgUrl() == null || request.getSvgUrl().isEmpty()) {
            throw new RuntimeException("SVG文件URL不能为空");
        }

        return callAlgorithmSync("http://craftstonverter-zjjuwhyrfr.cn-hangzhou.fcapp.run", "/svg_to_plt", request, "convertSvgToPlt", String.class);
    }

    /**
     * 灰度图转SVG - 同步模式。
     * 将灰度图转换为SVG，并按请求中的上传配置保存到OSS。
     *
     * @param request 灰度图转SVG请求参数
     * @return SVG转换结果，包含上传后的SVG对象名及回调透传ID
     */
    public GrayImgToSvgResponse convertGrayImgToSvg(GrayImgToSvgRequest request) {
        if (request == null) {
            throw new RuntimeException("请求参数不能为空");
        }
        if (request.getGrayImgUrl() == null || request.getGrayImgUrl().isEmpty()) {
            throw new RuntimeException("灰度图URL不能为空");
        }
        if (request.getUploadConfig() == null) {
            throw new RuntimeException("上传配置不能为空");
        }
        if (request.getUploadConfig().getOssConfig() == null) {
            throw new RuntimeException("OSS上传配置不能为空");
        }
        if (request.getUploadConfig().getUploadPath() == null || request.getUploadConfig().getUploadPath().isEmpty()) {
            throw new RuntimeException("SVG上传路径不能为空");
        }

        return callAlgorithmSync(convertGrayImgToSvgUrl, "", request,
                "convertGrayImgToSvg", GrayImgToSvgResponse.class);
    }


    
}
