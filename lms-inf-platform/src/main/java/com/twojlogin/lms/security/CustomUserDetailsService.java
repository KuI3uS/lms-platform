package com.twojlogin.lms.security;

import com.twojlogin.lms.dto.AuthenticatedUserDto;
import com.twojlogin.lms.entity.User;
import com.twojlogin.lms.repository.UserRepository;
import org.springframework.security.core.userdetails.*;
import org.springframework.stereotype.Service;

@Service
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public CustomUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));

        return new SessionUser(user);
    }

    // Per-request snapshot only. No cross-request caching of permissions or accounts.
    public static final class SessionUser extends org.springframework.security.core.userdetails.User {
        private final AuthenticatedUserDto profile;

        private SessionUser(User user) {
            super(user.getEmail(), user.getPassword(),
                    org.springframework.security.core.authority.AuthorityUtils.createAuthorityList(
                            "ROLE_" + user.getRole().name()));
            this.profile = AuthenticatedUserDto.from(user);
        }

        public AuthenticatedUserDto profile() {
            return profile;
        }
    }
}
