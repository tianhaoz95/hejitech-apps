package com.hejitech.roarly.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object WatchLink {
    const val PATH_STATE = "/roarly/state"
    const val PATH_PLAY = "/roarly/play"
    const val PATH_AMBIENT = "/roarly/ambient"
    const val PATH_STOP_ALL = "/roarly/stop_all"
    const val PATH_TAP = "/roarly/tap"
    const val PATH_TOGGLE_LISTENING = "/roarly/toggle_listening"
    const val PATH_HELLO = "/roarly/hello"

    const val DATA_KEY_STATE = "state_json"

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    data class State(
        val listening: Boolean = false,
        val mode: StoryMode = StoryMode.BEDTIME,
        val soundsOnWatch: Boolean = false,
        val ambients: List<String> = emptyList(),
        val suggestions: List<String> = emptyList(),
        val recent: List<String> = emptyList(),
        val isPro: Boolean = false,
    )

    @Serializable
    data class PlayCommand(
        val cue: String,
        val volume: Double = 0.8,
    )

    @Serializable
    data class AmbientCommand(
        val cue: String,
        val on: Boolean,
        val volume: Double = 0.5,
    )

    @Serializable
    data class TapCommand(
        val cue: String,
    )

    fun encodeState(state: State): ByteArray = json.encodeToString(state).toByteArray(Charsets.UTF_8)
    fun decodeState(bytes: ByteArray): State? = runCatching {
        json.decodeFromString(State.serializer(), bytes.toString(Charsets.UTF_8))
    }.getOrNull()

    fun encodePlay(cue: String, volume: Double): ByteArray =
        json.encodeToString(PlayCommand(cue, volume)).toByteArray(Charsets.UTF_8)
    fun decodePlay(bytes: ByteArray): PlayCommand? = runCatching {
        json.decodeFromString(PlayCommand.serializer(), bytes.toString(Charsets.UTF_8))
    }.getOrNull()

    fun encodeAmbient(cue: String, on: Boolean, volume: Double = 0.5): ByteArray =
        json.encodeToString(AmbientCommand(cue, on, volume)).toByteArray(Charsets.UTF_8)
    fun decodeAmbient(bytes: ByteArray): AmbientCommand? = runCatching {
        json.decodeFromString(AmbientCommand.serializer(), bytes.toString(Charsets.UTF_8))
    }.getOrNull()

    fun encodeTap(cue: String): ByteArray =
        json.encodeToString(TapCommand(cue)).toByteArray(Charsets.UTF_8)
    fun decodeTap(bytes: ByteArray): TapCommand? = runCatching {
        json.decodeFromString(TapCommand.serializer(), bytes.toString(Charsets.UTF_8))
    }.getOrNull()
}
