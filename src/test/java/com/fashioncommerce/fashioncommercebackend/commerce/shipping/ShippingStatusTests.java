package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ShippingStatusTests {
    @ParameterizedTest
    @CsvSource({
            "ready_to_pick,CREATED", "picking,CREATED", "money_collect_picking,CREATED", "picked,PICKED_UP",
            "storing,IN_TRANSIT", "sorting,IN_TRANSIT", "transporting,IN_TRANSIT",
            "delivering,OUT_FOR_DELIVERY", "money_collect_delivering,OUT_FOR_DELIVERY", "delivered,DELIVERED",
            "delivery_fail,DELIVERY_FAILED", "waiting_to_return,RETURNING", "return,RETURNING",
            "return_transporting,RETURNING", "return_sorting,RETURNING", "returning,RETURNING",
            "return_fail,RETURNING", "returned,RETURNED", "cancel,CANCELLED", "exception,EXCEPTION",
            "lost,EXCEPTION", "damage,EXCEPTION", "scrap,EXCEPTION", "DELIVERED,DELIVERED", " Picked_Up ,PICKED_UP"
    })
    void normalizesEveryDocumentedGhnStatus(String raw, String expected) {
        assertThat(ShippingStatus.normalize(raw)).isEqualTo(expected);
    }

    @Test
    void unknownStatusIsNotGuessed() {
        assertThat(ShippingStatus.normalize("teleported")).isNull();
        assertThat(ShippingStatus.normalize(null)).isNull();
    }

    @ParameterizedTest
    @CsvSource({
            "CREATED,PICKED_UP,true", "PICKED_UP,IN_TRANSIT,true", "IN_TRANSIT,DELIVERED,true",
            "OUT_FOR_DELIVERY,DELIVERY_FAILED,true", "DELIVERY_FAILED,OUT_FOR_DELIVERY,true",
            "DELIVERY_FAILED,DELIVERED,true", "DELIVERY_FAILED,RETURNING,true", "RETURNING,RETURNED,true",
            "CREATED,CANCELLED,true", "EXCEPTION,DELIVERED,true",
            // replays, stale events and illegal jumps are ignored
            "IN_TRANSIT,IN_TRANSIT,false", "IN_TRANSIT,PICKED_UP,false", "DELIVERED,IN_TRANSIT,false",
            "DELIVERED,RETURNED,false", "PICKED_UP,CANCELLED,false", "RETURNING,DELIVERED,false",
            "RETURNED,DELIVERED,false", "CANCELLED,PICKED_UP,false", "CREATED,DELIVERY_FAILED,false"
    })
    void appliesOnlyForwardMoves(String current, String next, boolean allowed) {
        assertThat(ShippingStatus.canTransition(current, next)).isEqualTo(allowed);
    }
}
