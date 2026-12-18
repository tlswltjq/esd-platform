package com.esd.payment.storage

import org.springframework.data.jpa.repository.JpaRepository

interface WalletEntryRepository : JpaRepository<WalletEntryEntity, String> {
    fun findByAccountIdAndRequestId(accountId: String, requestId: String): WalletEntryEntity?
}
