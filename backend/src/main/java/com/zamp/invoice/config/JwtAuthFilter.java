package com.zamp.invoice.config;

import com.zamp.invoice.repository.UserRepository;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Date;
import java.util.List;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {
    private final JwtService jwtService;
    private final UserRepository userRepository;

    public JwtAuthFilter(JwtService jwtService, UserRepository userRepository) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        String token = null;
        if (header != null && header.startsWith("Bearer ")) {
            token = header.substring(7);
        } else if ("GET".equalsIgnoreCase(request.getMethod())) {
            // Allow token in query for safe browser-open links (e.g. PDF view in new tab).
            String qp = request.getParameter("access_token");
            if (qp != null && !qp.isBlank()) token = qp;
        }
        if (token != null) {
            try {
                Claims claims = jwtService.parse(token);
                String email = claims.getSubject();
                userRepository.findByEmail(email).ifPresent(user -> {
                    if (!user.isActive()) return;
                    var auth = new UsernamePasswordAuthenticationToken(
                            user, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
                    SecurityContextHolder.getContext().setAuthentication(auth);

                    // If token is about to expire in 30 seconds, issue a refreshed token.
                    Date expiration = claims.getExpiration();
                    if (expiration != null) {
                        long millisLeft = expiration.getTime() - System.currentTimeMillis();
                        if (millisLeft >= 0 && millisLeft <= 30_000) {
                            String refreshedToken = jwtService.generateToken(user);
                            response.setHeader("X-New-Token", refreshedToken);
                            response.setHeader("Access-Control-Expose-Headers", "X-New-Token");
                        }
                    }
                });
            } catch (Exception ex) {
                // invalid token -> unauthenticated
                logger.debug("JWT auth failed: " + ex.getMessage());
            }
        }
        filterChain.doFilter(request, response);
    }
}
