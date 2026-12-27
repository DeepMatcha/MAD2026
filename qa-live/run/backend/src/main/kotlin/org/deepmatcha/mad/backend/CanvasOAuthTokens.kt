package org.deepmatcha.mad.backend

import org.deepmatcha.mad.contract.ApiResult

/** A broker response. A refresh response may omit the refresh token if it remains valid. */
class CanvasOAuthTokens(
    val accessToken: String,
    val refreshToken: String?,
    val expiresInSeconds: Long,
)

/** Propagates credential acquisition failures through the Canvas client's token supplier. */
internal class CanvasCredentialException(val failure: ApiResult.Failure) : Exception()
