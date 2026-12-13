package com.hudhur.core.data

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.Query
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/** A JSON-like node (exactly the shape the old web apps stored). */
typealias Node = Map<String, Any?>

@Suppress("UNCHECKED_CAST")
fun Any?.asNode(): Node = (this as? Map<String, Any?>) ?: emptyMap()
fun Node.s(k: String): String = when (val v = this[k]) { null -> ""; is String -> v; else -> v.toString() }
fun Node.sOrNull(k: String): String? = s(k).ifEmpty { null }
fun Node.l(k: String): Long = when (val v = this[k]) { is Number -> v.toLong(); is String -> v.toDoubleOrNull()?.toLong() ?: 0L; else -> 0L }
fun Node.d(k: String): Double? = when (val v = this[k]) { is Number -> v.toDouble(); is String -> v.toDoubleOrNull(); else -> null }
fun Node.b(k: String): Boolean? = this[k] as? Boolean
fun Node.n(k: String): Node = this[k].asNode()
fun Node.has(k: String) = this[k] != null && this[k] != ""

/** Children of a node as (key, child) pairs, skipping non-object junk. */
fun Node.children(): List<Pair<String, Node>> = entries.mapNotNull { (k, v) -> (v as? Map<*, *>)?.let { k to v.asNode() } }

val SERVER_TS: Map<String, String> get() = ServerValue.TIMESTAMP

suspend fun Query.read(timeoutMs: Long = 20_000): DataSnapshot = withTimeout(timeoutMs) { get().await() }
suspend fun Query.node(): Node = read().value.asNode()
suspend fun Query.list(): List<Pair<String, Node>> = read().children.mapNotNull { c -> (c.value as? Map<*, *>)?.let { c.key!! to it.asNode() } }
suspend fun DatabaseReference.put(v: Any?) { withTimeout(20_000) { setValue(v).await() } }
suspend fun DatabaseReference.patch(v: Map<String, Any?>) { withTimeout(20_000) { updateChildren(v).await() } }
suspend fun DatabaseReference.del() { withTimeout(20_000) { removeValue().await() } }
suspend fun DatabaseReference.add(v: Any?): String { val r = push(); r.put(v); return r.key!! }

fun Query.flow(): Flow<DataSnapshot> = callbackFlow {
    val l = object : ValueEventListener {
        override fun onDataChange(s: DataSnapshot) { trySend(s) }
        override fun onCancelled(e: DatabaseError) { close(e.toException()) }
    }
    addValueEventListener(l)
    awaitClose { removeEventListener(l) }
}
