package com.apiproject.security;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Usuario que queda metido en el SecurityContext cuando el JWT es valido.
 * Es lo que llega con @AuthenticationPrincipal: de aca salen el id y el rol (ADMIN/CLIENT/MCP)
 * para saber de quien son los datos que se estan tocando.
 */
public record AuthenticatedUser(
        Long id,
        String subject,
        String accountType,
        Collection<? extends GrantedAuthority> authorities
) implements UserDetails {

    public static AuthenticatedUser fromToken(Long id, String subject, String accountType) {
        String normalizedAccountType = accountType.toUpperCase(Locale.ROOT);
        return new AuthenticatedUser(
                id,
                subject,
                normalizedAccountType,
                List.of(new SimpleGrantedAuthority("ROLE_" + normalizedAccountType))
        );
    }

    public boolean isAdmin() {
        return "ADMIN".equals(accountType);
    }

    public boolean isClient() {
        return "CLIENT".equals(accountType);
    }

    @Override
    public String getPassword() {
        return null;
    }

    @Override
    public String getUsername() {
        return subject;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }
}