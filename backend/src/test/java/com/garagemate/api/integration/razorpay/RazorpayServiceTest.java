package com.garagemate.api.integration.razorpay;

import com.garagemate.api.exception.ApiException;
import com.razorpay.Order;
import com.razorpay.Payment;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.Utils;
import org.json.JSONObject;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * Unit tests for RazorpayService — mocks the RazorpayClient SDK so no live
 * network call or real credentials are required.
 *
 * All tests are Mockito-only. No live Razorpay test-mode transactions
 * are performed here.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("RazorpayService")
class RazorpayServiceTest {

    // Mocking the sub-API objects within RazorpayClient
    @Mock private RazorpayClient           razorpayClient;
    @Mock private com.razorpay.OrderClient  ordersApi;
    @Mock private com.razorpay.PaymentClient paymentsApi;

    @InjectMocks private RazorpayService svc;

    // Test-safe placeholder values — not real credentials
    private static final String TEST_KEY_SECRET     = "test_secret_32_chars_placeholder!";
    private static final String TEST_WEBHOOK_SECRET = "test_webhook_secret_placeholder_x";

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(svc, "keySecret",     TEST_KEY_SECRET);
        ReflectionTestUtils.setField(svc, "webhookSecret", TEST_WEBHOOK_SECRET);
        // Wire the mock sub-API references that RazorpayClient exposes as public fields
        razorpayClient.orders   = ordersApi;
        razorpayClient.payments = paymentsApi;
    }

    // ── createOrder ───────────────────────────────────────────────────────────

    @Nested @DisplayName("createOrder")
    class CreateOrder {

        @Test @DisplayName("calls Razorpay SDK and returns Order on success")
        void successfulOrderCreation() throws Exception {
            JSONObject orderJson = new JSONObject()
                    .put("id", "order_test_abc")
                    .put("amount", 9900)
                    .put("currency", "INR")
                    .put("receipt", "booking_100_1234567890");
            Order mockOrder = new Order(orderJson);

            given(ordersApi.create(any(JSONObject.class))).willReturn(mockOrder);

            Order result = svc.createOrder(9900, "booking_100_1234567890");

            assertThat((String) result.get("id")).isEqualTo("order_test_abc");
            assertThat(((Number) result.get("amount")).intValue()).isEqualTo(9900);
            assertThat((String) result.get("currency")).isEqualTo("INR");

            // Verify the SDK was called with correct parameters
            verify(ordersApi).create(argThat(opts ->
                    opts.getInt("amount") == 9900
                    && "INR".equals(opts.getString("currency"))
                    && opts.getInt("payment_capture") == 1));
        }

        @Test @DisplayName("throws ApiException.internal when Razorpay API fails")
        void sdkFailureThrowsInternal() throws Exception {
            given(ordersApi.create(any())).willThrow(new RazorpayException("Network error"));

            assertThatThrownBy(() -> svc.createOrder(9900, "receipt_1"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Payment order creation failed");
        }
        @Test @DisplayName("receipt is passed through to the SDK unchanged")
        void receiptPassedThrough() throws Exception {
            String receipt = "sub_DRIVER_PRO_1_1700000000000";
            JSONObject orderJson = new JSONObject()
                    .put("id", "order_sub_xyz").put("amount", 19900)
                    .put("currency", "INR").put("receipt", receipt);
            given(ordersApi.create(any())).willReturn(new Order(orderJson));

            svc.createOrder(19900, receipt);

            verify(ordersApi).create(argThat(opts ->
                    receipt.equals(opts.getString("receipt"))));
        }

        @Test @DisplayName("SUBSCRIPTION_PAYMENT: 199 INR = 19900 paise is passed correctly")
        void subscriptionAmountInPaise() throws Exception {
            JSONObject orderJson = new JSONObject()
                    .put("id", "order_sub").put("amount", 19900).put("currency", "INR");
            given(ordersApi.create(any())).willReturn(new Order(orderJson));

            Order result = svc.createOrder(19900, "sub_DRIVER_PRO_1_ts");

            assertThat(((Number) result.get("amount")).intValue()).isEqualTo(19900);
            verify(ordersApi).create(argThat(o -> o.getInt("amount") == 19900));
        }

        @Test @DisplayName("FINAL_SERVICE_PAYMENT: 2099 INR = 209900 paise")
        void finalPaymentAmountInPaise() throws Exception {
            JSONObject orderJson = new JSONObject()
                    .put("id", "order_final").put("amount", 209900).put("currency", "INR");
            given(ordersApi.create(any())).willReturn(new Order(orderJson));

            Order result = svc.createOrder(209900, "final_100_ts");

            assertThat(((Number) result.get("amount")).intValue()).isEqualTo(209900);
            verify(ordersApi).create(argThat(o -> o.getInt("amount") == 209900));
        }
    }

    // ── verifySignature ───────────────────────────────────────────────────────

    @Nested @DisplayName("verifySignature")
    class VerifySignature {

        @Test @DisplayName("delegates to Utils.verifyPaymentSignature and returns true on match")
        void validSignatureReturnsTrue() {
            try (MockedStatic<Utils> utils = mockStatic(Utils.class)) {
                utils.when(() -> Utils.verifyPaymentSignature(any(), any()))
                        .thenReturn(true);

                boolean result = svc.verifySignature("order_abc", "pay_xyz", "sig_valid");

                assertThat(result).isTrue();
                utils.verify(() -> Utils.verifyPaymentSignature(
                        argThat(opts ->
                                "order_abc".equals(opts.getString("razorpay_order_id"))
                                && "pay_xyz".equals(opts.getString("razorpay_payment_id"))
                                && "sig_valid".equals(opts.getString("razorpay_signature"))),
                        eq(TEST_KEY_SECRET)));
            }
        }

        @Test @DisplayName("returns false on signature mismatch")
        void invalidSignatureReturnsFalse() {
            try (MockedStatic<Utils> utils = mockStatic(Utils.class)) {
                utils.when(() -> Utils.verifyPaymentSignature(any(), any()))
                        .thenReturn(false);

                boolean result = svc.verifySignature("order_abc", "pay_xyz", "wrong_sig");

                assertThat(result).isFalse();
            }
        }

        @Test @DisplayName("returns false and does not throw when Utils throws")
        void utilsExceptionReturnsFalse() {
            try (MockedStatic<Utils> utils = mockStatic(Utils.class)) {
                utils.when(() -> Utils.verifyPaymentSignature(any(), any()))
                        .thenThrow(new RuntimeException("internal error"));

                boolean result = svc.verifySignature("order_abc", "pay_xyz", "sig");

                assertThat(result).isFalse();
            }
        }

        @Test @DisplayName("keySecret is used (not webhook secret) for payment verification")
        void usesKeySecretNotWebhookSecret() {
            try (MockedStatic<Utils> utils = mockStatic(Utils.class)) {
                utils.when(() -> Utils.verifyPaymentSignature(any(), eq(TEST_KEY_SECRET)))
                        .thenReturn(true);
                utils.when(() -> Utils.verifyPaymentSignature(any(), eq(TEST_WEBHOOK_SECRET)))
                        .thenReturn(false);

                boolean result = svc.verifySignature("order_abc", "pay_xyz", "sig");

                assertThat(result).isTrue();
            }
        }
    }

    // ── fetchPayment ──────────────────────────────────────────────────────────

    @Nested @DisplayName("fetchPayment")
    class FetchPayment {

        @Test @DisplayName("returns Payment on successful fetch")
        void successfulFetch() throws Exception {
            JSONObject payJson = new JSONObject()
                    .put("id", "pay_abc123")
                    .put("status", "captured")
                    .put("order_id", "order_xyz")
                    .put("amount", 9900)
                    .put("currency", "INR");
            Payment mockPayment = new Payment(payJson);

            given(paymentsApi.fetch("pay_abc123")).willReturn(mockPayment);

            Payment result = svc.fetchPayment("pay_abc123");

            assertThat(result).isNotNull();
            assertThat((String) result.get("status")).isEqualTo("captured");
            assertThat((String) result.get("order_id")).isEqualTo("order_xyz");
        }

        @Test @DisplayName("returns null when Razorpay API throws (gateway unavailable)")
        void sdkExceptionReturnsNull() throws Exception {
            given(paymentsApi.fetch("pay_bad")).willThrow(new RazorpayException("Not found"));

            Payment result = svc.fetchPayment("pay_bad");

            assertThat(result).isNull();
        }

        @Test @DisplayName("returns null for invalid/unknown payment ID")
        void unknownPaymentIdReturnsNull() throws Exception {
            given(paymentsApi.fetch("pay_unknown"))
                    .willThrow(new RazorpayException("The id provided does not exist"));

            Payment result = svc.fetchPayment("pay_unknown");

            assertThat(result).isNull();
        }

        @Test @DisplayName("captured payment has correct amount in paise")
        void capturedAmountInPaise() throws Exception {
            JSONObject payJson = new JSONObject()
                    .put("id", "pay_sub_abc")
                    .put("status", "captured")
                    .put("order_id", "order_sub_xyz")
                    .put("amount", 19900)
                    .put("currency", "INR");
            given(paymentsApi.fetch("pay_sub_abc")).willReturn(new Payment(payJson));

            Payment result = svc.fetchPayment("pay_sub_abc");

            assertThat(((Number) result.get("amount")).intValue()).isEqualTo(19900);
        }
    }

    // ── verifyWebhookSignature ────────────────────────────────────────────────

    @Nested @DisplayName("verifyWebhookSignature")
    class VerifyWebhookSignature {

        /**
         * Computes the expected HMAC-SHA256 for a known body+secret,
         * matching what Razorpay sends as X-Razorpay-Signature.
         */
        private String computeExpectedHmac(String body, String secret) throws Exception {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(
                    secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        }

        @Test @DisplayName("valid webhook signature returns true")
        void validSignatureReturnsTrue() throws Exception {
            String rawBody = "{\"event\":\"payment.captured\",\"payload\":{}}";
            String validSig = computeExpectedHmac(rawBody, TEST_WEBHOOK_SECRET);

            boolean result = svc.verifyWebhookSignature(rawBody, validSig);

            assertThat(result).isTrue();
        }

        @Test @DisplayName("tampered body invalidates signature")
        void tamperedBodyReturnsFalse() throws Exception {
            String originalBody = "{\"event\":\"payment.captured\",\"payload\":{}}";
            String validSig = computeExpectedHmac(originalBody, TEST_WEBHOOK_SECRET);
            String tamperedBody = "{\"event\":\"payment.captured\",\"payload\":{\"extra\":1}}";

            boolean result = svc.verifyWebhookSignature(tamperedBody, validSig);

            assertThat(result).isFalse();
        }

        @Test @DisplayName("wrong signature string returns false")
        void wrongSignatureReturnsFalse() {
            String rawBody = "{\"event\":\"payment.captured\"}";
            boolean result = svc.verifyWebhookSignature(rawBody, "completely_wrong_sig");
            assertThat(result).isFalse();
        }

        @Test @DisplayName("empty webhook secret causes exception → returns false safely")
        void emptyWebhookSecretReturnsFalse() {
            ReflectionTestUtils.setField(svc, "webhookSecret", "");
            String rawBody = "{\"event\":\"payment.captured\"}";

            // Empty key causes Mac.init to throw → caught and returns false
            boolean result = svc.verifyWebhookSignature(rawBody, "any_sig");
            assertThat(result).isFalse();
        }

        @Test @DisplayName("wrong webhook secret (not key-secret) returns false")
        void wrongSecretReturnsFalse() throws Exception {
            String rawBody = "{\"event\":\"payment.captured\"}";
            // Sign with key-secret (wrong — should use webhook-secret)
            String wrongSig = computeExpectedHmac(rawBody, TEST_KEY_SECRET);

            boolean result = svc.verifyWebhookSignature(rawBody, wrongSig);

            // webhook secret ≠ key secret → mismatch → false
            assertThat(result).isFalse();
        }

        @Test @DisplayName("payment.captured event signature verified correctly")
        void capturedEventSignatureVerified() throws Exception {
            String capturedBody = """
                {"event":"payment.captured","payload":{"payment":{"entity":
                {"id":"pay_sub_abc","order_id":"order_sub_xyz","amount":19900,"currency":"INR"}}}}
                """;
            String validSig = computeExpectedHmac(capturedBody, TEST_WEBHOOK_SECRET);

            boolean result = svc.verifyWebhookSignature(capturedBody, validSig);

            assertThat(result).isTrue();
        }
    }

    // ── Unconfigured client (no credentials) ─────────────────────────────────

    /**
     * Tests the behaviour when RazorpayConfig returns null (blank env vars).
     * RazorpayService receives a null client via @Nullable constructor injection.
     * All operations requiring the live client must throw HTTP 503, not NPE.
     */
    @Nested @DisplayName("Unconfigured client (null RazorpayClient)")
    class UnconfiguredClient {

        private RazorpayService unconfiguredSvc;

        @BeforeEach
        void setUp() {
            // Explicitly pass null to simulate absent credentials
            unconfiguredSvc = new RazorpayService(null);
            ReflectionTestUtils.setField(unconfiguredSvc, "keySecret",     TEST_KEY_SECRET);
            ReflectionTestUtils.setField(unconfiguredSvc, "webhookSecret", TEST_WEBHOOK_SECRET);
        }

        @Test @DisplayName("isConfigured() returns false when client is null")
        void isConfiguredReturnsFalse() {
            assertThat(unconfiguredSvc.isConfigured()).isFalse();
        }

        @Test @DisplayName("createOrder throws HTTP 503 when client is null")
        void createOrderThrows503() {
            assertThatThrownBy(() -> unconfiguredSvc.createOrder(9900, "receipt_1"))
                    .isInstanceOf(ApiException.class)
                    .satisfies(ex -> {
                        ApiException apiEx = (ApiException) ex;
                        assertThat(apiEx.getStatus().value()).isEqualTo(503);
                        assertThat(apiEx.getMessage()).contains("not configured");
                    });
        }

        @Test @DisplayName("fetchPayment returns null (not 503) when client is null")
        void fetchPaymentReturnsNullNotException() {
            // fetchPayment null-returns rather than throwing so callers can distinguish
            // "gateway unavailable" from "payment not found" at a higher level.
            assertThatCode(() -> {
                Payment result = unconfiguredSvc.fetchPayment("pay_abc");
                assertThat(result).isNull();
            }).doesNotThrowAnyException();
        }

        @Test @DisplayName("verifySignature works without a live client (uses keySecret only)")
        void verifySignatureWorksWithoutClient() {
            try (MockedStatic<Utils> utils = mockStatic(Utils.class)) {
                utils.when(() -> Utils.verifyPaymentSignature(any(), any())).thenReturn(true);
                // Should not throw even though client is null
                boolean result = unconfiguredSvc.verifySignature("order_x", "pay_x", "sig_x");
                assertThat(result).isTrue();
            }
        }

        @Test @DisplayName("verifyWebhookSignature works without a live client")
        void verifyWebhookSignatureWorksWithoutClient() throws Exception {
            String body = "{\"event\":\"payment.captured\"}";
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(TEST_WEBHOOK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String validSig = HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));

            boolean result = unconfiguredSvc.verifyWebhookSignature(body, validSig);
            assertThat(result).isTrue();
        }
    }

    // ── Integration-level correctness: amount/currency invariants ─────────────

    @Nested @DisplayName("Amount and currency invariants")
    class AmountInvariants {

        @Test @DisplayName("booking fee: 99 INR = 9900 paise")
        void bookingFeeConversion() throws Exception {
            int bookingFeePaise = new java.math.BigDecimal("99.00")
                    .multiply(java.math.BigDecimal.valueOf(100)).intValueExact();
            assertThat(bookingFeePaise).isEqualTo(9900);

            JSONObject orderJson = new JSONObject()
                    .put("id", "order_booking").put("amount", 9900).put("currency", "INR");
            given(ordersApi.create(any())).willReturn(new Order(orderJson));

            Order result = svc.createOrder(bookingFeePaise, "booking_100_ts");
            assertThat(((Number) result.get("amount")).intValue()).isEqualTo(9900);
        }

        @Test @DisplayName("DRIVER_PRO annual: 1999 INR = 199900 paise")
        void driverProAnnualConversion() throws Exception {
            int paise = new java.math.BigDecimal("1999.00")
                    .multiply(java.math.BigDecimal.valueOf(100)).intValueExact();
            assertThat(paise).isEqualTo(199900);

            JSONObject orderJson = new JSONObject()
                    .put("id", "order_annual").put("amount", 199900).put("currency", "INR");
            given(ordersApi.create(any())).willReturn(new Order(orderJson));

            Order result = svc.createOrder(paise, "sub_DRIVER_PRO_annual_ts");
            assertThat(((Number) result.get("amount")).intValue()).isEqualTo(199900);
        }

        @Test @DisplayName("PARTNER_BUSINESS annual: 14999 INR = 1499900 paise")
        void partnerBusinessAnnualConversion() throws Exception {
            int paise = new java.math.BigDecimal("14999.00")
                    .multiply(java.math.BigDecimal.valueOf(100)).intValueExact();
            assertThat(paise).isEqualTo(1499900);

            JSONObject orderJson = new JSONObject()
                    .put("id", "order_biz_annual").put("amount", 1499900).put("currency", "INR");
            given(ordersApi.create(any())).willReturn(new Order(orderJson));

            Order result = svc.createOrder(paise, "sub_PARTNER_BUSINESS_annual_ts");
            assertThat(((Number) result.get("amount")).intValue()).isEqualTo(1499900);
        }
    }
}
