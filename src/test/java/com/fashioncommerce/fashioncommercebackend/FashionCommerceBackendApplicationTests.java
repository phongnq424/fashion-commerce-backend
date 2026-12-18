package com.fashioncommerce.fashioncommercebackend;

import com.fashioncommerce.fashioncommercebackend.auth.dto.*;
import com.fashioncommerce.fashioncommercebackend.auth.otp.RegistrationOtpService;
import com.fashioncommerce.fashioncommercebackend.auth.otp.RegistrationTokenService;
import com.fashioncommerce.fashioncommercebackend.auth.service.*;
import com.fashioncommerce.fashioncommercebackend.authorization.repository.AuthorizationRepository;
import com.fashioncommerce.fashioncommercebackend.authorization.service.*;
import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.CommerceRepository;
import com.fashioncommerce.fashioncommercebackend.integration.IsolatedDatabaseInitializer;
import com.fashioncommerce.fashioncommercebackend.product.dto.ProductDtos.*;
import com.fashioncommerce.fashioncommercebackend.product.repository.ProductRepository;
import com.fashioncommerce.fashioncommercebackend.security.jwt.RevokedAccessTokenRepository;
import com.fashioncommerce.fashioncommercebackend.user.repository.*;
import com.fashioncommerce.fashioncommercebackend.user.service.CurrentUserService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.*;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "FC_RUN_POSTGRES_TESTS", matches = "ISOLATED_DATABASE_ONLY")
@SpringBootTest(properties = {
        "spring.config.import=",
        "spring.datasource.url=jdbc:postgresql://${TEST_DB_HOST}/${TEST_DB_NAME}?sslmode=require",
        "spring.datasource.username=${TEST_DB_USERNAME}", "spring.datasource.password=${TEST_DB_PASSWORD}",
        "spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate",
        "app.scheduling.enabled=false"
})
@ContextConfiguration(initializers = IsolatedDatabaseInitializer.class)
@Transactional
class FashionCommerceBackendApplicationTests {
    private static final AtomicInteger PHONE_SEQUENCE = new AtomicInteger(10_000_000);
    @Autowired AuthenticationService auth;
    @org.springframework.test.context.bean.override.mockito.MockitoBean RegistrationOtpService registrationOtps;
    @org.springframework.test.context.bean.override.mockito.MockitoBean RegistrationTokenService registrationTokens;
    @Autowired AuthorizationRepository authorization;
    @Autowired PlatformAuthorizationService platform;
    @Autowired ShopAuthorizationService shops;
    @Autowired CurrentUserService currentUser;
    @Autowired UserRepository users;
    @Autowired UserCredentialRepository credentials;
    @Autowired PasswordEncoder passwords;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtDecoder decoder;
    @Autowired RevokedAccessTokenRepository revokedAccessTokens;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ProductRepository products;
    @Autowired com.fashioncommerce.fashioncommercebackend.seller.service.SellerOnboardingService sellerOnboarding;
    @Autowired com.fashioncommerce.fashioncommercebackend.product.service.ProductService productService;
    @Autowired CommerceRepository commerce;
    @Autowired com.fashioncommerce.fashioncommercebackend.commerce.service.OrderService orderService;
    @Autowired com.fashioncommerce.fashioncommercebackend.commerce.repository.OrderRepository orderRepository;
    @Autowired com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository fulfillment;
    @Autowired com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingRepository shippingRepository;
    @Autowired com.fashioncommerce.fashioncommercebackend.shop.repository.ShopRepository shopProfiles;
    @Autowired com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingBookingService shippingBookings;
    @Autowired com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingOperationsService shippingOperations;
    @Autowired com.fashioncommerce.fashioncommercebackend.commerce.cod.CodOperationsService codOperations;
    @Autowired com.fashioncommerce.fashioncommercebackend.commerce.completion.OrderCompletionService completion;
    @Autowired com.fashioncommerce.fashioncommercebackend.finance.settlement.SettlementReleaseService settlementReleases;

    @DynamicPropertySource static void key(DynamicPropertyRegistry properties) {
        byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
        String secret = Base64.getEncoder().encodeToString(bytes);
        properties.add("security.jwt.secret-base64", () -> secret);
    }
    private RegisterRequest registration(String email) {
        String proof = Base64.getUrlEncoder().withoutPadding().encodeToString(UUID.randomUUID().toString().substring(0, 32).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        org.mockito.Mockito.when(registrationTokens.withVerifiedEmail(org.mockito.ArgumentMatchers.eq(proof), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(invocation -> {
                    java.util.function.Function<String, ?> action = invocation.getArgument(1);
                    return action.apply(AuthenticationService.normalizeEmail(email));
                });
        return new RegisterRequest(proof, "09" + PHONE_SEQUENCE.getAndIncrement(), "StrongPassword123", "Integration User");
    }
    private UserResponse newUser() { return auth.register(registration("it-" + UUID.randomUUID() + "@example.com")); }
    private TokenResponse login(UserResponse user) { return auth.login(new LoginRequest(user.email(), "StrongPassword123")); }
    private JwtAuthenticationToken identity(UserResponse user) { return new JwtAuthenticationToken(decoder.decode(login(user).accessToken()), List.of()); }
    private void grant(UUID user, String role) {
        jdbc.update("insert into user_platform_roles(user_id, role_id) select ?, id from roles where code=?", user, role);
    }

    @Test void contextLoadsWithAllMigrationsAndValidatedEntityMappings() {
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where success and version in ('1','1.1','2','3','4','5','6','7','8','9','10','11','12','13','14','15','16','17','18','19','20','21','22','23','24','25','26','27','28','29')", Integer.class)).isEqualTo(30);
    }
    @Test void registrationPersistsCredentialCustomerAndVerifiedEmail() {
        UserResponse user = newUser();
        assertThat(users.findById(user.id()).orElseThrow().getEmailVerifiedAt()).isNotNull();
        String hash = credentials.findById(user.id()).orElseThrow().getPasswordHash();
        assertThat(passwords.matches("StrongPassword123", hash)).isTrue();
        assertThat(authorization.platformRoles(user.id())).containsExactly("CUSTOMER");
    }
    @Test void databaseCaseInsensitiveUniqueIndexRejectsDuplicate() {
        UserResponse user = newUser();
        // Bypass the service pre-check to exercise the real PostgreSQL unique constraint.
        assertThatThrownBy(() -> jdbc.update("insert into users(email, display_name) values(?, 'Duplicate')", user.email().toUpperCase(Locale.ROOT)))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void failedCredentialChangesSurviveRejectedLogin() {
        UserResponse user = newUser();
        assertThatThrownBy(() -> auth.login(new LoginRequest(user.email(), "wrong"))).isInstanceOf(InvalidCredentialsException.class);
        assertThat(credentials.findById(user.id()).orElseThrow().getFailedAttempts()).isEqualTo(1);
    }
    @Test void refreshRotationLogoutAndOpaqueHashPersistence() {
        UserResponse user = newUser(); TokenResponse first = login(user);
        String stored = jdbc.queryForObject("select refresh_token_hash from user_sessions where user_id=?", String.class, user.id());
        assertThat(stored).hasSize(64).isNotEqualTo(first.refreshToken());
        TokenResponse rotated = auth.refresh(new RefreshRequest(first.refreshToken()));
        assertThat(rotated.refreshToken()).isNotEqualTo(first.refreshToken());
        assertThat(rotated.refreshExpiresAt()).isEqualTo(first.refreshExpiresAt());
        assertThatThrownBy(() -> auth.refresh(new RefreshRequest(first.refreshToken()))).isInstanceOf(com.fashioncommerce.fashioncommercebackend.common.exception.ApiException.class);
        Jwt access = decoder.decode(first.accessToken());
        UUID accessTokenId = UUID.fromString(access.getId());
        auth.logout(user.id(), accessTokenId, access.getExpiresAt(), new RefreshRequest(rotated.refreshToken()));
        assertThatThrownBy(() -> auth.refresh(new RefreshRequest(rotated.refreshToken()))).isInstanceOf(com.fashioncommerce.fashioncommercebackend.common.exception.ApiException.class);
        assertThat(revokedAccessTokens.isRevoked(accessTokenId, user.id())).isTrue();
    }
    @Test void inactiveUserCannotRefreshOrLogin() {
        UserResponse user = newUser(); TokenResponse token = login(user);
        jdbc.update("update users set status='SUSPENDED',status_reason='Integration test',status_changed_at=now() where id=?", user.id());
        // Clear the first-level persistence context so the lock reads the changed status.
        entityManager.clear();
        assertThatThrownBy(() -> auth.refresh(new RefreshRequest(token.refreshToken()))).isInstanceOf(com.fashioncommerce.fashioncommercebackend.common.exception.ApiException.class);
        assertThatThrownBy(() -> login(user)).isInstanceOf(InvalidCredentialsException.class);
    }
    @Test void expiredSessionCannotRefresh() {
        UserResponse user = newUser(); TokenResponse token = login(user);
        jdbc.update("update user_sessions set created_at=now()-interval '2 days', expires_at=now()-interval '1 day' where user_id=?", user.id());
        entityManager.clear();
        assertThatThrownBy(() -> auth.refresh(new RefreshRequest(token.refreshToken()))).isInstanceOf(com.fashioncommerce.fashioncommercebackend.common.exception.ApiException.class);
    }
    @jakarta.persistence.PersistenceContext jakarta.persistence.EntityManager entityManager;

    @Test void platformPermissionsAndFeatureActivationTakeEffectImmediately() {
        UserResponse user = newUser(); var identity = identity(user);
        assertThat(platform.hasPermission(identity, "seller.review")).isFalse();
        grant(user.id(), "PLATFORM_MODERATOR");
        assertThat(platform.hasPermission(identity, "seller.review")).isTrue();
        assertThat(platform.hasPermission(identity, "platform.roles.manage")).isFalse();
        jdbc.update("delete from role_permissions where role_id=(select id from roles where code='PLATFORM_MODERATOR') and permission_id=(select id from permissions where code='seller.review')");
        assertThat(platform.hasPermission(identity, "seller.review")).isFalse();
        jdbc.update("update features set is_active=false where code='ACCOUNT'");
        assertThat(platform.hasOwnPermission(identity, "account.read_own", user.id())).isFalse();
    }
    @Test void ownPermissionsDoNotReadAnotherUser() {
        UserResponse user = newUser(); var identity = identity(user);
        assertThat(platform.hasOwnPermission(identity, "account.read_own", user.id())).isTrue();
        assertThat(platform.hasOwnPermission(identity, "account.read_own", newUser().id())).isFalse();
    }
    private UUID newShop() {
        UserResponse owner = newUser(); UUID application = UUID.randomUUID(), shop = UUID.randomUUID();
        jdbc.update("""
                insert into seller_applications(id, applicant_user_id, proposed_shop_name, contact_email, contact_phone, legal_name, status)
                values(?, ?, 'IT Shop', ?, '0901234567', 'IT Owner', 'APPROVED')
                """, application, owner.id(), owner.email());
        jdbc.update("""
                insert into shops(id, owner_user_id, application_id, name, slug, contact_email, contact_phone, pickup_address)
                values(?, ?, ?, 'IT Shop', ?, ?, '0901234567', '{}'::jsonb)
                """, shop, owner.id(), application, "it-" + shop, owner.email());
        return shop;
    }
    private UUID joinShop(UUID user, UUID shop) {
        UUID member = UUID.randomUUID();
        jdbc.update("insert into shop_members(id, shop_id, user_id, status) values(?, ?, ?, 'ACTIVE')", member, shop, user);
        jdbc.update("insert into shop_member_roles(member_id, role_id) select ?, id from roles where code='SHOP_STAFF'", member);
        return member;
    }
    @Test void shopIsolationMembershipStatusShopStatusAndNoAdminBypass() {
        UserResponse user = newUser(); var identity = identity(user); UUID a = newShop(), b = newShop();
        UUID member = joinShop(user.id(), a);
        assertThat(shops.hasPermission(identity, a, "shop.orders.process")).isTrue();
        assertThat(shops.hasPermission(identity, b, "shop.orders.process")).isFalse();
        assertThat(platform.hasPermission(identity, "seller.review")).isFalse();
        jdbc.update("update shop_members set status='DISABLED' where id=?", member);
        assertThat(shops.hasPermission(identity, a, "shop.orders.process")).isFalse();
        jdbc.update("update shop_members set status='ACTIVE' where id=?", member);
        jdbc.update("update shops set status='SUSPENDED' where id=?", a);
        assertThat(shops.hasPermission(identity, a, "shop.orders.process")).isFalse();
        grant(user.id(), "PLATFORM_ADMIN");
        assertThat(shops.hasPermission(identity, b, "shop.orders.process")).isFalse();
    }

    @Test void resourceChecksResolvePersistedShopAndBuyer() {
        UserResponse user = newUser(), otherBuyer = newUser(); var identity = identity(user);
        UUID a = newShop(), b = newShop(); joinShop(user.id(), a);
        UUID order = UUID.randomUUID(), orderA = UUID.randomUUID(), orderB = UUID.randomUUID();
        jdbc.update("""
                insert into orders(id, order_number, buyer_id, recipient_snapshot, payment_method,
                  items_subtotal_minor, shipping_fee_minor, discount_total_minor, grand_total_minor)
                values(?, ?, ?, '{}'::jsonb, 'COD', 0, 0, 0, 0)
                """, order, "IT" + UUID.randomUUID().toString().replace("-", "").substring(0, 28), otherBuyer.id());
        for (var pair : List.of(Map.entry(orderA, a), Map.entry(orderB, b))) {
            jdbc.update("""
                    insert into shop_orders(id, order_id, shop_id, shop_order_number,
                      items_subtotal_minor, shipping_fee_minor, discount_total_minor, total_minor)
                    values(?, ?, ?, ?, 0, 0, 0, 0)
                    """, pair.getKey(), order, pair.getValue(), pair.getKey().toString());
        }
        assertThat(shops.canProcessOrder(identity, orderA)).isTrue();
        assertThat(shops.canProcessOrder(identity, orderB)).isFalse();
        assertThat(platform.canReadOrder(identity, order)).isFalse();
    }

    @Test void colourPhotosAreSharedBySizesAndCartUsesTheSelectedColour() {
        UserResponse user = newUser();
        UUID shop = newShop(); joinShop(user.id(), shop);
        String prefix = "COLOR-" + productIdSuffix();
        var options = List.of(
                new OptionRequest(OptionType.SIZE, "Size", 0, List.of(new OptionValueRequest("M", "M", null, 0), new OptionValueRequest("L", "L", null, 1))),
                new OptionRequest(OptionType.COLOR, "Color", 1, List.of(new OptionValueRequest("RED", "Đỏ", "#ff0000", 0), new OptionValueRequest("BLUE", "Xanh", "#0000ff", 1))));
        var variants = List.of(
                new VariantRequest(prefix + "-RM", null, Map.of("SIZE", "M", "COLOR", "RED"), 159000, null, 300, null, null, null, 10, 5),
                new VariantRequest(prefix + "-RL", null, Map.of("SIZE", "L", "COLOR", "RED"), 159000, null, 300, null, null, null, 10, 5),
                new VariantRequest(prefix + "-BM", null, Map.of("SIZE", "M", "COLOR", "BLUE"), 159000, null, 300, null, null, null, 10, 5));
        UUID id = products.create(user.id(), shop, new CreateProductRequest(
                UUID.fromString("10000000-0000-0000-0000-000000000001"), null, prefix, "Colour shirt", "Colour photos", null, null,
                Gender.UNISEX, null, null, options, variants, List.of()), "colour-" + productIdSuffix());
        var product = products.response(id);
        UUID red = product.options().stream().filter(o -> o.type().equals("COLOR")).findFirst().orElseThrow().values().getFirst().id();
        UUID blue = product.options().stream().filter(o -> o.type().equals("COLOR")).findFirst().orElseThrow().values().getLast().id();
        UUID cover = products.addImage(id, new AddImageRequest(0L, "https://example.test/blue.jpg", null, 0, true, null, blue));
        products.addImage(id, new AddImageRequest(0L, "https://example.test/red.jpg", null, 1, false, null, red));
        assertThat(products.readyToPublish(id)).isTrue();
        assertThat(products.publish(id, 0)).isTrue();
        UUID redM = product.variants().stream().filter(v -> v.sellerSku().endsWith("-RM")).findFirst().orElseThrow().id();
        UUID redL = product.variants().stream().filter(v -> v.sellerSku().endsWith("-RL")).findFirst().orElseThrow().id();
        products.updateVariantStatus(redM, VariantStatus.INACTIVE);
        assertThat(products.publicProduct(id).orElseThrow().images()).anyMatch(image -> red.equals(image.colorValueId()));
        var cart = commerce.ensureCart(user.id()); commerce.insertCartItem(cart.id(), redL, 1);
        assertThat(commerce.cartItems(cart.id()).getFirst().imageKey()).isEqualTo("https://example.test/red.jpg");
        var changed = as(user, () -> productService.updateImageColor(user.id(), shop, id, cover, new UpdateImageColorRequest(1L, red)));
        assertThat(changed.images()).anyMatch(image -> image.id().equals(cover) && image.primary() && red.equals(image.colorValueId()));
        assertThat(changed.version()).isEqualTo(2);
        var prices = as(user, () -> productService.updateVariantPrices(user.id(), shop, id,
                new UpdateVariantPricesRequest(2L, List.of(new VariantPriceItem(redM, 175000, null), new VariantPriceItem(redL, 180000, 200000L)))));
        assertThat(prices.version()).isEqualTo(3);
        assertThat(prices.variants()).anyMatch(v -> v.id().equals(redL) && v.priceMinor() == 180000);
    }

    @Test void registrationDistinguishesStaffOwnershipCompletedAndClosedShops() {
        UserResponse user = newUser();
        UUID otherShop = newShop(); joinShop(user.id(), otherShop);
        assertThat(sellerOnboarding.eligibility(user.id()).canStart()).isTrue();
        var request = new com.fashioncommerce.fashioncommercebackend.seller.dto.SellerOnboardingDtos.ShopProfileRequest(
                "Registration Test", user.email(), "0912345678", null, null, null);
        var draft = as(user, () -> sellerOnboarding.start(user.id(), request));
        assertThat(sellerOnboarding.eligibility(user.id()).reason()).isEqualTo("SELLER_ONBOARDING_ACTIVE_EXISTS");
        assertThat(as(user, () -> sellerOnboarding.mine(user.id())).id()).isEqualTo(draft.id());
        jdbc.update("update seller_onboardings set status='COMPLETED',completed_at=now() where id=?", draft.id());
        jdbc.update("update shops set status='ACTIVE',activated_at=now() where id=?", draft.shop().shopId());
        assertThat(as(user, () -> sellerOnboarding.mine(user.id())).status()).isEqualTo("COMPLETED");
        assertThat(sellerOnboarding.eligibility(user.id()).reason()).isEqualTo("SHOP_OWNER_LIMIT_REACHED");
        jdbc.update("update shops set status='CLOSED' where id=?", draft.shop().shopId());
        assertThat(sellerOnboarding.eligibility(user.id()).reason()).isEqualTo("SHOP_CLOSED");
        assertThatThrownBy(() -> as(user, () -> sellerOnboarding.start(user.id(), request)))
                .isInstanceOfSatisfying(com.fashioncommerce.fashioncommercebackend.common.exception.ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SHOP_CLOSED"));
        assertThat(jdbc.queryForObject("select count(*) from shops where owner_user_id=?", Integer.class, user.id())).isOne();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void parallelRegistrationCreatesOnlyOneShopAndReturnsABusinessConflict() throws Exception {
        TransactionTemplate setup = new TransactionTemplate(transactions);
        UserResponse user = setup.execute(status -> newUser());
        var request = new com.fashioncommerce.fashioncommercebackend.seller.dto.SellerOnboardingDtos.ShopProfileRequest(
                "Parallel registration", user.email(), "0912345678", null, null, null);
        var pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);
        Callable<String> attempt = () -> {
            ready.countDown(); start.await();
            try {
                as(user, () -> sellerOnboarding.start(user.id(), request));
                return "CREATED";
            } catch (com.fashioncommerce.fashioncommercebackend.common.exception.ApiException ex) {
                return ex.getCode();
            }
        };
        try {
            var first = pool.submit(attempt); var second = pool.submit(attempt);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue(); start.countDown();
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("CREATED", "SELLER_ONBOARDING_ACTIVE_EXISTS");
            assertThat(jdbc.queryForObject("select count(*) from shops where owner_user_id=?", Integer.class, user.id())).isOne();
            assertThat(jdbc.queryForObject("select count(*) from seller_onboardings where applicant_user_id=?", Integer.class, user.id())).isOne();
        } finally { start.countDown(); pool.shutdownNow(); }
    }

    @Test void productVersionAndPublicCursorQueryUsePostgresSchema() {
        UUID shopId = newShop();
        UUID categoryId = UUID.fromString("10000000-0000-0000-0000-000000000001");
        String sku = "IT-" + UUID.randomUUID().toString().substring(0, 8);
        CreateProductRequest create = new CreateProductRequest(categoryId, null, sku, "Integration Shirt",
                "Integration catalog product", "Cotton", "Regular", Gender.UNISEX, null, null, List.of(),
                List.of(new VariantRequest(sku, null, Map.of(), 199_000, 249_000L,
                        250, null, null, null, 0, 2)),
                List.of(new ImageRequest("integration/products/main.jpg", "Main", 0, true, null)));
        UUID productId = products.create(UUID.randomUUID(), shopId, create, "integration-" + productIdSuffix());
        assertThat(products.response(productId).version()).isZero();

        UpdateProductRequest update = new UpdateProductRequest(0L, null, null, null, "Updated Shirt",
                null, null, null, null, null, null);
        assertThat(products.update(productId, update)).isTrue();
        assertThat(products.update(productId, update)).isFalse();
        assertThat(products.publish(productId, 1L)).isTrue();

        var filter = new ProductRepository.CatalogFilter("Updated Shirt", null, categoryId, null, null,
                null, null, false, false, ProductSort.NEWEST);
        assertThat(products.activeProducts(filter, null, 2)).extracting(entry -> entry.product().id())
                .contains(productId);
        var clear = new tools.jackson.databind.ObjectMapper().readValue(
                "{\"expectedVersion\":2,\"material\":null}", UpdateProductRequest.class);
        assertThat(products.update(productId, clear)).isTrue();
        assertThat(products.response(productId).material()).isNull();
        assertThat(products.response(productId).name()).isEqualTo("Updated Shirt");
    }

    @Test void codSettingsAutomaticAcceptanceAndHistoricalOrderMediaUsePostgresSchema() {
        UserResponse buyer = newUser();
        UUID shopId = newShop();
        jdbc.update("insert into shop_settings(shop_id,allow_cod,auto_accept_orders) values(?,false,true) "
                + "on conflict(shop_id) do update set allow_cod=false,auto_accept_orders=true", shopId);
        String sku = "CONTRACT-" + productIdSuffix();
        String image = "https://cdn.example/original-shirt.jpg";
        var create = new CreateProductRequest(UUID.fromString("10000000-0000-0000-0000-000000000001"),
                null, sku, "Contract Shirt", "Order snapshot test", null, null, Gender.UNISEX, null, null,
                List.of(), List.of(new VariantRequest(sku, null, Map.of(), 199_000, null, 250,
                null, null, null, 10, 0)), List.of(new ImageRequest(image, "Main", 0, true, null)));
        UUID productId = products.create(buyer.id(), shopId, create, "contract-" + productIdSuffix());
        assertThat(products.publish(productId, 0)).isTrue();
        UUID variantId = products.response(productId).variants().getFirst().id();
        var cart = commerce.ensureCart(buyer.id());
        commerce.insertCartItem(cart.id(), variantId, 1);
        UUID cartItemId = commerce.cartItems(cart.id()).getFirst().id();
        var recipient = new RecipientSnapshot("Buyer", "0901234567", "1 Main Street", null,
                "Ward", null, "HCM", null, null, "VN");
        var item = new CheckoutItemSnapshot(cartItemId, variantId, productId, "Contract Shirt", sku,
                Map.of(), image, image, 199_000, 1, 199_000);
        var shop = new CheckoutShopSnapshot(shopId, "IT Shop", "shop", 199_000, 30_000, 0, 229_000, List.of(item));
        UUID snapshotId = commerce.createCheckoutSnapshot(buyer.id(), cart.id(), cart.version(), recipient,
                List.of(shop), List.of(), 199_000, 30_000, 0, 229_000, Instant.now().plusSeconds(900));
        var previous = org.springframework.security.core.context.SecurityContextHolder.getContext();
        var context = org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
        context.setAuthentication(identity(buyer));
        org.springframework.security.core.context.SecurityContextHolder.setContext(context);
        try {
            assertThat(orderService.paymentMethods(buyer.id(), snapshotId)).filteredOn(method -> method.code() == PaymentMethod.COD)
                    .singleElement().satisfies(method -> assertThat(method.available()).isFalse());
            jdbc.update("update shop_settings set allow_cod=true where shop_id=?", shopId);
            var order = orderService.place(buyer.id(), "contract-" + UUID.randomUUID(),
                    new PlaceOrderRequest(snapshotId, PaymentMethod.COD, null, null));
            assertThat(order.status()).isEqualTo("PROCESSING");
            assertThat(order.shops().getFirst().status()).isEqualTo("PROCESSING");
            assertThat(order.shops().getFirst().items().getFirst().imageUrl()).isEqualTo(image);
            jdbc.update("delete from product_images where product_id=?", productId);
            assertThat(orderRepository.order(buyer.id(), order.id()).orElseThrow().shops().getFirst()
                    .items().getFirst().imageUrl()).isEqualTo(image);
            UUID shopOrderId = order.shops().getFirst().id();
            jdbc.update("update shop_orders set status='READY_TO_SHIP' where id=?", shopOrderId);
            Instant eta = Instant.now().plusSeconds(172800).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
            UUID shipmentId = UUID.randomUUID();
            shippingRepository.insertReservation(shipmentId, shopOrderId, "GHN", Map.of("addressLine1", "Pickup"),
                    recipient, 30_000, "MOCK", "FCIT" + shopOrderId.toString().replace("-", ""));
            assertThat(shippingRepository.confirmBooking(shipmentId,
                    new com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingProvider.Booking(
                            "TRACK-123", 30_000, eta, "ready_to_pick"))).isTrue();
            var shipment = orderRepository.order(buyer.id(), order.id()).orElseThrow().shops().getFirst().shipment();
            assertThat(shipment.trackingNumber()).isEqualTo("TRACK-123");
            assertThat(shipment.estimatedDeliveryAt()).isEqualTo(eta);
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.setContext(previous);
        }
    }

    @Test void editingShopPickupUpdatesItsConfiguredCarrierOrigin() {
        UUID shopId = newShop(), addressId = UUID.randomUUID();
        jdbc.update("""
                insert into shop_pickup_addresses(id,shop_id,contact_name,contact_phone,province_name,ward_name,address_detail,is_default_pickup)
                values(?,?,'Shop','0901234567','Old province','Old ward','Old street',true)
                """, addressId, shopId);
        jdbc.update("insert into shop_shipping_configs(shop_id,provider_id,pickup_address_id) "
                + "select ?,id,? from shipping_providers where code='GHN'", shopId, addressId);
        var request = new tools.jackson.databind.ObjectMapper().readValue("""
                {"pickupAddress":{"contactName":"Shop","contactPhone":"0901234567","addressLine1":"New street",
                "ward":"New ward","province":"New province","countryCode":"VN"}}
                """, com.fashioncommerce.fashioncommercebackend.shop.dto.ShopDtos.UpdateRequest.class);
        shopProfiles.update(shopId, request);
        assertThat(shopProfiles.shippingProviders(shopId)).singleElement()
                .satisfies(provider -> assertThat(provider.enabled()).isTrue());
        assertThat(fulfillment.origin(shopId, "GHN").snapshot()).containsEntry("addressDetail", "New street")
                .containsEntry("provinceName", "New province").containsEntry("wardName", "New ward");
    }

    @Test void cartAddressAndCheckoutSnapshotUsePostgresSchema() {
        UserResponse buyer = newUser();
        var cart = commerce.ensureCart(buyer.id());
        CreateAddressRequest addressRequest = new CreateAddressRequest("Integration Buyer", "0901234567",
                "1 Test Street", null, "Test Ward", "Test District", "Test Province", "01", null, "VN", true);
        UUID addressId = commerce.createAddress(buyer.id(), addressRequest, true);
        var address = commerce.address(buyer.id(), addressId).orElseThrow();
        RecipientSnapshot recipient = new RecipientSnapshot(address.recipientName(), address.recipientPhone(),
                address.addressLine1(), address.addressLine2(), address.ward(), address.district(),
                address.province(), address.provinceCode(), address.postalCode(), address.countryCode());
        CheckoutItemSnapshot item = new CheckoutItemSnapshot(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "Integration Product", "IT-SKU", Map.of("SIZE", "M"), "integration/main.jpg",
                "https://cdn.example/integration/main.jpg", 100_000, 2, 200_000);
        CheckoutShopSnapshot shop = new CheckoutShopSnapshot(UUID.randomUUID(), "Integration Shop", "integration-shop",
                200_000, 30_000, 0, 230_000, List.of(item));
        UUID snapshotId = commerce.createCheckoutSnapshot(buyer.id(), cart.id(), cart.version(), recipient,
                List.of(shop), List.of(), 200_000, 30_000, 0, 230_000, Instant.now().plusSeconds(900));

        assertThat(jdbc.queryForObject("select status from checkout_snapshots where id=?", String.class, snapshotId))
                .isEqualTo("READY");
        assertThat(jdbc.queryForObject("select jsonb_array_length(items_snapshot) from checkout_snapshots where id=?",
                Integer.class, snapshotId)).isEqualTo(1);
    }

    private <T> T as(UserResponse user, Supplier<T> action) {
        var previous = org.springframework.security.core.context.SecurityContextHolder.getContext();
        var context = org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
        context.setAuthentication(identity(user));
        org.springframework.security.core.context.SecurityContextHolder.setContext(context);
        try { return action.get(); }
        finally { org.springframework.security.core.context.SecurityContextHolder.setContext(previous); }
    }

    private record CodFlow(UserResponse buyer, UserResponse staff, UserResponse operator, UserResponse finance,
                           UUID shopId, UUID orderId, UUID shopOrderId) { }

    private CodFlow packedCodOrder() {
        UserResponse buyer = newUser(), staff = newUser(), operator = newUser(), financeUser = newUser();
        UUID shopId = newShop();
        joinShop(staff.id(), shopId);
        grant(operator.id(), "PLATFORM_OPERATIONS");
        grant(financeUser.id(), "PLATFORM_FINANCE_OPERATOR");
        jdbc.update("insert into shop_settings(shop_id,allow_cod,auto_accept_orders,return_window_days) values(?,true,true,7) "
                + "on conflict(shop_id) do update set allow_cod=true,auto_accept_orders=true,return_window_days=7", shopId);
        UUID pickup = UUID.randomUUID();
        jdbc.update("""
                insert into shop_pickup_addresses(id,shop_id,contact_name,contact_phone,province_name,ward_name,address_detail,is_default_pickup)
                values(?,?,'Shop','0901234567','HCM','Ben Nghe','1 Pickup',true)
                """, pickup, shopId);
        jdbc.update("insert into shop_shipping_configs(shop_id,provider_id,pickup_address_id) "
                + "select ?,id,? from shipping_providers where code='GHN'", shopId, pickup);

        String sku = "E2E-" + productIdSuffix();
        var create = new CreateProductRequest(UUID.fromString("10000000-0000-0000-0000-000000000001"), null, sku,
                "E2E Shirt", "Shipping flow", null, null, Gender.UNISEX, null, null, List.of(),
                List.of(new VariantRequest(sku, null, Map.of(), 199_000, null, 250, null, null, null, 10, 0)),
                List.of(new ImageRequest("https://cdn.example/e2e.jpg", "Main", 0, true, null)));
        UUID productId = products.create(buyer.id(), shopId, create, "e2e-" + productIdSuffix());
        assertThat(products.publish(productId, 0)).isTrue();
        UUID variantId = products.response(productId).variants().getFirst().id();
        var cart = commerce.ensureCart(buyer.id());
        commerce.insertCartItem(cart.id(), variantId, 1);
        UUID cartItemId = commerce.cartItems(cart.id()).getFirst().id();
        var recipient = new RecipientSnapshot("Buyer", "0912345678", "12 Le Loi", null, "Ben Nghe", null, "HCM",
                null, null, "VN");
        var item = new CheckoutItemSnapshot(cartItemId, variantId, productId, "E2E Shirt", sku, Map.of(),
                "https://cdn.example/e2e.jpg", "https://cdn.example/e2e.jpg", 199_000, 1, 199_000);
        var shopSnapshot = new CheckoutShopSnapshot(shopId, "IT Shop", "shop", 199_000, 30_000, 0, 229_000, List.of(item));
        UUID snapshotId = commerce.createCheckoutSnapshot(buyer.id(), cart.id(), cart.version(), recipient,
                List.of(shopSnapshot), List.of(), 199_000, 30_000, 0, 229_000, Instant.now().plusSeconds(900));
        var order = as(buyer, () -> orderService.place(buyer.id(), "e2e-" + UUID.randomUUID(),
                new PlaceOrderRequest(snapshotId, PaymentMethod.COD, null, null)));
        UUID shopOrderId = order.shops().getFirst().id();
        jdbc.update("update shop_orders set status='READY_TO_SHIP' where id=?", shopOrderId);
        return new CodFlow(buyer, staff, operator, financeUser, shopId, order.id(), shopOrderId);
    }

    @Test void deliveryCodReconciliationCompletionAndSettlementAreSeparatedEndToEnd() {
        CodFlow flow = packedCodOrder();
        UserResponse buyer = flow.buyer(), staff = flow.staff(), operator = flow.operator(), financeUser = flow.finance();
        UUID shopId = flow.shopId(), shopOrderId = flow.shopOrderId();
        var order = new Object() { UUID id() { return flow.orderId(); } };
        long entriesBefore = jdbc.queryForObject("select count(*) from shop_finance_entries where shop_id=?", Long.class, shopId);

        // Shop staff request a MOCK booking; a double click never creates a second carrier order.
        var parcel = new com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingDtos.ParcelRequest(
                "GHN", "MOCK", 800, 30, 20, 5, null, null, null, null);
        var first = as(staff, () -> shippingBookings.request(shopId, shopOrderId, parcel));
        var second = as(staff, () -> shippingBookings.request(shopId, shopOrderId, parcel));
        assertThat(second.shipment().id()).isEqualTo(first.shipment().id());
        assertThat(first.shipment().trackingNumber()).startsWith("MOCK-FC");
        assertThat(jdbc.queryForObject("select count(*) from shipments where shop_order_id=?", Long.class, shopOrderId)).isOne();
        UUID shipmentId = first.shipment().id();
        UUID codId = jdbc.queryForObject("select id from cod_collections where shop_order_id=?", UUID.class, shopOrderId);

        // The shop cannot simulate carrier events, collect COD or reconcile.
        var simulatePicked = new com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingDtos.SimulateEventRequest(
                "picked", "evt-picked", "Kho HCM", null);
        assertThatThrownBy(() -> as(staff, () -> shippingOperations.simulate(staff.id(), shipmentId, simulatePicked)))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThatThrownBy(() -> as(staff, () -> codOperations.reconcile(staff.id(), codId,
                new com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentDtos.ReconcileCodCollectionRequest("X", null, null))))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        // Operations simulate the sandbox carrier; replaying the same event id is harmless.
        as(operator, () -> shippingOperations.simulate(operator.id(), shipmentId, simulatePicked));
        as(operator, () -> shippingOperations.simulate(operator.id(), shipmentId, simulatePicked));
        assertThat(jdbc.queryForObject("select status from shop_orders where id=?", String.class, shopOrderId)).isEqualTo("SHIPPED");
        as(operator, () -> shippingOperations.simulate(operator.id(), shipmentId,
                new com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingDtos.SimulateEventRequest(
                        "delivered", "evt-delivered", null, null)));
        assertThat(jdbc.queryForObject("select status from shop_orders where id=?", String.class, shopOrderId)).isEqualTo("DELIVERED");
        assertThat(jdbc.queryForObject("select status from cod_collections where id=?", String.class, codId)).isEqualTo("COLLECTED");
        assertThat(jdbc.queryForObject("select count(*) from shipping_event_inbox where shipment_id=?", Long.class, shipmentId)).isEqualTo(2);
        assertThatThrownBy(() -> as(operator, () -> codOperations.reconcile(operator.id(), codId,
                new com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentDtos.ReconcileCodCollectionRequest("X", null, null))))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        // Finance reconciles; this alone pays nobody.
        as(financeUser, () -> codOperations.reconcile(financeUser.id(), codId,
                new com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentDtos.ReconcileCodCollectionRequest(
                        "SANDBOX-STATEMENT-1", null, "Mock statement")));
        assertThat(settlementReleases.runOnce().released()).isZero();

        // Buyer confirms receipt: completion is separate from delivery and closes the claim window.
        as(buyer, () -> { completion.confirmReceived(buyer.id(), order.id(), shopOrderId); return null; });
        assertThat(jdbc.queryForObject("select status from shop_orders where id=?", String.class, shopOrderId)).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("select status from orders where id=?", String.class, order.id())).isEqualTo("COMPLETED");

        // The system releases once and credits the seller ledger once: sale credit plus platform fee.
        assertThat(settlementReleases.runOnce().released()).isOne();
        assertThat(settlementReleases.runOnce().released()).isZero();
        assertThat(jdbc.queryForObject("select ledger_mode from seller_settlement_releases where shop_order_id=?",
                String.class, shopOrderId)).isEqualTo("LEDGER");
        assertThat(jdbc.queryForObject("select count(*) from shop_finance_entries where shop_id=?", Long.class, shopId))
                .isEqualTo(entriesBefore + 2);
        assertThat(jdbc.queryForObject("select status from shop_finance_settlements where shop_order_id=?",
                String.class, shopOrderId)).isEqualTo("SETTLED");
    }

    @Test void claimWindowExpiryCompletesAndReleasesOnceButAnOpenReturnBlocksBoth() {
        CodFlow flow = packedCodOrder();
        var parcel = new com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingDtos.ParcelRequest(
                "GHN", "MOCK", 500, 20, 20, 5, null, null, null, null);
        UUID shipmentId = as(flow.staff(), () -> shippingBookings.request(flow.shopId(), flow.shopOrderId(), parcel))
                .shipment().id();
        for (String status : List.of("picked", "delivering", "delivered")) {
            as(flow.operator(), () -> shippingOperations.simulate(flow.operator().id(), shipmentId,
                    new com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingDtos.SimulateEventRequest(
                            status, null, null, null)));
        }
        UUID codId = jdbc.queryForObject("select id from cod_collections where shop_order_id=?", UUID.class, flow.shopOrderId());
        as(flow.finance(), () -> codOperations.reconcile(flow.finance().id(), codId,
                new com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentDtos.ReconcileCodCollectionRequest(
                        "SANDBOX-2", null, null)));
        // Inside the 7-day window nothing completes or releases.
        assertThat(settlementReleases.runOnce()).isEqualTo(
                new com.fashioncommerce.fashioncommercebackend.finance.settlement.SettlementReleaseService.RunResult(0, 0, 0));

        jdbc.update("update shipments set delivered_at=now()-interval '8 days' where id=?", shipmentId);
        // Changing historical delivery timestamps or current shop settings must not change the stored deadline.
        jdbc.update("update shop_settings set return_window_days=0 where shop_id=?", flow.shopId());
        assertThat(settlementReleases.runOnce().completedOrders()).isZero();
        jdbc.update("update shop_orders set claim_deadline_at=now()-interval '1 day' where id=?", flow.shopOrderId());
        UUID returnId = UUID.randomUUID();
        jdbc.update("""
                insert into return_requests(id,order_id,shop_order_id,buyer_id,reason_code,status)
                values(?,?,?,?,'DAMAGED','REQUESTED')
                """, returnId, flow.orderId(), flow.shopOrderId(), flow.buyer().id());
        assertThat(settlementReleases.runOnce().completedOrders()).isZero();
        assertThat(jdbc.queryForObject("select status from shop_orders where id=?", String.class, flow.shopOrderId()))
                .isEqualTo("DELIVERED");

        jdbc.update("update return_requests set status='REJECTED' where id=?", returnId);
        var result = settlementReleases.runOnce();
        assertThat(result.completedOrders()).isOne();
        assertThat(result.released()).isOne();
        assertThat(jdbc.queryForObject("select release_reason from seller_settlement_releases where shop_order_id=?",
                String.class, flow.shopOrderId())).isEqualTo("CLAIM_WINDOW_EXPIRED");
        assertThat(settlementReleases.runOnce().released()).isZero();
    }

    private String productIdSuffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentRegistrationCreatesExactlyOneAccount() throws Exception {
        String email = "it-race-" + UUID.randomUUID() + "@example.com";
        try {
            List<Boolean> outcomes = race(() -> auth.register(registration(email)), () -> auth.register(registration(email.toUpperCase(Locale.ROOT))));
            assertThat(outcomes).containsExactlyInAnyOrder(true, false);
            assertThat(jdbc.queryForObject("select count(*) from users where lower(email)=?", Integer.class, email)).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from user_credentials c join users u on u.id=c.user_id where u.email=?", Integer.class, email)).isEqualTo(1);
        } finally { jdbc.update("delete from users where lower(email)=?", email); }
    }
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentRefreshAllowsOneRequestAndRejectedLoginCommitsCounter() throws Exception {
        UserResponse user = newUser();
        try {
            assertThatThrownBy(() -> auth.login(new LoginRequest(user.email(), "wrong"))).isInstanceOf(InvalidCredentialsException.class);
            assertThat(jdbc.queryForObject("select failed_attempts from user_credentials where user_id=?", Integer.class, user.id())).isEqualTo(1);
            TokenResponse token = login(user);
            List<Boolean> outcomes = race(() -> auth.refresh(new RefreshRequest(token.refreshToken())), () -> auth.refresh(new RefreshRequest(token.refreshToken())));
            assertThat(outcomes).containsExactlyInAnyOrder(true, false);
        } finally { jdbc.update("delete from users where id=?", user.id()); }
    }
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rollbackRemovesUserCredentialAndRoleTogether() {
        String email = "it-rollback-" + UUID.randomUUID() + "@example.com";
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        UUID userId = transaction.execute(status -> {
            UserResponse user = auth.register(registration(email));
            assertThat(credentials.findById(user.id())).isPresent();
            assertThat(authorization.platformRoles(user.id())).containsExactly("CUSTOMER");
            status.setRollbackOnly();
            return user.id();
        });
        assertThat(jdbc.queryForObject("select count(*) from users where id=?", Integer.class, userId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from user_credentials where user_id=?", Integer.class, userId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from user_platform_roles where user_id=?", Integer.class, userId)).isZero();
    }
    private List<Boolean> race(Supplier<?> a, Supplier<?> b) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (Supplier<?> action : List.of(a, b)) futures.add(executor.submit(() -> {
                ready.countDown(); if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Race start timed out");
                try { action.get(); return true; }
                catch (com.fashioncommerce.fashioncommercebackend.common.exception.ApiException | org.springframework.dao.DataIntegrityViolationException ex) { return false; }
            }));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue(); start.countDown();
            return List.of(futures.get(0).get(20, TimeUnit.SECONDS), futures.get(1).get(20, TimeUnit.SECONDS));
        } finally { executor.shutdownNow(); }
    }
}
