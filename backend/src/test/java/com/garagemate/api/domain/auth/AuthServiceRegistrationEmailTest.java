package com.garagemate.api.domain.auth;

import com.garagemate.api.domain.auth.dto.RegisterUserRequest;
import com.garagemate.api.domain.garage.GarageService;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.integration.email.EmailService;
import com.garagemate.api.security.JwtTokenProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

/**
 * Tests for the welcome-email trigger on user registration.
 * (Registration for garage owners goes through GarageService and is
 * covered indirectly — the trigger call is identical.)
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AuthService — welcome email on registration")
class AuthServiceRegistrationEmailTest {

    @Mock private UserRepository userRepository;
    @Mock private com.garagemate.api.domain.auth.RefreshTokenRepository refreshTokenRepository;
    @Mock private JwtTokenProvider jwtTokenProvider;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private GarageService garageService;
    @Mock private EmailService emailService;

    @InjectMocks private AuthService svc;

    @BeforeEach
    void setUp() {
        given(userRepository.existsByEmail(any())).willReturn(false);
        org.mockito.Mockito.lenient().when(passwordEncoder.encode(any()))
                .thenReturn("$2a$10$hashed");
        org.mockito.Mockito.lenient().when(jwtTokenProvider
                .generateAccessToken(anyLong(), any(), any()))
                .thenReturn("access.jwt");
        org.mockito.Mockito.lenient().when(jwtTokenProvider
                .generateRefreshToken(anyLong(), any(), any()))
                .thenReturn("refresh.jwt");
        org.mockito.Mockito.lenient().when(refreshTokenRepository.save(any()))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    @Test @DisplayName("user registration triggers welcome email to the new user")
    void userRegistrationSendsWelcomeEmail() {
        RegisterUserRequest req = new RegisterUserRequest();
        req.setName("Alice");
        req.setEmail("alice@test.com");
        req.setMobile("9876543210");
        req.setPassword("password123");

        given(userRepository.save(any())).willAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(1L);
            return u;
        });

        svc.register(req);

        verify(emailService).sendWelcomeEmail("alice@test.com", "Alice");
    }

    @Test @DisplayName("garage owner registration also triggers welcome email")
    void garageOwnerRegistrationSendsWelcomeEmail() {
        com.garagemate.api.domain.auth.dto.RegisterGarageRequest req =
                new com.garagemate.api.domain.auth.dto.RegisterGarageRequest();
        req.setOwnerName("Owner Bob");
        req.setOwnerEmail("owner.bob@test.com");
        req.setOwnerPhone("9876543213");
        req.setPassword("password123");
        req.setGarageName("Bob Motors");
        req.setGaragePhone("9876543214");
        req.setAddress("1 Main St");
        req.setCity("Mumbai");
        req.setState("MH");
        req.setPincode("400001");
        req.setLatitude(new java.math.BigDecimal("19.07"));
        req.setLongitude(new java.math.BigDecimal("72.87"));

        given(userRepository.save(any())).willAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(3L);
            return u;
        });

        svc.registerGarage(req);

        verify(emailService).sendWelcomeEmail("owner.bob@test.com", "Owner Bob");
    }

    @Test @DisplayName("duplicate email does not send welcome email")
    void duplicateEmailSendsNoEmail() {
        given(userRepository.existsByEmail("dup@test.com")).willReturn(true);

        RegisterUserRequest req = new RegisterUserRequest();
        req.setName("Dup");
        req.setEmail("dup@test.com");
        req.setMobile("9876543212");
        req.setPassword("password123");

        try {
            svc.register(req);
        } catch (com.garagemate.api.exception.ApiException e) {
            // expected 409
        }
        verify(emailService, org.mockito.Mockito.never())
                .sendWelcomeEmail(any(), any());
    }
}
