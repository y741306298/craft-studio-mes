package com.mes.application.command.printingPlate;

import com.mes.application.command.graphics.SvgResourceReader;
import com.mes.domain.manufacturer.device.enums.DeviceType;
import com.mes.domain.manufacturer.enums.CfgStatus;
import com.mes.domain.manufacturer.manufacturerMeta.entity.ManufacturerDeviceCfg;
import com.mes.domain.manufacturer.manufacturerMeta.repository.ManufacturerDeviceCfgRepository;
import com.mes.domain.manufacturer.productionPiece.entity.MirrorConfig;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskStatus;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskType.PLT_SUFFIX;

/** 自动分组和 confirmPrint 共用的设备分发及下载清单。此处不划转工件或修改印版状态。 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PrintTaskFactory {
    private static final Pattern SVG_IMAGE_TAG_PATTERN = Pattern.compile(
            "<(?:[\\w.-]+:)?(?:img|image)(?=[\\s/>])[^>]*>", Pattern.CASE_INSENSITIVE);
    private final ManufacturerDeviceCfgRepository devices;
    private final ProductionPieceService productionPieces;

    public record PlateFiles(String plateId, String typesettingId, String json, String formeSvg,
                             Collection<String> marks, Collection<String> plts) {}

    public record Targets(String factory, ManufacturerDeviceCfg device, List<ManufacturerDeviceCfg> cutters) {}

    Targets forGroup(String factory, String reservedDeviceCode) {
        if (StringUtils.isBlank(factory)) {
            throw new IllegalArgumentException("自动分组缺少工厂 ID");
        }
        List<ManufacturerDeviceCfg> configs = devices.findForPrintDispatch(factory);
        // 首次按工厂设备列表顺序选第一台，重试时继续使用已分配的设备。
        ManufacturerDeviceCfg device = configs.stream()
                .filter(cfg -> StringUtils.isBlank(reservedDeviceCode) || reservedDeviceCode.equals(cfg.getDeviceCode()))
                .findFirst().orElseThrow(() -> new IllegalStateException("找不到自动分组的工厂设备：" + factory));
        if (device.getStatus() == CfgStatus.INVALID) {
            throw new IllegalStateException("自动分组设备已失效：" + device.getDeviceCode());
        }
        return targets(factory, device, configs);
    }

    public Targets forDevice(String factory, ManufacturerDeviceCfg device, boolean needsPlt) {
        List<ManufacturerDeviceCfg> configs = needsPlt && StringUtils.isNotBlank(factory)
                ? devices.findForPrintDispatch(factory) : List.of();
        return targets(factory, device, configs);
    }

    private Targets targets(String factory, ManufacturerDeviceCfg device, List<ManufacturerDeviceCfg> configs) {
        if (StringUtils.isAnyBlank(device.getDeviceCode(), device.getDeviceInfoId())) {
            throw new IllegalStateException("工厂设备缺少设备编号或设备信息：" + factory);
        }
        List<ManufacturerDeviceCfg> cutters = configs.stream()
                .filter(cfg -> cfg.getDeviceType() == DeviceType.CUTTING)
                .filter(cfg -> StringUtils.isNoneBlank(cfg.getDeviceCode(), cfg.getDeviceInfoId()))
                .toList();
        return new Targets(factory, device, cutters.isEmpty() ? List.of(device) : cutters);
    }

    /** 生成文件清单，设备在整组就绪时统一分配。 */
    List<TypesettingPrintTask> buildWaiting(String factory, PlateFiles files, Set<String> pieceIds) {
        return build(new Targets(factory, null, List.of()), files, pieceIds, false);
    }

    public List<TypesettingPrintTask> build(Targets targets, PlateFiles files, Set<String> pieceIds,
                                             boolean skipPieceMarks) {
        Set<String> images = new LinkedHashSet<>();
        Set<String> marks = new LinkedHashSet<>();
        files.marks().forEach(mark -> appendMarkFiles(marks, mark));
        Map<String, ProductionPiece> pieces = new HashMap<>();
        for (ProductionPiece piece : productionPieces.findByProductionPieceIds(pieceIds)) {
            if (StringUtils.isNotBlank(targets.factory()) && !targets.factory().equals(piece.getManufacturerId())) {
                continue;
            }
            pieces.put(piece.getProductionPieceId(), piece);
            pieces.put(piece.getId(), piece);
        }
        for (String id : pieceIds) {
            ProductionPiece piece = pieces.get(id);
            if (piece == null) {
                continue;
            }
            String image = StringUtils.defaultIfBlank(piece.getRouteImg(),
                    piece.getProductImageFile() == null ? null : piece.getProductImageFile().getRawFile());
            appendRawFile(images, image);
            appendMirrorConfigImages(images, piece);
            if (!skipPieceMarks && piece.getMarks() != null) {
                piece.getMarks().values().forEach(mark -> appendMarkFiles(marks, mark));
            }
        }
        appendFormeSvgImgFiles(images, files.formeSvg());
        String layoutId = StringUtils.defaultIfBlank(files.typesettingId(), files.plateId());
        TypesettingDownloadTaskData main = new TypesettingDownloadTaskData();
        main.setImamges(new ArrayList<>(images));
        main.setJsons(StringUtils.isBlank(files.json()) ? List.of() : List.of(files.json()));
        main.setMarks(new ArrayList<>(marks));
        main.setPlts(List.of());
        TypesettingPrintTask print = task(targets.factory(), layoutId, files.plateId(), targets.device() == null ? List.of() : List.of(targets.device()), main);
        if (files.plts().isEmpty()) {
            return List.of(print);
        }
        TypesettingDownloadTaskData cutting = new TypesettingDownloadTaskData();
        cutting.setImamges(List.of());
        cutting.setJsons(List.of());
        cutting.setMarks(List.of());
        cutting.setPlts(files.plts().stream().distinct().toList());
        return List.of(print, task(targets.factory(), layoutId + PLT_SUFFIX, files.plateId(), targets.cutters(), cutting));
    }

    private TypesettingPrintTask task(String factory, String layoutId, String plateId,
                                      List<ManufacturerDeviceCfg> targets, TypesettingDownloadTaskData data) {
        List<String> ids = targets.stream().map(ManufacturerDeviceCfg::getDeviceInfoId).distinct().toList();
        List<String> codes = targets.stream().map(ManufacturerDeviceCfg::getDeviceCode).distinct().toList();
        data.setId(plateId);
        data.setDeviceInfoId(ids.isEmpty() ? null : ids.getFirst());
        data.setDeviceInfoIds(ids);
        data.setDeviceCodes(codes);
        TypesettingPrintTask task = new TypesettingPrintTask();
        task.setManufacturerMetaId(factory);
        task.setTypesettingInfoId(layoutId);
        task.setTypesettingCode(plateId);
        task.setDeviceInfoId(ids);
        task.setDeviceCode(codes);
        task.setStatus((targets.isEmpty() ? TypesettingPrintTaskStatus.WAITING_GROUP
                : TypesettingPrintTaskStatus.PENDING).getCode());
        task.setData(data);
        return task;
    }

    private void appendMirrorConfigImages(Set<String> imageSet, ProductionPiece piece) {
        if (piece == null || piece.getMirrorConfigs() == null || piece.getMirrorConfigs().isEmpty()) {
            return;
        }
        for (MirrorConfig mirrorConfig : piece.getMirrorConfigs()) {
            if (mirrorConfig == null) {
                continue;
            }
            appendRawFile(imageSet, mirrorConfig.getImg());
        }
    }

    private void appendRawFile(Set<String> container, String fileUrl) {
        if (StringUtils.isNotBlank(fileUrl)) {
            container.add(fileUrl);
        }
    }

    private void appendFormeSvgImgFiles(Set<String> imageSet, String formeSvg) {
        if (imageSet == null || StringUtils.isBlank(formeSvg)) {
            return;
        }
        try {
            String svgContent = readFormeSvgContent(formeSvg);
            if (StringUtils.isBlank(svgContent)) {
                return;
            }
            Matcher imgTagMatcher = SVG_IMAGE_TAG_PATTERN.matcher(svgContent);
            while (imgTagMatcher.find()) {
                String imgTag = imgTagMatcher.group();
                for (String attribute : List.of("src", "href", "xlink:href")) {
                    String reference = StringUtils.trimToEmpty(extractImgTagAttribute(imgTag, attribute));
                    if (!reference.startsWith("#") && !StringUtils.startsWithIgnoreCase(reference, "data:")) {
                        appendRawFile(imageSet, reference.replace("&amp;", "&"));
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("读取 formeSvg 中的图片资源失败, formeSvg={}, error={}", formeSvg, ex.getMessage());
        }
    }

    private String readFormeSvgContent(String formeSvg) throws IOException {
        if (formeSvg.startsWith("http://") || formeSvg.startsWith("https://")) {
            return SvgResourceReader.text(formeSvg);
        }
        Path localPath = Path.of(formeSvg);
        if (Files.exists(localPath)) {
            return Files.readString(localPath, StandardCharsets.UTF_8);
        }
        return null;
    }

    private String extractImgTagAttribute(String imgTag, String attributeName) {
        if (StringUtils.isBlank(imgTag) || StringUtils.isBlank(attributeName)) {
            return null;
        }
        Matcher attributeMatcher = Pattern.compile("(?i)(?<![\\w:-])" + Pattern.quote(attributeName)
                + "\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))").matcher(imgTag);
        if (!attributeMatcher.find()) {
            return null;
        }
        if (attributeMatcher.group(2) != null) {
            return attributeMatcher.group(2);
        }
        if (attributeMatcher.group(3) != null) {
            return attributeMatcher.group(3);
        }
        return attributeMatcher.group(4);
    }

    private void appendMarkFiles(Set<String> container, String markFileUrl) {
        appendRawFile(container, markFileUrl);
        if (StringUtils.isBlank(markFileUrl)) {
            return;
        }
        String lower = markFileUrl.toLowerCase(Locale.ROOT);
        if (lower.contains("/basetag/") && lower.contains(".svg")) {
            String pngUrl = markFileUrl.substring(0, markFileUrl.length() - 4) + ".png";
            appendRawFile(container, pngUrl);
        }
    }
}
