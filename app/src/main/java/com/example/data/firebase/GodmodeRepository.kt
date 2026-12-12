package com.example.data.firebase

import android.content.Context
import com.example.R
import com.example.data.market.MarketCatalog
import com.example.engine.OutcomeTracker
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.example.model.AppNotification
import com.example.model.BacktestRun
import com.example.model.CustomScannerRule
import com.example.model.InstrumentConfig
import com.example.model.MarketCategory
import com.example.model.NotificationType
import com.example.model.ProviderSetting
import com.example.model.ScanLog
import com.example.model.Timeframe
import com.example.model.TradeJournalEntry
import com.example.model.TradingSignal
import com.example.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class GodmodeRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Google Sign-In required before accessing Firestore.")
    }

    private fun sanitizeDocId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120).ifBlank { "doc_${System.currentTimeMillis()}" }

    suspend fun ensureUserBootstrapped(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        val userDoc = db.collection("users").document(uid)
        return try {
            val snap = userDoc.get().await()
            if (!snap.exists()) {
                val profile = UserProfile(
                    userId = uid,
                    displayName = user.displayName?.take(80)?.ifBlank { "Quant Trader" } ?: "Quant Trader",
                    email = user.email.orEmpty().take(160)
                )
                userDoc.set(profile.toCreateMap(uid)).await()

                val batch = db.batch()
                for (inst in MarketCatalog.defaultInstruments(uid)) {
                    val ref = userDoc.collection("instruments").document(sanitizeDocId(inst.id))
                    batch.set(ref, inst.toCreateMap(uid))
                }
                for (prov in MarketCatalog.defaultProviders(uid)) {
                    val ref = userDoc.collection("providers").document(sanitizeDocId(prov.providerCode))
                    batch.set(ref, prov.toCreateMap(uid))
                }
                batch.commit().await()
            } else {
                // Ensure newly added default providers (e.g., FOREX_FACTORY) and stock indices are provisioned for existing users
                val existingProvIds = userDoc.collection("providers").get().await().documents.map { it.id }.toSet()
                val missingProvs = MarketCatalog.defaultProviders(uid).filter { sanitizeDocId(it.providerCode) !in existingProvIds }
                val existingInstIds = userDoc.collection("instruments").get().await().documents.map { it.id }.toSet()
                val missingIndices = MarketCatalog.defaultInstruments(uid).filter {
                    it.exchange == "INDEX" && sanitizeDocId(it.id) !in existingInstIds
                }
                if (missingProvs.isNotEmpty() || missingIndices.isNotEmpty()) {
                    val batch = db.batch()
                    for (prov in missingProvs) {
                        val ref = userDoc.collection("providers").document(sanitizeDocId(prov.providerCode))
                        batch.set(ref, prov.toCreateMap(uid))
                    }
                    for (inst in missingIndices) {
                        val ref = userDoc.collection("instruments").document(sanitizeDocId(inst.id))
                        batch.set(ref, inst.toCreateMap(uid))
                    }
                    batch.commit().await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, userDoc.path)
            Result.failure(e)
        }
    }

    fun observeProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val docRef = db.collection("users").document(userId)
        emitAll(
            docRef.snapshots()
                .map { it.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    unwrapAndLog(error, OperationType.GET, docRef.path, userId)
                    throw error
                }
        )
    }

    suspend fun getProfileOnce(userId: String): UserProfile? {
        val uid = requireUserId()
        check(uid == userId)
        return try {
            db.collection("users").document(userId).get().await()
                .toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "users/$userId")
            null
        }
    }

    suspend fun updateProfileFields(userId: String, updates: Map<String, Any>): Result<Unit> {
        val docPath = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user profile write" }
            val payload = updates.toMutableMap().apply {
                put("updatedAt", FieldValue.serverTimestamp())
            }
            db.collection("users").document(userId).update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeInstruments(userId: String): Flow<List<InstrumentConfig>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val colRef = db.collection("users").document(userId).collection("instruments")
        emitAll(
            colRef.snapshots()
                .map { snap ->
                    snap.toObjects(InstrumentConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedWith(compareBy({ it.category }, { it.symbol }))
                }
                .catch { error ->
                    unwrapAndLog(error, OperationType.LIST, colRef.path, userId)
                    throw error
                }
        )
    }

    suspend fun addCustomInstrument(
        userId: String,
        symbol: String,
        name: String,
        category: MarketCategory,
        exchange: String,
        pipSize: Double
    ): Result<Unit> {
        val cleanSym = symbol.trim().uppercase().take(24)
        val docId = sanitizeDocId(MarketCatalog.sanitizeInstrumentId(cleanSym))
        val path = "users/$userId/instruments/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            require(cleanSym.isNotBlank()) { "Symbol required" }
            val inst = InstrumentConfig(
                id = docId,
                userId = userId,
                symbol = cleanSym,
                name = name.trim().ifBlank { cleanSym }.take(80),
                category = category.name,
                exchange = exchange.trim().ifBlank { category.label }.take(40),
                enabled = true,
                inWatchlist = true,
                pipSize = pipSize.coerceAtLeast(0.00001)
            )
            db.collection("users").document(userId).collection("instruments").document(docId)
                .set(inst.toCreateMap(userId)).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateInstrumentFlags(
        userId: String,
        instrumentId: String,
        enabled: Boolean? = null,
        inWatchlist: Boolean? = null
    ): Result<Unit> {
        val docId = sanitizeDocId(instrumentId)
        val path = "users/$userId/instruments/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val updates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
            if (enabled != null) updates["enabled"] = enabled
            if (inWatchlist != null) updates["inWatchlist"] = inWatchlist
            db.collection("users").document(userId).collection("instruments").document(docId)
                .update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeSignals(userId: String): Flow<List<TradingSignal>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val colRef = db.collection("users").document(userId).collection("signals")
            .orderBy("generatedAtMillis", Query.Direction.DESCENDING)
            .limit(200)
        emitAll(
            colRef.snapshots()
                .map { snap ->
                    snap.toObjects(TradingSignal::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    unwrapAndLog(error, OperationType.LIST, "users/$userId/signals", userId)
                    throw error
                }
        )
    }

    suspend fun getRecentSignalsOnce(userId: String): List<TradingSignal> {
        val uid = requireUserId()
        check(uid == userId)
        return try {
            db.collection("users").document(userId).collection("signals")
                .orderBy("generatedAtMillis", Query.Direction.DESCENDING)
                .limit(200)
                .get()
                .await()
                .toObjects(TradingSignal::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "users/$userId/signals")
            emptyList()
        }
    }

    suspend fun getEnabledInstrumentsOnce(userId: String): List<InstrumentConfig> {
        val uid = requireUserId()
        check(uid == userId)
        return try {
            db.collection("users").document(userId).collection("instruments")
                .get()
                .await()
                .toObjects(InstrumentConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "users/$userId/instruments")
            emptyList()
        }
    }

    suspend fun saveSignal(userId: String, signal: TradingSignal): Result<String> {
        val docId = sanitizeDocId(signal.signalCode)
        val path = "users/$userId/signals/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(userId).collection("signals").document(docId)
                .set(signal.toCreateMap(userId)).await()
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSignalOutcome(
        userId: String,
        signal: TradingSignal,
        resolution: OutcomeTracker.OutcomeResolution
    ): Result<Unit> {
        val docId = sanitizeDocId(signal.id.ifBlank { signal.signalCode })
        val path = "users/$userId/signals/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            if (signal.signalStatus.terminal) return Result.success(Unit)
            val mergedAudit = (signal.auditTrail + resolution.appendedAuditEntries).takeLast(30)
            val updates = mutableMapOf<String, Any?>(
                "status" to resolution.updatedStatus.name,
                "exitPrice" to resolution.exitPrice,
                "realizedPnlPct" to resolution.realizedPnlPct,
                "achievedRiskReward" to resolution.achievedRiskReward,
                "mfePct" to resolution.mfePct,
                "maePct" to resolution.maePct,
                "timeToTargetMinutes" to resolution.timeToTargetMinutes,
                "timeToStopMinutes" to resolution.timeToStopMinutes,
                "resolvedAtMillis" to resolution.resolvedAtMillis,
                "auditTrail" to mergedAudit,
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            @Suppress("UNCHECKED_CAST")
            db.collection("users").document(userId).collection("signals").document(docId)
                .update(updates as Map<String, Any>).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSignalAiInterpretation(userId: String, signalId: String, aiText: String): Result<Unit> {
        val docId = sanitizeDocId(signalId)
        val path = "users/$userId/signals/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(userId).collection("signals").document(docId)
                .update(
                    mapOf(
                        "aiInterpretation" to aiText.take(2000),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeBacktests(userId: String): Flow<List<BacktestRun>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val colRef = db.collection("users").document(userId).collection("backtests")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(40)
        emitAll(
            colRef.snapshots()
                .map { snap -> snap.toObjects(BacktestRun::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    unwrapAndLog(error, OperationType.LIST, "users/$userId/backtests", userId)
                    throw error
                }
        )
    }

    suspend fun saveBacktestRun(userId: String, run: BacktestRun): Result<Unit> {
        val docId = sanitizeDocId("bt_${System.currentTimeMillis()}")
        val path = "users/$userId/backtests/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(userId).collection("backtests").document(docId)
                .set(run.toCreateMap(userId)).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeScanLogs(userId: String): Flow<List<ScanLog>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val colRef = db.collection("users").document(userId).collection("scan_logs")
            .orderBy("executedAtMillis", Query.Direction.DESCENDING)
            .limit(40)
        emitAll(
            colRef.snapshots()
                .map { snap -> snap.toObjects(ScanLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    unwrapAndLog(error, OperationType.LIST, "users/$userId/scan_logs", userId)
                    throw error
                }
        )
    }

    suspend fun logScanExecution(userId: String, log: ScanLog): Result<Unit> {
        val docId = sanitizeDocId("scan_${log.executedAtMillis}")
        val path = "users/$userId/scan_logs/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(userId).collection("scan_logs").document(docId)
                .set(log.toCreateMap(userId)).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeNotifications(userId: String): Flow<List<AppNotification>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val colRef = db.collection("users").document(userId).collection("notifications")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(80)
        emitAll(
            colRef.snapshots()
                .map { snap -> snap.toObjects(AppNotification::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    unwrapAndLog(error, OperationType.LIST, "users/$userId/notifications", userId)
                    throw error
                }
        )
    }

    suspend fun addNotification(
        userId: String,
        title: String,
        message: String,
        type: NotificationType,
        symbol: String? = null,
        signalId: String? = null
    ): Result<Unit> {
        val docId = sanitizeDocId("ntf_${System.currentTimeMillis()}_${(100..999).random()}")
        val path = "users/$userId/notifications/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val notif = AppNotification(
                id = docId,
                userId = userId,
                title = title,
                message = message,
                type = type.name,
                symbol = symbol,
                signalId = signalId,
                readFlag = false
            )
            db.collection("users").document(userId).collection("notifications").document(docId)
                .set(notif.toCreateMap(userId)).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun getRecentNotificationsOnce(userId: String): List<AppNotification> {
        val uid = requireUserId()
        check(uid == userId)
        return try {
            db.collection("users").document(userId).collection("notifications")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(40)
                .get()
                .await()
                .toObjects(AppNotification::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "users/$userId/notifications")
            emptyList()
        }
    }

    suspend fun markNotificationRead(userId: String, notificationId: String): Result<Unit> {
        val docId = sanitizeDocId(notificationId)
        val path = "users/$userId/notifications/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(userId).collection("notifications").document(docId)
                .update(mapOf("readFlag" to true, "updatedAt" to FieldValue.serverTimestamp())).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeProviders(userId: String): Flow<List<ProviderSetting>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val colRef = db.collection("users").document(userId).collection("providers")
        emitAll(
            colRef.snapshots()
                .map { snap -> snap.toObjects(ProviderSetting::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    unwrapAndLog(error, OperationType.LIST, colRef.path, userId)
                    throw error
                }
        )
    }

    suspend fun updateProviderStatus(
        userId: String,
        providerCode: String,
        enabled: Boolean? = null,
        hasApiKey: Boolean? = null,
        lastLatencyMs: Long? = null,
        lastStatus: String? = null
    ): Result<Unit> {
        val docId = sanitizeDocId(providerCode)
        val path = "users/$userId/providers/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val updates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
            if (enabled != null) updates["enabled"] = enabled
            if (hasApiKey != null) updates["hasApiKey"] = hasApiKey
            if (lastLatencyMs != null) updates["lastLatencyMs"] = lastLatencyMs.coerceAtLeast(0L)
            if (lastStatus != null) updates["lastStatus"] = lastStatus.take(120)
            db.collection("users").document(userId).collection("providers").document(docId)
                .update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeCustomRules(userId: String): Flow<List<CustomScannerRule>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val colRef = db.collection("users").document(userId).collection("scanner_rules")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(50)
        emitAll(
            colRef.snapshots()
                .map { snap -> snap.toObjects(CustomScannerRule::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    unwrapAndLog(error, OperationType.LIST, "users/$userId/scanner_rules", userId)
                    throw error
                }
        )
    }

    suspend fun getEnabledCustomRulesOnce(userId: String): List<CustomScannerRule> {
        val uid = requireUserId()
        check(uid == userId)
        return try {
            db.collection("users").document(userId).collection("scanner_rules")
                .whereEqualTo("enabled", true)
                .limit(50)
                .get()
                .await()
                .toObjects(CustomScannerRule::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "users/$userId/scanner_rules")
            emptyList()
        }
    }

    suspend fun saveCustomRule(userId: String, rule: CustomScannerRule): Result<String> {
        val docId = sanitizeDocId(rule.id.ifBlank { "rule_${System.currentTimeMillis()}" })
        val path = "users/$userId/scanner_rules/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            require(rule.blocks.isNotEmpty()) { "Rule requires at least one indicator block" }
            db.collection("users").document(userId).collection("scanner_rules").document(docId)
                .set(rule.toCreateMap(userId)).await()
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleCustomRuleEnabled(userId: String, ruleId: String, enabled: Boolean): Result<Unit> {
        val docId = sanitizeDocId(ruleId)
        val path = "users/$userId/scanner_rules/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(userId).collection("scanner_rules").document(docId)
                .update(
                    mapOf(
                        "enabled" to enabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun recordCustomRuleTrigger(
        userId: String,
        rule: CustomScannerRule,
        symbol: String,
        triggeredAtMillis: Long
    ): Result<Unit> {
        val docId = sanitizeDocId(rule.id)
        if (docId.isBlank()) return Result.success(Unit)
        val path = "users/$userId/scanner_rules/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(userId).collection("scanner_rules").document(docId)
                .update(
                    mapOf(
                        "triggerCount" to (rule.triggerCount + 1L).coerceAtLeast(1L),
                        "lastTriggeredAtMillis" to triggeredAtMillis.coerceAtLeast(0L),
                        "lastTriggeredSymbol" to symbol.take(24),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCustomRule(userId: String, ruleId: String): Result<Unit> {
        val docId = sanitizeDocId(ruleId)
        val path = "users/$userId/scanner_rules/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(userId).collection("scanner_rules").document(docId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeTradeJournal(userId: String): Flow<List<TradeJournalEntry>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val colRef = db.collection("users").document(userId).collection("trade_journal")
            .orderBy("executedAtMillis", Query.Direction.DESCENDING)
            .limit(100)
        emitAll(
            colRef.snapshots()
                .map { snap -> snap.toObjects(TradeJournalEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    unwrapAndLog(error, OperationType.LIST, "users/$userId/trade_journal", userId)
                    throw error
                }
        )
    }

    suspend fun getRecentJournalEntriesOnce(userId: String): List<TradeJournalEntry> {
        val uid = requireUserId()
        check(uid == userId)
        return try {
            db.collection("users").document(userId).collection("trade_journal")
                .orderBy("executedAtMillis", Query.Direction.DESCENDING)
                .limit(100)
                .get()
                .await()
                .toObjects(TradeJournalEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "users/$userId/trade_journal")
            emptyList()
        }
    }

    suspend fun saveJournalEntry(userId: String, entry: TradeJournalEntry): Result<String> {
        val docId = sanitizeDocId(entry.id.ifBlank { "jrn_${System.currentTimeMillis()}" })
        val path = "users/$userId/trade_journal/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(userId).collection("trade_journal").document(docId)
                .set(entry.toCreateMap(userId)).await()
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateJournalEntryFields(
        userId: String,
        entryId: String,
        updates: Map<String, Any>
    ): Result<Unit> {
        val docId = sanitizeDocId(entryId)
        val path = "users/$userId/trade_journal/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val payload = updates.toMutableMap().apply {
                put("updatedAt", FieldValue.serverTimestamp())
            }
            db.collection("users").document(userId).collection("trade_journal").document(docId)
                .update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteJournalEntry(userId: String, entryId: String): Result<Unit> {
        val docId = sanitizeDocId(entryId)
        val path = "users/$userId/trade_journal/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(userId).collection("trade_journal").document(docId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun unwrapAndLog(error: Throwable, op: OperationType, path: String, userId: String) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val ex = firestoreError ?: (error as? Exception)
        if (ex != null && auth.currentUser?.uid == userId) {
            handleFirestoreError(ex, op, path)
        }
    }
}
