package com.fashioncommerce.fashioncommercebackend.security;

import com.fashioncommerce.fashioncommercebackend.auth.controller.AuthenticationController;
import com.fashioncommerce.fashioncommercebackend.auth.dto.*;
import com.fashioncommerce.fashioncommercebackend.auth.service.*;
import com.fashioncommerce.fashioncommercebackend.authorization.repository.AuthorizationRepository;
import com.fashioncommerce.fashioncommercebackend.authorization.service.PlatformAuthorizationService;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiExceptionHandler;
import com.fashioncommerce.fashioncommercebackend.common.audit.AuditLogRepository;
import com.fashioncommerce.fashioncommercebackend.security.config.SecurityConfiguration;
import com.fashioncommerce.fashioncommercebackend.security.exception.SecurityErrorHandler;
import com.fashioncommerce.fashioncommercebackend.security.jwt.JwtConfiguration;
import com.fashioncommerce.fashioncommercebackend.security.jwt.RevokedAccessTokenRepository;
import com.fashioncommerce.fashioncommercebackend.user.controller.CurrentUserController;
import com.fashioncommerce.fashioncommercebackend.user.entity.User;
import com.fashioncommerce.fashioncommercebackend.user.repository.UserRepository;
import com.fashioncommerce.fashioncommercebackend.user.repository.UserCredentialRepository;
import com.fashioncommerce.fashioncommercebackend.user.repository.UserSessionRepository;
import com.fashioncommerce.fashioncommercebackend.user.service.CurrentUserService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {AuthenticationController.class, CurrentUserController.class,
        com.fashioncommerce.fashioncommercebackend.user.controller.UserAvatarController.class}, properties = {"spring.config.import=", "debug=false"})
@Import({SecurityConfiguration.class, JwtConfiguration.class, SecurityErrorHandler.class, ApiExceptionHandler.class,
        CurrentUserService.class, PlatformAuthorizationService.class,
        com.fashioncommerce.fashioncommercebackend.user.service.UserAvatarService.class})
class SecurityHttpTests {
    @Autowired MockMvc mvc;
    @Autowired JwtEncoder encoder;
    @MockitoBean AuthenticationService authentication;
    @MockitoBean UserRepository users;
    @MockitoBean UserCredentialRepository credentials;
    @MockitoBean UserSessionRepository sessions;
    @MockitoBean AuditLogRepository audit;
    @MockitoBean RevokedAccessTokenRepository revokedAccessTokens;
    @MockitoBean AuthorizationRepository authorization;
    @MockitoBean com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver assetUrls;
    @MockitoBean com.fashioncommerce.fashioncommercebackend.common.asset.CloudinaryMediaStorage avatarStorage;
    @MockitoBean org.springframework.transaction.PlatformTransactionManager transactionManager;
    private static final String KEY;
    static { byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes); KEY = Base64.getEncoder().encodeToString(bytes); }
    private final UUID userId = UUID.randomUUID();
    private static final String REGISTRATION_TOKEN = "a".repeat(43);

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("security.jwt.secret-base64", () -> KEY);
        registry.add("security.jwt.issuer", () -> "test");
        registry.add("security.cors-origins", () -> "https://store.example.com");
    }
    String access(Instant expiration) {
        return access(expiration, UUID.randomUUID());
    }
    String access(Instant expiration, UUID tokenId) {
        var claims = JwtClaimsSet.builder().subject(userId.toString()).issuer("test").issuedAt(Instant.now().minusSeconds(120))
                .expiresAt(expiration).id(tokenId.toString()).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).type("JWT").build(), claims)).getTokenValue();
    }

    @Test void protectedEndpointWithoutTokenReturnsJson401() throws Exception {
        mvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_UNAUTHORIZED"))
                .andExpect(header().string("WWW-Authenticate", "Bearer")).andExpect(jsonPath("$.path").value("/api/v1/users/me"));
    }

    @Test void avatarUploadNeedsAuthenticationAndOwnUpdatePermission() throws Exception {
        var file = new org.springframework.mock.web.MockMultipartFile("file", "avatar.png", "image/png", new byte[]{1});
        mvc.perform(multipart("/api/v1/users/me/avatar").file(file)).andExpect(status().isUnauthorized());
        when(revokedAccessTokens.isAuthenticationValid(any(), eq(userId))).thenReturn(true);
        mvc.perform(multipart("/api/v1/users/me/avatar").file(file)
                .header("Authorization", "Bearer " + access(Instant.now().plusSeconds(900))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(avatarStorage);
    }

    @Test void avatarOwnerComesFromTokenRatherThanClientParameter() throws Exception {
        when(revokedAccessTokens.isAuthenticationValid(any(), eq(userId))).thenReturn(true);
        when(authorization.hasPlatformPermission(userId, "account.update_own")).thenReturn(true);
        var user = new User(userId, "person@example.com", null, "Person", Instant.now());
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(users.lockById(userId)).thenReturn(Optional.of(user));
        when(avatarStorage.uploadUserAvatar(eq(userId), any())).thenReturn("avatar-key");
        when(avatarStorage.publicUrl("avatar-key")).thenReturn("https://images.example/avatar.png");
        mvc.perform(multipart("/api/v1/users/me/avatar")
                .file(new org.springframework.mock.web.MockMultipartFile("file", "avatar.png", "image/png", new byte[]{1}))
                .param("userId", UUID.randomUUID().toString())
                .header("Authorization", "Bearer " + access(Instant.now().plusSeconds(900))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.avatarUrl").value("https://images.example/avatar.png"));
        verify(avatarStorage).uploadUserAvatar(eq(userId), any());
    }
    @Test void internalErrorDispatchIsNotReplacedByAuthentication401() throws Exception {
        mvc.perform(get("/error")
                        .with(request -> { request.setDispatcherType(DispatcherType.ERROR); return request; })
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/api/v1/failing-request"))
                .andExpect(status().isInternalServerError());
    }
    @Test void otherEndpointsAndActuatorAreProtected() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/anything")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/auth/login")).andExpect(status().isUnauthorized());
    }
    @Test void invalidAndExpiredAccessTokensAreRejected() throws Exception {
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer invalid")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + access(Instant.now().minusSeconds(60)))).andExpect(status().isUnauthorized());
    }
    @Test void suspendedAccountIsRejectedEvenWithValidSignature() throws Exception {
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + access(Instant.now().plusSeconds(900)))).andExpect(status().isUnauthorized());
    }
    @Test void revokedAccessTokenIsRejectedEvenWithValidSignature() throws Exception {
        UUID tokenId = UUID.randomUUID();
        when(revokedAccessTokens.isAuthenticationValid(tokenId, userId)).thenReturn(false);
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer "
                        + access(Instant.now().plusSeconds(900), tokenId)))
                .andExpect(status().isUnauthorized());
    }
    @Test void authenticatedUserWithoutPermissionGets403() throws Exception {
        when(revokedAccessTokens.isAuthenticationValid(any(), eq(userId))).thenReturn(true);
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + access(Instant.now().plusSeconds(900))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }
    @Test void meUsesAuthenticatedIdentityAndDatabaseRoles() throws Exception {
        when(revokedAccessTokens.isAuthenticationValid(any(), eq(userId))).thenReturn(true);
        when(authorization.hasPlatformPermission(userId, "account.read_own")).thenReturn(true);
        when(users.findById(userId)).thenReturn(Optional.of(new User(userId, "me@example.com", null, "Me", Instant.now())));
        when(authorization.platformRoles(userId)).thenReturn(List.of("CUSTOMER", "PLATFORM_MODERATOR"));
        mvc.perform(get("/api/v1/users/me").param("userId", UUID.randomUUID().toString()).header("Authorization", "Bearer " + access(Instant.now().plusSeconds(900))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(userId.toString()))
                .andExpect(jsonPath("$.roles[1]").value("PLATFORM_MODERATOR")).andExpect(jsonPath("$.passwordHash").doesNotExist());
    }
    @Test void publicRegistrationRejectsInjectedRolesAndInvalidPayloads() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"registrationToken":"%s","phone":"0901234567","password":"StrongPassword123","displayName":"Me","role":"PLATFORM_ADMIN"}
                """.formatted(REGISTRATION_TOKEN))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REQUEST_INVALID"));
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"wrong","phone":"invalid","password":"short","displayName":"","otp":"1"}
                """)).andExpect(status().isBadRequest());
        verifyNoInteractions(authentication);
    }
    @Test void registrationVerificationIsPublicAndReturnsOnlyEmailProof() throws Exception {
        when(authentication.verifyRegistrationEmail(any()))
                .thenReturn(new RegistrationVerificationResponse("me@example.com", REGISTRATION_TOKEN, 600));
        mvc.perform(post("/api/v1/auth/register/verify").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"me@example.com","otp":"123456"}
                """))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.registrationToken").value(REGISTRATION_TOKEN))
                .andExpect(jsonPath("$.expiresIn").value(600))
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.id").doesNotExist());
        verify(authentication, never()).register(any());
    }

    @Test void emailVerificationRejectsInvalidEmailAndOtpWithoutAccountCreation() throws Exception {
        mvc.perform(post("/api/v1/auth/register/verify").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"invalid","otp":"123"}
                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Validation failed for:")))
                .andExpect(jsonPath("$.fieldErrors[*].field").value(hasItems("email", "otp")))
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'otp')].code").value(hasItem("Pattern")));
        verifyNoInteractions(authentication);
    }

    @Test void finalRegistrationReturnsFieldErrorsInsteadOfBlamingOtp() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"registrationToken":"%s","phone":"0901234567","password":"Abc12345!","displayName":"Me"}
                """.formatted(REGISTRATION_TOKEN)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed for: password"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("password"))
                .andExpect(jsonPath("$.fieldErrors[0].code").value("StrongPassword"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value(containsString("12 characters")))
                .andExpect(content().string(not(containsString("Abc12345!"))))
                .andExpect(content().string(not(containsString("654321"))));
        verifyNoInteractions(authentication);
    }

    @Test void malformedRegistrationDoesNotExposeSubmittedSecrets() throws Exception {
        mvc.perform(post("/api/v1/auth/register/verify").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"private-test-value\","))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
                .andExpect(jsonPath("$.message").value(containsString("malformed")))
                .andExpect(content().string(not(containsString("private-test-value"))));
        verifyNoInteractions(authentication);
    }

    @Test void registrationOtpRequestIsPublicAndReturns202() throws Exception {
        when(authentication.requestRegistrationOtp(any())).thenReturn(new OtpChallengeResponse(300, 60));
        mvc.perform(post("/api/v1/auth/register/otp").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"me@example.com"}
                """)).andExpect(status().isAccepted()).andExpect(jsonPath("$.expiresIn").value(300));
    }
    @Test void passwordResetOtpAndResetArePublic() throws Exception {
        when(authentication.requestPasswordResetOtp(any())).thenReturn(new OtpChallengeResponse(300, 60));
        when(authentication.verifyPasswordResetOtp(any()))
                .thenReturn(new PasswordResetVerificationResponse(REGISTRATION_TOKEN, 600));
        mvc.perform(post("/api/v1/auth/password-reset/otp").contentType(MediaType.APPLICATION_JSON).content("""
                {"identifier":"0901234567"}
                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.expiresIn").value(300));

        mvc.perform(post("/api/v1/auth/password-reset/verify").contentType(MediaType.APPLICATION_JSON).content("""
                {"identifier":"me@example.com","otp":"123456"}
                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resetToken").value(REGISTRATION_TOKEN));

        mvc.perform(post("/api/v1/auth/password-reset").contentType(MediaType.APPLICATION_JSON).content("""
                {"resetToken":"%s","newPassword":"NewStrongPassword456"}
                """.formatted(REGISTRATION_TOKEN)))
                .andExpect(status().isNoContent());
        verify(authentication).verifyPasswordResetOtp(any());
        verify(authentication).resetPassword(any());
    }
    @Test void passwordResetCannotUseOtpWithoutVerificationProof() throws Exception {
        mvc.perform(post("/api/v1/auth/password-reset").contentType(MediaType.APPLICATION_JSON).content("""
                {"identifier":"me@example.com","otp":"123456","newPassword":"NewStrongPassword456"}
                """))
                .andExpect(status().isBadRequest());
        verify(authentication, never()).resetPassword(any());
    }
    @Test void validRegistrationIsPublicAndReturns201() throws Exception {
        when(authentication.register(any())).thenReturn(new UserResponse(userId, "me@example.com", "+84901234567", "Me", "ACTIVE", Instant.now(), List.of("CUSTOMER")));
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"registrationToken":"%s","phone":"0901234567","password":"StrongPassword123","displayName":"Me"}
                """.formatted(REGISTRATION_TOKEN))).andExpect(status().isCreated()).andExpect(jsonPath("$.roles[0]").value("CUSTOMER"));
    }
    @Test void loginErrorsAreGenericAndContainNoSecrets() throws Exception {
        when(authentication.login(any(), nullable(String.class), nullable(String.class)))
                .thenThrow(new InvalidCredentialsException());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                {"identifier":"me@example.com","password":"wrong"}
                """)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.message").value("Invalid email, phone or password"));
    }
    @Test void refreshIsPublicButLogoutRequiresBearer() throws Exception {
        String body = "{\"refreshToken\":\"" + "a".repeat(43) + "\"}";
        UUID tokenId = UUID.randomUUID();
        Instant expiresAt = Instant.now().plusSeconds(900).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/logout").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        when(revokedAccessTokens.isAuthenticationValid(tokenId, userId)).thenReturn(true);
        mvc.perform(post("/api/v1/auth/logout").header("Authorization", "Bearer " + access(expiresAt, tokenId)).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        verify(authentication).logout(eq(userId), eq(tokenId), eq(expiresAt), any());
    }
    @Test void corsAllowsOnlyConfiguredOrigin() throws Exception {
        mvc.perform(options("/api/v1/auth/login").header("Origin", "https://store.example.com").header("Access-Control-Request-Method", "POST").header("Access-Control-Request-Headers", "Content-Type"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "https://store.example.com"));
        mvc.perform(options("/api/v1/auth/login").header("Origin", "https://untrusted.example.com").header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }
    @Test void databaseUniqueConstraintRaceBecomes409WithoutSqlDetails() throws Exception {
        var constraint = new org.hibernate.exception.ConstraintViolationException("private SQL details", new java.sql.SQLException(), "ix_users_3");
        when(authentication.register(any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("private", constraint));
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"registrationToken":"%s","phone":"0901234567","password":"StrongPassword123","displayName":"Me"}
                """.formatted(REGISTRATION_TOKEN))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AUTH_EMAIL_EXISTS"))
                .andExpect(jsonPath("$.message").value("Email already registered"));
    }
    @Test void unexpectedFailureIsSanitizedAndWrongContentTypeUses415() throws Exception {
        when(authentication.login(any(), nullable(String.class), nullable(String.class)))
                .thenThrow(new IllegalStateException("sensitive-value"));
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                {"identifier":"0901234567","password":"wrong"}
                """)).andExpect(status().isInternalServerError()).andExpect(jsonPath("$.message").value("An internal error occurred"));
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.TEXT_PLAIN).content("not-json"))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value("MEDIA_TYPE_UNSUPPORTED"));
    }
}
