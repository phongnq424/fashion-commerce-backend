package com.fashioncommerce.fashioncommercebackend.shop.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class ShopDtos {
    private ShopDtos() { }

    /** Accept legacy onboarding keys while exposing one address contract everywhere. */
    public static Map<String, Object> canonicalPickupAddress(Map<String, Object> address) {
        Map<String, Object> result = new LinkedHashMap<>(address);
        result.putIfAbsent("addressLine1", address.get("addressDetail"));
        result.putIfAbsent("province", address.get("provinceName"));
        result.putIfAbsent("ward", address.get("wardName"));
        result.putIfAbsent("countryCode", "VN");
        result.remove("addressDetail");
        result.remove("provinceName");
        result.remove("wardName");
        return result;
    }

    public record PickupAddress(
            @NotBlank @Size(max = 120) String contactName,
            @NotBlank @Pattern(regexp = "\\+?[0-9]{8,15}") String contactPhone,
            @NotBlank @Size(max = 255) String addressLine1,
            @Size(max = 255) String addressLine2,
            @Size(max = 120) String ward,
            @Size(max = 120) String district,
            @NotBlank @Size(max = 120) String province,
            @Size(max = 20) String provinceCode,
            @Size(max = 20) String postalCode,
            @NotBlank @Pattern(regexp = "[A-Z]{2}") String countryCode) {

        public Map<String, Object> asMap() {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("contactName", contactName.strip());
            value.put("contactPhone", contactPhone.strip());
            value.put("addressLine1", addressLine1.strip());
            value.put("addressLine2", trimToNull(addressLine2));
            value.put("ward", trimToNull(ward));
            value.put("district", trimToNull(district));
            value.put("province", province.strip());
            value.put("provinceCode", trimToNull(provinceCode));
            value.put("postalCode", trimToNull(postalCode));
            value.put("countryCode", countryCode);
            return value;
        }
    }

    public static final class UpdateRequest {
        private final java.util.Set<String> suppliedFields = new java.util.HashSet<>();
        @Size(min = 1, max = 160)
        private String name;
        @Pattern(regexp = "[a-z0-9]+(?:-[a-z0-9]+)*") @Size(max = 180)
        private String slug;
        @Size(max = 5000)
        private String description;
        @Size(max = 500)
        private String logoKey;
        @Size(max = 500)
        private String bannerKey;
        @Email @Size(max = 320)
        private String contactEmail;
        @Pattern(regexp = "\\+?[0-9]{8,15}")
        private String contactPhone;
        @Valid
        private PickupAddress pickupAddress;

        @com.fasterxml.jackson.annotation.JsonCreator
        public UpdateRequest() { }
        @com.fasterxml.jackson.annotation.JsonCreator(mode = com.fasterxml.jackson.annotation.JsonCreator.Mode.DISABLED)
        public UpdateRequest(String name, String slug, String description, String logoKey, String bannerKey, String contactEmail, String contactPhone, PickupAddress pickupAddress) {
            this.name = name;
            if (name != null) suppliedFields.add("name");
            this.slug = slug;
            if (slug != null) suppliedFields.add("slug");
            this.description = description;
            if (description != null) suppliedFields.add("description");
            this.logoKey = logoKey;
            if (logoKey != null) suppliedFields.add("logoKey");
            this.bannerKey = bannerKey;
            if (bannerKey != null) suppliedFields.add("bannerKey");
            this.contactEmail = contactEmail;
            if (contactEmail != null) suppliedFields.add("contactEmail");
            this.contactPhone = contactPhone;
            if (contactPhone != null) suppliedFields.add("contactPhone");
            this.pickupAddress = pickupAddress;
            if (pickupAddress != null) suppliedFields.add("pickupAddress");
        }
        public String name() { return name; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "name", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setName(String value) { suppliedFields.add("name"); this.name = value; }
        public String slug() { return slug; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "slug", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setSlug(String value) { suppliedFields.add("slug"); this.slug = value; }
        public String description() { return description; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "description", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setDescription(String value) { suppliedFields.add("description"); this.description = value; }
        public String logoKey() { return logoKey; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "logoKey", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setLogoKey(String value) { suppliedFields.add("logoKey"); this.logoKey = value; }
        public String bannerKey() { return bannerKey; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "bannerKey", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setBannerKey(String value) { suppliedFields.add("bannerKey"); this.bannerKey = value; }
        public String contactEmail() { return contactEmail; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "contactEmail", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setContactEmail(String value) { suppliedFields.add("contactEmail"); this.contactEmail = value; }
        public String contactPhone() { return contactPhone; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "contactPhone", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setContactPhone(String value) { suppliedFields.add("contactPhone"); this.contactPhone = value; }
        public PickupAddress pickupAddress() { return pickupAddress; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "pickupAddress", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setPickupAddress(PickupAddress value) { suppliedFields.add("pickupAddress"); this.pickupAddress = value; }
        public boolean supplied(String field) { return suppliedFields.contains(field); }
        public boolean isEmpty() { return suppliedFields.stream().noneMatch(field -> !field.equals("expectedVersion")); }
        @AssertTrue(message = "Required fields cannot be cleared")
        public boolean isRequiredFieldsValid() {
            return (!supplied("name") || name != null)
                    && (!supplied("slug") || slug != null)
                    && (!supplied("contactEmail") || contactEmail != null)
                    && (!supplied("contactPhone") || contactPhone != null)
                    && (!supplied("pickupAddress") || pickupAddress != null);
        }
    }

    public record ShopResponse(
            UUID id,
            UUID ownerUserId,
            UUID applicationId,
            String name,
            String slug,
            String description,
            String logoKey,
            String logoUrl,
            String bannerKey,
            String bannerUrl,
            String contactEmail,
            String contactPhone,
            Map<String, Object> pickupAddress,
            String status,
            Instant activatedAt,
            Instant suspendedAt,
            Instant createdAt,
            Instant updatedAt) { }

    public record ShopSummaryResponse(
            UUID id, UUID ownerUserId, String name, String slug, String logoKey, String logoUrl,
            String status, Instant activatedAt, Instant suspendedAt,
            Instant createdAt, Instant updatedAt) { }

    /** Shop entry enriched with the current member's effective access. */
    public record MyShopSummaryResponse(
            UUID id, UUID ownerUserId, String name, String slug, String logoKey, String logoUrl,
            String status, Instant activatedAt, Instant suspendedAt,
            Instant createdAt, Instant updatedAt,
            List<String> myRoles, List<String> myPermissions) { }

    /** Public storefront data. Contact and pickup details are intentionally not exposed. */
    public record PublicShopResponse(
            UUID id, String name, String slug, String description,
            String logoKey, String logoUrl, String bannerKey, String bannerUrl,
            Instant joinedAt, long productCount, long saleProductCount, long soldCount,
            long reviewCount, double averageRating) { }

    public record SettingsResponse(
            UUID shopId,
            short handlingDays,
            short returnWindowDays,
            long defaultShippingFeeMinor,
            boolean allowCod,
            boolean autoAcceptOrders) { }

    public record UpdateSettingsRequest(
            @NotNull @Min(0) @Max(30) Short handlingDays,
            @NotNull @Min(0) @Max(90) Short returnWindowDays,
            @NotNull @PositiveOrZero Long defaultShippingFeeMinor,
            @NotNull Boolean allowCod,
            @NotNull Boolean autoAcceptOrders) { }

    public record InviteMemberRequest(
            @NotBlank @Email @Size(max = 320) String email,
            @NotEmpty @Size(max = 6) List<@NotBlank @Size(max = 80) String> roles) { }

    public record UpdateMemberRolesRequest(
            @NotEmpty @Size(max = 6) List<@NotBlank @Size(max = 80) String> roles) { }

    public record MemberResponse(
            UUID memberId,
            UUID userId,
            String email,
            String displayName,
            String status,
            UUID invitedBy,
            Instant joinedAt,
            Instant createdAt,
            List<String> roles) { }

    public record RoleResponse(String code, String name, String description) { }

    public record InvitationResponse(
            UUID memberId,
            UUID shopId,
            String shopName,
            UUID invitedBy,
            Instant createdAt,
            List<String> roles) { }

    public record TransferOwnershipRequest(
            @NotNull UUID newOwnerUserId,
            boolean keepPreviousOwnerAsManager) { }

    public record OwnershipTransferResponse(
            UUID id,
            UUID shopId,
            String shopName,
            UUID fromOwnerUserId,
            UUID toUserId,
            boolean keepPreviousOwnerAsManager,
            String status,
            Instant expiresAt,
            Instant decidedAt,
            Instant createdAt) { }

    public enum ModerationAction { SUSPEND, REACTIVATE, CLOSE }

    public record ModerateShopRequest(
            @NotNull ModerationAction action,
            @NotBlank @Size(max = 2000) String reason) { }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
