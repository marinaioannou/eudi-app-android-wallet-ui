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

package eu.europa.ec.presentationfeature.interactor

import eu.europa.ec.businesslogic.extension.safeAsync
import eu.europa.ec.businesslogic.provider.UuidProvider
import eu.europa.ec.commonfeature.config.RequestUriConfig
import eu.europa.ec.commonfeature.config.toDomainConfig
import eu.europa.ec.commonfeature.interactor.ScopedPresentationInteractor
import eu.europa.ec.commonfeature.interactor.ScopedPresentationInteractorDelegate
import eu.europa.ec.commonfeature.ui.request.model.CombinationUi
import eu.europa.ec.commonfeature.ui.request.model.RequestDocumentItemUi
import eu.europa.ec.commonfeature.ui.request.transformer.RequestTransformer
import eu.europa.ec.corelogic.controller.TransferEventPartialState
import eu.europa.ec.corelogic.controller.WalletCoreDocumentsController
import eu.europa.ec.corelogic.controller.WalletCorePresentationController
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import eu.europa.ec.uilogic.navigation.helper.IntentAction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull

sealed class PresentationRequestInteractorPartialState {
    /**
     * One entry per credential_sets combination; for a request without alternatives the
     * list has exactly one element and the request screen renders no pager.
     */
    data class Success(
        val verifierName: String?,
        val verifierIsTrusted: Boolean,
        val combinations: List<CombinationUi>,
    ) : PresentationRequestInteractorPartialState()

    data class NoData(
        val verifierName: String?,
        val verifierIsTrusted: Boolean,
    ) : PresentationRequestInteractorPartialState()

    data class Failure(val error: String) : PresentationRequestInteractorPartialState()
    data object Disconnect : PresentationRequestInteractorPartialState()
}

interface PresentationRequestInteractor : ScopedPresentationInteractor {
    fun getRequestDocuments(): Flow<PresentationRequestInteractorPartialState>
    fun stopPresentation()

    /**
     * Translate the items rendered on the currently-active combination back into
     * `PresentationSelection`s and publish them to wallet-core as the wallet's pending
     * disclosure. [activeCombinationIndex] tells which combination's matches to use as
     * the inverse lookup table — the user's checkbox ids are bound to that combination's
     * documents, not to any other page in the pager.
     *
     * Out-of-range [activeCombinationIndex] (e.g. the controller hasn't received a
     * request yet) is treated as "no selection" and clears the wallet's disclosed
     * documents.
     */
    fun updateRequestedDocuments(
        items: List<RequestDocumentItemUi>,
        activeCombinationIndex: Int,
    )
    fun setConfig(config: RequestUriConfig, intentAction: IntentAction?)
}

class PresentationRequestInteractorImpl(
    private val resourceProvider: ResourceProvider,
    private val uuidProvider: UuidProvider,
    private val walletCoreDocumentsController: WalletCoreDocumentsController,
    walletCorePresentationController: WalletCorePresentationController? = null
) : PresentationRequestInteractor,
    ScopedPresentationInteractorDelegate(walletCorePresentationController) {

    private val genericErrorMsg
        get() = resourceProvider.genericErrorMessage()

    override fun setConfig(config: RequestUriConfig, intentAction: IntentAction?) {
        setScopeId(config.presentationScopeId)

        walletCorePresentationController.setConfig(
            config.toDomainConfig(intentAction = intentAction)
        )
    }

    override fun getRequestDocuments(): Flow<PresentationRequestInteractorPartialState> =
        walletCorePresentationController.events.mapNotNull { response ->
            when (response) {
                is TransferEventPartialState.RequestReceived -> {
                    if (response.requestData.all { it.requestedClaims.isEmpty() }) {
                        PresentationRequestInteractorPartialState.NoData(
                            verifierName = response.verifierName,
                            verifierIsTrusted = response.verifierIsTrusted,
                        )
                    } else {
                        val storageDocuments = walletCoreDocumentsController.getAllIssuedDocuments()
                        // Pre-compute the set of revoked document IDs once per request so the
                        // pure-Kotlin [RequestTransformer] (no coroutines) can filter without
                        // re-entering a suspend lookup per combination.
                        val revokedDocumentIds = storageDocuments
                            .map { it.id }
                            .filter { walletCoreDocumentsController.isDocumentRevoked(it) }
                            .toSet()

                        val combinationsUi = RequestTransformer.transformToCombinations(
                            storageDocuments = storageDocuments,
                            resourceProvider = resourceProvider,
                            uuidProvider = uuidProvider,
                            combinations = response.combinations,
                            revokedDocumentIds = revokedDocumentIds,
                        ).getOrThrow()
                            // A combination with zero items (every doc revoked, or no
                            // claims survived the storage filter) cannot be confirmed —
                            // drop it before showing pages so the user is never given a
                            // useless tab.
                            .filter { it.items.isNotEmpty() }

                        if (combinationsUi.isNotEmpty()) {
                            PresentationRequestInteractorPartialState.Success(
                                verifierName = response.verifierName,
                                verifierIsTrusted = response.verifierIsTrusted,
                                combinations = combinationsUi,
                            )
                        } else {
                            PresentationRequestInteractorPartialState.NoData(
                                verifierName = response.verifierName,
                                verifierIsTrusted = response.verifierIsTrusted,
                            )
                        }
                    }
                }

                is TransferEventPartialState.Error -> {
                    PresentationRequestInteractorPartialState.Failure(error = response.error)
                }

                is TransferEventPartialState.Disconnected -> {
                    PresentationRequestInteractorPartialState.Disconnect
                }

                else -> null
            }
        }.safeAsync {
            PresentationRequestInteractorPartialState.Failure(
                error = it.localizedMessage ?: genericErrorMsg
            )
        }

    override fun stopPresentation() {
        walletCorePresentationController.stopPresentation()
    }

    override fun updateRequestedDocuments(
        items: List<RequestDocumentItemUi>,
        activeCombinationIndex: Int,
    ) {
        val combinations = walletCorePresentationController.requestedCombinations.orEmpty()
        val matches = combinations
            .getOrNull(activeCombinationIndex)
            ?.matches
            .orEmpty()
        val selections = RequestTransformer.createSelections(items = items, matches = matches)
        walletCorePresentationController.updateRequestedDocuments(selections.toMutableList())
    }
}