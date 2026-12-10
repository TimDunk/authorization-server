package com.lucas.personal.authorizationserver

import jakarta.servlet.http.HttpServletRequest
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.core.Authentication
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken
import org.springframework.security.oauth2.server.authorization.web.authentication.OAuth2AuthorizationCodeRequestAuthenticationConverter
import org.springframework.security.web.authentication.AuthenticationConverter
import java.util.stream.Collectors

//This is Kotlin class
class UserScopeAuthenticationConverter : AuthenticationConverter {
    private val delegate: AuthenticationConverter = OAuth2AuthorizationCodeRequestAuthenticationConverter()

    override fun convert(request: HttpServletRequest): Authentication? {
        val authentication: Authentication? = delegate.convert(request)

        if (authentication !is OAuth2AuthorizationCodeRequestAuthenticationToken) {
            return authentication
        }

        val user: Authentication? = SecurityContextHolder.getContext().getAuthentication()

        if (user == null || !user.isAuthenticated() || user is AnonymousAuthenticationToken) {
            return authentication
        }

        //get the authorities from the database
        val authorities: MutableSet<String?> = user.getAuthorities().stream()
            .map({ obj: GrantedAuthority? -> obj!!.getAuthority() })
            .collect(Collectors.toSet())

        val filteredScopes = authentication.getScopes().stream()
            .filter { scope: String? ->
                "openid" == scope
                        || authorities.contains(scope)
            }
            .collect(Collectors.toSet()) //only collect the scopes that are also define in the authorities table

        return OAuth2AuthorizationCodeRequestAuthenticationToken(
            authentication.getAuthorizationUri(),
            authentication.getClientId(),
            user,
            authentication.getRedirectUri(),
            authentication.getState(),
            filteredScopes,
            authentication.getAdditionalParameters()
        )
    }
}