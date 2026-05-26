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

package eu.europa.ec.dashboardfeature.interactor

import android.text.format.Formatter
import eu.europa.ec.businesslogic.extension.safeAsync
import eu.europa.ec.businesslogic.provider.UuidProvider
import eu.europa.ec.businesslogic.util.FULL_DATETIME_PATTERN
import eu.europa.ec.businesslogic.util.formatLocalDateTime
import eu.europa.ec.corelogic.controller.WalletCoreDocumentsController
import eu.europa.ec.corelogic.model.TransactionLogDataDomain
import eu.europa.ec.corelogic.model.TransactionLogDataDomain.Companion.getTransactionTypeLabel
import eu.europa.ec.dashboardfeature.ui.transactions.detail.model.TransactionDetailsCardUi
import eu.europa.ec.dashboardfeature.ui.transactions.detail.model.TransactionDetailsDataDeletedHolderUi
import eu.europa.ec.dashboardfeature.ui.transactions.detail.model.TransactionDetailsDataIssuedHolderUi
import eu.europa.ec.dashboardfeature.ui.transactions.detail.model.TransactionDetailsDataRequestedHolderUi
import eu.europa.ec.dashboardfeature.ui.transactions.detail.model.TransactionDetailsDataSharedHolderUi
import eu.europa.ec.dashboardfeature.ui.transactions.detail.model.TransactionDetailsDataSignedHolderUi
import eu.europa.ec.dashboardfeature.ui.transactions.detail.model.TransactionDetailsUi
import eu.europa.ec.dashboardfeature.ui.transactions.model.TransactionStatusUi
import eu.europa.ec.dashboardfeature.ui.transactions.model.TransactionStatusUi.Companion.toUiText
import eu.europa.ec.dashboardfeature.ui.transactions.model.toTransactionStatusUi
import eu.europa.ec.eudi.wallet.transactionLogging.model.ClaimInfo
import eu.europa.ec.eudi.wallet.transactionLogging.model.ClaimPath
import eu.europa.ec.eudi.wallet.transactionLogging.model.TransactionResult
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import eu.europa.ec.uilogic.component.AppIcons
import eu.europa.ec.uilogic.component.ListItemDataUi
import eu.europa.ec.uilogic.component.ListItemMainContentDataUi
import eu.europa.ec.uilogic.component.ListItemTrailingContentDataUi
import eu.europa.ec.uilogic.component.wrap.ExpandableListItemUi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf

sealed class TransactionDetailsInteractorPartialState {
    data class Success(
        val transactionDetailsUi: TransactionDetailsUi,
    ) : TransactionDetailsInteractorPartialState()

    data class Failure(val error: String) : TransactionDetailsInteractorPartialState()
}

sealed class TransactionDetailsInteractorRequestDataDeletionPartialState {
    data object Success : TransactionDetailsInteractorRequestDataDeletionPartialState()
    data class Failure(
        val errorMessage: String
    ) : TransactionDetailsInteractorRequestDataDeletionPartialState()
}

sealed class TransactionDetailsInteractorReportSuspiciousTransactionPartialState {
    data object Success : TransactionDetailsInteractorReportSuspiciousTransactionPartialState()
    data class Failure(
        val errorMessage: String
    ) : TransactionDetailsInteractorReportSuspiciousTransactionPartialState()
}

interface TransactionDetailsInteractor {
    fun getTransactionDetails(
        transactionId: String
    ): Flow<TransactionDetailsInteractorPartialState>

    fun requestDataDeletion(transactionId: String): Flow<TransactionDetailsInteractorRequestDataDeletionPartialState>
    fun reportSuspiciousTransaction(transactionId: String): Flow<TransactionDetailsInteractorReportSuspiciousTransactionPartialState>
}

class TransactionDetailsInteractorImpl(
    private val walletCoreDocumentsController: WalletCoreDocumentsController,
    private val resourceProvider: ResourceProvider,
    private val uuidProvider: UuidProvider,
) : TransactionDetailsInteractor {

    private val genericErrorMsg
        get() = resourceProvider.genericErrorMessage()

    override fun getTransactionDetails(transactionId: String): Flow<TransactionDetailsInteractorPartialState> =
        flow {
            walletCoreDocumentsController.getTransactionLog(id = transactionId)
                ?.let { transaction ->

                    val transactionUiStatus = transaction.status.toTransactionStatusUi()
                    val transactionUiDate = transaction.creationLocalDateTime.formatLocalDateTime(
                        pattern = FULL_DATETIME_PATTERN
                    )

                    val relyingPartyName: String?
                    val interactingPartySubtitle: String?
                    val dataShared: List<ExpandableListItemUi.NestedListItem>?
                    val dataRequested: List<ExpandableListItemUi.NestedListItem>?
                    val dataSigned: List<ExpandableListItemUi.NestedListItem>?
                    val dataIssued: List<ExpandableListItemUi.NestedListItem>?
                    val dataDeleted: List<ExpandableListItemUi.NestedListItem>?

                    when (transaction) {
                        is TransactionLogDataDomain.IssuanceLog -> {
                            // The "interacting party" for an issuance is the credential issuer.
                            relyingPartyName = transaction.name.takeIf { it.isNotBlank() }
                            interactingPartySubtitle = null
                            dataShared = null
                            dataRequested = null
                            dataSigned = null
                            dataIssued = transaction.toIssuedNestedItems(resourceProvider)
                            dataDeleted = null
                        }

                        is TransactionLogDataDomain.PresentationLog -> {
                            relyingPartyName = transaction.relyingPartyName
                            interactingPartySubtitle = null
                            dataSigned = null
                            dataIssued = null
                            dataDeleted = null

                            dataShared = transaction.listOfClaimsPresented.toGroupedNestedClaims(
                                documentSupportingText = resourceProvider.getString(R.string.transaction_details_collapsed_supporting_text),
                                itemIdentifierPrefix = resourceProvider.getString(R.string.transaction_details_data_shared_prefix_id),
                            )

                            dataRequested = transaction.listOfClaimsRequested.toGroupedNestedClaims(
                                documentSupportingText = resourceProvider.getString(R.string.transaction_details_collapsed_supporting_text),
                                itemIdentifierPrefix = resourceProvider.getString(R.string.transaction_details_data_requested_prefix_id),
                            )
                        }

                        is TransactionLogDataDomain.SigningLog -> {
                            // The "interacting party" for a signing is the signing/sealing provider.
                            relyingPartyName = transaction.name.takeIf { it.isNotBlank() }
                            interactingPartySubtitle = transaction.interactingPartyType
                                ?.let { resourceProvider.getString(R.string.transaction_details_signing_interacting_party_type) }
                            dataShared = null
                            dataRequested = null
                            dataSigned = transaction.toSignedNestedItems(resourceProvider)
                            dataIssued = null
                            dataDeleted = null
                        }

                        is TransactionLogDataDomain.CredentialDeletionLog -> {
                            // The party shown for a deletion is the deleted credential's issuer.
                            relyingPartyName = transaction.issuerName?.takeIf { it.isNotBlank() }
                            interactingPartySubtitle = null
                            dataShared = null
                            dataRequested = null
                            dataSigned = null
                            dataIssued = null
                            dataDeleted = transaction.toDeletedNestedItems(resourceProvider)
                        }
                    }

                    val transactionDetailsUi = TransactionDetailsUi(
                        transactionId = transactionId,
                        transactionDetailsCardUi = TransactionDetailsCardUi(
                            transactionTypeLabel = transaction.getTransactionTypeLabel(
                                resourceProvider
                            ),
                            transactionStatusLabel = transactionUiStatus.toUiText(resourceProvider),
                            transactionIsCompleted = when (transactionUiStatus) {
                                TransactionStatusUi.Completed -> true
                                TransactionStatusUi.Failed -> false
                            },
                            transactionDate = transactionUiDate,
                            relyingPartyName = relyingPartyName,
                            interactingPartySubtitle = interactingPartySubtitle,
                            transactionFailureReason = (transaction.status as? TransactionResult.NotCompleted)
                                ?.reason
                                ?.takeIf { it.isNotBlank() },
                            // TS10 §3.5 isUserTriggered — shown only for issuance/re-issuance, and only
                            // when known (null on deferred resolution hides the row).
                            transactionTriggeredBy = (transaction as? TransactionLogDataDomain.IssuanceLog)
                                ?.isUserTriggered
                                ?.let { userTriggered ->
                                    resourceProvider.getString(
                                        if (userTriggered) R.string.transaction_details_screen_card_triggered_by_user
                                        else R.string.transaction_details_screen_card_triggered_by_issuer
                                    )
                                }
                        ),
                        transactionDetailsDataShared = TransactionDetailsDataSharedHolderUi(
                            dataSharedItems = dataShared ?: emptyList()
                        ),
                        transactionDetailsDataSigned = dataSigned?.let {
                            TransactionDetailsDataSignedHolderUi(dataSignedItems = it)
                        },
                        transactionDetailsDataIssued = dataIssued?.let {
                            TransactionDetailsDataIssuedHolderUi(dataIssuedItems = it)
                        },
                        transactionDetailsDataRequested = dataRequested?.let {
                            TransactionDetailsDataRequestedHolderUi(dataRequestedItems = it)
                        },
                        transactionDetailsDataDeleted = dataDeleted?.let {
                            TransactionDetailsDataDeletedHolderUi(dataDeletedItems = it)
                        },
                    )

                    emit(
                        TransactionDetailsInteractorPartialState.Success(
                            transactionDetailsUi = transactionDetailsUi
                        )
                    )
                } ?: emit(
                TransactionDetailsInteractorPartialState.Failure(
                    error = genericErrorMsg
                )
            )
        }.safeAsync {
            TransactionDetailsInteractorPartialState.Failure(
                error = it.localizedMessage ?: genericErrorMsg
            )
        }

    override fun requestDataDeletion(transactionId: String): Flow<TransactionDetailsInteractorRequestDataDeletionPartialState> {
        return flowOf(
            TransactionDetailsInteractorRequestDataDeletionPartialState.Success
        )
    }

    override fun reportSuspiciousTransaction(transactionId: String): Flow<TransactionDetailsInteractorReportSuspiciousTransactionPartialState> {
        return flowOf(
            TransactionDetailsInteractorReportSuspiciousTransactionPartialState.Success
        )
    }

    /**
     * Renders a TS10 `listOfClaims*` array as one expandable group per credential, each containing
     * the raw OpenID4VP §7 claim path pointers as nested items.
     *
     * Friendly-name resolution from issuer metadata is intentionally NOT performed here — the log
     * stores only TS10 wire data (credentialIdentifier + paths). When metadata snapshotting lands
     * (see task #27), this is the function to enrich.
     */
    private fun List<ClaimInfo>.toGroupedNestedClaims(
        documentSupportingText: String,
        itemIdentifierPrefix: String,
    ): List<ExpandableListItemUi.NestedListItem> = mapIndexed { index, claimInfo ->
        val uniqueId = itemIdentifierPrefix + index
        val claimItems = claimInfo.claims
            .map { it.toDisplayString() }
            .sortedBy { it.lowercase() }
            .mapIndexed { claimIndex, claimName ->
                ExpandableListItemUi.SingleListItem(
                    header = ListItemDataUi(
                        itemId = "$uniqueId-$claimIndex",
                        mainContentData = ListItemMainContentDataUi.Text(text = claimName),
                    )
                )
            }

        ExpandableListItemUi.NestedListItem(
            header = ListItemDataUi(
                itemId = uniqueId,
                mainContentData = ListItemMainContentDataUi.Text(text = claimInfo.credentialIdentifier),
                supportingText = documentSupportingText,
                trailingContentData = ListItemTrailingContentDataUi.Icon(
                    iconData = AppIcons.KeyboardArrowDown
                )
            ),
            nestedItems = claimItems,
            isExpanded = false
        )
    }

    /**
     * Builds the issuance "data" section: a single expandable item showing the issued credential
     * count (issued / requested) and, when expanded, the issued credential type(s) (docType/vct).
     * TS10 §3.5 issuance logs the credential identifiers and counts only — no individual claims.
     */
    private fun TransactionLogDataDomain.IssuanceLog.toIssuedNestedItems(
        resourceProvider: ResourceProvider,
    ): List<ExpandableListItemUi.NestedListItem> {
        return listOf(
            ExpandableListItemUi.NestedListItem(
                header = ListItemDataUi(
                    itemId = "issued_credentials",
                    mainContentData = ListItemMainContentDataUi.Text(
                        text = resourceProvider.getString(R.string.transaction_details_issued_credentials_label)
                    ),
                    supportingText = resourceProvider.getString(
                        R.string.transaction_details_issued_count,
                        credentialsIssued,
                        credentialsRequested,
                    ),
                    trailingContentData = ListItemTrailingContentDataUi.Icon(
                        iconData = AppIcons.KeyboardArrowDown
                    ),
                ),
                nestedItems = credentialIdentifiers.mapIndexed { index, credentialId ->
                    ExpandableListItemUi.SingleListItem(
                        header = ListItemDataUi(
                            itemId = "issued_credential_$index",
                            mainContentData = ListItemMainContentDataUi.Text(text = credentialId),
                        )
                    )
                },
                isExpanded = false,
            )
        )
    }

    /**
     * Builds the deletion "data" section: a single expandable item that, when expanded, reveals the
     * deleted credential's identifier (docType/vct). TS10 §3.6 logs the credential identifier and the
     * issuer only — no individual claims and no reasonOfNoncompletion.
     */
    private fun TransactionLogDataDomain.CredentialDeletionLog.toDeletedNestedItems(
        resourceProvider: ResourceProvider,
    ): List<ExpandableListItemUi.NestedListItem> {
        if (credentialIdentifier.isBlank()) return emptyList()
        return listOf(
            ExpandableListItemUi.NestedListItem(
                header = ListItemDataUi(
                    itemId = "deleted_credential",
                    mainContentData = ListItemMainContentDataUi.Text(
                        text = resourceProvider.getString(R.string.transaction_details_deleted_credential_label)
                    ),
                    supportingText = resourceProvider.getString(R.string.transaction_details_collapsed_supporting_text),
                    trailingContentData = ListItemTrailingContentDataUi.Icon(
                        iconData = AppIcons.KeyboardArrowDown
                    ),
                ),
                nestedItems = listOf(
                    ExpandableListItemUi.SingleListItem(
                        header = ListItemDataUi(
                            itemId = "deleted_credential_identifier",
                            mainContentData = ListItemMainContentDataUi.Text(text = credentialIdentifier),
                        )
                    )
                ),
                isExpanded = false,
            )
        )
    }

    /**
     * Builds the signing "data" section: a single expandable "Signature details" item revealing the
     * signed document's location ([SigningLog.fileName], TS10 §3.12) and the signing certificate
     * identifier ([SigningLog.certificateIdentifier]). Rows with no value are omitted; the section is
     * hidden entirely when nothing is available.
     */
    private fun TransactionLogDataDomain.SigningLog.toSignedNestedItems(
        resourceProvider: ResourceProvider,
    ): List<ExpandableListItemUi.NestedListItem> {
        val nestedItems = buildList {
            fileName?.takeIf { it.isNotBlank() }?.let { safeFileName ->
                add(
                    ExpandableListItemUi.SingleListItem(
                        header = ListItemDataUi(
                            itemId = "signed_filename",
                            overlineText = resourceProvider.getString(R.string.transaction_details_signed_filename_label),
                            mainContentData = ListItemMainContentDataUi.Text(text = safeFileName),
                        )
                    )
                )
            }
            certificateIdentifier?.takeIf { it.isNotBlank() }?.let { safeCertificate ->
                add(
                    ExpandableListItemUi.SingleListItem(
                        header = ListItemDataUi(
                            itemId = "signed_certificate",
                            overlineText = resourceProvider.getString(R.string.transaction_details_signed_certificate_label),
                            mainContentData = ListItemMainContentDataUi.Text(text = safeCertificate),
                        )
                    )
                )
            }
            fileSize?.toLongOrNull()?.takeIf { it > 0 }?.let { bytes ->
                add(
                    ExpandableListItemUi.SingleListItem(
                        header = ListItemDataUi(
                            itemId = "signed_size",
                            overlineText = resourceProvider.getString(R.string.transaction_details_signed_size_label),
                            mainContentData = ListItemMainContentDataUi.Text(
                                text = Formatter.formatShortFileSize(resourceProvider.provideContext(), bytes)
                            ),
                        )
                    )
                )
            }
        }
        if (nestedItems.isEmpty()) return emptyList()
        return listOf(
            ExpandableListItemUi.NestedListItem(
                header = ListItemDataUi(
                    itemId = "signature_details",
                    mainContentData = ListItemMainContentDataUi.Text(
                        text = resourceProvider.getString(R.string.transaction_details_signature_details_label)
                    ),
                    supportingText = resourceProvider.getString(R.string.transaction_details_collapsed_supporting_text),
                    trailingContentData = ListItemTrailingContentDataUi.Icon(
                        iconData = AppIcons.KeyboardArrowDown
                    ),
                ),
                nestedItems = nestedItems,
                isExpanded = false,
            )
        )
    }
}

/**
 * Renders an OpenID4VP §7 [ClaimPath] for display. Joins segments with `.`, encoding non-key
 * segments in path-like notation (`[i]` for array indices, `[*]` for wildcards). Used as the
 * leaf identifier in the transaction-details "data" sections — the log carries no friendly-name
 * metadata, only paths.
 */
private fun ClaimPath.toDisplayString(): String = segments.joinToString(".") { seg ->
    when (seg) {
        is ClaimPath.Segment.Key -> seg.name
        is ClaimPath.Segment.Index -> "[${seg.value}]"
        ClaimPath.Segment.Wildcard -> "[*]"
    }
}