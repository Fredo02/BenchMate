package com.benchmate.app.data

import android.util.Log
import com.benchmate.app.model.InventoryItem
import com.benchmate.app.model.RepairLogEntry
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class FirebaseDbDataSource(
    databaseUrl: String = DEFAULT_DATABASE_URL
) {
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()

    private val database: FirebaseDatabase by lazy {
        FirebaseDatabase.getInstance(databaseUrl).also { db ->
            enableOfflinePersistenceOnce(db)
        }
    }

    suspend fun ensureSignedInUid(): String {
        auth.currentUser?.uid?.let { return it }
        return suspendCancellableCoroutine { cont ->
            auth.signInAnonymously()
                .addOnSuccessListener { result ->
                    if (cont.isActive) {
                        cont.resume(result.user?.uid ?: FALLBACK_UID)
                    }
                }
                .addOnFailureListener { e ->
                    Log.w(TAG, "Anonymous auth failed, using local fallback uid", e)
                    if (cont.isActive) {
                        cont.resume(FALLBACK_UID)
                    }
                }
        }
    }

    private fun repairLogsRef(uid: String): DatabaseReference =
        database.getReference("repair_logs").child(uid).also { it.keepSynced(true) }

    private fun inventoryRef(uid: String): DatabaseReference =
        database.getReference("inventory").child(uid).also { it.keepSynced(true) }

    /**
     * Salva in modalità offline-first: enqueue locale immediato su RTDB,
     * sincronizzato automaticamente con europe-west1 appena torna la rete.
     */
    suspend fun saveRepairLog(entry: RepairLogEntry): RepairLogEntry {
        val uid = ensureSignedInUid()
        val ref = repairLogsRef(uid)
        val key = entry.id.ifBlank { ref.push().key ?: System.currentTimeMillis().toString() }
        val finalEntry = entry.copy(
            id = key,
            timestampMillis = if (entry.timestampMillis > 0L) {
                entry.timestampMillis
            } else {
                System.currentTimeMillis()
            }
        )
        ref.child(key).setValue(finalEntry)
        return finalEntry
    }

    fun observeRepairLogs(uid: String): Flow<List<RepairLogEntry>> = callbackFlow {
        val ref = repairLogsRef(uid)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val items = snapshot.children.mapNotNull { child ->
                    child.getValue(RepairLogEntry::class.java)
                }.sortedByDescending { it.timestampMillis }
                trySend(items)
            }

            override fun onCancelled(error: DatabaseError) {
                Log.w(TAG, "observeRepairLogs cancelled: ${error.message}")
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    suspend fun upsertInventoryItem(item: InventoryItem): InventoryItem {
        val uid = ensureSignedInUid()
        val ref = inventoryRef(uid)
        val key = item.id.ifBlank { ref.push().key ?: System.currentTimeMillis().toString() }
        val finalItem = item.copy(
            id = key,
            quantity = item.quantity.coerceAtLeast(0),
            updatedAtMillis = System.currentTimeMillis()
        )
        ref.child(key).setValue(finalItem)
        return finalItem
    }

    fun observeInventory(uid: String): Flow<List<InventoryItem>> = callbackFlow {
        val ref = inventoryRef(uid)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val items = snapshot.children.mapNotNull { child ->
                    child.getValue(InventoryItem::class.java)
                }.sortedBy { it.name.lowercase() }
                trySend(items)
            }

            override fun onCancelled(error: DatabaseError) {
                Log.w(TAG, "observeInventory cancelled: ${error.message}")
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    companion object {
        private const val TAG = "BenchMateDb"
        private const val FALLBACK_UID = "local_offline_user"
        const val DEFAULT_DATABASE_URL =
            "https://benchmate-518623-default-rtdb.europe-west1.firebasedatabase.app"

        @Volatile
        private var persistenceAttempted = false

        private fun enableOfflinePersistenceOnce(db: FirebaseDatabase) {
            if (persistenceAttempted) return
            synchronized(this) {
                if (!persistenceAttempted) {
                    persistenceAttempted = true
                    try {
                        db.setPersistenceEnabled(true)
                        Log.d(TAG, "Firebase RTDB offline persistence enabled")
                    } catch (e: Exception) {
                        Log.w(TAG, "RTDB persistence already initialized: ${e.message}")
                    }
                }
            }
        }
    }
}