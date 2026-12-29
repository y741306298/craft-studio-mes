package com.mes.interfaces.api.test;

import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

@Component
@ConditionalOnProperty(prefix = "mes.compbus", name = "python")
public class CompbusGangingService {
    private static final Logger LOGGER = LoggerFactory.getLogger(CompbusGangingService.class);
    private static final int INVALID_DIRECTION_EXIT_CODE = 2;
    private static final int HEIGHT_EXCEEDS_LIMIT_EXIT_CODE = 3;
    private static final HttpClient OSS_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final ClassPathResource GANG_SVGS = new ClassPathResource("compbus/gang_svgs.py");

    private final Path python;
    private final String ossHost;
    private final String customOssHost;

    public CompbusGangingService(@Value("${mes.compbus.python}") String python,
                                   @Value("${ali-cloud.oss.endpoint:${spring.cloud.alicloud.oss.endpoint:}}") String ossEndpoint,
                                   @Value("${ali-cloud.oss.raw-bucket:${spring.cloud.alicloud.oss.bucket-name:}}") String ossBucket,
                                   @Value("${mes.compbus.oss.host:}") String customOssHost) {
        this.python = Path.of(python).toAbsolutePath();
        String endpointHost = URI.create(ossEndpoint.contains("://") ? ossEndpoint : "https://" + ossEndpoint + "/")
                .getHost();
        this.ossHost = endpointHost == null || ossBucket.isBlank() ? "" : ossBucket + "." + endpointHost;
        this.customOssHost = customOssHost.strip();
    }

    public void gangUp(GangingRequest request, HttpServletResponse response)
            throws IOException, InterruptedException {
        List<SvgSource> sources = List.of(
                svgSource(request.firstSvgPath(), "firstSvgPath"),
                svgSource(request.secondSvgPath(), "secondSvgPath"));
        gangUp(sources, request.direction(), null, output -> {
            response.setContentType("image/svg+xml");
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"gang_up.svg\"");
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setContentLengthLong(Files.size(output));
            Files.copy(output, response.getOutputStream());
            return null;
        });
    }

    byte[] gangUpVertically(List<String> svgPaths, int sourceHeightMm)
            throws IOException, InterruptedException {
        List<SvgSource> sources = svgPaths.stream()
                .map(path -> svgSource(completeStoredSvgPath(path), "排版 SVG"))
                .toList();
        return gangUp(sources, "VERTICAL", sourceHeightMm, Files::readAllBytes);
    }

    byte[] gangUpMirrorVertically(List<RemainderBoardGangingPlanner.Board> boards, int sourceHeightMm)
            throws IOException, InterruptedException {
        List<SvgSource> sources = boards.stream().map(board -> board.hasMirror()
                ? svgSource(completeStoredSvgPath(board.mirrorSvgPath()), "反面排版 SVG")
                : new SvgSource(null, "单面占位", blankRectangle(board.widthMm(), board.heightMm()))).toList();
        return gangUp(sources, "VERTICAL", sourceHeightMm, Files::readAllBytes);
    }

    static String blankRectangle(BigDecimal width, BigDecimal height) {
        return """
                <svg xmlns="http://www.w3.org/2000/svg" width="%1$s" height="%2$s">
                  <rect width="%1$s" height="%2$s" fill="none" stroke="none"/>
                </svg>
                """.formatted(width.toPlainString(), height.toPlainString());
    }

    private <T> T gangUp(List<SvgSource> sources, String direction, Integer maxHeight,
                         SvgOutput<T> readOutput) throws IOException, InterruptedException {
        if (sources.size() < 2) {
            throw new IllegalArgumentException("拼版至少需要两张来源图");
        }
        if (!Files.isRegularFile(python) || !Files.isExecutable(python)) {
            throw new IOException("compbus 的 Python 解释器不可执行，请检查 mes.compbus.python");
        }
        Path workDir = Files.createTempDirectory("mes-compbus-");
        Path output = workDir.resolve("gang_up.svg");
        Path processLog = workDir.resolve("compbus.log");
        List<Path> inputs = new ArrayList<>(sources.size());
        try {
            // 同一原图可在一张版上出现多次，Compbus 按输入顺序逐段解析。
            var downloaded = new HashMap<URI, Path>();
            for (SvgSource source : sources) {
                if (downloaded.containsKey(source.url())) {
                    inputs.add(downloaded.get(source.url()));
                    continue;
                }
                boolean blank = source.placeholder() != null;
                Path input = workDir.resolve((blank ? "blank-" : "input-") + inputs.size() + ".svg");
                inputs.add(input);
                if (blank) {
                    Files.writeString(input, source.placeholder());
                } else {
                    downloadSvg(source.url(), input, source.field());
                    downloaded.put(source.url(), input);
                }
            }
            runPython(inputs, output, processLog, direction, maxHeight);
            return readOutput.read(output);
        } finally {
            try {
                Files.deleteIfExists(processLog);
                Files.deleteIfExists(output);
                for (Path input : inputs) {
                    Files.deleteIfExists(input);
                }
                Files.deleteIfExists(workDir);
            } catch (IOException ex) {
                LOGGER.warn("Failed to clean up compbus temporary files", ex);
            }
        }
    }

    private String completeStoredSvgPath(String path) {
        String value = path.strip();
        if (!ossHost.isEmpty() && !URI.create(value).isAbsolute()) {
            return "https://" + ossHost + "/" + (value.startsWith("/") ? value.substring(1) : value);
        }
        return value;
    }

    private SvgSource svgSource(String value, String field) {
        URI uri;
        try {
            uri = URI.create(value == null ? "" : value.strip());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(field + " 必须提供有效的 OSS HTTPS URL");
        }
        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || uri.getRawUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443) || uri.getRawFragment() != null
                || !uri.getPath().toLowerCase(Locale.ROOT).endsWith(".svg")) {
            throw new IllegalArgumentException(field + " 必须提供 OSS SVG 的 HTTPS URL");
        }
        if (!host.equalsIgnoreCase(ossHost) && !host.equalsIgnoreCase(customOssHost)
                && !host.equalsIgnoreCase(ossHost.replace("-internal.aliyuncs.com", ".aliyuncs.com"))) {
            throw new IllegalArgumentException(field + " 的域名不在 MES 配置的 OSS 域名内");
        }
        return new SvgSource(uri, field, null);
    }

    void downloadSvg(URI url, Path target, String field) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(30)).GET().build();
        HttpResponse<Path> response;
        try {
            response = OSS_CLIENT.send(request, HttpResponse.BodyHandlers.ofFile(target));
        } catch (IOException ex) {
            throw new IOException(field + " 从 OSS 下载失败，请检查网络和 OSS 地址", ex);
        }
        if (response.statusCode() != 200) {
            throw new IOException(field + " 从 OSS 下载失败，OSS 返回 HTTP " + response.statusCode());
        }
        if (Files.size(target) == 0) {
            throw new IOException(field + " 从 OSS 下载的 SVG 为空");
        }
    }

    private void runPython(List<Path> inputs, Path output, Path processLog, String direction,
                           Integer maxHeight) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(python.toString(), "-I", "-X", "utf8", "-c",
                GANG_SVGS.getContentAsString(StandardCharsets.UTF_8),
                output.toString(), direction, maxHeight == null ? "" : maxHeight.toString()));
        inputs.forEach(input -> command.add(input.toString()));
        ProcessBuilder builder = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(processLog.toFile());
        Process process = builder.start();
        try {
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                throw new IOException("compbus 拼版超时（60 秒）");
            }
            if (process.exitValue() == INVALID_DIRECTION_EXIT_CODE) {
                String message = maxHeight == null
                        ? "direction 必须是 compbus 的 GangingStepDirection 枚举值"
                        : "当前 compbus 未识别到向下拼版方向";
                try (var log = Files.newInputStream(processLog)) {
                    String available = new String(log.readNBytes(1024), StandardCharsets.UTF_8).strip();
                    throw new IllegalArgumentException(message + "，可用方向：" + available);
                }
            }
            if (process.exitValue() == HEIGHT_EXCEEDS_LIMIT_EXIT_CODE) {
                throw new IOException("compbus 拼版后的实际高度超过 " + maxHeight + " mm");
            }
            if (process.exitValue() != 0) {
                try (var log = Files.newInputStream(processLog)) {
                    LOGGER.warn("compbus failed with exit code {}: {}", process.exitValue(),
                            new String(log.readNBytes(8192), StandardCharsets.UTF_8));
                }
                throw new IOException("compbus 拼版失败，请检查 SVG、Python 环境及 MES 日志");
            }
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    public record GangingRequest(String firstSvgPath, String secondSvgPath, String direction, BigDecimal spacing) {
        public GangingRequest {
            direction = direction == null || direction.isBlank() ? "VERTICAL" : direction.strip().toUpperCase(Locale.ROOT);
            spacing = BigDecimal.ZERO; // 兼容旧请求字段，组件拼版不留间距。
        }
    }

    private record SvgSource(URI url, String field, String placeholder) {
    }

    @FunctionalInterface
    private interface SvgOutput<T> {
        T read(Path output) throws IOException;
    }
}
