package com.lerchenflo.hufly.server.core.security

import jakarta.servlet.DispatcherType
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.webmvc.error.ErrorAttributes
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.core.userdetails.User
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.provisioning.InMemoryUserDetailsManager
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.security.web.authentication.www.BasicAuthenticationEntryPoint
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter
import org.springframework.web.filter.OncePerRequestFilter

@Configuration
@EnableWebSecurity
class SecurityConfig(
    private val jwtAuthFilter: JwtAuthFilter,
    private val unauthenticatedEntryPoint: UnauthenticatedEntryPoint,
) {

    /**
     * Only the website operator, from OPERATOR_USERNAME / OPERATOR_PASSWORD; app users authenticate via [JwtAuthFilter].
     * Without both, or with a password under 12 characters, there is no operator and the operator area stays closed.
     */
    @Bean
    fun userDetailsService(
        @Value("\${operator.username:}") username: String,
        @Value("\${operator.password:}") password: String,
    ): UserDetailsService {
        if (username.isBlank() || password.length < 12) return InMemoryUserDetailsManager()
        val operator = User.withUsername(username)
            .password("{bcrypt}" + BCryptPasswordEncoder().encode(password))
            .roles(OPERATOR_ROLE)
            .build()
        return InMemoryUserDetailsManager(operator)
    }

    /** The operator area lives under an unguessable OPERATOR_PATH and needs HTTP Basic; app tokens never carry the role. */
    @Bean
    @Order(1)
    fun operatorFilterChain(
        http: HttpSecurity,
        @Value("\${operator.path}") operatorPath: String,
        loginGuard: LoginGuard,
        errorAttributes: ErrorAttributes,
    ): SecurityFilterChain {
        val basicEntryPoint = BasicAuthenticationEntryPoint().apply { setRealmName("Hufly"); afterPropertiesSet() }
        // Wrong Basic credentials end here; a request without credentials is only the browser's first try.
        val countingEntryPoint = AuthenticationEntryPoint { request, response, exception ->
            if (request.getHeader("Authorization")?.startsWith("Basic ") == true) loginGuard.operatorLoginFailed(request.remoteAddr)
            basicEntryPoint.commence(request, response, exception)
        }
        val blockedIps = OncePerRequestFilterAdapter { request, response, chain ->
            val retryAfter = loginGuard.operatorRetryAfter(request.remoteAddr)
            if (retryAfter == null) {
                chain.doFilter(request, response)
            } else {
                response.setHeader("Retry-After", retryAfterSeconds(retryAfter).toString())
                response.sendError(HttpStatus.TOO_MANY_REQUESTS.value())
            }
        }
        return http
            .securityMatcher(requireValidOperatorPath(operatorPath), "$operatorPath/**")
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .authorizeHttpRequests { it.anyRequest().hasRole(OPERATOR_ROLE) }
            .httpBasic { it.authenticationEntryPoint(countingEntryPoint) }
            .exceptionHandling { it.authenticationEntryPoint(countingEntryPoint) }
            // Added first, so it also sees the IP block's 429.
            .addFilterBefore(FailedRequestLog(errorAttributes, secretPath = true), BasicAuthenticationFilter::class.java)
            .addFilterBefore(blockedIps, BasicAuthenticationFilter::class.java)
            .build()
    }

    @Bean
    @Order(2)
    fun filterChain(http: HttpSecurity, errorAttributes: ErrorAttributes): SecurityFilterChain = http
        .csrf { it.disable() }
        .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
        .authorizeHttpRequests { auth ->
            auth
                .requestMatchers("/auth/**").permitAll()
                // Public sales website from resources/static; /index.html only via the forward from "/", else 301 to "/"
                .requestMatchers("/", "/support.html", "/impressum.html", "/datenschutz.html", "/konto-loeschen.html", "/assets/**", "/favicon.svg").permitAll()
                .requestMatchers("/robots.txt", "/sitemap.xml").permitAll()
                // Three totals over all stables for the homepage band, nothing per stable or person
                .requestMatchers(HttpMethod.GET, "/public/stats").permitAll()
                .dispatcherTypeMatchers(DispatcherType.FORWARD).permitAll()
                .requestMatchers("/error").permitAll()
                .anyRequest().authenticated()
        }
        .exceptionHandling { it.authenticationEntryPoint(unauthenticatedEntryPoint) }
        .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter::class.java)
        .addFilterAfter(FailedRequestLog(errorAttributes), JwtAuthFilter::class.java)
        .build()
}

const val OPERATOR_ROLE = "OPERATOR"

/** One path segment of at least 4 safe characters; anything else (an empty OPERATOR_PATH, "/", wildcards) stops startup. */
fun requireValidOperatorPath(path: String): String {
    check(Regex("^/[A-Za-z0-9_-]{4,}$").matches(path)) { "OPERATOR_PATH must look like /hb-7f3k2q, got '$path'" }
    return path
}

/** A plain filter from a lambda; not a bean, so it only runs inside the chain it is added to. */
private class OncePerRequestFilterAdapter(
    private val body: (HttpServletRequest, HttpServletResponse, FilterChain) -> Unit,
) : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) =
        body(request, response, filterChain)
}
