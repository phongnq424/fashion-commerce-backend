package com.fashioncommerce.fashioncommercebackend.user.controller;

import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.user.dto.AccountDtos.*;
import com.fashioncommerce.fashioncommercebackend.user.service.CurrentUserService;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users/me")
public class CurrentUserController {
    private final CurrentUserService service;
    public CurrentUserController(CurrentUserService service) { this.service = service; }

    @GetMapping
    public ResponseEntity<AccountResponse> me(Authentication identity) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.currentUser(userId(identity)));
    }
    @PatchMapping
    public ResponseEntity<AccountResponse> update(Authentication identity,
                                                  @Valid @RequestBody UpdateAccountRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.update(userId(identity), request));
    }
    @PostMapping("/password")
    public ResponseEntity<Void> changePassword(Authentication identity,
                                               @Valid @RequestBody ChangePasswordRequest request) {
        var token = CurrentIdentity.accessToken(identity).orElseThrow();
        service.changePassword(token.userId(), token.tokenId(), token.expiresAt(), request);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
    @GetMapping("/sessions")
    public ResponseEntity<SliceResponse<SessionResponse>> sessions(
            Authentication identity, @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.sessions(userId(identity), limit, offset));
    }
    @DeleteMapping("/sessions/{sessionId}")
    public ResponseEntity<Void> revokeSession(Authentication identity, @PathVariable UUID sessionId) {
        service.revokeSession(userId(identity), sessionId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
    private static UUID userId(Authentication identity) { return CurrentIdentity.userId(identity).orElseThrow(); }
}
