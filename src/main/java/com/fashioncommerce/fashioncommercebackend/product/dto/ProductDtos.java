package com.fashioncommerce.fashioncommercebackend.product.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ProductDtos {
    private ProductDtos() { }

    public enum Gender { MALE, FEMALE, UNISEX, KIDS }
    public enum OptionType { SIZE, COLOR }

    public record OptionValueRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,60}") String code,
            @NotBlank @Size(max = 100) String label,
            @Pattern(regexp = "#[0-9A-Fa-f]{6}") String hexColor,
            @Min(0) @Max(1000) int sortOrder) { }

    public record OptionRequest(
            @NotNull OptionType type,
            @NotBlank @Size(max = 80) String displayName,
            @Min(0) @Max(1000) int sortOrder,
            @NotEmpty @Size(max = 100) List<@Valid OptionValueRequest> values) { }

    public record VariantRequest(
            @NotBlank @Size(max = 100) String sellerSku,
            @Size(max = 100) String barcode,
            @NotNull Map<@NotBlank String, @NotBlank String> selections,
            @PositiveOrZero @Max(1_000_000_000_000L) long priceMinor,
            @PositiveOrZero Long compareAtPriceMinor,
            @Min(1) @Max(1_000_000) int weightGrams,
            @Positive @Max(2000) Integer lengthMm,
            @Positive @Max(2000) Integer widthMm,
            @Positive @Max(2000) Integer heightMm,
            @Min(0) int initialStock,
            @Min(0) int reorderPoint) { }

    public record ImageRequest(
            @NotBlank @Size(max = 500) String storageKey,
            @Size(max = 250) String altText,
            @Min(0) int sortOrder,
            boolean primary,
            @Size(max = 100) String variantSellerSku) { }

    public record CreateProductRequest(
            @NotNull UUID categoryId,
            UUID brandId,
            @Size(max = 80) String sellerProductCode,
            @NotBlank @Size(max = 240) String name,
            @NotBlank @Size(max = 20_000) String description,
            @Size(max = 160) String material,
            @Size(max = 80) String fitType,
            @NotNull Gender targetGender,
            @Size(max = 5000) String careInstructions,
            Map<String, Object> sizeChart,
            @NotNull @Size(max = 2) List<@Valid OptionRequest> options,
            @NotEmpty @Size(max = 500) List<@Valid VariantRequest> variants,
            @NotNull @Size(max = 30) List<@Valid ImageRequest> images) { }

    public static final class UpdateProductRequest {
        private final java.util.Set<String> suppliedFields = new java.util.HashSet<>();
        @NotNull @PositiveOrZero
        private Long expectedVersion;

        private UUID categoryId;

        private UUID brandId;
        @Size(max = 80)
        private String sellerProductCode;
        @Size(min = 1, max = 240)
        private String name;
        @Size(min = 1, max = 20_000)
        private String description;
        @Size(max = 160)
        private String material;
        @Size(max = 80)
        private String fitType;

        private Gender targetGender;
        @Size(max = 5000)
        private String careInstructions;

        private Map<String, Object> sizeChart;

        @com.fasterxml.jackson.annotation.JsonCreator
        public UpdateProductRequest() { }
        @com.fasterxml.jackson.annotation.JsonCreator(mode = com.fasterxml.jackson.annotation.JsonCreator.Mode.DISABLED)
        public UpdateProductRequest(Long expectedVersion, UUID categoryId, UUID brandId, String sellerProductCode, String name, String description, String material, String fitType, Gender targetGender, String careInstructions, Map<String, Object> sizeChart) {
            this.expectedVersion = expectedVersion;
            if (expectedVersion != null) suppliedFields.add("expectedVersion");
            this.categoryId = categoryId;
            if (categoryId != null) suppliedFields.add("categoryId");
            this.brandId = brandId;
            if (brandId != null) suppliedFields.add("brandId");
            this.sellerProductCode = sellerProductCode;
            if (sellerProductCode != null) suppliedFields.add("sellerProductCode");
            this.name = name;
            if (name != null) suppliedFields.add("name");
            this.description = description;
            if (description != null) suppliedFields.add("description");
            this.material = material;
            if (material != null) suppliedFields.add("material");
            this.fitType = fitType;
            if (fitType != null) suppliedFields.add("fitType");
            this.targetGender = targetGender;
            if (targetGender != null) suppliedFields.add("targetGender");
            this.careInstructions = careInstructions;
            if (careInstructions != null) suppliedFields.add("careInstructions");
            this.sizeChart = sizeChart;
            if (sizeChart != null) suppliedFields.add("sizeChart");
        }
        public Long expectedVersion() { return expectedVersion; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "expectedVersion", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setExpectedVersion(Long value) { suppliedFields.add("expectedVersion"); this.expectedVersion = value; }
        public UUID categoryId() { return categoryId; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "categoryId", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setCategoryId(UUID value) { suppliedFields.add("categoryId"); this.categoryId = value; }
        public UUID brandId() { return brandId; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "brandId", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setBrandId(UUID value) { suppliedFields.add("brandId"); this.brandId = value; }
        public String sellerProductCode() { return sellerProductCode; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "sellerProductCode", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setSellerProductCode(String value) { suppliedFields.add("sellerProductCode"); this.sellerProductCode = value; }
        public String name() { return name; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "name", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setName(String value) { suppliedFields.add("name"); this.name = value; }
        public String description() { return description; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "description", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setDescription(String value) { suppliedFields.add("description"); this.description = value; }
        public String material() { return material; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "material", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setMaterial(String value) { suppliedFields.add("material"); this.material = value; }
        public String fitType() { return fitType; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "fitType", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setFitType(String value) { suppliedFields.add("fitType"); this.fitType = value; }
        public Gender targetGender() { return targetGender; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "targetGender", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setTargetGender(Gender value) { suppliedFields.add("targetGender"); this.targetGender = value; }
        public String careInstructions() { return careInstructions; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "careInstructions", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setCareInstructions(String value) { suppliedFields.add("careInstructions"); this.careInstructions = value; }
        public Map<String, Object> sizeChart() { return sizeChart; }
        @com.fasterxml.jackson.annotation.JsonSetter(value = "sizeChart", nulls = com.fasterxml.jackson.annotation.Nulls.SET)
        public void setSizeChart(Map<String, Object> value) { suppliedFields.add("sizeChart"); this.sizeChart = value; }
        public boolean supplied(String field) { return suppliedFields.contains(field); }
        public boolean empty() { return suppliedFields.stream().noneMatch(field -> !field.equals("expectedVersion")); }
        @AssertTrue(message = "Required fields cannot be cleared")
        public boolean isRequiredFieldsValid() {
            return (!supplied("categoryId") || categoryId != null)
                    && (!supplied("name") || name != null)
                    && (!supplied("description") || description != null)
                    && (!supplied("targetGender") || targetGender != null);
        }
    }

    public record CreateVariantRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @NotBlank @Size(max = 100) String sellerSku,
            @Size(max = 100) String barcode,
            @NotNull Map<@NotBlank String, @NotBlank String> selections,
            @PositiveOrZero @Max(1_000_000_000_000L) long priceMinor,
            @PositiveOrZero Long compareAtPriceMinor,
            @Min(1) @Max(1_000_000) int weightGrams,
            @Positive @Max(2000) Integer lengthMm,
            @Positive @Max(2000) Integer widthMm,
            @Positive @Max(2000) Integer heightMm,
            @Min(0) int initialStock,
            @Min(0) int reorderPoint) { }

    public record UpdateVariantRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @Pattern(regexp = ".*\\S.*") @Size(max = 100) String sellerSku,
            @Size(max = 100) String barcode,
            @Min(1) @Max(1_000_000) Integer weightGrams,
            @Positive @Max(2000) Integer lengthMm,
            @Positive @Max(2000) Integer widthMm,
            @Positive @Max(2000) Integer heightMm) {
        public boolean empty() {
            return sellerSku == null && barcode == null && weightGrams == null
                    && lengthMm == null && widthMm == null && heightMm == null;
        }
    }

    public record UpdateVariantPriceRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @PositiveOrZero @Max(1_000_000_000_000L) long priceMinor,
            @PositiveOrZero Long compareAtPriceMinor) { }

    public enum VariantStatus { ACTIVE, INACTIVE }
    public record VariantPriceItem(
            @NotNull UUID variantId,
            @PositiveOrZero @Max(1_000_000_000_000L) long priceMinor,
            @PositiveOrZero Long compareAtPriceMinor) { }
    public record UpdateVariantPricesRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @NotEmpty @Size(max = 500) List<@Valid VariantPriceItem> items) { }

    /**
     * Sửa nhiều SKU trong 1 lần (bảng sửa nhanh). Mỗi dòng chỉ gửi phần đã đổi:
     * price != null -> đặt cả giá bán lẫn giá gốc (compareAtPriceMinor null = bỏ giá gốc);
     * sellerSku / kiện hàng null = giữ nguyên; status null = giữ nguyên.
     */
    public record VariantPrice(
            @PositiveOrZero @Max(1_000_000_000_000L) long priceMinor,
            @PositiveOrZero Long compareAtPriceMinor) { }
    public record VariantBulkItem(
            @NotNull UUID variantId,
            @Valid VariantPrice price,
            @Pattern(regexp = ".*\\S.*") @Size(max = 100) String sellerSku,
            @Min(1) @Max(1_000_000) Integer weightGrams,
            @Positive @Max(2000) Integer lengthMm,
            @Positive @Max(2000) Integer widthMm,
            @Positive @Max(2000) Integer heightMm,
            VariantStatus status) {
        public boolean hasInfo() {
            return sellerSku != null || weightGrams != null || lengthMm != null || widthMm != null || heightMm != null;
        }
    }
    public record UpdateVariantsRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @NotEmpty @Size(max = 500) List<@Valid VariantBulkItem> items) { }

    /**
     * Đặt tồn kho cho nhiều SKU của 1 sản phẩm trong 1 giao dịch. expectedQuantityOnHand = số tồn người bán
     * đang nhìn thấy; nếu khác số hiện tại (vd. vừa có đơn giao đi) thì từ chối cả lô để không ghi đè.
     */
    public record InventoryBulkItem(
            @NotNull UUID variantId,
            @Min(0) int quantityOnHand,
            @Min(0) Integer expectedQuantityOnHand,
            @Min(0) Integer reorderPoint) { }
    public record BulkInventoryRequest(
            @NotEmpty @Size(max = 500) List<@Valid InventoryBulkItem> items,
            @Size(max = 500) String note) { }

    public record UpdateVariantStatusRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @NotNull VariantStatus status) { }

    public record AddImageRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @NotBlank @Size(max = 500) String storageKey,
            @Size(max = 250) String altText,
            @Min(0) int sortOrder,
            boolean primary,
            UUID variantId,
            UUID colorValueId) {
        public AddImageRequest(Long expectedVersion, String storageKey, String altText,
                               int sortOrder, boolean primary, UUID variantId) {
            this(expectedVersion, storageKey, altText, sortOrder, primary, variantId, null);
        }
    }

    /** Thêm 1 size/màu vào trục phân loại đã có. code bỏ trống -> sinh từ label (bỏ dấu, viết hoa). */
    public record AddOptionValueRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @Pattern(regexp = "[A-Za-z0-9_-]{1,60}") String code,
            @NotBlank @Size(max = 100) String label,
            @Pattern(regexp = "#[0-9A-Fa-f]{6}") String hexColor,
            @Min(0) @Max(1000) Integer sortOrder) { }

    /** Sửa tên/mã màu của 1 giá trị (áp dụng cho mọi SKU dùng giá trị đó). hexColor null = bỏ mã màu. */
    public record UpdateOptionValueRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @Pattern(regexp = "[A-Za-z0-9_-]{1,60}") String code,
            @NotBlank @Size(max = 100) String label,
            @Pattern(regexp = "#[0-9A-Fa-f]{6}") String hexColor,
            @Min(0) @Max(1000) Integer sortOrder) { }

    /** Đổi size/màu của 1 SKU (SKU chưa từng có đơn hàng). */
    public record UpdateVariantOptionsRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @NotEmpty Map<@NotBlank String, @NotBlank String> selections) { }

    public record UpdateImageColorRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            UUID colorValueId) { }

    public record ImageOrderItem(@NotNull UUID imageId, @Min(0) int sortOrder) { }
    public record ReorderImagesRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @NotEmpty @Size(max = 30) List<@Valid ImageOrderItem> items) { }
    public record SetPrimaryImageRequest(@NotNull @PositiveOrZero Long expectedVersion) { }

    public record InventoryRequest(
            @Min(0) int quantityOnHand,
            @Min(0) int reorderPoint,
            @Size(max = 500) String note) { }

    public record OptionValueResponse(UUID id, String code, String label, String hexColor, int sortOrder) { }
    public record OptionResponse(UUID id, String type, String displayName, int sortOrder,
                                 List<OptionValueResponse> values) { }
    public record VariantResponse(UUID id, String sellerSku, String barcode, Map<String, String> selections,
                                  long priceMinor, Long compareAtPriceMinor, int weightGrams,
                                  Integer lengthMm, Integer widthMm, Integer heightMm, String status,
                                  int quantityOnHand, int quantityReserved, int availableQuantity, int reorderPoint) { }
    public record ImageResponse(UUID id, UUID variantId, String storageKey, String url, String altText,
                                int sortOrder, boolean primary, UUID colorValueId) { }

    public record ProductResponse(
            UUID id, UUID shopId, String shopName, String shopSlug,
            UUID categoryId, UUID brandId, String sellerProductCode,
            String name, String slug, String description, String material, String fitType,
            String targetGender, String careInstructions, Map<String, Object> sizeChart,
            long version, String status, Instant publishedAt, List<OptionResponse> options,
            List<VariantResponse> variants, List<ImageResponse> images,
            long soldCount, Instant createdAt, Instant updatedAt) { }

    public record ShopProductSummaryResponse(
            UUID id, UUID shopId, String sellerProductCode, String name, String slug,
            String status, long version, String primaryImageKey, String primaryImageUrl,
            Long minPriceMinor, Long maxPriceMinor, int variantCount, int activeVariantCount,
            long quantityOnHand, long quantityReserved, Instant publishedAt, Instant updatedAt) { }

    public record PublicVariantResponse(
            UUID id, String sellerSku, Map<String, String> selections,
            long priceMinor, Long compareAtPriceMinor, int availableQuantity) { }

    public record PublicProductResponse(
            UUID id, UUID shopId, String shopName, String shopSlug,
            UUID categoryId, UUID brandId, String name, String slug,
            String description, String material, String fitType, String targetGender,
            String careInstructions, Map<String, Object> sizeChart, Instant publishedAt,
            List<OptionResponse> options, List<PublicVariantResponse> variants,
            List<ImageResponse> images, long soldCount) { }

    public record PublicProductSummaryResponse(
            UUID id, UUID shopId, String shopName, String shopSlug,
            UUID categoryId, UUID brandId, String name, String slug, String targetGender,
            String primaryImageKey, String primaryImageUrl, long minPriceMinor, long maxPriceMinor,
            Long compareAtPriceMinor, int variantCount, long availableQuantity,
            Instant publishedAt, long soldCount) { }

    public enum ProductSort { NEWEST, PRICE_ASC, PRICE_DESC, NAME_ASC }
    public record PublicProductQuery(
            String query, UUID shopId, UUID categoryId, UUID brandId, Gender gender,
            Long minPriceMinor, Long maxPriceMinor, boolean inStock,
            boolean onSale, ProductSort sort, String cursor, int limit) { }

    public record CategoryResponse(UUID id, UUID parentId, String name, String slug, String description) { }
    public record BrandResponse(UUID id, String name, String slug, String logoKey, String logoUrl) { }

    public enum ReportReason { COUNTERFEIT, PROHIBITED, MISLEADING, COPYRIGHT, INAPPROPRIATE, OTHER }
    public record ReportProductRequest(
            @NotNull ReportReason reason,
            @Size(max = 2000) String description,
            @Size(max = 10) List<@NotBlank @Size(max = 500) String> evidenceKeys) { }

    public record ModerationCaseResponse(
            UUID id, UUID productId, String productName, UUID shopId, UUID reporterUserId,
            String reasonCode, String description, List<String> evidenceKeys, String status,
            UUID assignedTo, String resolutionAction, String resolutionNote,
            Instant resolvedAt, Instant createdAt, Instant updatedAt) { }

    public record ModerationCaseSummaryResponse(
            UUID id, UUID productId, String productName, UUID shopId, UUID reporterUserId,
            String reasonCode, String status, UUID assignedTo, Instant createdAt, Instant updatedAt) { }

    public enum ModerationAction { WARN, HIDE, REMOVE, RESTORE, DISMISS }
    public record ModerateProductRequest(
            UUID caseId,
            @NotNull ModerationAction action,
            @NotBlank @Size(max = 2000) String reason) { }
}
