package com.smartgarage.android.data

import com.smartgarage.android.data.remote.AppConfigDto
import com.smartgarage.android.data.remote.BackendApi
import com.smartgarage.android.data.remote.BrandsResponse
import com.smartgarage.android.data.remote.CountryDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * The SmartGarage account (email + password on the backend) and the public "which cars are
 * supported" catalog. Cars belong to the account, so they come back after a reinstall or on a new phone.
 */
class AccountRepository(private val api: BackendApi) {

    /** Signed-in email, or null when signed out. */
    val account: StateFlow<String?> get() = api.account

    suspend fun config(): AppConfigDto = io { api.config() }
    suspend fun signUp(email: String, password: String) = io { api.signUp(email, password) }
    suspend fun logIn(email: String, password: String) = io { api.logIn(email, password) }
    suspend fun logOut() = io { api.logOut() }
    suspend fun changePassword(current: String, new: String) = io { api.changePassword(current, new) }
    suspend fun deleteAccount(password: String) = io { api.deleteAccount(password) }
    suspend fun forgotPassword(email: String) = io { api.forgotPassword(email) }
    suspend fun resetPassword(email: String, code: String, newPassword: String) = io { api.resetPassword(email, code, newPassword) }

    suspend fun brands(region: String): BrandsResponse = io { api.brands(region) }
    suspend fun countries(): List<CountryDto> = io { api.countries() }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }
}
