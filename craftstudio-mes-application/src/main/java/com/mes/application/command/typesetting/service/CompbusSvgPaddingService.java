package com.mes.application.command.typesetting.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class CompbusSvgPaddingService {
    private static final int[] SHORT_SIDE_SIZES_MM = {500, 600, 1000, 1200};
    private static final int[] LONG_SIDE_SIZES_MM = {400, 600, 800, 1200};
    private static final ClassPathResource RESIZE_SCRIPT = new ClassPathResource("compbus/resize_layout_svg.py");

    private final String python;

    public CompbusSvgPaddingService(@Value("${mes.compbus.python:}") String python) {
        this.python = python.trim();
    }

    public Optional<byte[]> expand(byte[] svg, BigDecimal width, BigDecimal height) {
        boolean widthIsShort = width.compareTo(height) <= 0;
        BigDecimal expandedWidth = nextSize(width, widthIsShort ? SHORT_SIDE_SIZES_MM : LONG_SIDE_SIZES_MM);
        BigDecimal expandedHeight = nextSize(height, widthIsShort ? LONG_SIDE_SIZES_MM : SHORT_SIDE_SIZES_MM);
        if (expandedWidth.compareTo(width) == 0 && expandedHeight.compareTo(height) == 0) {
            return Optional.empty();
        }
        try {
            return Optional.of(resize(svg, width, height, expandedWidth, expandedHeight));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("compbus SVG 扩边被中断", e);
        } catch (IOException e) {
            throw new IllegalStateException("compbus SVG 扩边文件处理失败", e);
        }
    }

    private static BigDecimal nextSize(BigDecimal length, int[] sizes) {
        for (int size : sizes) {
            BigDecimal limit = BigDecimal.valueOf(size);
            if (length.compareTo(limit) < 0) {
                return limit;
            }
        }
        return length;
    }

    private byte[] resize(byte[] svg, BigDecimal width, BigDecimal height,
                          BigDecimal expandedWidth, BigDecimal expandedHeight) throws IOException, InterruptedException {
        Path interpreter = Path.of(python).toAbsolutePath();
        if (python.isEmpty() || !Files.isRegularFile(interpreter) || !Files.isExecutable(interpreter)) {
            throw new IllegalStateException("compbus 的 Python 解释器不可执行，请检查 mes.compbus.python");
        }

        Path directory = Files.createTempDirectory("mes-compbus-padding-");
        try {
            Path source = Files.write(directory.resolve("source.svg"), svg);
            Path result = directory.resolve("expanded.svg");
            Path processLog = directory.resolve("compbus.log");
            Process process = new ProcessBuilder(interpreter.toString(), "-I", "-X", "utf8",
                    "-c", RESIZE_SCRIPT.getContentAsString(StandardCharsets.UTF_8),
                    source.toString(), result.toString(), width.toPlainString(), height.toPlainString(),
                    expandedWidth.toPlainString(), expandedHeight.toPlainString())
                    .redirectErrorStream(true)
                    .redirectOutput(processLog.toFile())
                    .start();
            try {
                if (!process.waitFor(60, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("compbus SVG 扩边超时（60 秒）");
                }
                if (process.exitValue() != 0) {
                    try (var input = Files.newInputStream(processLog)) {
                        log.warn("compbus SVG 扩边退出，exitCode={}，输出={}",
                                process.exitValue(), new String(input.readNBytes(4096), StandardCharsets.UTF_8));
                    }
                    throw new IllegalStateException("compbus SVG 扩边失败");
                }
                return Files.readAllBytes(result);
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            }
        } finally {
            try {
                FileSystemUtils.deleteRecursively(directory);
            } catch (IOException e) {
                log.warn("清理 compbus 扩边临时文件失败", e);
            }
        }
    }
}
