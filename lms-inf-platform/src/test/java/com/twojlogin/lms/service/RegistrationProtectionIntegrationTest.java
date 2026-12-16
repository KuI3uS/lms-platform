package com.twojlogin.lms.service;

import com.twojlogin.lms.controller.AuthController;
import com.twojlogin.lms.dto.RegisterRequest;
import com.twojlogin.lms.security.AuthCookieService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.net.http.HttpClient;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class RegistrationProtectionIntegrationTest {
    private AuthService authService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        authService = mock(AuthService.class);
        RegistrationProtectionService protection = new RegistrationProtectionService(
                new DisposableEmailDomainService(true, "", "", mock(HttpClient.class)));
        mvc = standaloneSetup(new AuthController(authService, mock(AuthCookieService.class), protection)).build();
    }

    @Test
    void rejectsDisposableSignupBeforeCreatingAnAccountOrSendingEmail() throws Exception {
        signUp("uczen@20minutemail.com", 400);
        verifyNoInteractions(authService);
    }

    @Test
    void letsPermanentAddressReachNormalAccountVerification() throws Exception {
        signUp("uczen@wp.pl", 201);
        verify(authService).register(argThat(request -> "uczen@wp.pl".equals(request.email)));
    }

    @Test
    void allowsOneHundredStudentsToRegisterFromOneSchoolIpWithoutWaiting() throws Exception {
        for (int i = 0; i < 100; i++) {
            signUp("uczen" + i + "@wp.pl", 201);
        }
        verify(authService, times(100)).register(any(RegisterRequest.class));
    }

    @Test
    void repeatedDuplicateAccountsKeepTheirRealErrorAndDoNotBlockOtherStudents() throws Exception {
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Konto z tym adresem email już istnieje."))
                .when(authService).register(argThat(request -> "old@wp.pl".equals(request.email)));
        for (int i = 0; i < 100; i++) {
            signUp("old@wp.pl", 409);
        }
        signUp("new@wp.pl", 201);
        verify(authService).register(argThat(request -> "new@wp.pl".equals(request.email)));
    }

    @Test
    void repeatedInvalidOrDisposableAddressesDoNotStartAnIpOrEmailCooldown() throws Exception {
        for (int i = 0; i < 100; i++) {
            signUp("invalid-address", 400);
            signUp("blocked@20minutemail.com", 400);
        }
        verifyNoInteractions(authService);
        signUp("corrected@wp.pl", 201);
        verify(authService).register(argThat(request -> "corrected@wp.pl".equals(request.email)));
    }

    private void signUp(String email, int expectedStatus) throws Exception {
        mvc.perform(post("/api/auth/register")
                        .with(request -> {
                            request.setRemoteAddr("203.0.113.10");
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"test-password\"}"))
                .andExpect(status().is(expectedStatus));
    }
}
