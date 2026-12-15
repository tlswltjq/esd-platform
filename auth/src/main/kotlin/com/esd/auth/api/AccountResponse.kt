package com.esd.auth.api

data class AccountResponse(
    val id: String,
    val loginId: String,
    val type: String,
    val email: String,
)
