package com.garagemate.api.config;

import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class RazorpayConfig {

    @Value("${app.razorpay.key-id:}")
    private String keyId;

    @Value("${app.razorpay.key-secret:}")
    private String keySecret;

    /**
     * Registers RazorpayClient only when both key-id and key-secret are non-blank.
     *
     * Important: Spring's @ConditionalOnProperty only checks that the property exists
     * and is non-null — it does NOT distinguish an empty string from a real value.
     * Because application.yml maps the env-var with an empty default
     * (key-id: ${RAZORPAY_KEY_ID:}), the property is always present, so we must
     * perform an explicit blank check here rather than relying on the annotation alone.
     *
     * When credentials are absent this method returns null, which is legal for a
     * @Bean method: Spring registers no bean of type RazorpayClient.
     * RazorpayService receives null via @Nullable constructor injection and
     * returns HTTP 503 from every payment operation rather than crashing.
     */
    @Bean
    public RazorpayClient razorpayClient() {
        if (keyId == null || keyId.isBlank() || keySecret == null || keySecret.isBlank()) {
            log.warn("Razorpay credentials not configured — payment features will be unavailable");
            return null;
        }
        try {
            RazorpayClient client = new RazorpayClient(keyId, keySecret);
            log.info("Razorpay configured — payment features enabled");
            return client;
        } catch (RazorpayException e) {
            // Credentials present but SDK rejected them (invalid format, network, etc.).
            // Log the reason without exposing credential values, then degrade gracefully.
            log.warn("Razorpay client initialization failed: {} — payment features will be unavailable",
                    e.getMessage());
            return null;
        }
    }
}
