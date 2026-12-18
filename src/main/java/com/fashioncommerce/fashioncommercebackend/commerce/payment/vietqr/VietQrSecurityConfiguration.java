package com.fashioncommerce.fashioncommercebackend.commerce.payment.vietqr;

import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods=false)
public class VietQrSecurityConfiguration {
    /** HMAC authentication uses original request bytes; customer JWTs cannot authorize bank events. */
    @Bean @Order(1)
    SecurityFilterChain vietQrCallbacks(HttpSecurity http) throws Exception {
        return http.securityMatcher("/api/v1/integrations/sepay/**")
                .csrf(csrf->csrf.disable()).sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(c->c.disable()).formLogin(f->f.disable()).httpBasic(b->b.disable()).logout(l->l.disable())
                .authorizeHttpRequests(a->a.requestMatchers(HttpMethod.POST,
                        "/api/v1/integrations/sepay/webhook",
                        "/api/v1/integrations/sepay/test/webhook").permitAll().anyRequest().denyAll()).build();
    }
}
