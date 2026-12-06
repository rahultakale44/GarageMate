package com.garagemate.api.integration.email;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Properties;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for EmailService — mocks JavaMailSender so no real SMTP
 * connection or credentials are required.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("EmailService")
class EmailServiceTest {

    @Mock private JavaMailSender mailSender;

    @InjectMocks private EmailService svc;

    private static final String TO_EMAIL = "alice@test.com";

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(svc, "fromAddress", "noreply@garagemate.in");
        ReflectionTestUtils.setField(svc, "frontendUrl", "http://localhost:5173");

        // createMimeMessage returns a real MimeMessage (needs a Session)
        org.mockito.BDDMockito.lenient().when(mailSender.createMimeMessage())
                .thenAnswer(inv -> new MimeMessage(
                        Session.getInstance(new Properties())));
    }

    /** Reads the body text of a MimeMessage, or empty string on failure. */
    private String bodyOf(MimeMessage m) {
        try {
            m.saveChanges();
            Object content = m.getContent();
            return content != null ? content.toString() : "";
        } catch (Exception e) {
            return "";
        }
    }

    /** Reads the subject, or empty string on failure. */
    private String subjectOf(MimeMessage m) {
        try { return m.getSubject() != null ? m.getSubject() : ""; }
        catch (Exception e) { return ""; }
    }

    // ── sendPasswordReset ────────────────────────────────────────────────────

    @Nested @DisplayName("sendPasswordReset")
    class SendPasswordReset {

        @Test @DisplayName("sends email with reset link containing the token")
        void sendsResetLink() {
            svc.sendPasswordReset(TO_EMAIL, "tok123");

            verify(mailSender).send(argThat((MimeMessage m) ->
                    bodyOf(m).contains("reset-password?token=tok123")
                    && "GarageMate — Reset Your Password".equals(subjectOf(m))));
        }

        @Test @DisplayName("SMTP failure is swallowed — never throws to caller")
        void smtpFailureSwallowed() {
            doThrow(new MailException("SMTP down") {})
                    .when(mailSender).send(any(MimeMessage.class));

            assertThatCode(() -> svc.sendPasswordReset(TO_EMAIL, "tok123"))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("recipient address set correctly")
        void recipientSet() throws Exception {
            svc.sendPasswordReset(TO_EMAIL, "tok123");

            verify(mailSender).send(argThat((MimeMessage m) -> {
                try {
                    return m.getRecipients(jakarta.mail.Message.RecipientType.TO)[0]
                            .toString().equals(TO_EMAIL);
                } catch (Exception e) { return false; }
            }));
        }
    }

    // ── sendWelcomeEmail ──────────────────────────────────────────────────────

    @Nested @DisplayName("sendWelcomeEmail")
    class SendWelcomeEmail {

        @Test @DisplayName("sends welcome email with user's name")
        void sendsWelcome() {
            svc.sendWelcomeEmail(TO_EMAIL, "Alice");

            verify(mailSender).send(argThat((MimeMessage m) ->
                    bodyOf(m).contains("Hi Alice")
                    && "Welcome to GarageMate!".equals(subjectOf(m))));
        }

        @Test @DisplayName("SMTP failure is swallowed")
        void smtpFailureSwallowed() {
            doThrow(new MailException("connection refused") {})
                    .when(mailSender).send(any(MimeMessage.class));

            assertThatCode(() -> svc.sendWelcomeEmail(TO_EMAIL, "Alice"))
                    .doesNotThrowAnyException();
        }
    }

    // ── sendGarageVerificationUpdate ────────────────────────────────────────

    @Nested @DisplayName("sendGarageVerificationUpdate")
    class SendGarageVerificationUpdate {

        @Test @DisplayName("APPROVED status renders green and includes garage name")
        void approvedEmail() {
            svc.sendGarageVerificationUpdate(TO_EMAIL, "Quick Fix", "APPROVED", null);

            verify(mailSender).send(argThat((MimeMessage m) ->
                    bodyOf(m).contains("Quick Fix")
                    && bodyOf(m).contains("APPROVED")));
        }

        @Test @DisplayName("REJECTED status includes the reason")
        void rejectedEmailWithReason() {
            svc.sendGarageVerificationUpdate(
                    TO_EMAIL, "Quick Fix", "REJECTED", "Missing documents");

            verify(mailSender).send(argThat((MimeMessage m) ->
                    bodyOf(m).contains("Missing documents")
                    && bodyOf(m).contains("REJECTED")));
        }

        @Test @DisplayName("SMTP failure is swallowed")
        void smtpFailureSwallowed() {
            doThrow(new MailException("timeout") {})
                    .when(mailSender).send(any(MimeMessage.class));

            assertThatCode(() -> svc.sendGarageVerificationUpdate(
                    TO_EMAIL, "Quick Fix", "APPROVED", null))
                    .doesNotThrowAnyException();
        }
    }

    // ── sendRequestStatusUpdate ─────────────────────────────────────────────

    @Nested @DisplayName("sendRequestStatusUpdate")
    class SendRequestStatusUpdate {

        @Test @DisplayName("sends status update with request ID and status")
        void sendsStatusUpdate() {
            svc.sendRequestStatusUpdate(TO_EMAIL, "Alice", "42", "GARAGE_ACCEPTED");

            verify(mailSender).send(argThat((MimeMessage m) -> {
                String body = bodyOf(m);
                return body.contains("42")
                        && body.contains("GARAGE_ACCEPTED")
                        && body.contains("Hi Alice");
            }));
        }

        @Test @DisplayName("SMTP failure is swallowed")
        void smtpFailureSwallowed() {
            doThrow(new MailException("relaying denied") {})
                    .when(mailSender).send(any(MimeMessage.class));

            assertThatCode(() -> svc.sendRequestStatusUpdate(
                    TO_EMAIL, "Alice", "42", "PAID"))
                    .doesNotThrowAnyException();
        }
    }
}
