package com.garagemate.api.integration.razorpay;

import com.garagemate.api.exception.ApiException;
import com.razorpay.Order;
import com.razorpay.Payment;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.Utils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/**
 * Razorpay integration service.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RazorpayService {

    private final RazorpayClient razorpayClient;

    @Value("${app.razorpay.key-secret}")
    private String keySecret;

    @Value("${app.razorpay.webhook-secret:}")
    private String webhookSecret;

    /**
     * Creates a Razorpay order.
     *
     * @param amountInPaise  amount in smallest currency unit (paise for INR)
     * @param receiptId      unique receipt ID
     */
    public Order createOrder(int amountInPaise, String receiptId) {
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
     * Verifies the Razorpay payment signature using the official SDK utility.
     * Uses Utils.verifyPaymentSignature which computes HMAC-SHA256(orderId|paymentId, secret).
     *
     * @return true if signature is valid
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
     * Fetches the payment from Razorpay API and returns its status.
     * Used after signature verification to confirm the payment is CAPTURED.
     *
     * Returned fields of interest:
     *   status: "captured" | "authorized" | "failed" | "created"
     *   amount: int (paise)
     *   currency: String
     *   order_id: String
     *
     * @return the Payment entity, or null if the fetch fails
     */
    public Payment fetchPayment(String razorpayPaymentId) {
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

    /**
     * Verifies a Razorpay webhook signature.
     * Signature = HMAC-SHA256(rawBody, webhookSecret).
     * Uses the SEPARATE webhook secret, not the payment key secret.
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
}