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

import eu.europa.ec.eudi.wallet.transactionLogging.model.TransactionEntry
import eu.europa.ec.eudi.wallet.transactionLogging.model.toTransactionEntryOrNull
import eu.europa.ec.storagelogic.model.TransactionLog as StorageTransaction

/**
 * Decodes the JSON in the Room [StorageTransaction.value] column to a [TransactionEntry] using the
 * wallet-core storage codec ([toTransactionEntryOrNull]). Returns `null` if the value cannot be
 * decoded, so a single unreadable row is skipped rather than failing the whole read.
 */
internal fun StorageTransaction.decodeTransactionEntry(): TransactionEntry? =
    value.toTransactionEntryOrNull()
