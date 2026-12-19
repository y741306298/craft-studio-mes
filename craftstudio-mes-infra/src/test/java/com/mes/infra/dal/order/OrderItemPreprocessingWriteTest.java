package com.mes.infra.dal.order;

import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.infra.dal.order.po.OrderItemPo;
import com.mongodb.client.result.UpdateResult;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderItemPreprocessingWriteTest {
    private final OrderItemRepositoryImp repository = new OrderItemRepositoryImp();
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final OrderItem item = new OrderItem();

    OrderItemPreprocessingWriteTest() {
        ReflectionTestUtils.setField(repository, "mongoTemplate", mongo);
        item.setId("000000000000000000000029");
        item.setOrderId("order");
        item.setOrderItemId("item-29");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "OPR-current")
    void statusWriteMatchesOriginalRequestAndDoesNotReplaceDocument(String requestId) {
        item.setPreprocessRequestId(requestId);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(OrderItemPo.class)))
                .thenReturn(UpdateResult.acknowledged(1, 0L, null));

        assertTrue(repository.markInProductionIfCurrent(item));

        var query = ArgumentCaptor.forClass(Query.class);
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(query.capture(), update.capture(), eq(OrderItemPo.class));
        assertEquals(new Document("_id", item.getId())
                .append("orderId", item.getOrderId())
                .append("orderItemId", item.getOrderItemId())
                .append("preprocessRequestId", requestId)
                .append("deleteAt", null)
                .append("status", new Document("$in", List.of("PENDING", "FAILED", "IN_PRODUCTION"))),
                query.getValue().getQueryObject());
        var changes = update.getValue().getUpdateObject();
        assertEquals(new Document("status", "IN_PRODUCTION"), changes.get("$set"));
        assertEquals(Set.of("failureReason"), changes.get("$unset", Document.class).keySet());
        assertTrue(changes.containsKey("$currentDate"));
        verifyNoMoreInteractions(mongo);
    }

    @Test
    void cancelledOrSupersededRequestCannotWriteStatusImagesOrNewToken() {
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(OrderItemPo.class)))
                .thenReturn(UpdateResult.acknowledged(0, 0L, null));
        assertFalse(repository.markInProductionIfCurrent(item));
        assertFalse(repository.markFailedIfCurrent(item, "late failure"));
        assertFalse(repository.updateMaskIfCurrent(item));
        assertFalse(repository.updateProductionImagesIfCurrent(item));
        assertFalse(repository.changePreprocessRequestIdIfCurrent(item, "next"));
        verify(mongo, times(5)).updateFirst(any(Query.class), any(Update.class), eq(OrderItemPo.class));
        verifyNoMoreInteractions(mongo);
    }
}
