package com.fashioncommerce.fashioncommercebackend.commerce.payment.vietqr;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.*;
import tools.jackson.databind.json.JsonMapper;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Direct controller contracts: no Spring context, web server or database. */
class SePayControllerTests {
    private static ValidatorFactory validators;
    private final SePayWebhookAuth auth=mock(SePayWebhookAuth.class);
    private final VietQrPaymentService service=mock(VietQrPaymentService.class);
    private VietQrController controller;
    @BeforeAll static void startValidator() { validators=Validation.buildDefaultValidatorFactory(); }
    @AfterAll static void closeValidator() { validators.close(); }
    @BeforeEach void setUp() { controller=new VietQrController(auth,service,JsonMapper.builder().build(),validators.getValidator()); }
    private byte[] body(String amount) {
        return ("{\"id\":92704,\"gateway\":\"MBBank\",\"accountNumber\":\"0123456789\",\"code\":null,\"content\":\"FC0123456789ABCDEF0123\",\"transferType\":\"in\",\"transferAmount\":"+amount+",\"referenceCode\":\"FT-1\"}").getBytes(StandardCharsets.UTF_8);
    }
    @Test void parsesOfficialWebhookFieldsAndAcknowledgesWithExactSuccessEnvelope() {
        byte[] raw=body("159000");
        assertThat(controller.test("timestamp","signature",raw)).isEqualTo(Map.of("success",true));
        var sequence=inOrder(auth,service);
        sequence.verify(auth).verify(VietQrProperties.Environment.SANDBOX,"timestamp","signature",raw);
        sequence.verify(service).receive(new VietQrPaymentService.Transfer("SANDBOX:92704",null,"0123456789",159000,"C","FC0123456789ABCDEF0123","SANDBOX","MBBank"));
    }
    @Test void liveEndpointDoesNotTreatTestEventsAsLiveWithoutTheirOwnAuthentication() {
        byte[] raw=body("159000");
        doThrow(new IllegalArgumentException("wrong live secret")).when(auth).verify(eq(VietQrProperties.Environment.PRODUCTION),any(),any(),any());
        assertThatThrownBy(()->controller.live("timestamp","test-signature",raw)).hasMessageContaining("live secret");
        verifyNoInteractions(service);
    }
    @Test void fractionalAmountsAreNotTruncatedIntoAValidPayment() {
        assertThatThrownBy(()->controller.test("timestamp","signature",body("159000.9"))).hasMessageContaining("payload");
        verifyNoInteractions(service);
    }
    @Test void negativeAndZeroAmountsAreRejectedBeforeThePaymentService() {
        for(String amount:new String[]{"-1","0"}) assertThatThrownBy(()->controller.test("timestamp","signature",body(amount))).hasMessageContaining("payload");
        verifyNoInteractions(service);
    }
}
