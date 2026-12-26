package com.app.euristic.auth

import android.content.Context
import com.app.euristic.util.SecureStore

/**
 * Read-only account state for Settings UI. Honest by construction: status
 * comes from the stored session cookie plus the last live verification
 * result persisted by AccountsImportScreen — never fabricated.
 */
data class ServiceAccountState(
    val service: MusicService,
    val status: AccountStatus,
    val accountName: String,
    val avatarUrl: String,
    val lastVerifiedAtMs: Long,
)

object AccountState {
    fun snapshot(secureStore: SecureStore): List<ServiceAccountState> =
        MusicService.entries.map { service ->
            val verified = when (secureStore.get(service.secureKey + "_verified")) {
                "1" -> true
                "0" -> false
                else -> null
            }
            ServiceAccountState(
                service = service,
                status = AccountSessions.status(secureStore, service, verified),
                accountName = secureStore.get(service.secureKey + "_name").orEmpty(),
                avatarUrl = secureStore.get(service.secureKey + "_avatar").orEmpty(),
                lastVerifiedAtMs = secureStore.get(service.secureKey + "_verified_at")
                    ?.toLongOrNull() ?: 0L,
            )
        }

    fun forService(secureStore: SecureStore, service: MusicService): ServiceAccountState =
        snapshot(secureStore).first { it.service == service }

    /** Called by AccountsImportScreen after a live verification attempt. */
    fun recordVerification(
        secureStore: SecureStore,
        service: MusicService,
        verified: Boolean,
        accountName: String? = null,
        avatarUrl: String? = null,
    ) {
        secureStore.put(service.secureKey + "_verified", if (verified) "1" else "0")
        secureStore.put(
            service.secureKey + "_verified_at",
            System.currentTimeMillis().toString(),
        )
        if (!accountName.isNullOrBlank()) {
            secureStore.put(service.secureKey + "_name", accountName)
        }
        if (!avatarUrl.isNullOrBlank()) {
            secureStore.put(service.secureKey + "_avatar", avatarUrl)
        }
    }

    fun disconnect(context: Context, secureStore: SecureStore, service: MusicService) {
        AccountSessions.disconnect(context, secureStore, service)
        secureStore.remove(service.secureKey + "_verified")
        secureStore.remove(service.secureKey + "_verified_at")
        secureStore.remove(service.secureKey + "_name")
        secureStore.remove(service.secureKey + "_avatar")
    }
}
