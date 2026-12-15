package com.twojlogin.lms.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Cookie;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class JwtFilter extends OncePerRequestFilter {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(JwtFilter.class);
    private final JwtService jwtService;
    private final UserDetailsService userDetailsService;
    private final AuthCookieService cookieService;

    public JwtFilter(
            JwtService jwtService,
            UserDetailsService userDetailsService,
            AuthCookieService cookieService
    ) {
        this.jwtService = jwtService;
        this.userDetailsService = userDetailsService;
        this.cookieService = cookieService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        String path = request.getServletPath();

        if (
                request.getMethod().equals("OPTIONS") ||
                        (request.getMethod().equals("GET") && path.equals("/api/health")) ||
                        path.equals("/api/tutoring/book") ||
                        path.equals("/api/tutoring/available") ||
                        isPublicAuthEndpoint(path)
        ) {
            filterChain.doFilter(request, response);
            return;
        }

        final String token = readToken(request);

        if (token != null) {

            try {
                String email = jwtService.extractEmail(token);

                if (email != null && SecurityContextHolder.getContext().getAuthentication() == null) {

                    UserDetails userDetails = userDetailsService.loadUserByUsername(email);

                    if (jwtService.isTokenValid(token, userDetails)) {

                        String role = jwtService.extractRole(token);

                        var authorities = java.util.List.of(
                                new SimpleGrantedAuthority("ROLE_" + role)
                        );

                        UsernamePasswordAuthenticationToken authToken =
                                new UsernamePasswordAuthenticationToken(
                                        userDetails,
                                        null,
                                        authorities
                                );

                        authToken.setDetails(
                                new WebAuthenticationDetailsSource().buildDetails(request)
                        );

                        SecurityContextHolder.getContext().setAuthentication(authToken);

                    }
                }

            } catch (io.jsonwebtoken.JwtException | IllegalArgumentException
                     | org.springframework.security.core.userdetails.UsernameNotFoundException e) {
                SecurityContextHolder.clearContext();
                cookieService.clearSession(response);
            } catch (RuntimeException unavailable) {
                // A failed lookup isn't evidence of an invalid token. Deny this request
                // without clearing the session of every open tab.
                SecurityContextHolder.clearContext();
                LOG.warn("Session verification unavailable: {}", unavailable.getClass().getSimpleName());
                response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
                response.setHeader("Cache-Control", "no-store");
                response.setContentType("application/json");
                response.setCharacterEncoding("UTF-8");
                response.getWriter().write("{\"message\":\"Nie można teraz sprawdzić sesji. Spróbuj ponownie za chwilę.\"}");
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    private String readToken(HttpServletRequest request) {
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (AuthCookieService.SESSION_COOKIE.equals(cookie.getName())) {
                    return cookie.getValue();
                }
            }
        }

        // Tymczasowa zgodność dla klientów API podczas migracji na ciasteczka.
        String authHeader = request.getHeader("Authorization");
        return authHeader != null && authHeader.startsWith("Bearer ")
                ? authHeader.substring(7)
                : null;
    }

    private boolean isPublicAuthEndpoint(String path) {
        return path.equals("/api/auth/login")
                || path.equals("/api/auth/register")
                || path.equals("/api/auth/forgot-password")
                || path.equals("/api/auth/reset-password")
                || path.equals("/api/auth/resend-verification")
                || path.equals("/api/auth/verify-email")
                || path.equals("/api/auth/csrf");
    }
}
