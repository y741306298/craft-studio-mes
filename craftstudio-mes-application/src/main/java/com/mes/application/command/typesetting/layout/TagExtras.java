package com.mes.application.command.typesetting.layout;

import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import io.micrometer.common.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** elementF 附加文字与颜色分开传输。标红范围为 [字段下标, 起点, 终点]，UTF-16 下标、左闭右开。 */
record TagExtras(List<String> texts, List<List<Integer>> redRanges) {
    private static final Set<String> SKIPPED_NODES = Set.of("预处理", "待排版", "排版中", "打印中", "待打包", "已打包");

    static TagExtras forQr(TypesettingInfo info) {
        return build(info, false);
    }

    static TagExtras forDoubleSide(TypesettingInfo info) {
        return build(info, true);
    }

    private static TagExtras build(TypesettingInfo info, boolean doubleSide) {
        List<String> texts = new ArrayList<>();
        List<List<Integer>> ranges = new ArrayList<>();
        if (info == null) {
            return new TagExtras(texts, ranges);
        }
        var element = info.getElement();
        if (element != null && element.getWidth() != null && element.getHeight() != null) {
            texts.add(doubleSide ? format(element.getWidth().multiply(element.getHeight()))
                    : format(element.getWidth()) + "*" + format(element.getHeight()));
        }
        if (StringUtils.isNotBlank(info.getTemplateCode()) && !"1/1".equals(info.getTemplateCode())) {
            texts.add(info.getTemplateCode());
        }
        for (ProcessLabel label : processLabels(info, doubleSide)) {
            int index = texts.size();
            String name = label.name();
            String text = label.accessory() == null ? name : name + "：" + label.accessory();
            texts.add(text);
            if (label.material()) {
                ranges.add(List.of(index, 0, name.length()));
            }
            if (label.accessory() != null) {
                ranges.add(List.of(index, name.length() + 1, text.length()));
            }
        }
        return new TagExtras(texts, ranges);
    }

    private static String format(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private record ProcessLabel(String name, boolean material, String accessory) {}

    private static Set<ProcessLabel> processLabels(TypesettingInfo info, boolean doubleSide) {
        Set<ProcessLabel> labels = new LinkedHashSet<>();
        if (info.getProcedureFlow() == null || info.getProcedureFlow().getNodes() == null) {
            return labels;
        }
        String material = null;
        if (!doubleSide && info.getMaterialConfig() != null && info.getMaterialConfig().getMaterialSnapshot() != null) {
            material = info.getMaterialConfig().getMaterialSnapshot().getName();
        }
        for (ProcedureFlowNode node : info.getProcedureFlow().getNodes()) {
            if (node == null || StringUtils.isBlank(node.getNodeName()) || SKIPPED_NODES.contains(node.getNodeName())
                    || (doubleSide && node.getParamConfigs() == null)) {
                continue;
            }
            boolean useMaterial = labels.isEmpty() && StringUtils.isNotBlank(material);
            labels.add(new ProcessLabel(useMaterial ? material : node.getNodeName(), useMaterial, accessory(node)));
        }
        return labels;
    }

    private static String accessory(ProcedureFlowNode node) {
        if (node.getParamConfigs() == null) {
            return null;
        }
        for (var config : node.getParamConfigs()) {
            Object param = config == null ? null : config.getParam();
            Object snapshot = param instanceof Map<?, ?> map ? map.get("accessorySnapshot") : invokeGetter(param, "getAccessorySnapshot");
            Object name = snapshot instanceof Map<?, ?> map ? map.get("name") : invokeGetter(snapshot, "getName");
            if (name != null && StringUtils.isNotBlank(name.toString())) {
                return name.toString();
            }
        }
        return null;
    }

    private static Object invokeGetter(Object target, String methodName) {
        if (target == null) {
            return null;
        }
        try {
            return target.getClass().getMethod(methodName).invoke(target);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }
}
