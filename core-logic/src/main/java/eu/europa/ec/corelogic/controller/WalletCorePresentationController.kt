/*
 * Copyright (c) 2023-2025 European Commission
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

package eu.europa.ec.corelogic.controller

import android.content.Intent
import androidx.activity.ComponentActivity
import eu.europa.ec.authenticationlogic.model.BiometricCrypto
import eu.europa.ec.businesslogic.controller.storage.PrefKeys
import eu.europa.ec.businesslogic.extension.addOrReplace
import eu.europa.ec.businesslogic.extension.safeAsync
import eu.europa.ec.businesslogic.extension.toUri
import eu.europa.ec.corelogic.di.WalletCoreScope
import eu.europa.ec.corelogic.di.getOrCreateKoinScope
import eu.europa.ec.corelogic.model.AuthenticationData
import eu.europa.ec.corelogic.model.PresentationCombination
import eu.europa.ec.corelogic.model.PresentationMatch
import eu.europa.ec.corelogic.model.PresentationSelection
import eu.europa.ec.corelogic.util.EudiWalletListenerWrapper
import eu.europa.ec.eudi.iso18013.transfer.TransferEvent
import eu.europa.ec.eudi.iso18013.transfer.response.RequestProcessor
import eu.europa.ec.eudi.iso18013.transfer.toKotlinResult
import eu.europa.ec.eudi.wallet.EudiWallet
import eu.europa.ec.eudi.wallet.document.DocumentExtensions.getDefaultKeyUnlockData
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import org.multipaz.presentment.CredentialPresentmentSelection
import java.net.URI

sealed class PresentationControllerConfig(val initiatorRoute: String) {
    data class OpenId4VP(val uri: String, val initiator: String) :
        PresentationControllerConfig(initiator)

    data class Ble(val initiator: String) : PresentationControllerConfig(initiator)

    data class DcApi(val initiator: String, val startIntent: Intent) :
        PresentationControllerConfig(initiator)
}

sealed class TransferEventPartialState {
    data object Connected : TransferEventPartialState()
    data object Connecting : TransferEventPartialState()
    data object Disconnected : TransferEventPartialState()
    data class Error(val error: String) : TransferEventPartialState()
    data class QrEngagementReady(val qrCode: String) : TransferEventPartialState()
    data class RequestReceived(
        val requestData: List<PresentationMatch>,
        val combinations: List<PresentationCombination>,
        val verifierName: String?,
        val verifierIsTrusted: Boolean,
    ) : TransferEventPartialState()

    data object ResponseSent : TransferEventPartialState()
    data class Redirect(val uri: URI) : TransferEventPartialState()
    data class IntentToSend(val intent: Intent) : TransferEventPartialState()
}

sealed class CheckKeyUnlockPartialState {
    data class Failure(val error: String) : CheckKeyUnlockPartialState()
    data class UserAuthenticationRequired(
        val authenticationData: List<AuthenticationData>,
    ) : CheckKeyUnlockPartialState()

    data object RequestIsReadyToBeSent : CheckKeyUnlockPartialState()
}

sealed class SendRequestedDocumentsPartialState {
    data class Failure(val error: String) : SendRequestedDocumentsPartialState()
    data object RequestSent : SendRequestedDocumentsPartialState()
}

sealed class ResponseReceivedPartialState {
    data object Success : ResponseReceivedPartialState()
    data class Redirect(val uri: URI) : ResponseReceivedPartialState()
    data class Failure(val error: String) : ResponseReceivedPartialState()
    data class IntentToSend(val intent: Intent) : ResponseReceivedPartialState()
}

sealed class WalletCorePartialState {
    data class UserAuthenticationRequired(
        val authenticationData: List<AuthenticationData>,
    ) : WalletCorePartialState()

    data class Failure(val error: String) : WalletCorePartialState()
    data object Success : WalletCorePartialState()
    data class Redirect(val uri: URI) : WalletCorePartialState()
    data object RequestIsReadyToBeSent : WalletCorePartialState()
    data class IntentToSend(val intent: Intent) : WalletCorePartialState()
}

/**
 * Common scoped interactor that has all the complexity and required interaction with the EudiWallet Core.
 *
 * Phase 1 surfaces multipaz presentment models directly: requests are exposed as
 * [PresentationMatch]es (a flat snapshot of the multipaz `CredentialPresentmentData` tree)
 * and the user's choice is collected as a list of [PresentationSelection]s, which the
 * controller turns into a multipaz `CredentialPresentmentSelection` plus a per-credential
 * `KeyUnlockData` map at send-time.
 * */
interface WalletCorePresentationController {
    /**
     * On initialization it adds the core listener and remove it when scope is canceled.
     * When the scope is canceled so does the presentation
     *
     * @return Hot Flow that emits the Core's status callback.
     * */
    val events: SharedFlow<TransferEventPartialState>

    /**
     * The flat snapshot of matches the verifier requested, captured when the request first
     * arrived. Set once on `RequestReceived`, used downstream by [updateRequestedDocuments]
     * to rebuild [PresentationSelection]s from the user's UI choices.
     *
     * Equivalent to all matches across every combination concatenated and deduplicated —
     * kept alongside [requestedCombinations] for backward compatibility with code paths
     * that don't (yet) understand credential_sets alternatives.
     * */
    val requestedMatches: List<PresentationMatch>?

    /**
     * The hierarchy-preserving view of the verifier's request: each entry is one
     * concrete way the wallet could satisfy the request, expanded as a Cartesian product
     * over the multipaz `CredentialPresentmentData` tree (credential_sets → options).
     *
     * For a "no credential_sets" request (e.g. ISO 18013-5 proximity, or an OpenID4VP
     * request without DCQL alternatives) this list always has exactly one element. The
     * UI request screen renders a [HorizontalPager][androidx.compose.foundation.pager]
     * with one page per combination, mirroring multipaz `Consent.kt`'s consent UX.
     * */
    val requestedCombinations: List<PresentationCombination>?

    /**
     * User selection data for request step — one entry per selected match with the chosen
     * subset of claims and the [KeyUnlockData] obtained during biometric authentication.
     * */
    val disclosedDocuments: MutableList<PresentationSelection>?

    /**
     * Verifier name so it can be retrieve across screens
     * */
    val verifierName: String?

    val verifierIsTrusted: Boolean?

    /**
     * Who started the presentation
     * */
    val initiatorRoute: String

    val redirectUri: URI?

    val pendingIntent: Intent?

    /**
     * Set [PresentationControllerConfig]
     * */
    fun setConfig(config: PresentationControllerConfig)

    /**
     * Terminates the presentation and kills the coroutine scope that [events] live in
     * */
    fun stopPresentation()

    /**
     * Starts QR engagement. This will trigger [events] emission.
     *
     * [TransferEventPartialState.QrEngagementReady] -> QR String to show QR
     *
     * [TransferEventPartialState.Connecting] -> Connecting
     *
     * [TransferEventPartialState.Connected] -> Connected. We can proceed to the next screen
     * */
    fun startQrEngagement()

    /**
     * Enable/Disable NFC service
     * */
    fun toggleNfcEngagement(componentActivity: ComponentActivity, toggle: Boolean)

    /**
     * Transform UI models to Domain and create -> sent the request.
     *
     * @return Flow that emits the creation state. On Success send the request.
     * The response of that request is emitted through [events]
     *  */
    fun checkForKeyUnlock(): Flow<CheckKeyUnlockPartialState>

    /**
     * Build the multipaz [CredentialPresentmentSelection] from [disclosedDocuments] and
     * dispatch it to wallet-core. Suspending because `Success.generateResponse` is suspend.
     */
    suspend fun sendRequestedDocuments(): SendRequestedDocumentsPartialState

    /**
     * Updates the UI model
     * @param disclosedDocuments User updated data through UI Events
     * */
    fun updateRequestedDocuments(disclosedDocuments: MutableList<PresentationSelection>?)

    /**
     * @return flow that maps the state from [events] emission to what we consider as success state
     * */
    fun mappedCallbackStateFlow(): Flow<ResponseReceivedPartialState>

    /**
     * The main observation point for collecting state for the Request flow.
     * Exposes a single flow for two operations([checkForKeyUnlock] - [mappedCallbackStateFlow])
     * and a single state
     * @return flow that emits the create, sent, receive states
     * */
    fun observeSentDocumentsRequest(): Flow<WalletCorePartialState>
}

class WalletCorePresentationControllerImpl(
    private val resourceProvider: ResourceProvider,
    private val prefKeys: PrefKeys,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    walletCore: EudiWallet? = null,
) : WalletCorePresentationController {

    private var _eudiWallet: EudiWallet? = walletCore

    private val eudiWallet: EudiWallet
        get() {

            val sessionId = prefKeys.getSessionId()

            if (sessionId.isEmpty()) {
                throw RuntimeException("Missing SessionId")
            }

            return _eudiWallet
                ?: getOrCreateKoinScope<WalletCoreScope>(sessionId).get<EudiWallet>()
                    .also {
                        _eudiWallet = it
                    }
        }

    private val genericErrorMessage = resourceProvider.genericErrorMessage()

    private val coroutineScope = CoroutineScope(dispatcher + SupervisorJob())

    private lateinit var _config: PresentationControllerConfig

    override var disclosedDocuments: MutableList<PresentationSelection>? = null

    override var requestedMatches: List<PresentationMatch>? = null
        private set

    override var requestedCombinations: List<PresentationCombination>? = null
        private set

    private var processedRequest: RequestProcessor.ProcessedRequest.Success? = null

    override var verifierName: String? = null

    override var verifierIsTrusted: Boolean? = null

    override val initiatorRoute: String
        get() = requireConfig().initiatorRoute

    override var redirectUri: URI? = null

    override var pendingIntent: Intent? = null

    override fun setConfig(config: PresentationControllerConfig) {
        _config = config
    }

    override val events: SharedFlow<TransferEventPartialState> = callbackFlow {
        val eventListenerWrapper = EudiWalletListenerWrapper(
            onQrEngagementReady = { qrCode ->
                trySendBlocking(
                    TransferEventPartialState.QrEngagementReady(qrCode = qrCode)
                )
            },
            onConnected = {
                trySendBlocking(
                    TransferEventPartialState.Connected
                )
            },
            onConnecting = {
                trySendBlocking(
                    TransferEventPartialState.Connecting
                )
            },
            onDisconnected = {
                trySendBlocking(
                    TransferEventPartialState.Disconnected
                )
            },
            onError = { errorMessage ->
                trySendBlocking(
                    TransferEventPartialState.Error(
                        error = errorMessage.ifEmpty { genericErrorMessage }
                    )
                )
            },
            onRequestReceived = { result ->
                trySendBlocking(
                    result.getOrNull()?.let { success ->
                        processedRequest = success

                        val presentmentSelections = processedRequest!!.presentmentSelections

                        // Verifier identity & trust are now expressed by multipaz primitives:
                        // displayName from TrustMetadata (only set when the cert chain validated),
                        // and a single trust verdict (`trustMetadata != null`). The legacy per-doc
                        // ReaderAuth is gone — see plan §4 / Step 3.
                        verifierName = success.trustMetadata?.displayName
                        val isTrusted = success.trustMetadata != null
                        verifierIsTrusted = isTrusted

                        val combinations = success.buildCombinations()
                        requestedCombinations = combinations
                        // Flat list is the union of every match across every combination,
                        // deduplicated by (documentId, credentialId, queryId). Including
                        // queryId preserves two matches that share the same physical
                        // credential but originate from different DCQL queries (multi-
                        // query DCQL with same doctype). Order follows the first
                        // occurrence in tree order so callers that still consume the
                        // flat list (e.g. proximity success interactor, key-unlock lookup)
                        // see a stable ordering.
                        val matches = combinations
                            .flatMap { it.matches }
                            .distinctBy { Triple(it.documentId, it.credentialId, it.queryId) }
                        requestedMatches = matches

                        TransferEventPartialState.RequestReceived(
                            requestData = matches,
                            combinations = combinations,
                            verifierName = verifierName,
                            verifierIsTrusted = isTrusted
                        )
                    } ?: TransferEventPartialState.Error(error = genericErrorMessage)
                )
            },
            onResponseSent = {
                trySendBlocking(
                    TransferEventPartialState.ResponseSent
                )
            },
            onRedirect = { uri ->
                redirectUri = uri

                trySendBlocking(
                    TransferEventPartialState.Redirect(
                        uri = uri
                    )
                )
            },

            intentToSend = { intent ->
                pendingIntent = intent
                trySendBlocking(
                    TransferEventPartialState.IntentToSend(intent = intent)
                )
            }
        )

        addListener(eventListenerWrapper)
        awaitClose {
            removeListener(eventListenerWrapper)
            eudiWallet.stopProximityPresentation()
        }
    }.safeAsync {
        TransferEventPartialState.Error(
            error = it.localizedMessage ?: resourceProvider.genericErrorMessage()
        )
    }.shareIn(coroutineScope, SharingStarted.Lazily, 2)

    override fun startQrEngagement() {
        eudiWallet.startProximityPresentation()
    }

    override fun toggleNfcEngagement(componentActivity: ComponentActivity, toggle: Boolean) {
        try {
            if (toggle) {
                eudiWallet.enableNFCEngagement(componentActivity)
            } else {
                eudiWallet.disableNFCEngagement(componentActivity)
            }
        } catch (_: Exception) {
        }
    }

    override fun checkForKeyUnlock() = flow {
        disclosedDocuments?.let { selections ->

            val authenticationData = mutableListOf<AuthenticationData>()

            if (eudiWallet.config.userAuthenticationRequired) {

                for (selection in selections) {
                    val kud = eudiWallet.getDefaultKeyUnlockData(documentId = selection.documentId)
                    val cryptoObject = kud?.getCryptoObjectForSigning()

                    authenticationData.add(
                        AuthenticationData(
                            crypto = BiometricCrypto(cryptoObject),
                            onAuthenticationSuccess = {
                                disclosedDocuments?.addOrReplace(
                                    value = selection.copy(keyUnlockData = kud),
                                    replaceCondition = { other ->
                                        // Two selections may share the same credentialId
                                        // when the verifier sent multiple DCQL queries
                                        // targeting the same credential — include queryId
                                        // so we replace only the matching one.
                                        other.credentialId == selection.credentialId &&
                                            other.queryId == selection.queryId
                                    }
                                )
                            }
                        )
                    )
                }

                emit(
                    CheckKeyUnlockPartialState.UserAuthenticationRequired(
                        authenticationData
                    )
                )

            } else {
                emit(
                    CheckKeyUnlockPartialState.RequestIsReadyToBeSent
                )
            }
        }
    }.safeAsync {
        CheckKeyUnlockPartialState.Failure(
            error = it.localizedMessage ?: genericErrorMessage
        )
    }

    override suspend fun sendRequestedDocuments(): SendRequestedDocumentsPartialState {
        val selections = disclosedDocuments
            ?: return SendRequestedDocumentsPartialState.Failure(error = genericErrorMessage)
        val processed = processedRequest
            ?: return SendRequestedDocumentsPartialState.Failure(error = genericErrorMessage)

        return try {
            // Per-match: keep only the user-confirmed claims. Match.copy preserves the source
            // and transactionData so the inner processor can still associate the response
            // with the originating CredentialQuery / DocRequest.
            val multipazMatches = selections.map { sel ->
                sel.match.copy(
                    claims = sel.match.claims.filterKeys { it in sel.selectedClaims }
                )
            }
            val selection = CredentialPresentmentSelection(matches = multipazMatches)
            val keyUnlockData = selections.mapNotNull { sel ->
                sel.keyUnlockData?.let { sel.credentialId to it }
            }.toMap()

            processed.generateResponse(
                selection = selection,
                keyUnlockData = keyUnlockData,
            ).toKotlinResult().fold(
                onSuccess = {
                    eudiWallet.sendResponse(it.response)
                    SendRequestedDocumentsPartialState.RequestSent
                },
                onFailure = {
                    SendRequestedDocumentsPartialState.Failure(
                        error = it.localizedMessage ?: genericErrorMessage
                    )
                }
            )
        } catch (e: Exception) {
            SendRequestedDocumentsPartialState.Failure(
                error = e.localizedMessage ?: genericErrorMessage
            )
        }
    }

    override fun mappedCallbackStateFlow(): Flow<ResponseReceivedPartialState> {
        return events.mapNotNull { response ->
            when (response) {

                // Fix: Wallet core should return Success state here
                is TransferEventPartialState.Error -> {
                    if (response.error == "Peer disconnected without proper session termination") {
                        ResponseReceivedPartialState.Success
                    } else {
                        ResponseReceivedPartialState.Failure(error = response.error)
                    }
                }

                is TransferEventPartialState.Redirect -> {
                    ResponseReceivedPartialState.Redirect(uri = response.uri)
                }

                is TransferEventPartialState.Disconnected -> {
                    when {
                        events.replayCache.firstOrNull() is TransferEventPartialState.Redirect -> null
                        else -> ResponseReceivedPartialState.Success
                    }
                }

                is TransferEventPartialState.ResponseSent -> ResponseReceivedPartialState.Success

                is TransferEventPartialState.IntentToSend -> {
                    ResponseReceivedPartialState.IntentToSend(intent = response.intent)
                }

                else -> null
            }
        }.safeAsync {
            ResponseReceivedPartialState.Failure(
                error = it.localizedMessage ?: genericErrorMessage
            )
        }
    }

    override fun observeSentDocumentsRequest(): Flow<WalletCorePartialState> =
        merge(checkForKeyUnlock(), mappedCallbackStateFlow()).mapNotNull {
            when (it) {
                is CheckKeyUnlockPartialState.Failure -> {
                    WalletCorePartialState.Failure(it.error)
                }

                is CheckKeyUnlockPartialState.UserAuthenticationRequired -> {
                    WalletCorePartialState.UserAuthenticationRequired(it.authenticationData)
                }

                is ResponseReceivedPartialState.Failure -> {
                    WalletCorePartialState.Failure(it.error)
                }

                is ResponseReceivedPartialState.Redirect -> {
                    WalletCorePartialState.Redirect(
                        uri = it.uri
                    )
                }

                is CheckKeyUnlockPartialState.RequestIsReadyToBeSent -> {
                    WalletCorePartialState.RequestIsReadyToBeSent
                }

                is ResponseReceivedPartialState.IntentToSend -> {
                    WalletCorePartialState.IntentToSend(intent = it.intent)
                }

                else -> {
                    WalletCorePartialState.Success
                }
            }
        }.safeAsync {
            WalletCorePartialState.Failure(
                error = it.localizedMessage ?: genericErrorMessage
            )
        }

    override fun updateRequestedDocuments(disclosedDocuments: MutableList<PresentationSelection>?) {
        this.disclosedDocuments = disclosedDocuments
    }

    override fun stopPresentation() {
        coroutineScope.cancel()
        CoroutineScope(dispatcher).launch {
            eudiWallet.stopProximityPresentation()
        }
    }

    private fun addListener(listener: TransferEvent.Listener) {
        val safeConfig = requireConfig()

        eudiWallet.addTransferEventListener(listener)

        when (safeConfig) {
            is PresentationControllerConfig.OpenId4VP -> {
                eudiWallet.startRemotePresentation(safeConfig.uri.toUri())
            }

            is PresentationControllerConfig.Ble -> {
                // No-op
            }

            is PresentationControllerConfig.DcApi -> {
                eudiWallet.startDCAPIPresentation(safeConfig.startIntent)
            }
        }
    }

    private fun removeListener(listener: TransferEvent.Listener) {
        requireConfig()
        eudiWallet.removeTransferEventListener(listener)
    }

    private fun requireConfig(): PresentationControllerConfig {
        if (!::_config.isInitialized) {
            throw IllegalStateException(
                "setConfig() must be called before using the WalletCorePresentationController"
            )
        }
        return _config
    }
}

/**
 * Maps the wallet-core selection variants into the UI's [PresentationCombination] model
 * used by the request screen's
 * [HorizontalPager][androidx.compose.foundation.pager]. Each combination is one
 * disclosable selection — the user picks one and the controller forwards it back to
 * wallet-core for the final response.
 */
private fun RequestProcessor.ProcessedRequest.Success.buildCombinations(): List<PresentationCombination> {
    return presentmentSelections.map { selection ->
        PresentationCombination(
            matches = selection.matches.map { PresentationMatch.from(it) },
        )
    }
}