package com.mes.application.command.typesetting.layout;

import com.mes.application.command.graphics.RemotePng;
import com.mes.application.command.graphics.SvgResourceReader;
import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LiuduLayoutBuildServiceTest {
    private final LiuduLayoutBuildService service = new LiuduLayoutBuildService(new OssTagUploadService(null)) {
        @Override
        protected RemotePng createBlackPng(int width, int height) {
            return new RemotePng("test", width + "x" + height);
        }
    };

    private Set<Double> references(String svg) throws IOException {
        return SvgResourceReader.scanXml(new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)),
                service::readReferenceYs);
    }

    @Test
    void usesMidpointOfTheTwentyMillimeterGapNotCellCenters() throws IOException {
        String svg = """
                <svg xmlns="http://www.w3.org/2000/svg">
                    <g id="part" data-cell-y="120" data-cell-height="100"/>
                    <g id="part" data-cell-y="0" data-cell-height="100" transform="matrix(1 0 0 1 0 900)">
                        <g id="internal" data-cell-y="100" data-cell-height="20"/>
                    </g>
                    <g id="same-row" data-cell-y="0" data-cell-height="80"/>
                    <g id="forme-base" data-cell-y="0" data-cell-height="220"/>
                    <g data-cell-y="100" data-cell-height="20"/>
                    <g id="missing-height" y="100"/>
                </svg>
                """;
        // 上扩后前一行底边为 120、后一行顶边为 140。只取间隔中线 130 及顶部固定值 10。
        assertEquals(Set.of(10d, 130d), references(svg));
    }

    @Test
    void mergesOverlappingAndTouchingRowsAndUsesTheActualGap() throws IOException {
        String svg = """
                <svg>
                    <g id="first" y="0" height="60"/>
                    <g id="overlap" y="30" height="80"/>
                    <g id="short" y="50" height="10"/>
                    <g id="touching" y="110" height="10"/>
                    <g id="second" y="130" height="100"/>
                </svg>
                """;
        assertEquals(Set.of(10d, 145d), references(svg));
    }

    @Test
    void resolvesMatrixTranslationSvgDimensionsAndTransformedOutlines() throws IOException {
        String svg = """
                <svg>
                    <g id="matrix" transform="matrix(1, 0, 0, 1, 0, 45)" height="5"/>
                    <svg id="child" y="70mm" height="120mm"/>
                    <g id="outline" transform="translate(0 200)">
                        <g transform="matrix(1 0 0 1 0 10)"><rect width="20" height="10"/></g>
                        <path d="M0 40 h20 v10 h-20 Z"/>
                    </g>
                </svg>
                """;
        assertEquals(Set.of(10d, 80d, 220d), references(svg));
    }

    @Test
    void onlyFixedReferenceRemainsWithoutTwoRows() throws IOException {
        assertEquals(Set.of(10d), references("<svg><g id='only' y='0' height='100'/></svg>"));
        assertEquals(Set.of(10d), references("<svg><g data-forme='true'/></svg>"));
    }

    @Test
    void transformsEachChildSvgBeforeAddingTheMargin() throws IOException {
        String svg = """
                <svg>
                    <svg id="scaled" y="10" height="20" transform="matrix(1 0 0 2 0 100)"/>
                    <g id="rotated" transform="matrix(0 1 -1 0 100 200)">
                        <rect x="10" y="30" width="20" height="50"/>
                    </g>
                </svg>
                """;
        assertEquals(Set.of(10d, 205d), references(svg));
    }

    @Test
    void placesPairedBlocksAtSeventyAndNinetyBelowEachReference() throws IOException {
        String svg = """
                <svg>
                    <g id="first" data-forme="true" data-cell-y="0" data-cell-height="100.5">
                        <rect x="8" y="0" width="100" height="600"/>
                    </g>
                    <g id="second" data-cell-y="120.5" data-cell-height="449.5"/>
                    <g id="last" data-cell-y="590" data-cell-height="10"/>
                </svg>
                """;
        TypesettingElement element = new TypesettingElement();
        element.setGridLines(new TypesettingElement.GridLines(List.of(), List.of(400d)));
        TypesettingInfo info = new TypesettingInfo();
        info.setElement(element);
        FormeBuildContext context = new FormeBuildContext();
        context.setTypesettingInfo(info);
        context.setBusinessId("test");
        context.setNestedWidth(BigDecimal.valueOf(200));
        context.setNestedHeight(BigDecimal.valueOf(600));

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/nested.svg", exchange -> {
            try (exchange) {
                byte[] content = svg.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, content.length);
                exchange.getResponseBody().write(content);
            }
        });
        server.start();
        FormeLayoutBuildResult result;
        try {
            element.setNestedSvg("http://127.0.0.1:" + server.getAddress().getPort() + "/nested.svg");
            result = service.build(context);
        } finally {
            server.stop(0);
        }

        assertEquals(20, result.getMargin().getTop());
        assertEquals(List.of(400d), element.getGridLines().getYs());
        // 间隔中线为 130.5 和 600，前者在计算 B 时取整，后者只有 C 在版内。
        List<Integer> bRows = List.of(80, 100, 201, 221);
        assertEquals(bRows, rowsAt(result, 16));
        assertEquals(bRows, rowsAt(result, 226));
        // 行间 C 为 600 - 510，底部 C 为 (600 + 20) - 510。
        assertEquals(List.of(90, 110), rowsAt(result, 0));
        assertEquals(List.of(0), rowsAt(result, 13));
        assertEquals(List.of(0), rowsAt(result, 236));
    }

    @Test
    void placesBottomCWithoutRowGapsOnlyWhenTheExpandedBoardIsTallEnough() {
        FormeBuildContext context = new FormeBuildContext();
        context.setBusinessId("test");
        context.setNestedWidth(BigDecimal.valueOf(200));
        context.setNestedHeight(BigDecimal.valueOf(600));
        assertEquals(List.of(110), rowsAt(service.build(context), 0));
        context.setNestedHeight(BigDecimal.valueOf(490));
        assertEquals(List.of(0), rowsAt(service.build(context), 0));
        context.setNestedHeight(new BigDecimal("489.9"));
        assertEquals(List.of(), rowsAt(service.build(context), 0));
    }

    private List<Integer> rowsAt(FormeLayoutBuildResult result, int x) {
        return result.getMarks().stream()
                .filter(mark -> mark.getPosition().getX() == x)
                .map(mark -> mark.getPosition().getY())
                .sorted().toList();
    }
}
