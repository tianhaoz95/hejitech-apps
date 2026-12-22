package com.hejitech.kiln.core.data

import com.hejitech.kiln.core.acp.KilnJson
import com.hejitech.kiln.core.caps.Capabilities
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * The person's data, owned by the phone rather than by any plugin: named collections of JSON
 * records (`groceries`, `workouts`, `recipes`). A plugin sees only the collections its manifest
 * names (`data:<collection>`), so two plugins can share one list, and the agent can read and fix
 * any of it for the person. One JSON file per collection, written atomically.
 */
class DataStore(private val root: File) {
    init { root.mkdirs() }

    private val lock = Any()

    fun collections(): List<String> = root.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        .map { it.name.removeSuffix(".json") }.sorted()

    private fun file(collection: String): File {
        require(Capabilities.DATA_SCOPE.matches(collection)) { "collection names are lowercase letters, digits and dashes" }
        return File(root, "$collection.json")
    }

    private fun read(collection: String): Map<String, JsonElement> {
        val f = file(collection)
        if (!f.exists()) return emptyMap()
        return (KilnJson.parseToJsonElement(f.readText()) as? JsonObject).orEmpty()
    }

    private fun write(collection: String, records: Map<String, JsonElement>) {
        val f = file(collection)
        val tmp = File(root, "${f.name}.tmp")
        tmp.writeText(JsonObject(records).toString())
        if (!tmp.renameTo(f)) error("could not save $collection")
    }

    fun get(collection: String, key: String): JsonElement? = synchronized(lock) { read(collection)[key] }

    fun list(collection: String): Map<String, JsonElement> = synchronized(lock) { read(collection) }

    fun put(collection: String, key: String, value: JsonElement) = synchronized(lock) {
        require(key.isNotEmpty() && key.length <= 200) { "keys are 1-200 characters" }
        val records = read(collection).toMutableMap()
        records[key] = value
        require(records.size <= 10_000) { "a collection holds at most 10,000 records" }
        write(collection, records)
    }

    fun delete(collection: String, key: String): Boolean = synchronized(lock) {
        val records = read(collection).toMutableMap()
        val removed = records.remove(key) != null
        if (removed) write(collection, records)
        removed
    }
}
