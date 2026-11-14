package com.fashioncommerce.fashioncommercebackend.wishlist;

import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import com.fashioncommerce.fashioncommercebackend.wishlist.WishlistDtos.WishlistItemResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/wishlist")
public class WishlistController {
    private final WishlistService service;

    public WishlistController(WishlistService service) {
        this.service = service;
    }

    @GetMapping
    public SliceResponse<WishlistItemResponse> items(
            Authentication identity, @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return service.items(userId(identity), limit, offset);
    }

    @PutMapping("/items/{productId}")
    public WishlistItemResponse add(Authentication identity, @PathVariable UUID productId) {
        return service.add(userId(identity), productId);
    }

    @DeleteMapping("/items/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(Authentication identity, @PathVariable UUID productId) {
        service.remove(userId(identity), productId);
    }

    private static UUID userId(Authentication identity) {
        return CurrentIdentity.userId(identity).orElseThrow();
    }
}
