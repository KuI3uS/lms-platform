package com.twojlogin.lms.security;

import com.twojlogin.lms.entity.Role;
import com.twojlogin.lms.entity.User;
import com.twojlogin.lms.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwtFilterAvailabilityTest {
    private final UserRepository users = mock(UserRepository.class);
    private final JwtService jwt = mock(JwtService.class);
    private final JwtFilter filter = new JwtFilter(jwt, new CustomUserDetailsService(users),
            new AuthCookieService(true, "Lax"));
    private final MockFilterChain chain = new MockFilterChain();
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private static final String EMAIL = "student@example.test";

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    private void run(String path) throws Exception {
        var request = new MockHttpServletRequest("GET", path);
        request.setServletPath(path);
        request.setCookies(new Cookie(AuthCookieService.SESSION_COOKIE, "session"));
        when(jwt.extractEmail("session")).thenReturn(EMAIL);
        filter.doFilter(request, response, chain);
    }

    @Test void databaseFailureNeitherAuthenticatesNorDeletesCookies() throws Exception {
        when(users.findByEmail(EMAIL)).thenThrow(new DataAccessResourceFailureException("private details"));
        run("/api/me");
        assertEquals(503, response.getStatus());
        assertNull(chain.getRequest());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertFalse(response.containsHeader("Set-Cookie"));
        assertFalse(response.getContentAsString().contains("private details"));
    }

    @Test void removedAccountStillInvalidatesSession() throws Exception {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.empty());
        run("/api/me");
        assertTrue(response.containsHeader("Set-Cookie"));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test void publicHealthCheckDoesNotAccessDatabaseEvenWithCookie() throws Exception {
        run("/api/health");
        assertNotNull(chain.getRequest());
        verifyNoInteractions(users);
    }

    @Test void verifiedPrincipalCarriesOnlyCurrentRequestProfile() throws Exception {
        var user = new User();
        user.setId(42L); user.setEmail(EMAIL); user.setPassword("placeholder"); user.setRole(Role.STUDENT);
        when(users.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(jwt.isTokenValid(eq("session"), any())).thenReturn(true);
        when(jwt.extractRole("session")).thenReturn("STUDENT");
        run("/api/me");
        var principal = assertInstanceOf(CustomUserDetailsService.SessionUser.class,
                SecurityContextHolder.getContext().getAuthentication().getPrincipal());
        assertEquals(42L, principal.profile().id());
        assertEquals(EMAIL, principal.profile().email());
        verify(users).findByEmail(EMAIL);
    }
}
