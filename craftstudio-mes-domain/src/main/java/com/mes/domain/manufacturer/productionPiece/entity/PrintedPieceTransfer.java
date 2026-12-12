package com.mes.domain.manufacturer.productionPiece.entity;

import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;

/** 整版报备时按读取到的节点数量和工件版本做条件写入。 */
public record PrintedPieceTransfer(String pieceId, Long revision, int quantity, int printing, Integer packing) {
    public static final String PRINTING = "NODE_PRINTING_IN_PROGRESS";
    public static final String PACKING = "NODE_PENDING_PACKING";

    public static PrintedPieceTransfer prepare(ProductionPiece piece, int quantity) {
        Integer printing = node(piece, PRINTING).getPieceQuantity();
        Integer packing = node(piece, PACKING).getPieceQuantity();
        if (quantity <= 0 || printing == null || printing < quantity) {
            throw new IllegalArgumentException("工件打印中数量不足：" + piece.getId());
        }
        int after = Math.addExact(packing == null ? 0 : packing, quantity);
        if (piece.getQuantity() != null && after > piece.getQuantity()) {
            throw new IllegalArgumentException("待打包数量超出工件总数：" + piece.getId());
        }
        return new PrintedPieceTransfer(piece.getId(), piece.getPackagingRevision(), quantity, printing, packing);
    }

    private static ProcedureFlowNode node(ProductionPiece piece, String nodeId) {
        if (piece.getProcedureFlow() == null || piece.getProcedureFlow().getNodes() == null) {
            throw new IllegalArgumentException("工件缺少工艺路线：" + piece.getId());
        }
        return piece.getProcedureFlow().getNodes().stream()
                .filter(node -> node != null && nodeId.equals(node.getNodeId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("工件缺少节点 " + nodeId + "，工件 ID " + piece.getId()));
    }

    public int remaining() {
        return printing - quantity;
    }

    public int pendingPacking() {
        return (packing == null ? 0 : packing) + quantity;
    }
}
