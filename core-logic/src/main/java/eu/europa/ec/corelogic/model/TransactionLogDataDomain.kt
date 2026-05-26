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

package eu.europa.ec.corelogic.model

import eu.europa.ec.eudi.wallet.transactionLogging.model.ClaimInfo
import eu.europa.ec.eudi.wallet.transactionLogging.model.TransactionResult
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

sealed interface TransactionLogDataDomain {

    val id: String
    val name: String
    val status: TransactionResult
    val creationLocalDateTime: LocalDateTime
    val creationLocalDate: LocalDate

    data class PresentationLog(
        override val id: String,
        override val name: String,
        override val status: TransactionResult,
        override val creationLocalDateTime: LocalDateTime,
        override val creationLocalDate: LocalDate,
        val relyingPartyName: String?,
        /** TS10 §3.2 `listOfClaimsRequested` — per-credential requested claim path pointers. */
        val listOfClaimsRequested: List<ClaimInfo> = emptyList(),
        /** TS10 §3.2 `listOfClaimsPresented` — per-credential presented claim path pointers. */
        val listOfClaimsPresented: List<ClaimInfo> = emptyList(),
    ) : TransactionLogDataDomain

    data class IssuanceLog(
        override val id: String,
        override val name: String,
        override val status: TransactionResult,
        override val creationLocalDateTime: LocalDateTime,
        override val creationLocalDate: LocalDate,
        /** Identifiers (docType/vct) of the issued credentials (TS10 §3.5). */
        val credentialIdentifiers: List<String> = emptyList(),
        val credentialsRequested: Int = 0,
        val credentialsIssued: Int = 0,
        /**
         * TS10 §3.5 `isUserTriggered`: `true` user/wallet-initiated, `false` issuer Credential Offer
         * or automatic background re-issuance, `null` when unknown (e.g. deferred resolution).
         */
        val isUserTriggered: Boolean? = null,
    ) : TransactionLogDataDomain

    data class SigningLog(
        override val id: String,
        override val name: String,
        override val status: TransactionResult,
        override val creationLocalDateTime: LocalDateTime,
        override val creationLocalDate: LocalDate,
        /** TS10 §3.12 `interactingPartyType` (const `ESigESealCreationProvider`); shown as a subtitle. */
        val interactingPartyType: String? = null,
        /** TS10 §3.12 `certificateIdentifier` (X.509 serialNumber) of the signing certificate. */
        val certificateIdentifier: String? = null,
        /** TS10 §3.12 `fileName` of the signed document. */
        val fileName: String? = null,
        /** TS10 §3.12 `fileSize` of the signed document, as a raw byte count string. */
        val fileSize: String? = null
    ) : TransactionLogDataDomain

    /**
     * A credential (PID or Attestation) deletion transaction (TS10 §3.6). Carries only the deleted
     * credential's identifier and its issuer's name — there is no `reasonOfNoncompletion` for this
     * transaction type per the specification.
     */
    data class CredentialDeletionLog(
        override val id: String,
        override val name: String,
        override val status: TransactionResult,
        override val creationLocalDateTime: LocalDateTime,
        override val creationLocalDate: LocalDate,
        /** Identifier (docType/vct) of the deleted credential (TS10 §3.6 `credentialIdentifier`). */
        val credentialIdentifier: String,
        /** Name of the deleted credential's issuer (TS10 §3.6 `credentialIssuerName`); shown as the party. */
        val issuerName: String?,
    ) : TransactionLogDataDomain

    companion object {
        fun TransactionLogDataDomain.getTransactionTypeLabel(resourceProvider: ResourceProvider): String {
            return when (this) {
                is PresentationLog -> resourceProvider.getString(eu.europa.ec.resourceslogic.R.string.transactions_screen_filters_filter_by_transaction_type_presentation)
                is IssuanceLog -> resourceProvider.getString(eu.europa.ec.resourceslogic.R.string.transactions_screen_filters_filter_by_transaction_type_issuance)
                is SigningLog -> resourceProvider.getString(eu.europa.ec.resourceslogic.R.string.transactions_screen_filters_filter_by_transaction_type_signing)
                is CredentialDeletionLog -> resourceProvider.getString(eu.europa.ec.resourceslogic.R.string.transactions_screen_filters_filter_by_transaction_type_credential_deletion)
            }
        }

        fun TransactionLogDataDomain.getTransactionDocumentNames(userLocale: Locale): List<String> {
            return when (this) {
                is IssuanceLog -> {
                    //TODO change this once Core supports more transaction types
                    emptyList()
                }

                is PresentationLog -> {
                    // Without snapshotted issuer metadata (TS10 doesn't carry it), the best we can
                    // surface for search is the raw credential identifier (docType / vct).
                    listOfClaimsPresented.map { it.credentialIdentifier }
                }

                is SigningLog -> {
                    //TODO change this once Core supports more transaction types
                    emptyList()
                }

                is CredentialDeletionLog -> {
                    // Deletion logs have no presented documents; the issuer name is already part of
                    // [name] and contributes to the search tags from the list interactor.
                    emptyList()
                }
            }
        }
    }
}
