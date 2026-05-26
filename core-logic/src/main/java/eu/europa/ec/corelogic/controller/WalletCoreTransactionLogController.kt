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

package eu.europa.ec.corelogic.controller

import eu.europa.ec.businesslogic.provider.UuidProvider
import eu.europa.ec.eudi.wallet.transactionLogging.TransactionLogger
import eu.europa.ec.eudi.wallet.transactionLogging.model.TransactionEntry
import eu.europa.ec.eudi.wallet.transactionLogging.model.toJson
import eu.europa.ec.storagelogic.dao.TransactionLogDao
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.uuid.ExperimentalUuidApi
import eu.europa.ec.storagelogic.model.TransactionLog as TransactionStorage

interface WalletCoreTransactionLogController : TransactionLogger

class WalletCoreTransactionLogControllerImpl(
    private val transactionLogDao: TransactionLogDao,
    // Single-threaded so the fire-and-forget log() writes run in submission order. A transaction is
    // written once as not-completed when it starts and upserted to its terminal state when it ends
    // (Pattern A); if these two writes could reorder, a fast flow's terminal "Completed" could be
    // overwritten by its earlier "NotCompleted" write-ahead. Serializing them prevents that.
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatcher),
    private val uuidProvider: UuidProvider
) : WalletCoreTransactionLogController {

    @OptIn(ExperimentalUuidApi::class)
    override fun log(transaction: TransactionEntry) {
        scope.launch {
            runCatching {
                transactionLogDao.store(
                    TransactionStorage(
                        identifier = transaction.transactionIdentifier
                            .ifBlank { uuidProvider.provideUuid() },
                        value = transaction.toJson()
                    )
                )
            }
        }
    }
}
