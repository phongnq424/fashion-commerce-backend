package com.fashioncommerce.fashioncommercebackend.user.controller;

import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import com.fashioncommerce.fashioncommercebackend.user.dto.AccountDtos.AvatarResponse;
import com.fashioncommerce.fashioncommercebackend.user.service.UserAvatarService;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/users/me/avatar")
public class UserAvatarController {
    private final UserAvatarService avatars;
    public UserAvatarController(UserAvatarService avatars) { this.avatars = avatars; }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AvatarResponse> upload(Authentication identity, @RequestPart("file") MultipartFile file,
            @RequestParam(defaultValue = "false") boolean onlyIfEmpty) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                avatars.upload(CurrentIdentity.userId(identity).orElseThrow(), file, onlyIfEmpty));
    }

    @DeleteMapping
    public ResponseEntity<AvatarResponse> remove(Authentication identity) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                avatars.remove(CurrentIdentity.userId(identity).orElseThrow()));
    }
}
