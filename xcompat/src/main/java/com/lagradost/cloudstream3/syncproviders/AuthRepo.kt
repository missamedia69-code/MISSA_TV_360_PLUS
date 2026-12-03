package com.lagradost.cloudstream3.syncproviders

/**
 * Contrat extensions (CineStream) : version réduite de AuthRepo. MISSA X TV ne propose pas
 * encore de connexion aux comptes de synchronisation : aucun compte n'est connecté, donc
 * authUser() renvoie null et les extensions sautent leurs fonctions liées au compte.
 */
abstract class AuthRepo(open val api: AuthAPI) {
    val idPrefix get() = api.idPrefix
    val name get() = api.name
    val icon get() = api.icon
    val requiresLogin get() = api.requiresLogin
    val isAvailable get() = !api.requiresLogin || authUser() != null

    fun authData(): AuthData? = null

    fun authUser(): AuthUser? = authData()?.user

    @Throws
    protected suspend fun freshAuth(): AuthData? {
        val data = authData() ?: return null
        if (data.token.isAccessTokenExpired()) {
            val newToken = api.refreshToken(data.token) ?: return null
            return AuthData(user = data.user, token = newToken)
        }
        return data
    }
}

/** General-purpose repo */
class PlainAuthRepo(api: AuthAPI) : AuthRepo(api)
