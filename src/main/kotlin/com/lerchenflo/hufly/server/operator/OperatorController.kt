package com.lerchenflo.hufly.server.operator

import com.lerchenflo.hufly.server.authentication.requireNewEmail
import com.lerchenflo.hufly.server.core.Clock
import com.lerchenflo.hufly.server.core.badRequest
import com.lerchenflo.hufly.server.core.logging.LogUser
import com.lerchenflo.hufly.server.core.parseObjectId
import com.lerchenflo.hufly.server.core.security.HashEncoder
import com.lerchenflo.hufly.server.core.security.OPERATOR_ROLE
import com.lerchenflo.hufly.server.core.security.generatePassword
import com.lerchenflo.hufly.server.core.security.requireNewPassword
import com.lerchenflo.hufly.server.repository.AccountRepository
import com.lerchenflo.hufly.server.repository.RefreshTokenRepository
import com.lerchenflo.hufly.server.repository.StableRepository
import com.lerchenflo.hufly.server.repository.UserRepository
import com.lerchenflo.hufly.server.stable.StableDeletionService
import com.lerchenflo.hufly.server.stable.StableOnboardingService
import com.lerchenflo.hufly.server.stable.model.SubscriptionStatus
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.slf4j.LoggerFactory
import org.springframework.core.io.ClassPathResource
import org.springframework.core.io.Resource
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

/**
 * Operator website: creates stables with their first admin, deletes them with all their data and sets new passwords for
 * forgotten ones (no email service yet). Lives under OPERATOR_PATH behind HTTP Basic
 * (see `SecurityConfig.operatorFilterChain`). The page is not in `static/`, so it only exists under that path.
 */
@RestController
@RequestMapping("\${operator.path}")
class OperatorController(
    private val onboarding: StableOnboardingService,
    private val deletion: StableDeletionService,
    private val stableRepository: StableRepository,
    private val userRepository: UserRepository,
    private val accountRepository: AccountRepository,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val hashEncoder: HashEncoder,
    private val clock: Clock,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    data class CreateStableRequest(
        @field:NotBlank @field:Size(max = 100) val stableName: String,
        @field:NotBlank val adminEmail: String,
        @field:NotBlank @field:Size(max = 100) val adminDisplayName: String,
    )

    data class DeleteStableRequest(@field:NotBlank @field:Size(max = 100) val confirmName: String)

    data class CreatedStableResponse(val stableId: String, val stableName: String, val adminEmail: String, val generatedPassword: String)

    data class StableSummary(
        val id: String,
        val name: String,
        val adminEmail: String?,
        val subscriptionStatus: SubscriptionStatus,
        val createdAt: Long,
    )

    data class AccountStable(val id: String, val name: String, val admin: Boolean)

    data class AccountSummary(
        val id: String,
        val email: String,
        val displayName: String,
        val createdAt: Long,
        val mustChangePassword: Boolean,
        val stables: List<AccountStable>,
    )

    /** Without [password] (or a blank one) the server generates it. */
    data class ResetPasswordRequest(val password: String? = null)

    data class PasswordResetResponse(val email: String, val password: String)

    @GetMapping(produces = [MediaType.TEXT_HTML_VALUE])
    fun page(): Resource {
        requireOperator()
        return ClassPathResource("operator/index.html")
    }

    @GetMapping("/api/stables")
    fun listStables(): List<StableSummary> {
        requireOperator()
        return stableRepository.findByDeletedFalse().sortedByDescending { it.createdAt }.map { stable ->
            StableSummary(
                id = stable.id.toHexString(),
                name = stable.name,
                adminEmail = userRepository.findById(stable.adminUserId)?.email,
                subscriptionStatus = stable.subscriptionStatus,
                createdAt = stable.createdAt,
            )
        }
    }

    /**
     * Creates a stable and its admin's login with a generated password, answered once. JSON only: a form post from
     * another website cannot reuse the browser's cached Basic credentials.
     * Keywords: create, stable, admin, login, operator, onboarding
     */
    @PostMapping("/api/stables", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun createStable(@Valid @RequestBody request: CreateStableRequest): CreatedStableResponse {
        requireOperator()
        requireNewEmail(request.adminEmail)
        val password = generatePassword()
        val created = onboarding.createStable(request.stableName, request.adminEmail, request.adminDisplayName, password)
        return CreatedStableResponse(created.stable.id.toHexString(), created.stable.name, created.admin.email, password)
    }

    /** Deletes the stable with all its data; JSON only like [createStable]. */
    @DeleteMapping("/api/stables/{id}", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteStable(@PathVariable id: String, @Valid @RequestBody request: DeleteStableRequest) {
        requireOperator()
        deletion.deleteStable(parseObjectId(id), request.confirmName)
    }

    /** Live logins whose email or name contains [query], at most 50, with their stables. */
    @GetMapping("/api/accounts")
    fun searchAccounts(@RequestParam(required = false) query: String?): List<AccountSummary> {
        requireOperator()
        val text = query?.trim().orEmpty()
        if (text.length !in 2..100) throw badRequest("query must have 2 to 100 characters")
        val accounts = accountRepository
            .findTop50ByDeletedFalseAndEmailContainingIgnoreCaseOrDeletedFalseAndDisplayNameContainingIgnoreCaseOrderByEmailAsc(text, text)
        val memberships = userRepository.findByAccountIdInAndDeletedFalse(accounts.map { it.id }).groupBy { it.accountId }
        val stables = memberships.values.flatten().map { it.stableId }.distinct()
            .mapNotNull { stableRepository.findById(it) }.filterNot { it.deleted }.associateBy { it.id }
        return accounts.map { account ->
            AccountSummary(
                id = account.id.toHexString(),
                email = account.email,
                displayName = account.displayName,
                createdAt = account.createdAt,
                mustChangePassword = account.mustChangePassword,
                stables = memberships[account.id].orEmpty().mapNotNull { member ->
                    stables[member.stableId]?.let { AccountStable(it.id.toHexString(), it.name, admin = it.adminUserId == member.id) }
                },
            )
        }
    }

    /**
     * Sets a new password for a forgotten one and ends every session of the login; the user must change it after the
     * next login. JSON only like [createStable].
     */
    @PostMapping("/api/accounts/{id}/password", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun resetPassword(@PathVariable id: String, @RequestBody request: ResetPasswordRequest): PasswordResetResponse {
        requireOperator()
        val typed = request.password?.takeIf { it.isNotBlank() }?.also(::requireNewPassword)
        val account = accountRepository.findById(parseObjectId(id))?.takeUnless { it.deleted }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "No such login")
        val password = typed ?: generatePassword()
        accountRepository.save(account.copy(hashedPassword = hashEncoder.encode(password), mustChangePassword = true, updatedAt = clock.millis()))
        refreshTokenRepository.deleteByUserId(account.id)
        log.info("Operator set a new password for {}", LogUser(account.id))
        return PasswordResetResponse(account.email, password)
    }

    /** Second line of defense in case a request reaches this controller outside the operator filter chain. */
    private fun requireOperator() {
        val authorities = SecurityContextHolder.getContext().authentication?.authorities.orEmpty()
        if (authorities.none { it.authority == "ROLE_$OPERATOR_ROLE" }) throw ResponseStatusException(HttpStatus.NOT_FOUND)
    }
}
