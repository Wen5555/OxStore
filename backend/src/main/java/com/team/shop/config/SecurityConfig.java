package com.team.shop.config;

import com.team.shop.security.JwtAuthFilter;
import com.team.shop.agent.AgentIdempotencyFilter;
import com.team.shop.agent.AgentSecurityFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.annotation.Order;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.http.HttpMethod;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * 安全配置：买家接口放行，卖家后台接口要求 JWT。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;
    private final AgentSecurityFilter agentSecurityFilter;
    private final AgentIdempotencyFilter agentIdempotencyFilter;

    public SecurityConfig(JwtAuthFilter jwtAuthFilter, AgentSecurityFilter agentSecurityFilter,
                          AgentIdempotencyFilter agentIdempotencyFilter) {
        this.jwtAuthFilter = jwtAuthFilter;
        this.agentSecurityFilter = agentSecurityFilter;
        this.agentIdempotencyFilter = agentIdempotencyFilter;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    // The Agent filters run inside agentFilterChain only. Without these, Spring Boot would also register every
    // Filter bean in the servlet container (a second, redundant pass over every request).
    @Bean
    public FilterRegistrationBean<AgentSecurityFilter> agentSecurityFilterRegistration(AgentSecurityFilter filter) {
        FilterRegistrationBean<AgentSecurityFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<AgentIdempotencyFilter> agentIdempotencyFilterRegistration(AgentIdempotencyFilter filter) {
        FilterRegistrationBean<AgentIdempotencyFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    @Order(1)
    public SecurityFilterChain agentFilterChain(HttpSecurity http) throws Exception {
        http.securityMatcher("/.well-known/acp.json", "/api/agent/**", "/carts/**", "/checkout_sessions/**")
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .addFilterBefore(agentSecurityFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(agentIdempotencyFilter, AgentSecurityFilter.class);
        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(eh -> eh
                        // 未认证/无权限时也返回统一 ApiResponse 结构，供前端按 401 跳转登录页
                        .authenticationEntryPoint((request, response, ex) ->
                                writeJson(response, 401, 40101, authenticationMessage(request)))
                        .accessDeniedHandler((request, response, ex) ->
                                writeJson(response, 403, 40301,
                                        request.getRequestURI().equals(request.getContextPath() + "/api/me/cart/move-to-favorites")
                                                ? "无此权限" : (request.getRequestURI().contains("/after-sales") || request.getRequestURI().contains("/addresses") || request.getRequestURI().endsWith("/logistics") ? "无权操作" : "角色无权访问"))))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/**", "/api/categories/**", "/api/images/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/products/**").permitAll()
                        .requestMatchers("/api/products/*/auction/bids").hasRole("CUSTOMER")
                        .requestMatchers("/api/admin/auth/login").permitAll()
                        .requestMatchers("/api/me/favorites/**", "/api/me/cart/**",
                                "/api/me/legacy-intents").hasRole("CUSTOMER")
                        .requestMatchers("/api/cart-previews/*/import").hasRole("CUSTOMER")
                        .requestMatchers("/api/admin/legacy-intents").hasRole("SELLER")
                        .requestMatchers("/api/after-sale-attachments/**", "/api/logistics/carriers").authenticated()
                        .requestMatchers("/api/admin/**").hasRole("SELLER")
                        .requestMatchers("/api/me/**", "/api/products/*/intents").hasRole("CUSTOMER")
                        .anyRequest().permitAll()
                )
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private void writeJson(jakarta.servlet.http.HttpServletResponse response, int status, int code, String message)
            throws java.io.IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        new ObjectMapper().writeValue(response.getWriter(), com.team.shop.dto.ApiResponse.error(code, message));
    }

    private String authenticationMessage(jakarta.servlet.http.HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if(path.startsWith("/api/me/addresses")) return "无权操作";
        if (path.startsWith("/api/admin/orders/") && path.endsWith("/cancel")) return "请先登录后台";
        return Boolean.TRUE.equals(request.getAttribute(JwtAuthFilter.INVALID_TOKEN)) ? "请重新登录" : "请先登录";
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(List.of("*"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
