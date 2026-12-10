package com.atrium.launcher

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.view.View

/** One row in universal search. */
class Result(
    val title: String,
    val subtitle: String? = null,
    val score: Int = 0,
    val appEntry: AppEntry? = null,
    val run: (View?) -> Unit
)

/** A category of results. Providers are registered in priority order. */
interface SearchProvider {
    val id: String
    val title: String
    fun query(q: String, limit: Int): List<Result>
}

class Column(val id: String, val title: String, val results: List<Result>)

class AppSearch(private val index: AppIndex) : SearchProvider {
    override val id = "apps"
    override val title = "Apps"

    override fun query(q: String, limit: Int): List<Result> {
        val trimmed = q.trim()
        val allApps = index.apps
        if (allApps.isEmpty()) return emptyList()

        if (trimmed.isEmpty()) {
            return allApps.map { a ->
                Result(a.label, score = 0, appEntry = a) { v -> index.launch(a, v) }
            }
        }

        val scored = ArrayList<Pair<Int, AppEntry>>()
        for (a in allApps) {
            val score = Fzf.score(trimmed, a.label)
            if (score != null) {
                scored += score to a
            }
        }
        scored.sortWith(compareByDescending<Pair<Int, AppEntry>> { it.first }.thenBy { it.second.key })
        return scored.take(limit).map { (score, a) ->
            Result(a.label, score = score, appEntry = a) { v -> index.launch(a, v) }
        }
    }
}

class ContactsSearch(private val context: Context) : SearchProvider {
    override val id = "contacts"
    override val title = "Contacts"

    private class Contact(val name: String, val number: String, val cleanNum: String)

    /**
     * Contacts are read once and kept until the provider reports a change. Before this the
     * whole phone table was queried on the main thread on every keystroke.
     */
    @Volatile private var cache: List<Contact>? = null
    private var observing = false
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { cache = null }
    }

    fun close() {
        if (observing) {
            context.contentResolver.unregisterContentObserver(observer)
            observing = false
        }
    }

    private fun contacts(): List<Contact> {
        cache?.let { return it }
        val list = loadContacts()
        if (!observing) {
            try {
                context.contentResolver.registerContentObserver(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI, true, observer
                )
                observing = true
            } catch (_: Exception) {}
        }
        cache = list
        return list
    }

    private fun loadContacts(): List<Contact> {
        val out = ArrayList<Contact>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        try {
            val cursor: Cursor? = context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection, null, null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC"
            )
            cursor?.use { c ->
                val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val seen = HashSet<String>()
                while (c.moveToNext()) {
                    val name = if (nameIdx != -1) c.getString(nameIdx) ?: "" else ""
                    val number = if (numIdx != -1) c.getString(numIdx) ?: "" else ""
                    val cleanNum = number.replace(NON_DIAL_CHARS, "")
                    if (name.isEmpty() || cleanNum.isEmpty() || !seen.add("$name|$cleanNum")) continue
                    out += Contact(name, number, cleanNum)
                }
            }
        } catch (_: Exception) {}
        return out
    }

    private fun dial(cleanNum: String) {
        try {
            val callIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleanNum")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(callIntent)
        } catch (_: Exception) {}
    }

    override fun query(q: String, limit: Int): List<Result> {
        val trimmed = q.trim()

        if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            cache = null
            return emptyList()
        }

        val all = contacts()

        if (trimmed.isEmpty()) {
            // Already sorted by name by the query. Capped so a big address book doesn't
            // build thousands of rows every time search opens.
            return all.asSequence().take(limit).map { ct ->
                Result(ct.name, ct.number, score = 0) { dial(ct.cleanNum) }
            }.toList()
        }

        val hasDigit = trimmed.any { it.isDigit() }
        val results = ArrayList<Pair<Int, Contact>>()
        for (ct in all) {
            val nameScore = Fzf.score(trimmed, ct.name)
            val finalScore = nameScore
                ?: if (hasDigit && ct.cleanNum.contains(trimmed)) 50 else null
            if (finalScore != null) results += finalScore to ct
        }

        results.sortWith(compareByDescending<Pair<Int, Contact>> { it.first }.thenBy { it.second.name })
        return results.take(limit).map { (score, ct) ->
            Result(ct.name, ct.number, score = score) { dial(ct.cleanNum) }
        }
    }

    private companion object {
        val NON_DIAL_CHARS = Regex("[^0-9+]")
    }
}

class FallbackSearchProvider(
    private val settings: LauncherSettings,
    private val onSearch: (Intent, View?) -> Unit
) : SearchProvider {
    override val id = "web"
    override val title = "Search"

    override fun query(q: String, limit: Int): List<Result> {
        val t = q.trim()
        val engines = settings.getActiveFallbackEngines()
        if (engines.isEmpty()) return emptyList()

        if (t.isEmpty()) {
            val web = engines.firstOrNull { it.id == "web" } ?: engines.first()
            return listOf(Result("Search the web", score = 0) { onSearch(web.intentBuilder(""), it) })
        }

        val results = ArrayList<Result>(engines.size)
        for (e in engines) {
            results += Result("Search “$t” on ${e.name}", score = 1) {
                onSearch(e.intentBuilder(t), it)
            }
        }
        return results
    }
}

class SearchEngine(private val providers: List<SearchProvider>) {
    fun query(q: String, limit: Int): List<Column> {
        val trimmed = q.trim()
        if (trimmed.isEmpty()) {
            val out = ArrayList<Column>(providers.size)
            for (p in providers) {
                val r = p.query(trimmed, 200)
                if (r.isNotEmpty()) out += Column(p.id, p.title, r)
            }
            return out
        }

        val scored = ArrayList<Triple<Column, Int, Int>>() // col, maxScore, tiePriority
        for (p in providers) {
            val r = p.query(trimmed, limit)
            if (r.isNotEmpty()) {
                val maxScore = r.maxOf { it.score }
                val tiePriority = when (p.id) {
                    "contacts" -> 2
                    "apps" -> 1
                    else -> 0
                }
                scored += Triple(Column(p.id, p.title, r), maxScore, tiePriority)
            }
        }

        scored.sortWith(
            compareByDescending<Triple<Column, Int, Int>> { it.second }
                .thenByDescending { it.third }
        )

        return scored.map { it.first }
    }
}

