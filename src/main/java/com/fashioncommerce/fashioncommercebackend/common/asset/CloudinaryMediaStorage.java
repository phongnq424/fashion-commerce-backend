package com.fashioncommerce.fashioncommercebackend.common.asset;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

@Component
public class CloudinaryMediaStorage {
    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;
    private static final String PREFIX = "fashion-commerce/";
    private final Cloudinary cloudinary;

    public CloudinaryMediaStorage(@Value("${cloudinary.url:}") String cloudinaryUrl) {
        this.cloudinary = cloudinaryUrl == null || cloudinaryUrl.isBlank()
                ? null : new Cloudinary(cloudinaryUrl.strip());
    }

    public String uploadProductImage(UUID shopId, UUID productId, MultipartFile file) {
        String publicId = PREFIX + "public/shops/" + shopId + "/products/" + productId + "/" + UUID.randomUUID();
        return upload(file, publicId, "upload", "fashion-commerce/public/products", "fashion-commerce,product,public");
    }

    public String uploadShopImage(UUID userId, String kind, MultipartFile file) {
        if (!kind.equals("logo") && !kind.equals("banner")) throw new IllegalArgumentException("Unknown shop image kind");
        String publicId = PREFIX + "public/sellers/" + userId + "/" + kind + "/" + UUID.randomUUID();
        return upload(file, publicId, "upload", "fashion-commerce/public/shops", "fashion-commerce,shop,public");
    }

    public String uploadUserAvatar(UUID userId, MultipartFile file) {
        String publicId = PREFIX + "public/users/" + userId + "/avatar/" + UUID.randomUUID();
        return upload(file, publicId, "upload", "fashion-commerce/public/avatars", "fashion-commerce,avatar,public");
    }

    public String uploadDocument(UUID userId, UUID onboardingId, String kind, MultipartFile file) {
        if (!kind.equals("registration") && !kind.equals("front") && !kind.equals("back") && !kind.equals("selfie")) {
            throw new IllegalArgumentException("Unknown document kind");
        }
        String publicId = PREFIX + "private/sellers/" + userId + "/onboarding/" + onboardingId
                + "/" + kind + "/" + UUID.randomUUID();
        return upload(file, publicId, "authenticated", "fashion-commerce/private/seller-documents",
                "fashion-commerce,seller-document,private");
    }

    public String uploadReviewImage(UUID buyerId, UUID orderItemId, MultipartFile file) {
        String publicId = PREFIX + "public/reviews/" + buyerId + "/" + orderItemId + "/" + UUID.randomUUID();
        return upload(file, publicId, "upload", "fashion-commerce/public/reviews", "fashion-commerce,review,public");
    }

    public String uploadReturnEvidence(UUID buyerId, UUID shopOrderId, MultipartFile file) {
        String publicId = PREFIX + "private/returns/" + buyerId + "/" + shopOrderId + "/" + UUID.randomUUID();
        return upload(file, publicId, "authenticated", "fashion-commerce/private/returns",
                "fashion-commerce,return-evidence,private");
    }

    public String publicUrl(String key) {
        MediaKey parsed = parse(key, "public");
        if (parsed == null || cloudinary == null) return null;
        return cloudinary.url().secure(true).generate(parsed.publicId() + "." + parsed.format());
    }

    public String privateDownloadUrl(String key) {
        requireConfigured();
        MediaKey parsed = parse(key, "private");
        if (parsed == null) throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_KEY_INVALID", "Invalid private media key");
        try {
            return cloudinary.privateDownload(parsed.publicId(), parsed.format(), ObjectUtils.asMap(
                    "type", "authenticated", "resource_type", "image", "expires_at", Instant.now().plusSeconds(60).getEpochSecond()));
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "MEDIA_DELIVERY_FAILED", "Cannot create private media link");
        }
    }

    public void delete(String key) {
        if (cloudinary == null) return;
        MediaKey parsed = parse(key, "public");
        String type = "upload";
        if (parsed == null) {
            parsed = parse(key, "private");
            type = "authenticated";
        }
        if (parsed == null) return;
        try {
            cloudinary.uploader().destroy(parsed.publicId(), ObjectUtils.asMap(
                    "resource_type", "image", "type", type, "invalidate", true));
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot remove failed media upload", ex);
        }
    }

    private String upload(MultipartFile file, String publicId, String type, String folder, String tags) {
        requireConfigured();
        if (file == null || file.isEmpty() || file.getSize() > MAX_IMAGE_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IMAGE_SIZE_INVALID", "Image must be between 1 byte and 5 MB");
        }
        try {
            byte[] bytes = file.getBytes();
            String format = imageFormat(bytes);
            if (format == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "IMAGE_FORMAT_INVALID", "Only JPEG and PNG images are supported");
            }
            Map<?, ?> result = cloudinary.uploader().upload(bytes, ObjectUtils.asMap(
                    "resource_type", "image", "type", type, "public_id", publicId,
                    "asset_folder", folder, "overwrite", false, "tags", tags));
            if (!publicId.equals(result.get("public_id"))) {
                throw new IllegalStateException("Cloudinary returned an unexpected public ID");
            }
            return "cld:" + (type.equals("authenticated") ? "private:" : "public:") + publicId + "." + format;
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "MEDIA_UPLOAD_FAILED", "Cannot upload image to Cloudinary");
        }
    }

    private void requireConfigured() {
        if (cloudinary == null) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "MEDIA_STORAGE_UNAVAILABLE", "Cloudinary is not configured");
    }

    private static MediaKey parse(String key, String visibility) {
        String prefix = "cld:" + visibility + ":" + PREFIX;
        if (key == null || !key.startsWith(prefix)) return null;
        String value = key.substring(("cld:" + visibility + ":").length());
        int dot = value.lastIndexOf('.');
        if (dot < PREFIX.length() || dot == value.length() - 1) return null;
        String format = value.substring(dot + 1);
        if (!format.equals("jpg") && !format.equals("png")) return null;
        return new MediaKey(value.substring(0, dot), format);
    }

    private static String imageFormat(byte[] bytes) throws IOException {
        boolean jpeg = bytes.length >= 3 && (bytes[0] & 0xff) == 0xff && (bytes[1] & 0xff) == 0xd8 && (bytes[2] & 0xff) == 0xff;
        boolean png = bytes.length >= 8 && (bytes[0] & 0xff) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4e && bytes[3] == 0x47
                && bytes[4] == 0x0d && bytes[5] == 0x0a && bytes[6] == 0x1a && bytes[7] == 0x0a;
        if (!jpeg && !png) return null;
        try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return null;
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > 8000 || height > 8000) return null;
                String found = reader.getFormatName();
                if (jpeg && found.equalsIgnoreCase("JPEG")) return "jpg";
                if (png && found.equalsIgnoreCase("PNG")) return "png";
                return null;
            } finally {
                reader.dispose();
            }
        }
    }

    private record MediaKey(String publicId, String format) { }
}
