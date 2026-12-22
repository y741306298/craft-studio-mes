package com.mes.interfaces.api.test;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.web.MockHttpServletResponse;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 使用安装了 craftstudio-compbus 的解释器，只有 OSS 下载由本地样例替代。 */
@EnabledIfEnvironmentVariable(named = "MES_COMPBUS_PYTHON", matches = ".+")
class CompbusGangingServiceTest {
    private static final String PREFIX = "https://mes.oss.test/";
    private final CompbusGangingService service = new CompbusGangingService(
            System.getenv("MES_COMPBUS_PYTHON"), "oss.test", "mes", "") {
        @Override
        void downloadSvg(URI url, Path target, String field) throws IOException {
            Files.writeString(target, switch (url.getPath()) {
                case "/first.svg" -> """
                        <svg xmlns="http://www.w3.org/2000/svg" width="1200mm" height="700.1mm">
                          <g id="first"><path d="M 10 20 L 30 20 L 30 50 Z"/></g>
                        </svg>
                        """;
                case "/second.svg" -> """
                        <svg width="1200" height="630.2">
                          <g id="first"><path d="M 35 15 L 55 15 L 55 45 Z"/></g>
                          <g id="other"><path d="M 65 25 L 85 25 L 85 55 Z"/></g>
                        </svg>
                        """;
                case "/third.svg" -> """
                        <svg width="1200" height="269.7">
                          <g id="first"><path d="M 15 10 L 45 10 L 45 25 Z"/></g>
                        </svg>
                        """;
                case "/nested.svg" -> """
                        <svg width="1200" height="100mm">
                          <g id="wrapper"><g id="item"><path d="M 20 30 L 40 30 L 40 60 Z"/></g></g>
                        </svg>
                        """;
                default -> throw new AssertionError(url);
            });
        }
    };

    @Test
    void downloadAddsOneGroupedComponentAtTheFirstCanvasHeightIgnoringLegacySpacing() throws Exception {
        Element svg = download(null);
        assertSize(svg, 1200, 1330.3);
        assertStart(svg, 0, 0, 0);
        assertStart(svg, 1, 0, 700.1);
        assertStart(svg, 2, 30, 710.1);
        Element group = (Element) svg.getElementsByTagName("g").item(1);
        assertEquals(2, group.getElementsByTagName("g").getLength());
    }

    @Test
    void remainderBoardsAccumulateCanvasHeightsWithoutGapsAndHaveUniqueIds() throws Exception {
        Element svg = parse(service.gangUpVertically(List.of("first.svg", "second.svg", "third.svg"), 1600));
        assertSize(svg, 1200, 1600);
        assertStart(svg, 1, 0, 700.1);
        assertStart(svg, 3, 0, 1330.3);
        var groups = svg.getElementsByTagName("g");
        assertEquals(5, groups.getLength());
        assertTrue(((Element) groups.item(0)).getAttribute("id").startsWith("comp-"));
        assertEquals(30D, Double.parseDouble(((Element) groups.item(0)).getAttribute("data-ganging-height-mm")));
        assertEquals(700.1D, Double.parseDouble(((Element) groups.item(1)).getAttribute("data-ganging-top-mm")));
        assertEquals(40D, Double.parseDouble(((Element) groups.item(1)).getAttribute("data-ganging-height-mm")));
        assertEquals(1330.3D, Double.parseDouble(((Element) groups.item(4)).getAttribute("data-ganging-top-mm")));
        var ids = new HashSet<String>();
        for (int index = 0; index < groups.getLength(); index++) {
            String id = ((Element) groups.item(index)).getAttribute("id");
            assertFalse(id.isBlank());
            assertTrue(ids.add(id), id);
        }
    }

    @Test
    void singleSourcePadsOnlyTheCanvasWithoutAddingAnotherSectionOrCut() throws Exception {
        var data = service.gangUpVertically(List.of("first.svg"), 1600);
        var svg = parse(data);
        assertSize(svg, 1200, 1600);
        assertEquals(1, svg.getElementsByTagName("path").getLength());
        var section = GangedSvgGeometry.read(data, List.of("only")).sections().getFirst();
        assertEquals(0, section.getTopMm().signum());
        assertEquals(30, section.getHeightMm().intValueExact());
    }

    @Test
    void transparentBlanksPreserveTheMirrorSectionOffsetsAndDoNotGeneratePaths() throws Exception {
        var a = new RemainderBoardGangingPlanner.Board("a", "o", null, null, false, "t", "m",
                new BigDecimal("1200"), new BigDecimal("700.1"), "front-a.svg", null);
        var b = new RemainderBoardGangingPlanner.Board("b", "o", null, null, false, "t", "m",
                new BigDecimal("1200"), new BigDecimal("630.2"), "front-b.svg", "second.svg");
        var c = new RemainderBoardGangingPlanner.Board("c", "o", null, null, false, "t", "m",
                new BigDecimal("1200"), new BigDecimal("269.7"), "front-c.svg", null);
        byte[] result = service.gangUpMirrorVertically(List.of(a, b, c), 1600);
        Element svg = parse(result);
        assertSize(svg, 1200, 1600);
        assertEquals(2, svg.getElementsByTagName("rect").getLength());
        assertEquals(2, svg.getElementsByTagName("path").getLength());
        assertStart(svg, 0, 0, 700.1);
        var geometry = GangedSvgGeometry.read(result, List.of("a", "b", "c"));
        assertEquals(0, new BigDecimal("1330.3").compareTo(geometry.sections().getLast().getTopMm()));
    }

    @Test
    void remainderBoardsStillCheckTheActualSvgHeightAgainstTheSourceBoard() {
        IOException exception = assertThrows(IOException.class,
                () -> service.gangUpVertically(List.of("first.svg", "second.svg", "third.svg"), 1599));
        assertTrue(exception.getMessage().contains("1599 mm"));
    }

    @Test
    void singleNestedGroupIsAlignedToThePreviousCanvasEdge() throws Exception {
        Element svg = parse(service.gangUpVertically(List.of("first.svg", "nested.svg"), 1600));
        assertSize(svg, 1200, 800.1);
        assertStart(svg, 1, 0, 700.1);
        assertEquals("item", ((Element) svg.getElementsByTagName("g").item(2)).getAttribute("id"));
    }

    @Test
    void horizontalDownloadUsesTheFirstCanvasWidthWithoutAGap() throws Exception {
        Element svg = download("horizontal");
        assertSize(svg, 2400, 700.1);
        assertStart(svg, 0, 0, 0);
        assertStart(svg, 1, 1200, 0);
    }

    private Element download(String direction) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        service.gangUp(new CompbusGangingService.GangingRequest(PREFIX + "first.svg", PREFIX + "second.svg",
                direction, BigDecimal.valueOf(5)), response);
        assertEquals("image/svg+xml", response.getContentType());
        return parse(response.getContentAsByteArray());
    }

    private static Element parse(byte[] data) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(data)).getDocumentElement();
    }

    private static void assertSize(Element svg, double width, double height) {
        assertEquals(width, Double.parseDouble(svg.getAttribute("width")));
        assertEquals(height, Double.parseDouble(svg.getAttribute("height")));
    }

    private static void assertStart(Element svg, int index, double x, double y) {
        Element path = (Element) svg.getElementsByTagName("path").item(index);
        String[] tokens = path.getAttribute("d").split("\\s+");
        assertEquals(x, Double.parseDouble(tokens[1]));
        assertEquals(y, Double.parseDouble(tokens[2]));
    }
}
