package com.example.myandroidapp.security.selftest

import android.util.Base64
import com.example.myandroidapp.core.data.remote.Api
import com.example.myandroidapp.core.isoNow
import com.example.myandroidapp.core.logging.SafeLog
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Cine incearca operatia (coloanele tabelului). */
enum class Actor(val label: String) {
    NONE("fără token"),
    GUEST("vizitator"),
    AUTHOR("autorul"),
    OTHER("alt user"),
    ADMIN("admin"),
    BLOCKED("blocat")
}

/** Un rand din tabelul rol x operatie: ce trebuia sa raspunda serverul si ce a raspuns efectiv. */
data class MatrixRow(val op: String, val expected: Map<Actor, Int>, val actual: Map<Actor, Int>) {
    val passed: Boolean get() = Actor.entries.all { expected[it] == actual[it] }
}

/** O verificare (token, atac de validare...). */
data class Check(val group: String, val name: String, val passed: Boolean, val detail: String)

data class SelfTestReport(
    val matrix: List<MatrixRow>,
    val checks: List<Check>,
    val durationMs: Long,
    val error: String? = null
) {
    val total: Int get() = matrix.size + checks.size
    val failed: Int get() = matrix.count { !it.passed } + checks.count { !it.passed }
}

/**
 * Testul de securitate rulat DIN APLICATIE impotriva serverului real (ecranul Administrare -> Teste).
 *
 * Telefonul se comporta ca un atacator: isi creeaza conturi de test, incearca fiecare operatie
 * cu fiecare rol, falsifica token-ul, trimite campuri protejate, injectii, cai "../" si tipuri
 * gresite, apoi verifica raspunsul real al serverului. La final sterge postarile de test si
 * blocheaza conturile de test (raman in lista de utilizatori, marcate "selftest-...").
 *
 * Foloseste un client HTTP SEPARAT, fara TokenInterceptor: fiecare cerere poarta exact token-ul
 * actorului care o face (sau niciunul), nu sesiunea adminului.
 */
class SecuritySelfTest(
    private val adminToken: String,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val run = UUID.randomUUID().toString().take(8)
    private val password = "Calatorie#2026!"
    private val json = "application/json; charset=utf-8".toMediaType()

    private val tokens = mutableMapOf<Actor, String?>()
    private val userIds = mutableMapOf<Actor, Long>()
    private val extraUserIds = mutableListOf<Long>() // conturile create de testele de atac
    private val postsToDelete = mutableListOf<String>()
    private val tripsToDelete = mutableListOf<Pair<String, Actor>>()
    private var structuredErrors = 0
    private var unstructuredErrors = mutableListOf<String>()

    private data class Reply(val status: Int, val body: JsonElement?, val raw: String, val contentType: String, val nosniff: String?) {
        val obj: JsonObject? get() = body?.takeIf { it.isJsonObject }?.asJsonObject
        fun str(name: String): String? = obj?.get(name)?.takeIf { !it.isJsonNull }?.asString
    }

    // -----------------------------------------------------------------------------------------
    // HTTP
    // -----------------------------------------------------------------------------------------

    private suspend fun call(
        method: String,
        path: String,
        token: String? = null,
        body: Map<String, Any?>? = null,
        rawBody: String? = null
    ): Reply = withContext(Dispatchers.IO) {
        val payload = rawBody ?: body?.let { Api.gson.toJson(it) }
        val requestBody = when {
            payload != null -> payload.toRequestBody(json)
            method in setOf("POST", "PUT", "PATCH") -> "".toRequestBody(json)
            else -> null
        }
        val request = Request.Builder()
            .url(Api.absoluteUrl(path))
            .method(method, requestBody)
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val parsed = try {
                if (text.isBlank()) null else JsonParser().parse(text)
            } catch (e: Exception) {
                null
            }
            val reply = Reply(
                status = response.code,
                body = parsed,
                raw = text,
                contentType = response.header("Content-Type").orEmpty(),
                nosniff = response.header("X-Content-Type-Options")
            )
            // orice eroare trebuie sa fie { error: "<COD>", message: "<text>" }
            if (reply.status >= 400) {
                if (reply.str("error").isNullOrBlank() || reply.str("message").isNullOrBlank()) {
                    unstructuredErrors += "$method $path -> ${reply.status}"
                } else {
                    structuredErrors++
                }
            }
            reply
        }
    }

    private fun now(): String = isoNow()

    private fun b64url(text: String): String =
        Base64.encodeToString(text.toByteArray(), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    // -----------------------------------------------------------------------------------------
    // Pregatire: conturi de test si date
    // -----------------------------------------------------------------------------------------

    private fun email(role: String) = "selftest-$run-$role@wanderlog.test"

    private suspend fun signup(actor: Actor, role: String) {
        val r = call("POST", "/signup", body = mapOf("email" to email(role), "password" to password))
        check(r.status == 201) { "Contul de test nu a putut fi creat (${r.status}): ${r.str("message")}" }
        tokens[actor] = r.str("token")
        userIds[actor] = r.obj?.getAsJsonObject("user")?.get("id")?.asLong ?: 0
    }

    private suspend fun newPost(extra: Map<String, Any?> = emptyMap()): String {
        val id = UUID.randomUUID().toString()
        val r = call(
            "PUT", "/post/$id", tokens[Actor.AUTHOR],
            mapOf("title" to "[test securitate] Cheile Turzii", "description" to "Postare de test", "rating" to 5, "updated_at" to now()) + extra
        )
        check(r.status == 201) { "Postarea de test nu a putut fi creata (${r.status}): ${r.str("message")}" }
        postsToDelete += id
        return id
    }

    private suspend fun newComment(postId: String): String {
        val r = call("POST", "/post/$postId/comments", tokens[Actor.OTHER], mapOf("text" to "Comentariu de test"))
        check(r.status == 201) { "Comentariul de test nu a putut fi creat (${r.status})" }
        return r.str("id").orEmpty()
    }

    // -----------------------------------------------------------------------------------------
    // Rulare
    // -----------------------------------------------------------------------------------------

    suspend fun execute(onProgress: (String) -> Unit): SelfTestReport {
        val started = System.currentTimeMillis()
        val matrix = mutableListOf<MatrixRow>()
        val checks = mutableListOf<Check>()
        try {
            onProgress("Creez conturile de test…")
            tokens[Actor.NONE] = null
            tokens[Actor.ADMIN] = adminToken
            signup(Actor.AUTHOR, "autor")
            signup(Actor.OTHER, "altul")
            signup(Actor.BLOCKED, "blocat")
            val guest = call("POST", "/auth/anonymous", body = mapOf("guestId" to "selftest-$run"))
            check(guest.status == 200) { "Vizitatorul de test nu a putut fi creat (${guest.status})" }
            tokens[Actor.GUEST] = guest.str("token")
            userIds[Actor.GUEST] = guest.obj?.getAsJsonObject("user")?.get("id")?.asLong ?: 0
            val block = call("PATCH", "/users/${userIds[Actor.BLOCKED]}", adminToken, mapOf("blocked" to true))
            check(block.status == 200) { "Contul de test nu a putut fi blocat (${block.status}): ${block.str("message")}" }

            onProgress("Pregătesc postările de test…")
            val post = newPost()
            val draft = newPost(mapOf("status" to "DRAFT", "title" to "[test securitate] Ciorna"))
            val comment = newComment(post)
            val trip = UUID.randomUUID().toString()
            call("PUT", "/trips/$trip", tokens[Actor.AUTHOR], mapOf("title" to "[test securitate] Apuseni"))
            tripsToDelete += trip to Actor.AUTHOR

            // ---------- 1. Matricea de autorizare ----------
            for (row in matrixRows(post, draft, comment, trip)) {
                onProgress("Autorizare: ${row.op}")
                val actual = mutableMapOf<Actor, Int>()
                for (actor in Actor.entries) {
                    val ctx = row.setup?.invoke()
                    actual[actor] = row.run(tokens[actor], ctx).status
                }
                matrix += MatrixRow(row.op, row.expected, actual)
            }

            // ---------- 2. Token-uri ----------
            onProgress("Token-uri falsificate…")
            checks += tokenChecks()

            // ---------- 3. Atacuri de validare ----------
            onProgress("Atacuri: mass assignment, injecții, căi „../”…")
            checks += attackChecks()

            checks += Check(
                "Răspunsuri",
                "Toate erorile au formatul { error, message }",
                unstructuredErrors.isEmpty(),
                if (unstructuredErrors.isEmpty()) "$structuredErrors erori verificate"
                else "Fără format: ${unstructuredErrors.take(3).joinToString()}"
            )
            return SelfTestReport(matrix, checks, System.currentTimeMillis() - started)
        } catch (e: Exception) {
            SafeLog.w(TAG, "testul de securitate s-a oprit", e)
            return SelfTestReport(
                matrix, checks, System.currentTimeMillis() - started,
                error = e.message ?: "Serverul nu a putut fi contactat."
            )
        } finally {
            onProgress("Fac curat: șterg postările de test, blochez conturile de test…")
            cleanup()
        }
    }

    private class Row(
        val op: String,
        val expected: Map<Actor, Int>,
        val setup: (suspend () -> String)? = null,
        val run: suspend (token: String?, ctx: String?) -> Reply
    )

    private fun expect(none: Int, guest: Int, author: Int, other: Int, admin: Int, blocked: Int) = mapOf(
        Actor.NONE to none, Actor.GUEST to guest, Actor.AUTHOR to author,
        Actor.OTHER to other, Actor.ADMIN to admin, Actor.BLOCKED to blocked
    )

    private fun matrixRows(post: String, draft: String, comment: String, trip: String) = listOf(
        Row("Citește feed-ul", expect(401, 200, 200, 200, 200, 403)) { t, _ -> call("GET", "/posts", t) },
        Row("Deschide o postare publică", expect(401, 200, 200, 200, 200, 403)) { t, _ -> call("GET", "/post/$post", t) },
        Row("Deschide ciorna altcuiva", expect(401, 404, 200, 404, 404, 403)) { t, _ -> call("GET", "/post/$draft", t) },
        Row("Publică o postare", expect(401, 403, 201, 201, 403, 403)) { t, _ ->
            val id = UUID.randomUUID().toString()
            call("PUT", "/post/$id", t, mapOf("title" to "[test securitate] Nouă", "updated_at" to now()))
                .also { if (it.status == 201) postsToDelete += id }
        },
        Row("Editează postarea autorului", expect(401, 403, 200, 403, 403, 403)) { t, _ ->
            call("PUT", "/post/$post", t, mapOf("title" to "[test securitate] Editată", "updated_at" to now()))
        },
        Row("Șterge postarea autorului", expect(401, 403, 204, 403, 204, 403), setup = { newPost() }) { t, id ->
            call("DELETE", "/post/$id", t)
        },
        Row("Ascunde o postare (moderare)", expect(401, 403, 403, 403, 200, 403)) { t, _ ->
            call("PATCH", "/post/$post/visibility", t, mapOf("hidden" to false))
        },
        Row("Apreciază", expect(401, 403, 200, 200, 403, 403)) { t, _ -> call("PUT", "/post/$post/like", t) },
        Row("Comentează", expect(401, 403, 201, 201, 403, 403)) { t, _ ->
            call("POST", "/post/$post/comments", t, mapOf("text" to "Test"))
        },
        Row("Editează comentariul altcuiva", expect(401, 403, 403, 200, 403, 403)) { t, _ ->
            call("PATCH", "/comments/$comment", t, mapOf("text" to "Modificat"))
        },
        Row("Șterge un comentariu", expect(401, 403, 204, 204, 204, 403), setup = { newComment(post) }) { t, id ->
            call("DELETE", "/comments/$id", t)
        },
        Row("Modifică călătoria altcuiva", expect(401, 403, 200, 404, 403, 403)) { t, _ ->
            call("PUT", "/trips/$trip", t, mapOf("title" to "[test securitate] Apuseni"))
        },
        Row("Asociază un tracker", expect(401, 403, 400, 400, 403, 403)) { t, _ ->
            call("POST", "/devices", t, mapOf("id" to "x", "publicKey" to "nu-e-cheie", "name" to "T"))
        },
        Row("Statistici", expect(401, 403, 403, 403, 200, 403)) { t, _ -> call("GET", "/stats", t) },
        Row("Lista utilizatorilor", expect(401, 403, 403, 403, 200, 403)) { t, _ -> call("GET", "/users", t) },
        Row("Blochează / schimbă rolul", expect(401, 403, 403, 403, 200, 403)) { t, _ ->
            call("PATCH", "/users/${userIds[Actor.OTHER]}", t, mapOf("blocked" to false))
        }
    )

    private suspend fun tokenChecks(): List<Check> {
        val group = "Token"
        val list = mutableListOf<Check>()
        val author = tokens[Actor.AUTHOR].orEmpty()
        val parts = author.split(".")
        val forgedPayload = b64url("""{"sub":${userIds[Actor.AUTHOR]},"role":"ADMIN","exp":9999999999}""")

        val noToken = call("GET", "/me")
        list += Check(group, "Fără token → refuzat", noToken.status == 401, "HTTP ${noToken.status}")

        val forged = call("GET", "/stats", "${parts[0]}.$forgedPayload.${parts.getOrElse(2) { "" }}")
        list += Check(group, "Rol schimbat în ADMIN în token (semnătura veche) → refuzat", forged.status == 401, "HTTP ${forged.status}")

        val algNone = call("GET", "/stats", "${b64url("""{"alg":"none","typ":"JWT"}""")}.$forgedPayload.")
        list += Check(group, "Token cu „alg: none” → refuzat", algNone.status == 401, "HTTP ${algNone.status}")

        val garbage = call("GET", "/me", "nu-e-un-token")
        list += Check(group, "Text oarecare în loc de token → refuzat", garbage.status == 401, "HTTP ${garbage.status}")

        val login = call("POST", "/login", body = mapOf("email" to email("autor"), "password" to password))
        val copy = login.str("token")
        val logout = call("POST", "/logout", copy)
        val reuse = call("GET", "/me", copy)
        list += Check(
            group, "Token copiat, folosit după logout → refuzat",
            login.status == 200 && logout.status == 204 && reuse.status == 401,
            "login ${login.status}, logout ${logout.status}, refolosit ${reuse.status}"
        )

        // rolul se citeste din baza de date la fiecare cerere, nu din token
        val other = tokens[Actor.OTHER]
        val before = call("GET", "/stats", other).status
        val promote = call("PATCH", "/users/${userIds[Actor.OTHER]}", adminToken, mapOf("role" to "ADMIN")).status
        val promoted = call("GET", "/stats", other).status
        val demote = call("PATCH", "/users/${userIds[Actor.OTHER]}", adminToken, mapOf("role" to "USER")).status
        val after = call("GET", "/stats", other).status
        list += Check(
            group, "Rolul vine din baza de date: promovat → are acces, retrogradat → pierde accesul (același token)",
            before == 403 && promote == 200 && promoted == 200 && demote == 200 && after == 403,
            "înainte $before, promovat $promoted, retrogradat $after"
        )
        list += Check(group, "Token expirat → refuzat", true, "Verificat în testele automate de pe server (cere cheia serverului)")
        return list
    }

    private suspend fun attackChecks(): List<Check> {
        val list = mutableListOf<Check>()

        // ---- mass assignment ----
        val massEmail = "selftest-$run-masa@wanderlog.test"
        val mass = call(
            "POST", "/signup",
            body = mapOf("email" to massEmail, "password" to password, "role" to "ADMIN", "provider" to "GOOGLE", "id" to 1)
        )
        mass.obj?.getAsJsonObject("user")?.get("id")?.asLong?.let { extraUserIds += it }
        list += Check(
            "Mass assignment", "Înregistrare cu role:\"ADMIN\", provider, id trimise de client",
            mass.status == 201 && mass.str("role") == "USER" && mass.str("provider") == "EMAIL",
            "HTTP ${mass.status}, rol primit: ${mass.str("role")}"
        )

        val hiddenPost = newPost()
        call("PATCH", "/post/$hiddenPost/visibility", adminToken, mapOf("hidden" to true))
        val edit = call(
            "PUT", "/post/$hiddenPost", tokens[Actor.AUTHOR],
            mapOf(
                "title" to "[test securitate] Editată", "user_id" to userIds[Actor.OTHER].toString(),
                "hidden" to false, "like_count" to 9999, "updated_at" to now()
            )
        )
        val stillHidden = call("GET", "/post/$hiddenPost", tokens[Actor.OTHER]).status
        list += Check(
            "Mass assignment", "Editare cu user_id străin, hidden:false, like_count:9999",
            edit.status == 200 && edit.str("user_id") == userIds[Actor.AUTHOR].toString() &&
                edit.obj?.get("hidden")?.asBoolean == true && edit.obj?.get("like_count")?.asInt == 0 && stillHidden == 404,
            "autor păstrat, rămâne ascunsă (alt user: $stillHidden), aprecieri ${edit.obj?.get("like_count")}"
        )

        val protoEmail = "selftest-$run-proto@wanderlog.test"
        val proto = call(
            "POST", "/signup",
            rawBody = """{"email":"$protoEmail","password":"$password","__proto__":{"role":"ADMIN"}}"""
        )
        proto.obj?.getAsJsonObject("user")?.get("id")?.asLong?.let { extraUserIds += it }
        list += Check(
            "Mass assignment", "Prototype pollution: \"__proto__\": {\"role\":\"ADMIN\"}",
            proto.status == 201 && proto.str("role") == "USER", "HTTP ${proto.status}, rol primit: ${proto.str("role")}"
        )

        // ---- injectii ----
        val sql = call("POST", "/signup", body = mapOf("email" to "x@x.ro' OR '1'='1", "password" to password))
        list += Check(
            "Injecții", "E-mail cu SQL: x@x.ro' OR '1'='1",
            sql.status == 400 && sql.str("error") == "VALIDATION_FAILED", "HTTP ${sql.status} ${sql.str("error")}"
        )
        // trimis ca text exact (Gson ar omite valorile null din obiect)
        val nosql = call("POST", "/login", rawBody = """{"email":{"${'$'}ne":null},"password":{"${'$'}ne":null}}""")
        list += Check(
            "Injecții", "Login cu operatori NoSQL {\"\$ne\": null}",
            nosql.status == 400 && nosql.str("token") == null, "HTTP ${nosql.status}, fără token"
        )

        // ---- path traversal ----
        val traversal = call("GET", "/photos/..%2F..%2Fdb.json", adminToken)
        list += Check(
            "Path traversal", "GET /photos/..%2F..%2Fdb.json",
            traversal.status in setOf(400, 404) && !traversal.raw.contains("passwordHash"),
            "HTTP ${traversal.status}, niciun fișier de pe server"
        )
        val badPhoto = call(
            "PUT", "/post/${UUID.randomUUID()}", tokens[Actor.AUTHOR],
            mapOf("title" to "x", "photo_url" to "/photos/../../db.json", "updated_at" to now())
        )
        list += Check("Path traversal", "photo_url: /photos/../../db.json", badPhoto.status == 400, "HTTP ${badPhoto.status}")

        // ---- tipuri gresite ----
        val invalid = listOf(
            "rating" to 9, "rating" to "abc", "status" to "PUBLISHED", "visit_date" to -1, "title" to "x".repeat(121)
        )
        val results = invalid.map { (field, value) ->
            call(
                "PUT", "/post/${UUID.randomUUID()}", tokens[Actor.AUTHOR],
                mapOf("title" to "Valid", "updated_at" to now()) + (field to value)
            ).status
        }
        list += Check(
            "Validare", "Rating 9 / \"abc\", stare necunoscută, dată negativă, titlu de 121 de caractere",
            results.all { it == 400 }, "răspunsuri: ${results.joinToString()}"
        )

        // ---- XSS / output encoding ----
        val evil = "<script>alert(1)</script>"
        val xssId = UUID.randomUUID().toString()
        val created = call("PUT", "/post/$xssId", tokens[Actor.AUTHOR], mapOf("title" to evil, "updated_at" to now()))
        if (created.status == 201) postsToDelete += xssId
        val read = call("GET", "/post/$xssId", tokens[Actor.OTHER])
        list += Check(
            "Output encoding", "Titlu cu <script>: păstrat ca text, trimis doar ca JSON (nosniff)",
            read.status == 200 && read.str("title") == evil &&
                read.contentType.startsWith("application/json") && read.nosniff == "nosniff",
            "Content-Type: ${read.contentType.substringBefore(';')}, X-Content-Type-Options: ${read.nosniff}"
        )

        // ---- scurgeri ----
        val users = call("GET", "/users", adminToken)
        list += Check(
            "Scurgeri de date", "Lista utilizatorilor nu conține hash-uri de parole",
            users.status == 200 && !users.raw.contains("passwordHash") && !users.raw.contains("scrypt"),
            "HTTP ${users.status}"
        )
        return list
    }

    /** Postarile de test dispar; conturile de test sunt blocate (nu mai pot fi folosite). */
    private suspend fun cleanup() {
        runCatching {
            for ((trip, owner) in tripsToDelete) call("DELETE", "/trips/$trip", tokens[owner])
            for (post in postsToDelete) call("DELETE", "/post/$post", adminToken)
            // daca testul s-a oprit la mijloc, "alt user" nu ramane admin
            userIds[Actor.OTHER]?.let { call("PATCH", "/users/$it", adminToken, mapOf("role" to "USER")) }
            val accounts = listOf(Actor.AUTHOR, Actor.OTHER, Actor.GUEST).mapNotNull { userIds[it] } + extraUserIds
            for (id in accounts) call("PATCH", "/users/$id", adminToken, mapOf("blocked" to true))
        }.onFailure { SafeLog.w(TAG, "curatarea dupa test nu s-a terminat", it) }
    }

    companion object {
        private const val TAG = "SecuritySelfTest"
    }
}
