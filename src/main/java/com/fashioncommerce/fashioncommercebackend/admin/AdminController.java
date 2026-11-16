package com.fashioncommerce.fashioncommercebackend.admin;

import com.fashioncommerce.fashioncommercebackend.admin.AdminDtos.*;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {
    private final AdminService service;
    public AdminController(AdminService service) { this.service = service; }

    @GetMapping("/users")
    public SliceResponse<UserSummary> users(@RequestParam(required = false) String query,
                                            @RequestParam(required = false) String status,
                                            @RequestParam(required = false) String role,
                                            @RequestParam(defaultValue = "20") int limit,
                                            @RequestParam(defaultValue = "0") int offset) {
        return service.users(query, status, role, limit, offset);
    }
    @GetMapping("/users/{userId}")
    public UserDetail user(@PathVariable UUID userId) { return service.user(userId); }
    @PostMapping("/users/{userId}/suspend")
    public UserDetail suspend(Authentication identity, @PathVariable UUID userId,
                              @Valid @RequestBody UserStatusRequest request) {
        return service.suspend(actor(identity), userId, request);
    }
    @PostMapping("/users/{userId}/activate")
    public UserDetail activate(Authentication identity, @PathVariable UUID userId,
                               @Valid @RequestBody UserStatusRequest request) {
        return service.activate(actor(identity), userId, request);
    }
    @PutMapping("/users/{userId}/roles/{roleId}")
    public UserDetail assignRole(Authentication identity, @PathVariable UUID userId, @PathVariable UUID roleId) {
        return service.assignRole(actor(identity), userId, roleId);
    }
    @DeleteMapping("/users/{userId}/roles/{roleId}")
    public UserDetail removeRole(Authentication identity, @PathVariable UUID userId, @PathVariable UUID roleId) {
        return service.removeRole(actor(identity), userId, roleId);
    }

    @GetMapping("/permissions")
    public List<PermissionResponse> permissions() { return service.permissions(); }
    @GetMapping("/roles")
    public List<RoleResponse> roles() { return service.roles(); }
    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    public RoleResponse createRole(Authentication identity, @Valid @RequestBody CreateRoleRequest request) {
        return service.createRole(actor(identity), request);
    }
    @PutMapping("/roles/{roleId}")
    public RoleResponse updateRole(Authentication identity, @PathVariable UUID roleId,
                                   @Valid @RequestBody UpdateRoleRequest request) {
        return service.updateRole(actor(identity), roleId, request);
    }
    @PutMapping("/roles/{roleId}/permissions")
    public RoleResponse replacePermissions(Authentication identity, @PathVariable UUID roleId,
                                           @Valid @RequestBody ReplaceRolePermissionsRequest request) {
        return service.replacePermissions(actor(identity), roleId, request);
    }
    @PostMapping("/roles/{roleId}/activate")
    public RoleResponse activateRole(Authentication identity, @PathVariable UUID roleId,
                                     @Valid @RequestBody RoleStatusRequest request) {
        return service.setRoleActive(actor(identity), roleId, true, request);
    }
    @PostMapping("/roles/{roleId}/deactivate")
    public RoleResponse deactivateRole(Authentication identity, @PathVariable UUID roleId,
                                       @Valid @RequestBody RoleStatusRequest request) {
        return service.setRoleActive(actor(identity), roleId, false, request);
    }

    @GetMapping("/orders")
    public SliceResponse<OrderSummary> orders(@RequestParam(required = false) String query,
                                              @RequestParam(required = false) String status,
                                              @RequestParam(required = false) UUID buyerId,
                                              @RequestParam(defaultValue = "20") int limit,
                                              @RequestParam(defaultValue = "0") int offset) {
        return service.orders(query, status, buyerId, limit, offset);
    }
    @GetMapping("/orders/{orderId}")
    public OrderDetail order(@PathVariable UUID orderId) { return service.order(orderId); }

    @GetMapping("/reviews")
    public SliceResponse<ReviewSummary> reviews(@RequestParam(required = false) String status,
                                                @RequestParam(required = false) String query,
                                                @RequestParam(defaultValue = "20") int limit,
                                                @RequestParam(defaultValue = "0") int offset) {
        return service.reviews(status, query, limit, offset);
    }
    @PostMapping("/reviews/{reviewId}/hide")
    public ReviewSummary hideReview(Authentication identity, @PathVariable UUID reviewId,
                                    @Valid @RequestBody ReviewDecisionRequest request) {
        return service.moderateReview(actor(identity), reviewId, true, request);
    }
    @PostMapping("/reviews/{reviewId}/restore")
    public ReviewSummary restoreReview(Authentication identity, @PathVariable UUID reviewId,
                                       @Valid @RequestBody ReviewDecisionRequest request) {
        return service.moderateReview(actor(identity), reviewId, false, request);
    }

    private static UUID actor(Authentication identity) { return CurrentIdentity.userId(identity).orElseThrow(); }
}
