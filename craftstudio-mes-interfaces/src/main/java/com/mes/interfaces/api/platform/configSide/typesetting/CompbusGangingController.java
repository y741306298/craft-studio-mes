package com.mes.interfaces.api.platform.configSide.typesetting;

import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/configSide/typesetting/compbus")
@ConditionalOnProperty(prefix = "mes.compbus", name = {"python", "svg.root"})
public class CompbusGangingController {
    private static final Logger LOGGER = LoggerFactory.getLogger(CompbusGangingController.class);
    private static final int INVALID_DIRECTION_EXIT_CODE = 2;
    private static final String GANG_SVGS = """
            import json
            import sys
            import xml.etree.ElementTree as ET

            from compbus.component.bus import GangingStepDirection
            from compbus.parser.svg.bus_svg_parser import BusSvgParser
            from compbus.parser.svg.svg_bus_parser import SvgBusParser

            first, second, output, direction_name, spacing_value = sys.argv[1:]
            try:
                direction = GangingStepDirection[direction_name]
            except KeyError:
                sys.exit(2)

            parser = SvgBusParser()
            bus = parser.parse_from_svg_file(first)
            other = parser.parse_from_svg_file(second)
            bus.gang_up(other, direction=direction, spacing=json.loads(spacing_value))
            BusSvgParser().parse_to_svg_file(bus, output)

            if ET.parse(output).getroot().tag not in ('svg', '{http://www.w3.org/2000/svg}svg'):
                raise ValueError('Expected an SVG document')
            """;

    private final Path python;
    private final Path svgRoot;

    public CompbusGangingController(@Value("${mes.compbus.python}") String python,
                                   @Value("${mes.compbus.svg.root}") String svgRoot) {
        this.python = Path.of(python).toAbsolutePath();
        this.svgRoot = Path.of(svgRoot).toAbsolutePath().normalize();
    }

    @PostMapping(value = "/gang-up", consumes = MediaType.APPLICATION_JSON_VALUE)
    public void gangUp(@RequestBody GangingRequest request, HttpServletResponse response)
            throws IOException, InterruptedException {
        if (request.direction() == null || request.direction().isBlank()) {
            throw new IllegalArgumentException("direction 必须提供拼版方向");
        }
        if (request.spacing() == null || !Double.isFinite(request.spacing().doubleValue())) {
            throw new IllegalArgumentException("spacing 必须提供有限的数字");
        }
        if (!Files.isRegularFile(python) || !Files.isExecutable(python)) {
            throw new IOException("compbus 的 Python 解释器不可执行，请检查 mes.compbus.python");
        }
        if (!Files.isDirectory(svgRoot)) {
            throw new IOException("compbus 的 SVG 输入目录不存在，请检查 mes.compbus.svg.root");
        }
        Path root = svgRoot.toRealPath();
        Path first = resolveSvg(root, request.firstSvgPath(), "firstSvgPath");
        Path second = resolveSvg(root, request.secondSvgPath(), "secondSvgPath");

        Path workDir = Files.createTempDirectory("mes-compbus-");
        Path output = workDir.resolve("gang_up.svg");
        Path processLog = workDir.resolve("compbus.log");
        try {
            String direction = request.direction().strip().toUpperCase(Locale.ROOT);
            runPython(first, second, output, processLog, direction, request.spacing());
            response.setContentType("image/svg+xml");
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"gang_up.svg\"");
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setContentLengthLong(Files.size(output));
            Files.copy(output, response.getOutputStream());
        } finally {
            try {
                Files.deleteIfExists(processLog);
                Files.deleteIfExists(output);
                Files.deleteIfExists(workDir);
            } catch (IOException ex) {
                LOGGER.warn("Failed to clean up compbus temporary files", ex);
            }
        }
    }

    private Path resolveSvg(Path root, String value, String field) {
        if (value == null || value.isBlank() || !value.toLowerCase(Locale.ROOT).endsWith(".svg")) {
            throw new IllegalArgumentException(field + " 必须提供 SVG 文件路径");
        }
        Path candidate = svgRoot.resolve(value).normalize();
        if (!candidate.startsWith(svgRoot) && !candidate.startsWith(root)) {
            throw new IllegalArgumentException(field + " 必须指向配置目录内的 SVG 文件");
        }
        try {
            Path file = candidate.toRealPath();
            if (file.startsWith(root) && Files.isRegularFile(file) && Files.isReadable(file)) {
                return file;
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException(field + " 指向的 SVG 文件不存在或不可读取", ex);
        }
        throw new IllegalArgumentException(field + " 必须指向配置目录内可读取的 SVG 文件");
    }

    private void runPython(Path first, Path second, Path output, Path processLog, String direction, BigDecimal spacing)
            throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(python.toString(), "-I", "-X", "utf8", "-c", GANG_SVGS,
                first.toString(), second.toString(), output.toString(), direction, spacing.toString())
                .redirectErrorStream(true)
                .redirectOutput(processLog.toFile());
        Process process = builder.start();
        try {
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                throw new IOException("compbus 拼版超时（60 秒）");
            }
            if (process.exitValue() == INVALID_DIRECTION_EXIT_CODE) {
                throw new IllegalArgumentException("direction 必须是 compbus 的 GangingStepDirection 枚举值");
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
    }
}
