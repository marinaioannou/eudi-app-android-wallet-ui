/*
 * Copyright (c) 2023 European Commission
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

package eu.europa.ec.corelogic.extension

import eu.europa.ec.businesslogic.util.toLocalDate
import eu.europa.ec.businesslogic.util.toLocalDateTime
import eu.europa.ec.corelogic.model.TransactionLogDataDomain
import eu.europa.ec.corelogic.model.TransactionLogDataDomain.CredentialDeletionLog
import eu.europa.ec.corelogic.model.TransactionLogDataDomain.IssuanceLog
import eu.europa.ec.corelogic.model.TransactionLogDataDomain.PresentationLog
import eu.europa.ec.corelogic.model.TransactionLogDataDomain.SigningLog
import eu.europa.ec.eudi.wallet.transactionLogging.model.TransactionEntry
import eu.europa.ec.eudi.wallet.transactionLogging.model.TransactionResult
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Maps a wallet-core [TransactionEntry] to the UI domain model [TransactionLogDataDomain].
 *
 * Returns `null` for transaction types that do not yet have a UI representation (e.g. data-deletion
 * request, DPA report and the out-of-scope skeleton types), so they are filtered out of the list
 * until their stories (#327/#328) are implemented.
 *
 * @param id the Room primary key (equal to the wallet-core `transactionIdentifier`).
 */
internal fun TransactionEntry.toTransactionLogData(id: String): TransactionLogDataDomain? {
    val dateTime = time.toLocalDateTime()
    val date = time.toLocalDate()

    return when (this) {
        is TransactionEntry.Presentation -> PresentationLog(
            id = id,
            name = interactingPartyName?.content.orEmpty(),
            status = transactionResult,
            creationLocalDateTime = dateTime,
            creationLocalDate = date,
            relyingPartyName = interactingPartyName?.content,
            listOfClaimsRequested = listOfClaimsRequested,
            listOfClaimsPresented = listOfClaimsPresented,
        )

        // Issuance and re-issuance share the same payload and UI shape; TS10 defines
        // CredentialReissuance only as a transactionType value, reusing the §3.5 issuance structure.
        is TransactionEntry.CredentialIssuance ->
            details.toIssuanceLog(id, transactionResult, dateTime, date)

        is TransactionEntry.CredentialReissuance ->
            details.toIssuanceLog(id, transactionResult, dateTime, date)

        is TransactionEntry.SigningSealing -> SigningLog(
            id = id,
            name = interactingPartyName?.content ?: fileName.orEmpty(),
            status = transactionResult,
            creationLocalDateTime = dateTime,
            creationLocalDate = date,
            interactingPartyType = interactingPartyType,
            certificateIdentifier = certificateIdentifier,
            fileName = fileName,
            fileSize = fileSize
        )

        // Credential (PID or Attestation) deletion (TS10 §3.6). The party shown is the deleted
        // credential's issuer; there is no reasonOfNoncompletion for this transaction type.
        is TransactionEntry.CredentialDeletion -> CredentialDeletionLog(
            id = id,
            name = credentialIssuerName?.content.orEmpty(),
            status = transactionResult,
            creationLocalDateTime = dateTime,
            creationLocalDate = date,
            credentialIdentifier = credentialIdentifier,
            issuerName = credentialIssuerName?.content,
        )

        // Types without a dashboard representation yet (data-deletion request, DPA report,
        // pseudonym / wallet-to-wallet skeletons, certificate, other). See stories #327/#328.
        else -> null
    }
}

private fun TransactionEntry.CredentialIssuanceDetails.toIssuanceLog(
    id: String,
    status: TransactionResult,
    dateTime: LocalDateTime,
    date: LocalDate,
): IssuanceLog = IssuanceLog(
    id = id,
    name = interactingPartyName?.content.orEmpty(),
    status = status,
    creationLocalDateTime = dateTime,
    creationLocalDate = date,
    credentialIdentifiers = credentialIdentifier,
    credentialsRequested = credentialNumberRequested,
    credentialsIssued = credentialNumberIssued,
    isUserTriggered = isUserTriggered,
)
