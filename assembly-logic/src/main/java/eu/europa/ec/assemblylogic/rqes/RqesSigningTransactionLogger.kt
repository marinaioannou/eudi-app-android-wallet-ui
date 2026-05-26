/*
 * Copyright (c) 2025 European Commission
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be approved by the European
 * Commission - subsequent versions of the EUPL (the "Licence"); You may not use this work
 * except in compliance with the Licence.
 *
 * You may obtain a copy of the Licence at:
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software distributed under
 * the Licence is distributed on an "AS IS" basis, WITHOUT WARRANTIES OR CONDITIONS OF
 * ANY KIND, either express or implied. See the Licence for the specific language
 * governing permissions and limitations under the Licence.
 */

package eu.europa.ec.assemblylogic.rqes

import eu.europa.ec.eudi.rqes.core.RqesSigningLogger
import eu.europa.ec.eudi.rqes.core.RqesSigningRecord
import eu.europa.ec.eudi.wallet.EudiWallet
import eu.europa.ec.eudi.wallet.transactionLogging.model.MultiLangString
import eu.europa.ec.eudi.wallet.transactionLogging.model.TransactionEntry
import eu.europa.ec.eudi.wallet.transactionLogging.model.TransactionResult
import java.time.Instant
import java.util.UUID

/**
 * Bridges the RQES signing flow to the wallet transaction log.
 *
 * This adapter is the **only** component aware of both the neutral RQES signing result
 * ([RqesSigningRecord], produced by rqes-core) and the TS10 transaction-log model
 * ([TransactionEntry.SigningSealing], owned by wallet-core). The RQES libraries stay
 * specification-agnostic; the mapping to TS10 §3.12 lives here.
 *
 * Both successful signings (`Completed`) and **signing-operation failures** (`NotCompleted`, with the
 * failure reason) are recorded. A *pre-sign* cancellation/abandonment is NOT captured here — it never
 * reaches the signing engine, so it would require emitting from the RQES UI layer (future work).
 *
 * Several TS10 §3.12 fields have no source in the current RQES stack and are populated best-effort:
 * - `signingTransactionIdentifier`: synthesised (no operation/transaction id exists in rqes-jvm).
 * - `interactingPartyName`: taken directly from the record's [RqesSigningRecord.serviceName], which the
 *   RQES UI layer fills in with the provider's friendly name.
 * - `interactingPartyIdentifier` / `interactingPartyContact`: left null until the Trust Registry /
 *   Provider Information (TS02) integration is available.
 *
 * @property walletProvider resolves the active [EudiWallet] at log time (the wallet is session-scoped,
 *   so it must be looked up lazily rather than captured at construction).
 */
class RqesSigningTransactionLogger(
    private val walletProvider: () -> EudiWallet?,
) : RqesSigningLogger {

    override fun onSigningCompleted(record: RqesSigningRecord) {
        runCatching {
            val manager = walletProvider()?.transactionLogManager ?: return
            record.toSigningSealingEntries().forEach { manager.log(it) }
        }
    }

    /**
     * Maps the signing record to **one** TS10 §3.12 `SigningSealing` entry **per signed document** — each
     * file carries its own `dtbsr`/`fileName`/`fileSize`. A single signing may cover several documents
     * (batch signing), so all entries from one signing share the same [signingTransactionIdentifier],
     * timestamp, certificate and interacting party, but each gets its own `transactionIdentifier`. If the
     * record carries no per-document metadata, a single entry is still emitted so the signing is not lost.
     */
    private fun RqesSigningRecord.toSigningSealingEntries(): List<TransactionEntry.SigningSealing> {
        val now = Instant.now()
        val signingTransactionId = UUID.randomUUID().toString()
        val partyName = serviceName?.let { MultiLangString(lang = it.languageTag, content = it.name) }
        val result = when (val signingOutcome = outcome) {
            RqesSigningRecord.Outcome.Completed -> TransactionResult.Completed
            is RqesSigningRecord.Outcome.Failed ->
                TransactionResult.NotCompleted(signingOutcome.reason ?: REASON_SIGNING_FAILED)
        }

        fun entryFor(document: RqesSigningRecord.SignedDocument?) = TransactionEntry.SigningSealing(
            transactionIdentifier = UUID.randomUUID().toString(),
            time = now,
            transactionResult = result,
            // interactingPartyType keeps its TS10 §3.12 default ("ESigESealCreationProvider").
            signingTransactionIdentifier = signingTransactionId,
            certificateIdentifier = certificateSerialNumber,
            dtbsr = document?.dtbsr,
            fileName = document?.label,
            // Raw byte count; the UI formats it for display. Null when the size was unavailable.
            fileSize = document?.sizeBytes?.toString(),
            interactingPartyName = partyName
        )

        return documents.map { entryFor(it) }.ifEmpty { listOf(entryFor(null)) }
    }

    companion object {
        /** Fallback reason when a signing fails without a usable error message. */
        private const val REASON_SIGNING_FAILED = "Signing did not complete"
    }
}
