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

package eu.europa.ec.proximityfeature.interactor

import eu.europa.ec.businesslogic.extension.safeAsync
import eu.europa.ec.businesslogic.provider.UuidProvider
import eu.europa.ec.commonfeature.interactor.ScopedPresentationInteractor
import eu.europa.ec.commonfeature.interactor.ScopedPresentationInteractorDelegate
import eu.europa.ec.commonfeature.ui.request.model.CombinationUi
import eu.europa.ec.commonfeature.ui.request.model.RequestDocumentItemUi
import eu.europa.ec.commonfeature.ui.request.transformer.RequestTransformer
import eu.europa.ec.corelogic.controller.TransferEventPartialState
import eu.europa.ec.corelogic.controller.WalletCoreDocumentsController
import eu.europa.ec.corelogic.controller.WalletCorePresentationController
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull

sealed class ProximityRequestInteractorPartialState {
    /**
     * One entry per credential_sets combination — for proximity (ISO 18013-5) this list
     * is always size 1 since proximity doesn't carry DCQL alternatives. We keep the
     * combinations contract to share the `RequestScreen` UI with `presentation-feature`.
     */
    data class Success(
        val verifierName: String? = null,
        val verifierIsTrusted: Boolean,
        val combinations: List<CombinationUi>,
    ) : ProximityRequestInteractorPartialState()

    data class NoData(
        val verifierName: String? = null,
        val verifierIsTrusted: Boolean,
    ) : ProximityRequestInteractorPartialState()

    data class Failure(val error: String) : ProximityRequestInteractorPartialState()
    data object Disconnect : ProximityRequestInteractorPartialState()
}

interface ProximityRequestInteractor : ScopedPresentationInteractor {
    fun getRequestDocuments(): Flow<ProximityRequestInteractorPartialState>
    fun stopPresentation()

    /**
     * Translate the active-combination items into `PresentationSelection`s and publish
     * them to wallet-core. For proximity [activeCombinationIndex] is always `0` but the
     * signature mirrors `PresentationRequestInteractor` to share the upstream
     * `RequestViewModel` plumbing.
     */
    fun updateRequestedDocuments(
        items: List<RequestDocumentItemUi>,
        activeCombinationIndex: Int,
    )
}

class ProximityRequestInteractorImpl(
    private val resourceProvider: ResourceProvider,
    private val uuidProvider: UuidProvider,
    private val walletCoreDocumentsController: WalletCoreDocumentsController,
    walletCorePresentationController: WalletCorePresentationController? = null
) : ProximityRequestInteractor,
    ScopedPresentationInteractorDelegate(walletCorePresentationController) {

    private val genericErrorMsg
        get() = resourceProvider.genericErrorMessage()

    override fun getRequestDocuments(): Flow<ProximityRequestInteractorPartialState> =
        walletCorePresentationController.events.mapNotNull { response ->
            when (response) {
                is TransferEventPartialState.RequestReceived -> {
                    if (response.requestData.all { it.requestedClaims.isEmpty() }) {
                        ProximityRequestInteractorPartialState.NoData(
                            verifierName = response.verifierName,
                            verifierIsTrusted = response.verifierIsTrusted,
                        )
                    } else {
                        val storageDocuments = walletCoreDocumentsController.getAllIssuedDocuments()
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
                            .filter { it.items.isNotEmpty() }

                        if (combinationsUi.isNotEmpty()) {
                            ProximityRequestInteractorPartialState.Success(
                                verifierName = response.verifierName,
                                verifierIsTrusted = response.verifierIsTrusted,
                                combinations = combinationsUi,
                            )
                        } else {
                            ProximityRequestInteractorPartialState.NoData(
                                verifierName = response.verifierName,
                                verifierIsTrusted = response.verifierIsTrusted,
                            )
                        }
                    }
                }

                is TransferEventPartialState.Error -> {
                    ProximityRequestInteractorPartialState.Failure(error = response.error)
                }

                is TransferEventPartialState.Disconnected -> {
                    ProximityRequestInteractorPartialState.Disconnect
                }

                else -> null
            }
        }.safeAsync {
            ProximityRequestInteractorPartialState.Failure(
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