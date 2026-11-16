package com.fashioncommerce.fashioncommercebackend.admin;

import com.fashioncommerce.fashioncommercebackend.admin.AdminDtos.*;
import com.fashioncommerce.fashioncommercebackend.admin.AdminRepository.*;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.OrderRepository;
import com.fashioncommerce.fashioncommercebackend.common.audit.*;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class AdminService {
    private static final Set<String> USER_STATUSES = Set.of("ACTIVE", "SUSPENDED", "DEACTIVATED");
    private static final Set<String> REVIEW_STATUSES = Set.of("PUBLISHED", "HIDDEN");
    private final AdminRepository admin;
    private final OrderRepository orders;
    private final AuditLogRepository audit;
    private final ModerationActionRepository moderation;
    private final NotificationRepository notifications;

    public AdminService(AdminRepository admin, OrderRepository orders, AuditLogRepository audit,
                        ModerationActionRepository moderation, NotificationRepository notifications) {
        this.admin = admin; this.orders = orders; this.audit = audit;
        this.moderation = moderation; this.notifications = notifications;
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.users.read')")
    public SliceResponse<UserSummary> users(String query, String status, String role, int limit, int offset) {
        page(limit, offset);
        String normalizedStatus = optionalEnum(status, USER_STATUSES, "USER_STATUS_INVALID");
        String normalizedRole = normalizeCode(role);
        return slice(admin.users(query, normalizedStatus, normalizedRole, limit + 1, offset), limit, offset);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.users.read')")
    public UserDetail user(UUID userId) { return requiredUser(userId); }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.users.manage')")
    public UserDetail suspend(UUID actor, UUID userId, UserStatusRequest request) {
        if (actor.equals(userId)) throw conflict("ADMIN_SELF_SUSPEND_FORBIDDEN", "You cannot suspend your own account");
        admin.lockAdminLifecycle();
        UserState state = lockUser(userId);
        requireVersion(state.version(), request.expectedVersion(), "USER_VERSION_CONFLICT");
        if ("SUSPENDED".equals(state.status())) return requiredUser(userId);
        if (!"ACTIVE".equals(state.status())) throw conflict("USER_STATUS_TRANSITION_INVALID", "Only an active account can be suspended");
        if (admin.hasRole(userId, "PLATFORM_ADMIN") && admin.activeAdminsExcept(userId) == 0) {
            throw conflict("LAST_ADMIN_PROTECTED", "The last active platform administrator cannot be suspended");
        }
        changeUserStatus(actor, state, "SUSPENDED", request.reason().strip(), "SUSPEND");
        admin.revokeUserSessions(userId, actor, "Account suspended: " + request.reason().strip());
        return requiredUser(userId);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.users.manage')")
    public UserDetail activate(UUID actor, UUID userId, UserStatusRequest request) {
        UserState state = lockUser(userId);
        requireVersion(state.version(), request.expectedVersion(), "USER_VERSION_CONFLICT");
        if ("ACTIVE".equals(state.status())) return requiredUser(userId);
        if (!Set.of("SUSPENDED", "DEACTIVATED").contains(state.status())) {
            throw conflict("USER_STATUS_TRANSITION_INVALID", "Account cannot be activated from its current status");
        }
        changeUserStatus(actor, state, "ACTIVE", request.reason().strip(), "RESTORE");
        return requiredUser(userId);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.roles.manage')")
    public List<PermissionResponse> permissions() { return admin.permissions(); }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.roles.manage')")
    public List<RoleResponse> roles() { return admin.roles(); }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.roles.manage')")
    public RoleResponse createRole(UUID actor, CreateRoleRequest request) {
        String code = request.code().strip().toUpperCase(Locale.ROOT);
        if (admin.roleCodeExists(code)) throw conflict("ROLE_CODE_EXISTS", "Role code already exists");
        Set<UUID> permissionIds = immutableIds(request.permissionIds());
        validatePermissions(permissionIds);
        UUID id = admin.createRole(code, request.name().strip(), request.description());
        admin.replacePermissions(id, permissionIds);
        audit.record(actor, null, "PLATFORM_ROLE_CREATED", "ROLE", id,
                Map.of("code", code, "permissions", permissionIds.size()));
        return requiredRole(id);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.roles.manage')")
    public RoleResponse updateRole(UUID actor, UUID roleId, UpdateRoleRequest request) {
        RoleState role = mutableRole(roleId, request.expectedVersion());
        if (!admin.updateRole(roleId, request.name().strip(), request.description(), role.version())) versionConflict("ROLE_VERSION_CONFLICT");
        audit.record(actor, null, "PLATFORM_ROLE_UPDATED", "ROLE", roleId, Map.of("code", role.code()));
        return requiredRole(roleId);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.roles.manage')")
    public RoleResponse replacePermissions(UUID actor, UUID roleId, ReplaceRolePermissionsRequest request) {
        RoleState role = mutableRole(roleId, request.expectedVersion());
        Set<UUID> ids = immutableIds(request.permissionIds());
        validatePermissions(ids);
        admin.replacePermissions(roleId, ids);
        if (!admin.bumpRoleVersion(roleId, role.version())) versionConflict("ROLE_VERSION_CONFLICT");
        audit.record(actor, null, "PLATFORM_ROLE_PERMISSIONS_REPLACED", "ROLE", roleId,
                Map.of("code", role.code(), "permissionCount", ids.size()));
        return requiredRole(roleId);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.roles.manage')")
    public RoleResponse setRoleActive(UUID actor, UUID roleId, boolean active, RoleStatusRequest request) {
        RoleState role = mutableRole(roleId, request.expectedVersion());
        if (role.active() == active) return requiredRole(roleId);
        if (!admin.setRoleActive(roleId, active, role.version())) versionConflict("ROLE_VERSION_CONFLICT");
        audit.record(actor, null, active ? "PLATFORM_ROLE_ACTIVATED" : "PLATFORM_ROLE_DEACTIVATED", "ROLE", roleId,
                Map.of("code", role.code(), "reason", request.reason().strip()));
        return requiredRole(roleId);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.roles.manage')")
    public UserDetail assignRole(UUID actor, UUID userId, UUID roleId) {
        lockUser(userId);
        RoleState role = admin.activeRole(roleId).orElseThrow(AdminService::roleNotFound);
        if (admin.assignRole(userId, roleId, actor)) {
            audit.record(actor, null, "PLATFORM_USER_ROLE_ASSIGNED", "USER", userId, Map.of("role", role.code()));
        }
        return requiredUser(userId);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.roles.manage')")
    public UserDetail removeRole(UUID actor, UUID userId, UUID roleId) {
        admin.lockAdminLifecycle();
        UserState user = lockUser(userId);
        RoleState role = admin.lockRole(roleId).orElseThrow(AdminService::roleNotFound);
        if ("CUSTOMER".equals(role.code())) throw conflict("CUSTOMER_ROLE_PROTECTED", "The base customer role cannot be removed");
        if ("PLATFORM_ADMIN".equals(role.code())) {
            if (actor.equals(userId)) throw conflict("ADMIN_SELF_DEMOTION_FORBIDDEN", "You cannot remove your own administrator role");
            if ("ACTIVE".equals(user.status()) && admin.activeAdminsExcept(userId) == 0) {
                throw conflict("LAST_ADMIN_PROTECTED", "The last active platform administrator cannot be demoted");
            }
        }
        if (admin.removeRole(userId, roleId)) {
            audit.record(actor, null, "PLATFORM_USER_ROLE_REMOVED", "USER", userId, Map.of("role", role.code()));
        }
        return requiredUser(userId);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.orders.support_read')")
    public SliceResponse<OrderSummary> orders(String query, String status, UUID buyerId, int limit, int offset) {
        page(limit, offset);
        return slice(admin.orders(query, normalizeCode(status), buyerId, limit + 1, offset), limit, offset);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.orders.support_read')")
    public OrderDetail order(UUID orderId) {
        var order = orders.adminOrder(orderId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
        OrderBuyer buyer = admin.orderBuyer(orderId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
        return new OrderDetail(buyer.buyerId(), buyer.buyerEmail(), order);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'review.moderate')")
    public SliceResponse<ReviewSummary> reviews(String status, String query, int limit, int offset) {
        page(limit, offset);
        String normalized = optionalEnum(status, REVIEW_STATUSES, "REVIEW_STATUS_INVALID");
        return slice(admin.reviews(normalized, query, limit + 1, offset), limit, offset);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'review.moderate')")
    public ReviewSummary moderateReview(UUID actor, UUID reviewId, boolean hide, ReviewDecisionRequest request) {
        ReviewState review = admin.lockReview(reviewId).orElseThrow(AdminService::reviewNotFound);
        String target = hide ? "HIDDEN" : "PUBLISHED";
        if (target.equals(review.status())) return requiredReview(reviewId);
        String expected = hide ? "PUBLISHED" : "HIDDEN";
        if (!expected.equals(review.status()) || !admin.updateReviewStatus(reviewId, expected, target)) {
            throw conflict("REVIEW_MODERATION_CONFLICT", "Review status changed; reload and retry");
        }
        String action = hide ? "HIDE" : "RESTORE";
        String reason = request.reason().strip();
        moderation.reviewDecision(actor, reviewId, action, reason, expected, target);
        audit.record(actor, review.shopId(), "REVIEW_" + action, "REVIEW", reviewId,
                Map.of("from", expected, "to", target, "reason", reason));
        notifications.create(review.buyerId(), "REVIEW_" + action, "Review moderation update",
                hide ? "Your review was hidden after moderation." : "Your review was restored after moderation.",
                Map.of("reviewId", reviewId.toString(), "reason", reason));
        return requiredReview(reviewId);
    }

    private void changeUserStatus(UUID actor, UserState state, String target, String reason, String action) {
        if (!admin.changeUserStatus(state.id(), state.status(), target, reason, actor, state.version())) {
            versionConflict("USER_VERSION_CONFLICT");
        }
        moderation.userDecision(actor, state.id(), action, reason, state.status(), target);
        audit.record(actor, null, "PLATFORM_USER_" + action, "USER", state.id(),
                Map.of("from", state.status(), "to", target, "reason", reason));
    }
    private UserState lockUser(UUID id) { return admin.lockUser(id).orElseThrow(AdminService::userNotFound); }
    private UserDetail requiredUser(UUID id) { return admin.user(id).orElseThrow(AdminService::userNotFound); }
    private RoleResponse requiredRole(UUID id) { return admin.role(id).orElseThrow(AdminService::roleNotFound); }
    private ReviewSummary requiredReview(UUID id) { return admin.review(id).orElseThrow(AdminService::reviewNotFound); }
    private RoleState mutableRole(UUID id, long expectedVersion) {
        RoleState role = admin.lockRole(id).orElseThrow(AdminService::roleNotFound);
        if (role.system()) throw conflict("SYSTEM_ROLE_IMMUTABLE", "System roles cannot be modified");
        requireVersion(role.version(), expectedVersion, "ROLE_VERSION_CONFLICT");
        return role;
    }
    private void validatePermissions(Set<UUID> ids) {
        if (admin.platformPermissionCount(ids) != ids.size()) throw bad("ROLE_PERMISSION_INVALID", "One or more permissions are invalid");
    }
    private static Set<UUID> immutableIds(Set<UUID> values) {
        if (values == null || values.isEmpty()) return Set.of();
        if (values.contains(null)) throw bad("ROLE_PERMISSION_INVALID", "Permission IDs cannot be null");
        return Collections.unmodifiableSet(new LinkedHashSet<>(values));
    }
    private static void requireVersion(long actual, long expected, String code) {
        if (actual != expected) versionConflict(code);
    }
    private static void versionConflict(String code) { throw conflict(code, "Resource version changed; reload and retry"); }
    private static void page(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) throw bad("PAGINATION_INVALID", "Limit must be 1-100 and offset must be non-negative");
    }
    private static <T> SliceResponse<T> slice(List<T> rows, int limit, int offset) {
        boolean more = rows.size() > limit;
        return new SliceResponse<>(more ? rows.subList(0, limit) : rows, limit, offset, more);
    }
    private static String optionalEnum(String value, Set<String> allowed, String code) {
        String normalized = normalizeCode(value);
        if (normalized != null && !allowed.contains(normalized)) throw bad(code, "Invalid status");
        return normalized;
    }
    private static String normalizeCode(String value) { return value == null || value.isBlank() ? null : value.strip().toUpperCase(Locale.ROOT); }
    private static ApiException userNotFound() { return new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"); }
    private static ApiException roleNotFound() { return new ApiException(HttpStatus.NOT_FOUND, "ROLE_NOT_FOUND", "Role not found"); }
    private static ApiException reviewNotFound() { return new ApiException(HttpStatus.NOT_FOUND, "REVIEW_NOT_FOUND", "Review not found"); }
    private static ApiException bad(String code, String message) { return new ApiException(HttpStatus.BAD_REQUEST, code, message); }
    private static ApiException conflict(String code, String message) { return new ApiException(HttpStatus.CONFLICT, code, message); }
}
