package com.landgov.app.data.remote

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write")
}

private const val TAG = "FirestoreError"

fun handleFirestoreError(
    error: Throwable,
    operationType: OperationType,
    path: String?
): FirestoreOperationException {
    val user = Firebase.auth.currentUser
    val providerArray = JSONArray().apply {
        user?.providerData?.forEach { info ->
            put(
                JSONObject().apply {
                    put("providerId", info.providerId)
                    put("displayName", info.displayName ?: JSONObject.NULL)
                    put("email", info.email ?: JSONObject.NULL)
                    put("photoUrl", info.photoUrl?.toString() ?: JSONObject.NULL)
                }
            )
        }
    }

    val payload = JSONObject().apply {
        put("error", error.message ?: error.toString())
        put("operationType", operationType.value)
        put("path", path ?: JSONObject.NULL)
        put(
            "authInfo",
            JSONObject().apply {
                put("userId", user?.uid ?: JSONObject.NULL)
                put("email", user?.email ?: JSONObject.NULL)
                put("emailVerified", user?.isEmailVerified ?: JSONObject.NULL)
                put("isAnonymous", user?.isAnonymous ?: JSONObject.NULL)
                put("tenantId", user?.tenantId ?: JSONObject.NULL)
                put("providerInfo", providerArray)
            }
        )
    }.toString()

    Log.e(TAG, "Firestore Error: $payload", error)
    return FirestoreOperationException(payload, error)
}

class FirestoreOperationException(
    val jsonContext: String,
    cause: Throwable
) : RuntimeException(cause.message ?: "Firestore operation failed", cause)
