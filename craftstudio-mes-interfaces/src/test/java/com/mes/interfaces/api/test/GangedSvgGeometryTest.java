package com.mes.interfaces.api.test;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GangedSvgGeometryTest {
    private static final String SVG = """
            <svg width="1200" height="1600">
              <g id="piece" data-ganging-section="0" data-ganging-top-mm="0" data-ganging-height-mm="750">
                <g id="nested"/>
              </g>
              <g id="other" data-ganging-section="0" data-ganging-top-mm="0" data-ganging-height-mm="750"/>
              <g id="piece" data-ganging-section="1" data-ganging-top-mm="800" data-ganging-height-mm="790"/>
            </svg>
            """;

    @Test
    void groupsBySourceEvenWithRepeatedPartIdsAndMultipleGroupsPerSource() throws Exception {
        var geometry = GangedSvgGeometry.read(SVG.getBytes(StandardCharsets.UTF_8), List.of("a", "b"));
        var sections = geometry.sections();
        assertEquals(2, sections.size());
        assertEquals("a", sections.getFirst().getSourceResultId());
        assertEquals("b", sections.getLast().getSourceResultId());
        assertEquals("piece", sections.getFirst().getSvgGroupId());
        assertEquals("piece", sections.getLast().getSvgGroupId());
        assertEquals(800, sections.getLast().getTopMm().intValueExact());
        var mirror = SVG.replace("piece", "mirror").replace("790", "785");
        geometry.requireAligned(GangedSvgGeometry.read(mirror.getBytes(StandardCharsets.UTF_8), List.of("a", "b")));
    }

    @Test
    void rejectsSkippedOrInconsistentSections() {
        for (String invalid : List.of(SVG.replace("section=\"1\"", "section=\"2\""),
                SVG.replaceFirst("750", "740"), SVG.replace("section=\"1\"", "section=\"0\""))) {
            assertThrows(IllegalArgumentException.class, () ->
                    GangedSvgGeometry.read(invalid.getBytes(StandardCharsets.UTF_8), List.of("a", "b")));
        }
    }
}
