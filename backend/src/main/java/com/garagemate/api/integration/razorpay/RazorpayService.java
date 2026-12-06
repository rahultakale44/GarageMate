package com.garagemate.api.integration.razorpay;

import com.garagemate.api.exception.ApiException;
import com.razorpay.Order;
import com.razorpay.Payment;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.Utils;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/**
 * Razorpay integration service.
 *
 * razorpayClient is null when credentials are not configured (blank env vars).
 * All methods that require the client throw ApiException.serviceUnavailable so
 * callers receive HTTP 503 with a consistent JSON error body rather than a
 * NullPointerException or a 500.
 *
 * Methods used for signature/HMAC verification (verifySignature,
 * verifyWebhookSignature) do not need the client and work independently.
 */
@Slf4j
@Service
public class RazorpayService {

    /** Null when Razorpay credentials are absent or blank — injected via @Nullable. */
    private final RazorpayClient razorpayClient;

    @Autowired
    public RazorpayService(@Nullable RazorpayClient razorpayClient) {
        this.razorpayClient = razorpayClient;
    }

    @Value("${app.razorpay.key-secret:}")
    private String keySecret;

    @Value("${app.razorpay.webhook-secret:}")
    private String webhookSecret;

    // ── Availability guard ────────────────────────────────────────────────────

    /**
     * Returns whether the Razorpay client is available (credentials configured).
     * Useful for callers that want to surface a helpful error before attempting
     * an operation.
     */
    public boolean isConfigured() {
        return razorpayClient != null;
    }

    // ── Operations requiring the live client ──────────────────────────────────

    /**
     * Creates a Razorpay order.
     *
     * @param amountInPaise  amount in smallest currency unit (paise for INR)
     * @param receiptId      unique receipt ID
     * @throws ApiException HTTP 503 when Razorpay is not configured
     * @throws ApiException HTTP 500 when the Razorpay API call fails
     */
    public Order createOrder(int amountInPaise, String receiptId) {
        requireClient();
        try {
            JSONObject options = new JSONObject();
            options.put("amount", amountInPaise);
            options.put("currency", "INR");
            options.put("receipt", receiptId);
            options.put("payment_capture", 1);

            Order order = razorpayClient.orders.create(options);
            log.info("Razorpay order created: id={} amount={}", order.get("id"), amountInPaise);
            return order;
        } catch (RazorpayException e) {
            log.error("Failed to create Razorpay order: {}", e.getMessage());
            throw ApiException.internal("Payment order creation failed");
        }
    }

    /**
     * Fetches the payment from the Razorpay API.
     *
     * @return the Payment, or null if the fetch fails (network/not-found).
     *         Returns null (not 503) so callers can distinguish "payment not found"
     *         from "Razorpay not configured" — callers check isConfigured() first.
     */
    public Payment fetchPayment(String razorpayPaymentId) {
        if (razorpayClient == null) return null;
        try {
            Payment rzpPayment = razorpayClient.payments.fetch(razorpayPaymentId);
            log.debug("Fetched Razorpay payment id={} status={}",
                    razorpayPaymentId, rzpPayment.get("status"));
            return rzpPayment;
        } catch (RazorpayException e) {
            log.error("Failed to fetch Razorpay payment id={}: {}", razorpayPaymentId, e.getMessage());
            return null;
        }
    }

    // ── Signature verification (no live client needed) ────────────────────────

    /**
     * Verifies the Razorpay payment signature using the official SDK utility.
     * Computes HMAC-SHA256(orderId + "|" + paymentId, keySecret).
     *
     * @return true if signature matches, false on any mismatch or error.
     */
    public boolean verifySignature(String orderId, String razorpayPaymentId, String signature) {
        try {
            JSONObject options = new JSONObject();
            options.put("razorpay_order_id", orderId);
            options.put("razorpay_payment_id", razorpayPaymentId);
            options.put("razorpay_signature", signature);

            boolean valid = Utils.verifyPaymentSignature(options, keySecret);
            if (!valid) {
                log.warn("Razorpay signature mismatch for orderId={}", orderId);
            }
            return valid;
        } catch (Exception e) {
            log.error("Razorpay signature verification error (not exposing details)");
            return false;
        }
    }

    /**
     * Verifies a Razorpay webhook signature.
     * Expected: HMAC-SHA256(rawBody, webhookSecret) == signature header value.
     * Uses the SEPARATE webhook secret, not the payment key secret.
     *
     * @return true if valid, false on mismatch, empty secret, or any error.
     */
    public boolean verifyWebhookSignature(String rawBody, String signature) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(
                    webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(rawBody.getBytes(StandardCharsets.UTF_8));
            String expected = HexFormat.of().formatHex(hash);
            boolean valid = expected.equals(signature);
            if (!valid) {
                log.warn("Razorpay webhook signature mismatch");
            }
            return valid;
        } catch (Exception e) {
            log.error("Razorpay webhook signature verification error");
            return false;
        }
    }

    // ── Internal helpers ──────────────────────────────────────────────────────

    /**
     * Throws HTTP 503 when the Razorpay client is not configured, so every
     * operation that needs the live client can call this in one line.
     */
    private void requireClient() {
        if (razorpayClient == null) {
            throw ApiException.serviceUnavailable(
                    "Payment processing is not available — Razorpay is not configured on this server");
        }
    }
}
