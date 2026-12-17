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
    void usesEveryPlacementOnceAndAddsTenInExpandedCoordinates() throws IOException {
        String svg = """
                <svg xmlns="http://www.w3.org/2000/svg">
                    <g id="part" data-cell-y="-10" data-cell-height="10" transform="matrix(1 0 0 1 0 900)">
                        <g id="internal" data-cell-y="50" data-cell-height="30"/>
                    </g>
                    <g id="part" data-cell-y="10" data-cell-height="10"/>
                    <g id="same-row" data-cell-y="10" data-cell-height="10"/>
                    <g id="forme-base" data-cell-y="1" data-cell-height="100"/>
                    <g data-cell-y="1" data-cell-height="100"/>
                    <g id="missing-height" y="1"/>
                </svg>
                """;
        // 上扩后第一行上下边为 10 和 20，第二行上下边为 30 和 40。
        assertEquals(Set.of(10d, 15d, 35d), references(svg));
    }

    @Test
    void resolvesMatrixTranslationSvgDimensionsAndTransformedOutlines() throws IOException {
        String svg = """
                <svg>
                    <g id="matrix" transform="matrix(1, 0, 0, 1, 0, 45)" height="5"/>
                    <svg id="child" y="100mm" height="20mm"/>
                    <g id="outline" transform="translate(0 200)">
                        <g transform="matrix(1 0 0 1 0 10)"><rect width="20" height="10"/></g>
                        <path d="M0 40 h20 v10 h-20 Z"/>
                    </g>
                </svg>
                """;
        assertEquals(Set.of(10d, 67.5d, 130d, 250d), references(svg));
    }

    @Test
    void fixedReferenceRemainsWhenThereAreNoIds() throws IOException {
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
                    <g id="same-as-fixed" y="-15" height="10"/>
                </svg>
                """;
        assertEquals(Set.of(10d, 160d, 240d), references(svg));
    }

    @Test
    void placesPairedBlocksAtSeventyAndNinetyBelowEachReference() throws IOException {
        String svg = """
                <svg>
                    <g id="first" data-forme="true" data-cell-y="0" data-cell-height="20">
                        <rect x="8" y="0" width="100" height="600"/>
                    </g>
                    <g id="second" data-cell-y="100" data-cell-height="11"/>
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
        // 10+90 和 30+70 重合，125.5 保留到计算 B 时再取整。末行只有 C 在版内。
        List<Integer> bRows = List.of(80, 100, 120, 196, 216);
        assertEquals(bRows, rowsAt(result, 16));
        assertEquals(bRows, rowsAt(result, 226));
        assertEquals(List.of(105), rowsAt(result, 0));
        assertEquals(List.of(0), rowsAt(result, 13));
        assertEquals(List.of(0), rowsAt(result, 236));
    }

    private List<Integer> rowsAt(FormeLayoutBuildResult result, int x) {
        return result.getMarks().stream()
                .filter(mark -> mark.getPosition().getX() == x)
                .map(mark -> mark.getPosition().getY())
                .sorted().toList();
    }
}
